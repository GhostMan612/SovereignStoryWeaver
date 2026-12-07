package com.sovereign.storyweaver.ai

import android.content.Context
import android.net.Uri
import android.os.Build
import com.sovereign.storyweaver.domain.NarrationEngine
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

enum class GrantState { NONE, OK, LOST }

/** In-progress download state for the Models screen. */
sealed interface DownloadState {
    data class Downloading(val file: String, val downloadedBytes: Long, val totalBytes: Long) : DownloadState
}

/** Everything the Models screen renders. */
data class ModelsUiState(
    val grantState: GrantState = GrantState.NONE,
    val folderLabel: String? = null,
    val inDocuments: Boolean = false,
    val models: List<SharedModelInfo> = emptyList(),
    val unrecognized: List<String> = emptyList(),
    val suggestion: SharedSuggestion? = null,
    val loadedFile: String? = null,
    val runtimeAvailable: Boolean = false,
    val busy: Boolean = false,
    val download: DownloadState? = null,
    val error: String? = null,
    val info: String? = null
)

/**
 * Owns the WO-005 model stack for the Activity: the SAF store, the fd-path
 * loader, the native runtime, the downloader, and the narration engine.
 * The Activity creates one instance in `onCreate` and passes its
 * [uiState] + actions to [com.sovereign.storyweaver.ui.ModelsScreen].
 * All SAF / scan / load / download work runs on [Dispatchers.IO]; state
 * updates are the only main-thread-adjacent work, via [MutableStateFlow].
 *
 * The loaded model lives in memory only: the choice is NOT persisted across
 * restarts in WO-005 (loading a ~1 GB model at startup would stall launch;
 * the user taps to load). Persisting the last-used model for one-tap reload
 * is a follow-up, not this WO.
 */
class GgufModelManager(
    context: Context,
    private val totalRamBytes: () -> Long,
    private val freeDataBytes: () -> Long
) {
    private val appContext = context.applicationContext
    private val store = SharedGgufStore(appContext)
    private val runtime: LlamaRuntimeBridge = NativeLlamaRuntime()
    private val loader = SharedGgufLoader.create(appContext, store, runtime)
    private val downloader = SharedGgufDownloader(appContext, store)
    private val speaker = AndroidTtsSpeaker(appContext)

    /** The narration engine behind `NarrationEngine` (providerId `local-gguf`). */
    val narrationEngine: NarrationEngine = LocalNarrationEngine(runtime, speaker)

    private val _uiState = MutableStateFlow(ModelsUiState())
    val uiState: StateFlow<ModelsUiState> = _uiState.asStateFlow()

    private val downloadCancelled = AtomicBoolean(false)

    @Volatile
    private var downloading = false

    /** True while a shared model is loaded (fd held open by the loader). */
    val modelLoaded: Boolean get() = loader.loaded

    /** The loaded model's file, or null when none is loaded. */
    val loadedFile: String? get() = loader.loadedInfo?.file

    private fun hardware(): StoryWeaverHardware =
        StoryWeaverHardware(
            totalRamBytes = totalRamBytes(),
            freeDataBytes = freeDataBytes(),
            abis = Build.SUPPORTED_ABIS.toList()
        )

    /** Re-scans the shared folder and recomputes the suggestion. No-op work when no grant. */
    suspend fun refresh() {
        _uiState.update { it.copy(busy = true, error = null) }
        try {
            val state = withContext(Dispatchers.IO) {
                val grantState = when {
                    store.grantLost() -> GrantState.LOST
                    store.hasGrant() -> GrantState.OK
                    else -> GrantState.NONE
                }
                val models = if (grantState == GrantState.OK) store.scan() else emptyList()
                val suggestion = if (grantState == GrantState.OK) {
                    SharedModelSuggester.suggest(hardware(), models)
                } else {
                    null
                }
                ModelsUiState(
                    grantState = grantState,
                    folderLabel = store.folderLabel(),
                    inDocuments = store.isInDocuments(),
                    models = models.filter { it.recognized },
                    unrecognized = models.filter { !it.recognized }.map { it.file },
                    suggestion = suggestion,
                    loadedFile = loader.loadedInfo?.file,
                    runtimeAvailable = runtime.available,
                    busy = false
                )
            }
            _uiState.value = state
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            _uiState.update { it.copy(busy = false, error = "Scan failed: ${failure.message}") }
        }
    }

    /**
     * Validates the picked folder tree and, only when valid, persists the
     * grant. Returns the validation so the UI can surface a rejection reason.
     * The caller calls [refresh] after a valid adoption.
     */
    fun adoptPickedFolder(treeUri: Uri): PickedFolderValidation =
        store.adoptPickedFolder(treeUri)

    /** Forgets the folder (unloads any loaded model first) so the user can pick again. */
    suspend fun changeFolder() {
        withContext(Dispatchers.IO) {
            runCatching { loader.unload() }
            store.clearGrant()
        }
        _uiState.value = ModelsUiState(runtimeAvailable = runtime.available)
    }

    /**
     * Loads [info] through the fd path (SHA-256 gate inside the loader).
     * [confirmUnknownHash] is invoked only for a file unknown to any
     * catalog/index — the UI resolves it (dialog naming file + hash) before
     * calling. On failure the error message lands in [ModelsUiState.error].
     */
    suspend fun loadModel(
        info: SharedModelInfo,
        confirmUnknownHash: (file: String, sha256: String) -> Boolean
    ) {
        _uiState.update { it.copy(busy = true, error = null, info = null) }
        try {
            val advice = HardwareTierAdvisor.advise(hardware())
            val tier = advice.tier
                ?: throw IllegalStateException("This device cannot run a local model: ${advice.reason}")
            withContext(Dispatchers.IO) {
                loader.loadSharedModel(info, tier.contextTokens, confirmUnknownHash)
            }
            _uiState.update {
                it.copy(busy = false, loadedFile = info.file, info = "${info.name} loaded for on-device narration.")
            }
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            _uiState.update { it.copy(busy = false, error = "Load failed: ${failure.message}") }
        }
    }

    /** Unloads the model (if any) and closes the held fd. */
    suspend fun unloadModel() {
        withContext(Dispatchers.IO) { runCatching { loader.unload() } }
        _uiState.update { it.copy(loadedFile = null, info = "Model unloaded.") }
    }

    /**
     * Downloads [entry] into the shared folder (verified, §7). Only one
     * download at a time; a second call while one runs is ignored. Progress
     * lands in [ModelsUiState.download]; [cancelDownload] cancels it (the
     * temp file is deleted, no partial file remains).
     */
    suspend fun download(entry: SharedCatalogEntry) {
        if (downloading) return
        downloading = true
        downloadCancelled.set(false)
        _uiState.update { it.copy(error = null, info = null) }
        try {
            val installed = downloader.download(
                entry = entry,
                onProgress = { downloaded, total ->
                    _uiState.update {
                        it.copy(download = DownloadState.Downloading(entry.file, downloaded, total))
                    }
                },
                isCancelled = { downloadCancelled.get() }
            )
            _uiState.update {
                it.copy(download = null, info = "${installed.name} downloaded and verified.")
            }
            refresh()
        } catch (cancelled: CancellationException) {
            _uiState.update { it.copy(download = null, info = "Download cancelled — no partial file left.") }
        } catch (failure: Exception) {
            _uiState.update { it.copy(download = null, error = "Download failed: ${failure.message}") }
        } finally {
            downloading = false
        }
    }

    /** Surfaces a message on the Models screen (e.g. a rejected folder pick). */
    fun reportError(message: String) {
        _uiState.update { it.copy(error = message, info = null) }
    }

    /** Surfaces an informational message on the Models screen. */
    fun reportInfo(message: String) {
        _uiState.update { it.copy(info = message, error = null) }
    }

    /** Cancels an in-progress download (the temp file is deleted by the downloader). */
    fun cancelDownload() {
        downloadCancelled.set(true)
    }

    /** Releases the TTS speaker. Call from `onDestroy`. */
    fun shutdown() {
        speaker.shutdown()
    }
}
