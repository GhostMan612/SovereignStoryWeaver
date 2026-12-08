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

enum class GrantState {
    NONE,
    OK,
    LOST,
    /** A grant is held but the folder itself no longer resolves (renamed/moved/deleted — SPEC D10). */
    MISSING
}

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
    val info: String? = null,
    /** Set when a delete needs the only-copy confirmation (SPEC D13): the file to confirm. */
    val deleteConfirmation: String? = null,
    /** Catalog models missing from the shared folder, with fit info (SPEC D14). */
    val missingModels: List<MissingCatalogModel> = emptyList()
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
    private val downloader = SharedGgufDownloader(appContext, store, freeBytes = freeDataBytes)
    private val speaker = AndroidTtsSpeaker(appContext)

    /** The narration engine behind `NarrationEngine` (providerId `local-gguf`). */
    val narrationEngine: NarrationEngine = LocalNarrationEngine(runtime, speaker)

    init {
        // L-06: publish this manager as the process-wide narration source;
        // the playback service reads it through sharedNarrationEngine().
        sharedInstance = this
    }

    companion object {
        /**
         * Process-wide handle on the Activity-owned manager (set in init,
         * cleared in [shutdown]); the playback service reads the narration
         * engine through [sharedNarrationEngine]. A single manager exists
         * per process by construction (MainActivity builds it once in
         * onCreate).
         */
        @Volatile
        private var sharedInstance: GgufModelManager? = null

        /**
         * The GGUF-directed narration engine, only while a model is loaded;
         * null otherwise — so "no model" always degrades to exactly the
         * WO-004 engine, whichever unload path ran (loadModel /
         * unloadModel / deleteModel all flip
         * [GgufModelManager.modelLoaded] via the loader). Read per
         * sentence by UnifiedLocalNarrationEngine.
         */
        fun sharedNarrationEngine(): NarrationEngine? =
            sharedInstance?.takeIf { it.modelLoaded }?.narrationEngine
    }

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

    /**
     * Re-scans the shared folder and recomputes the suggestion. No-op work when no grant.
     *
     * Startup order (SPEC D11/D10/D12): first attempt grant recovery (a
     * persisted grant with no stored URI — e.g. after app data was cleared),
     * then distinguish a lost grant (re-prompt) from a missing folder
     * (renamed/moved/deleted — re-prompt with the MISSING copy, never a
     * second folder). With [rebuildIndex] the scan first rebuilds
     * `models.json` from the folder (SPEC D12 rescan-rebuild).
     */
    suspend fun refresh(rebuildIndex: Boolean = false) {
        _uiState.update { it.copy(busy = true, error = null) }
        try {
            val state = withContext(Dispatchers.IO) {
                store.recoverGrant()
                val grantState = when {
                    store.grantLost() -> GrantState.LOST
                    store.hasGrant() && store.folderMissing() -> GrantState.MISSING
                    store.hasGrant() -> GrantState.OK
                    else -> GrantState.NONE
                }
                if (rebuildIndex && grantState == GrantState.OK) store.rebuildIndex()
                val models = if (grantState == GrantState.OK) store.scan() else emptyList()
                val suggestion = if (grantState == GrantState.OK) {
                    SharedModelSuggester.suggest(hardware(), models)
                } else {
                    null
                }
                val missingModels = if (grantState == GrantState.OK) {
                    val hardware = hardware()
                    SharedGgufStoreLogic.missingModels(SharedModelCatalog.entries, models, store.readIndex())
                        .map { (entry, reason) ->
                            MissingCatalogModel(
                                entry = entry,
                                reason = reason,
                                expectedRamBytes = SharedModelSuggester.estimatedRamBytes(entry.paramsB),
                                fits = SharedModelSuggester.fitsModel(hardware, entry.paramsB),
                                recommended = suggestion?.catalog?.file == entry.file
                            )
                        }
                } else {
                    emptyList()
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
                    busy = false,
                    missingModels = missingModels
                )
            }
            _uiState.value = state
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            _uiState.update { it.copy(busy = false, error = "Scan failed: ${failure.message}") }
        }
    }

    /** Rescan that rebuilds `models.json` from the folder first (SPEC D12). */
    suspend fun rescanAndRebuildIndex() {
        refresh(rebuildIndex = true)
    }

    /**
     * Validates the picked folder tree and, only when valid, persists the
     * grant. Returns the validation so the UI can surface a rejection reason.
     * The caller calls [refresh] after a valid adoption.
     */
    fun adoptPickedFolder(treeUri: Uri): PickedFolderValidation =
        store.adoptPickedFolder(treeUri)

    /**
     * Bridges a GGUF folder URI the onboarding/settings picker stored in
     * user-state prefs ([UserStateRepository.StoragePrefs.ggufFolderUri])
     * into the grant store — the pick alone never reached the store, so
     * without this the Models screen sees no grant. Returns null when
     * there is nothing to bridge (no pref, or a grant is already stored);
     * otherwise the adoption validation (a rejection means the stored pref
     * names a folder that is no longer the shared folder — the user
     * re-picks; nothing is stored on rejection).
     */
    fun bridgePrefFolder(prefFolderUri: String?): PickedFolderValidation? {
        if (!SharedGgufStoreLogic.shouldBridgePrefFolder(store.storedTreeUri, prefFolderUri)) {
            return null
        }
        return store.adoptPickedFolder(Uri.parse(prefFolderUri))
    }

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
     * Deletes a model file under the deletion guard (SPEC D13). A live lease
     * blocks the delete and the error names the file and the leasing app's
     * package; the only copy of a catalog entry sets
     * [ModelsUiState.deleteConfirmation] so the UI can ask the user to
     * confirm by name (call again with [confirmOnlyCopy] = true). The loaded
     * model is unloaded first when it is the file being deleted.
     */
    suspend fun deleteModel(file: String, confirmOnlyCopy: Boolean = false) {
        _uiState.update { it.copy(error = null, info = null, deleteConfirmation = null) }
        try {
            // The outcome message survives the refresh below: refresh()
            // rebuilds the UI state from scratch, so the message is captured
            // here and re-applied after the rescan.
            var pendingError: String? = null
            var pendingInfo: String? = null
            var pendingConfirmation: String? = null
            withContext(Dispatchers.IO) {
                if (loader.loadedInfo?.file == file) runCatching { loader.unload() }
                when (val outcome = store.deleteModel(file, confirmOnlyCopy)) {
                    is DeleteOutcome.Deleted -> {
                        pendingInfo = "${outcome.file} deleted."
                    }
                    is DeleteOutcome.BlockedByLease -> {
                        pendingError = "Cannot delete ${outcome.file}: it is in use by " +
                            outcome.packages.joinToString(", ") + "."
                    }
                    is DeleteOutcome.NeedsOnlyCopyConfirmation -> {
                        pendingConfirmation = outcome.file
                    }
                    is DeleteOutcome.NotAFile -> {
                        pendingError = "${outcome.file} is not a model in the shared folder."
                    }
                    is DeleteOutcome.NoFolder -> {
                        pendingError = "The shared model folder is not set up."
                    }
                    is DeleteOutcome.DeleteFailed -> {
                        pendingError = "Could not delete ${outcome.file}."
                    }
                }
            }
            refresh()
            _uiState.update {
                it.copy(
                    loadedFile = if (pendingInfo != null) null else it.loadedFile,
                    error = pendingError,
                    info = pendingInfo,
                    deleteConfirmation = pendingConfirmation
                )
            }
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            _uiState.update { it.copy(error = "Delete failed: ${failure.message}") }
        }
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
        if (sharedInstance === this) sharedInstance = null
        speaker.shutdown()
    }
}
