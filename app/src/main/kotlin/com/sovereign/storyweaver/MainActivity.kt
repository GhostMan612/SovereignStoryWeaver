package com.sovereign.storyweaver

import android.Manifest
import android.app.ActivityManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.widget.FrameLayout
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.sovereign.storyweaver.ai.GgufModelManager
import com.sovereign.storyweaver.ai.PickedFolderValidation
import com.sovereign.storyweaver.audio.MixerGains
import com.sovereign.storyweaver.audio.PcmAudioPlayer
import com.sovereign.storyweaver.audio.PlaybackCoordinator
import com.sovereign.storyweaver.data.FileComicPageStore
import com.sovereign.storyweaver.data.SafBookImporter
import com.sovereign.storyweaver.data.StoryWeaverDatabases
import com.sovereign.storyweaver.network.InstallUid
import com.sovereign.storyweaver.network.ProxyClient
import com.sovereign.storyweaver.network.ProxyEntitlementProvider
import com.sovereign.storyweaver.qa.QaContextSource
import com.sovereign.storyweaver.qa.QaOutcome
import com.sovereign.storyweaver.qa.SpeechCapturer
import com.sovereign.storyweaver.qa.VoiceQaCoordinator
import com.sovereign.storyweaver.data.UserStateRepository
import com.sovereign.storyweaver.domain.CanonicalSentence
import com.sovereign.storyweaver.domain.ChapterRange
import com.sovereign.storyweaver.domain.CompanionVisualState
import com.sovereign.storyweaver.domain.DirectedSentence
import com.sovereign.storyweaver.domain.LibraryBook
import com.sovereign.storyweaver.domain.ReadingProgress
import com.sovereign.storyweaver.domain.RoomPreset
import com.sovereign.storyweaver.domain.VoiceEvent
import com.sovereign.storyweaver.godot.ComposeFallbackRoomBridge
import com.sovereign.storyweaver.godot.GodotVirtualRoomBridge
import com.sovereign.storyweaver.godot.RoomMode
import com.sovereign.storyweaver.godot.RoomModeSelector
import com.sovereign.storyweaver.godot.RoomPresets
import com.sovereign.storyweaver.godot.StoryWeaverGodotFragment
import com.sovereign.storyweaver.godot.ThermalPolicy
import com.sovereign.storyweaver.ui.ComicViewport
import com.sovereign.storyweaver.ui.LibraryScreen
import com.sovereign.storyweaver.ui.ModelsScreen
import com.sovereign.storyweaver.ui.ReaderScreen
import com.sovereign.storyweaver.ui.RoomSettingsSheet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Entry point (WO-001 + WO-002 + WO-003): two databases, seed import,
 * library of imported books (SAF EPUB/CBZ/TXT), minimal reader or comic
 * viewport, and the Godot room hosted in ONE stable container at the root
 * (WO-003) so content switching never detaches the fragment view.
 * Engine init is once-per-process; pause/resume via lifecycle caps.
 */
class MainActivity : FragmentActivity() {
    private val fallbackBridge = ComposeFallbackRoomBridge()
    private lateinit var databases: StoryWeaverDatabases
    private lateinit var pageStore: FileComicPageStore
    private lateinit var safImporter: SafBookImporter
    private lateinit var entitlementProvider: ProxyEntitlementProvider
    private lateinit var qaCoordinator: VoiceQaCoordinator
    private lateinit var speechCapturer: SpeechCapturer
    private lateinit var installUidStr: String

    // Compose mirrors for the orb/QA flow (WO-006), updated via SideEffect.
    @Volatile private var currentBookIdField: String = ""
    @Volatile private var currentCursorField: Int = 0
    @Volatile private var currentIsComicField: Boolean = false
    @Volatile private var latestAskTextField: String = ""

    /** WO-005: shared GGUF store + on-device narration (store/loader/runtime/engine). */
    private lateinit var ggufModelManager: GgufModelManager
    private val pcmPlayer = PcmAudioPlayer()
    private var narrationJob: Job? = null

    /** Survives onPause/onDestroy races: progress MUST persist even if the Activity is torn down. */
    private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var godotFragment: StoryWeaverGodotFragment? = null
    private var godotBridge: GodotVirtualRoomBridge? = null
    private var godotInitFailed = false

    @Volatile private var currentProgress: ReadingProgress? = null
    @Volatile private var currentPresetKey: String = "cozy_hearth"
    @Volatile private var currentSentences: List<CanonicalSentence> = emptyList()
    @Volatile private var currentCursorOrder: Int = 0
    @Volatile private var godotShouldRender: Boolean = false

    @Volatile private var orbOverrideUntilElapsedMs: Long = 0L
    @Volatile private var lastThermalDecision = ThermalPolicy.Decision(
        fpsCap = ThermalPolicy.DEFAULT_FPS_CAP,
        disableParticles = false
    )

    private var thermalListener: PowerManager.OnThermalStatusChangedListener? = null
    private var onCompanionStateUi: ((String) -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        databases = StoryWeaverDatabases(applicationContext)
        pageStore = FileComicPageStore(File(filesDir, "books"))
        safImporter = SafBookImporter(
            contentResolver = contentResolver,
            bookContentDb = databases.bookContentDatabase,
            cacheDir = cacheDir,
            pageStore = pageStore
        )
        installUidStr = InstallUid.get(applicationContext)
        val proxyClient = ProxyClient(BuildConfig.PROXY_BASE_URL)
        entitlementProvider = ProxyEntitlementProvider(
            client = proxyClient,
            userStateDb = databases.userStateDatabase,
            uidProvider = { installUidStr }
        )
        val qaContexts = object : QaContextSource {
            override suspend fun searchUpToCursor(
                bookId: String, query: String, currentGlobalOrder: Int, limit: Int
            ) = databases.ragEngine.searchUpToCursor(bookId, query, currentGlobalOrder, limit)

            override suspend fun immediateContext(
                bookId: String, currentGlobalOrder: Int, limit: Int
            ) = databases.ragEngine.immediateContext(bookId, currentGlobalOrder, limit)
        }
        qaCoordinator = VoiceQaCoordinator(
            contexts = qaContexts,
            qaClient = proxyClient,
            entitlement = entitlementProvider,
            uidProvider = { installUidStr },
            futureEntities = { bookId, cursor ->
                databases.bookContentDatabase.futureEntityNames(bookId, cursor)
            }
        )
        speechCapturer = SpeechCapturer(applicationContext)
        ggufModelManager = GgufModelManager(
            applicationContext,
            totalRamBytes = ::totalMemBytes,
            freeDataBytes = {
                runCatching { StatFs(Environment.getDataDirectory().absolutePath).availableBytes }.getOrDefault(0L)
            }
        )
        registerThermalListener()

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    var loading by remember { mutableStateOf(true) }
                    var title by remember { mutableStateOf("SovereignStoryWeaver") }
                    var libraryBooks by remember { mutableStateOf<List<LibraryBook>>(emptyList()) }
                    var showLibrary by remember { mutableStateOf(false) }
                    var importing by remember { mutableStateOf(false) }
                    var importStatus by remember { mutableStateOf<String?>(null) }
                    var currentBookId by remember { mutableStateOf<String?>(null) }
                    var isComic by remember { mutableStateOf(false) }
                    var chapters by remember { mutableStateOf<List<ChapterRange>>(emptyList()) }
                    var sentences by remember { mutableStateOf<List<CanonicalSentence>>(emptyList()) }
                    var cursorOrder by remember { mutableStateOf(0) }
                    var comicPages by remember { mutableStateOf<List<File>>(emptyList()) }
                    var comicCursorPage by remember { mutableStateOf(0) }
                    var roomMode by remember { mutableStateOf(RoomMode.COMPOSE_FALLBACK) }
                    var godotMounted by remember { mutableStateOf(false) }
                    var minimalMode by remember { mutableStateOf(false) }
                    var presetKey by remember { mutableStateOf("cozy_hearth") }
                    var showSettings by remember { mutableStateOf(false) }
                    var showModels by remember { mutableStateOf(false) }
                    val modelsUiState by ggufModelManager.uiState.collectAsState()
                    var companionLabel by remember { mutableStateOf(CompanionVisualState.IDLE.name) }
                    var mixerGains by remember { mutableStateOf(MixerGains()) }
                    var voiceOnly by remember { mutableStateOf(false) }
                    var nightMode by remember { mutableStateOf(false) }
                    val playbackUi by PlaybackCoordinator.state.collectAsState()
                    val entitlementTier by entitlementProvider.tier.collectAsState()
                    val trialDaysRemaining by entitlementProvider.trialDaysRemaining.collectAsState()
                    var simulatedTrial by remember { mutableStateOf(false) }
                    val godotContainerId = remember { View.generateViewId() }

                    SideEffect {
                        onCompanionStateUi = { label -> companionLabel = label }
                        currentPresetKey = presetKey
                        currentBookIdField = currentBookId.orEmpty()
                        currentCursorField = cursorOrder
                        currentIsComicField = isComic
                        currentSentences = sentences
                        currentCursorOrder = cursorOrder
                        godotShouldRender =
                            godotMounted && roomMode == RoomMode.GODOT && !minimalMode && !showLibrary && !showModels
                    }

                    fun applyPreset(preset: RoomPreset) {
                        fallbackBridge.applyRoomPreset(preset)
                        godotBridge?.applyRoomPreset(preset)
                    }

                    fun pushPresetAndThermal() {
                        applyPreset(RoomPresets.byKey(currentPresetKey) ?: RoomPresets.catalog.first())
                        godotBridge?.setThermalMode(lastThermalDecision)
                    }

                    fun saveAudioPrefsNow() {
                        lifecycleScope.launch {
                            databases.userStateRepository.saveAudioPrefs(
                                UserStateRepository.AudioPrefs(
                                    voiceGain = mixerGains.voice,
                                    ambienceGain = mixerGains.ambience,
                                    sfxGain = mixerGains.sfx,
                                    voiceOnly = voiceOnly,
                                    nightMode = nightMode
                                )
                            )
                        }
                    }

                    val notifPermLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.RequestPermission()
                    ) { granted -> if (!granted) Log.i(TAG, "POST_NOTIFICATIONS denied; media notification may be hidden") }

                    fun ensureNotificationPermission() {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                            PackageManager.PERMISSION_GRANTED
                        ) {
                            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }

                    fun onPlayPauseClicked() {
                        ensureNotificationPermission()
                        val book = currentBookId ?: return
                        if (PlaybackCoordinator.state.value.bookId != book) {
                            PlaybackCoordinator.loadAndPlay(this@MainActivity, book, cursorOrder)
                        } else {
                            PlaybackCoordinator.playPause(this@MainActivity)
                        }
                    }

                    // WO-004 §1.5: service → bridge forwarding (RMS already
                    // 20 Hz-throttled inside GodotVirtualRoomBridge).
                    LaunchedEffect(Unit) {
                        launch { entitlementProvider.refreshEntitlement() }
                        launch {
                            PlaybackCoordinator.voiceRms.collect { rms ->
                                if (roomMode == RoomMode.GODOT) {
                                    godotBridge?.updateVoiceAmplitude(rms)
                                } else {
                                    fallbackBridge.updateVoiceAmplitude(rms)
                                }
                            }
                        }
                        launch {
                            PlaybackCoordinator.roomPreset.collect { preset ->
                                if (preset != null) applyPreset(preset)
                            }
                        }
                        launch {
                            PlaybackCoordinator.companionState.collect { state ->
                                if (SystemClock.elapsedRealtime() >= orbOverrideUntilElapsedMs) {
                                    companionLabel = state.name
                                    if (roomMode == RoomMode.GODOT) {
                                        godotBridge?.setCompanionState(state)
                                    } else {
                                        fallbackBridge.setCompanionState(state)
                                    }
                                }
                            }
                        }
                    }

                    suspend fun refreshLibrary(): List<LibraryBook> {
                        val books = databases.bookContentRepository.libraryBooks()
                        val progress = databases.userStateRepository.allProgress()
                            .associateBy { it.bookId }
                        return books.map { book ->
                            book.copy(
                                progressOrder = progress[book.bookId]?.currentGlobalOrder ?: 0
                            )
                        }
                    }

                    fun openBook(book: LibraryBook) {
                        lifecycleScope.launch {
                            currentBookId = book.bookId
                            title = book.title
                            if (book.isComic) {
                                val loaded = withContext(Dispatchers.IO) {
                                    val pages = pageStore.listPages(book.bookId)
                                    val progress = databases.userStateRepository.load(book.bookId)
                                    pages to progress
                                }
                                comicPages = loaded.first
                                comicCursorPage = loaded.second?.currentGlobalOrder ?: 0
                                isComic = true
                                currentProgress = ReadingProgress(
                                    bookId = book.bookId,
                                    currentGlobalOrder = comicCursorPage,
                                    currentSentenceId = "page:$comicCursorPage"
                                )
                            } else {
                                val loaded = withContext(Dispatchers.IO) {
                                    val chs = databases.bookContentRepository.chapters(book.bookId)
                                    val sents = databases.bookContentRepository.sentences(book.bookId)
                                    val progress = databases.userStateRepository.load(book.bookId)
                                    LoadedText(chs, sents, progress)
                                }
                                chapters = loaded.chapters
                                sentences = loaded.sentences
                                isComic = false
                                val progress = loaded.progress ?: ReadingProgress(
                                    bookId = book.bookId,
                                    currentGlobalOrder = 0,
                                    currentSentenceId = loaded.sentences.firstOrNull()?.sentenceId ?: "ch00:000:000"
                                )
                                currentProgress = progress
                                cursorOrder = progress.currentGlobalOrder
                            }
                            showLibrary = false
                        }
                    }

                    val importLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.OpenDocument()
                    ) { uri ->
                        if (uri != null) {
                            importing = true
                            importStatus = null
                            lifecycleScope.launch {
                                val result = runCatching {
                                    withContext(Dispatchers.IO) {
                                        safImporter.importFromUri(uri.toString())
                                    }
                                }
                                importing = false
                                result.onSuccess { bookId ->
                                    val refreshed = refreshLibrary()
                                    libraryBooks = refreshed
                                    val book = refreshed.firstOrNull { it.bookId == bookId }
                                    importStatus = "Imported ${book?.title ?: "book"}"
                                    if (book != null) openBook(book) else showLibrary = true
                                }.onFailure { error ->
                                    Log.e(TAG, "SAF import failed", error)
                                    importStatus = "Import failed: ${error.message}"
                                    showLibrary = true
                                }
                            }
                        }
                    }

                    // WO-005: SAF folder picker for the shared GGUF store. The user
                    // picks the .Sovereign_GGUFs folder itself, inside Documents
                    // (a subfolder pick, which the picker allows). The grant is
                    // persisted only when the folder validates; a rejection
                    // surfaces its reason on the Models screen.
                    val folderPickerLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.OpenDocumentTree()
                    ) { uri ->
                        if (uri != null) {
                            lifecycleScope.launch {
                                when (val validation = ggufModelManager.adoptPickedFolder(uri)) {
                                    is PickedFolderValidation.Valid -> {
                                        if (validation.inDocuments) {
                                            ggufModelManager.reportInfo("Model folder adopted in Documents.")
                                        } else {
                                            ggufModelManager.reportInfo(
                                                "Model folder adopted — not inside Documents, " +
                                                    "so other Sovereign apps will not see these models."
                                            )
                                        }
                                        ggufModelManager.refresh()
                                    }
                                    is PickedFolderValidation.Rejected ->
                                        ggufModelManager.reportError(validation.reason)
                                }
                            }
                        }
                    }

                    LaunchedEffect(Unit) {
                        try {
                            val loaded = withContext(Dispatchers.IO) {
                                databases.bookContentDatabase.ensureSchema()
                                databases.userStateDatabase.ensureSchema()
                                val seedBytes = assets.open("seed/seed_book.json").use { it.readBytes() }
                                val seedId = databases.bookContentRepository.importSeedIfNeeded(seedBytes)
                                val prefs = databases.userStateRepository.loadRoomPrefs()
                                val audioPrefs = databases.userStateRepository.loadAudioPrefs()
                                val manifestErrors = validateRoomManifest()
                                Loaded(seedId, prefs, manifestErrors, audioPrefs)
                            }
                            if (loaded.manifestErrors.isNotEmpty()) {
                                Log.w(TAG, "Room manifest validation: ${loaded.manifestErrors}")
                            }
                            libraryBooks = refreshLibrary()
                            presetKey = loaded.prefs.presetKey
                            currentPresetKey = loaded.prefs.presetKey
                            minimalMode = loaded.prefs.minimalMode
                            // WO-005: scan the shared model folder (no-op when no grant).
                            ggufModelManager.refresh()
                            val totalMem = totalMemBytes()
                            roomMode = RoomModeSelector.select(
                                totalMemBytes = totalMem,
                                minimalMode = loaded.prefs.minimalMode,
                                godotInitFailed = godotInitFailed
                            )
                            Log.i(
                                TAG,
                                "Room mode=${roomMode} totalMem=$totalMem minimal=${loaded.prefs.minimalMode}"
                            )
                            fallbackBridge.applyRoomPreset(
                                RoomPresets.byKey(loaded.prefs.presetKey) ?: RoomPresets.catalog.first()
                            )
                            mixerGains = MixerGains(
                                voice = loaded.audioPrefs.voiceGain,
                                ambience = loaded.audioPrefs.ambienceGain,
                                sfx = loaded.audioPrefs.sfxGain
                            )
                            voiceOnly = loaded.audioPrefs.voiceOnly
                            nightMode = loaded.audioPrefs.nightMode
                            PlaybackCoordinator.setGains(mixerGains)
                            PlaybackCoordinator.setVoiceOnly(voiceOnly)
                            PlaybackCoordinator.setNightMode(nightMode)
                            loading = false
                            // WO-001 behavior: auto-open the seed book on first launch.
                            libraryBooks.firstOrNull { it.bookId == loaded.seedBookId }
                                ?.let { openBook(it) }
                        } catch (t: Throwable) {
                            Log.e(TAG, "Startup load failed", t)
                            importStatus = "Seed book failed to load — see logcat (StoryWeaver tag)."
                            loading = false
                        }
                    }

                    // Mount the Godot fragment once the container view exists.
                    LaunchedEffect(roomMode) {
                        if (roomMode == RoomMode.GODOT && !godotMounted) {
                            godotMounted = true
                            var mounted = false
                            repeat(25) {
                                if (ensureGodotFragment(godotContainerId, onReady = ::pushPresetAndThermal)) {
                                    mounted = true
                                    return@repeat
                                }
                                delay(200)
                            }
                            if (!mounted) {
                                Log.e(TAG, "Godot mount failed after retries; Compose fallback active")
                                godotMounted = false
                                roomMode = RoomMode.COMPOSE_FALLBACK
                            }
                        }
                    }

                    // Pause rendering whenever the room is not the visible backdrop.
                    LaunchedEffect(roomMode, minimalMode, showLibrary, showModels, godotMounted) {
                        if (godotMounted) {
                            val active = roomMode == RoomMode.GODOT && !minimalMode && !showLibrary && !showModels
                            setGodotMaxLifecycle(
                                if (active) Lifecycle.State.RESUMED else Lifecycle.State.CREATED
                            )
                        }
                    }

                    Box(Modifier.fillMaxSize()) {
                        // Stable root backdrop container (WO-003): composed once,
                        // never removed while mounted, behind all content screens.
                        if (godotMounted) {
                            val godotVisible =
                                roomMode == RoomMode.GODOT && !minimalMode && !showLibrary && !showModels
                            AndroidView(
                                factory = { ctx ->
                                    FrameLayout(ctx).apply { id = godotContainerId }
                                },
                                update = { view ->
                                    view.visibility =
                                        if (godotVisible) View.VISIBLE else View.GONE
                                    view.isEnabled = godotVisible
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        when {
                            loading -> Text(
                                "Loading seed book…",
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(24.dp)
                            )

                            showModels -> ModelsScreen(
                                state = modelsUiState,
                                onPickFolderClick = { folderPickerLauncher.launch(null) },
                                onChangeFolderClick = {
                                    lifecycleScope.launch { ggufModelManager.changeFolder() }
                                },
                                onRescanClick = {
                                    lifecycleScope.launch { ggufModelManager.refresh() }
                                },
                                onLoadModelClick = { info, confirm ->
                                    lifecycleScope.launch {
                                        ggufModelManager.loadModel(info) { _, _ -> confirm }
                                    }
                                },
                                onUnloadModelClick = {
                                    lifecycleScope.launch { ggufModelManager.unloadModel() }
                                },
                                onDownloadClick = { entry ->
                                    lifecycleScope.launch { ggufModelManager.download(entry) }
                                },
                                onCancelDownloadClick = { ggufModelManager.cancelDownload() },
                                onBack = { showModels = false }
                            )

                            showLibrary || currentBookId == null -> LibraryScreen(
                                books = libraryBooks,
                                importing = importing,
                                statusMessage = importStatus,
                                hasCurrentBook = currentBookId != null,
                                onImportClick = { importLauncher.launch(SAF_MIME_TYPES) },
                                onBookClick = { book -> openBook(book) },
                                onBack = { showLibrary = false }
                            )

                            isComic -> ComicViewport(
                                title = title,
                                pages = comicPages,
                                cursorPage = comicCursorPage,
                                fillBackground = minimalMode || !godotMounted,
                                onPageTap = { pageIdx ->
                                    comicCursorPage = pageIdx
                                    val bookId = currentBookId ?: return@ComicViewport
                                    val progress = ReadingProgress(
                                        bookId = bookId,
                                        currentGlobalOrder = pageIdx,
                                        currentSentenceId = "page:$pageIdx"
                                    )
                                    currentProgress = progress
                                    lifecycleScope.launch {
                                        databases.userStateRepository.save(progress)
                                    }
                                },
                                onOpenLibrary = { showLibrary = true }
                            )

                            else -> ReaderScreen(
                                title = title,
                                chapters = chapters,
                                sentences = sentences,
                                cursorOrder = cursorOrder,
                                bookId = currentBookId.orEmpty(),
                                ragEngine = databases.ragEngine,
                                roomBridge = fallbackBridge,
                                onCursorChange = { sentence ->
                                    cursorOrder = sentence.globalOrder
                                    val progress = ReadingProgress(
                                        bookId = sentence.bookId,
                                        currentGlobalOrder = sentence.globalOrder,
                                        currentSentenceId = sentence.sentenceId
                                    )
                                    currentProgress = progress
                                    lifecycleScope.launch {
                                        databases.userStateRepository.save(progress)
                                    }
                                    // WO-004: tapping a paragraph mid-playback seeks
                                    // (prefetch flushed in the service; clean, <250 ms).
                                    val playing = PlaybackCoordinator.state.value
                                    if (playing.isPlaying && playing.bookId == sentence.bookId) {
                                        PlaybackCoordinator.seekToOrder(
                                            this@MainActivity,
                                            sentence.globalOrder
                                        )
                                    }
                                },
                                isPlaying = playbackUi.isPlaying && playbackUi.bookId == currentBookId,
                                playingOrder = if (playbackUi.bookId == currentBookId) {
                                    playbackUi.currentOrder
                                } else {
                                    -1
                                },
                                onPlayPause = { onPlayPauseClicked() },
                                onAskTextChange = { latestAskTextField = it },
                                drawFallbackGradient = minimalMode || !godotMounted,
                                roomStatusSuffix = if (roomMode == RoomMode.GODOT && !minimalMode && godotMounted) {
                                    "Godot 4 room"
                                } else {
                                    "Compose fallback"
                                },
                                companionLabel = companionLabel,
                                onOpenSettings = { showSettings = true },
                                onVoiceTurn = { handleVoiceTurn() },
                                onOpenLibrary = { showLibrary = true }
                            )
                        }

                        RoomSettingsSheet(
                            visible = showSettings,
                            minimalMode = minimalMode,
                            selectedPresetKey = presetKey,
                            onMinimalModeChange = { newMinimal ->
                                minimalMode = newMinimal
                                lifecycleScope.launch {
                                    databases.userStateRepository.saveRoomPrefs(
                                        UserStateRepository.RoomPrefs(presetKey, newMinimal)
                                    )
                                }
                                if (!newMinimal) {
                                    roomMode = RoomModeSelector.select(
                                        totalMemBytes = totalMemBytes(),
                                        minimalMode = false,
                                        godotInitFailed = godotInitFailed
                                    )
                                }
                            },
                            onPresetSelected = { preset ->
                                presetKey = preset.presetKey
                                currentPresetKey = preset.presetKey
                                lifecycleScope.launch {
                                    databases.userStateRepository.saveRoomPrefs(
                                        UserStateRepository.RoomPrefs(preset.presetKey, minimalMode)
                                    )
                                }
                                applyPreset(preset)
                            },
                            onOpenModels = {
                                showSettings = false
                                showModels = true
                            },
                            onDismiss = { showSettings = false },
                            voiceGain = mixerGains.voice,
                            ambienceGain = mixerGains.ambience,
                            sfxGain = mixerGains.sfx,
                            voiceOnly = voiceOnly,
                            nightMode = nightMode,
                            onVoiceGainChange = { value ->
                                mixerGains = mixerGains.copy(voice = value)
                                PlaybackCoordinator.setGains(mixerGains)
                                saveAudioPrefsNow()
                            },
                            onAmbienceGainChange = { value ->
                                mixerGains = mixerGains.copy(ambience = value)
                                PlaybackCoordinator.setGains(mixerGains)
                                saveAudioPrefsNow()
                            },
                            onSfxGainChange = { value ->
                                mixerGains = mixerGains.copy(sfx = value)
                                PlaybackCoordinator.setGains(mixerGains)
                                saveAudioPrefsNow()
                            },
                            onVoiceOnlyChange = { enabled ->
                                voiceOnly = enabled
                                PlaybackCoordinator.setVoiceOnly(enabled)
                                saveAudioPrefsNow()
                            },
                            onNightModeChange = { enabled ->
                                nightMode = enabled
                                PlaybackCoordinator.setNightMode(enabled)
                                saveAudioPrefsNow()
                            },
                            trialTierLabel = entitlementTier.name,
                            trialDaysRemaining = trialDaysRemaining,
                            showDebugTrialToggle = BuildConfig.DEBUG,
                            simulatedTrialActive = simulatedTrial,
                            onSimulatedTrialChange = { simulated ->
                                simulatedTrial = simulated
                                entitlementProvider.debugSimulatedTrial = simulated
                                lifecycleScope.launch { entitlementProvider.refreshEntitlement() }
                            }
                        )
                    }
                }
            }
        }
    }

    /** Deterministic WO-002 startup check: every manifest preset must resolve (scene in exported pack). */
    private fun validateRoomManifest(): List<String> =
        runCatching {
            val manifestJson = assets.open("manifests/assets_manifest.json").bufferedReader().readText()
            val packPresent = runCatching {
                assets.open(GODOT_PACK_ASSET).close()
                true
            }.getOrDefault(false)
            RoomPresets.validateManifest(manifestJson) { sceneRel ->
                sceneRel == GODOT_SCENE_REL && packPresent
            }
        }.getOrElse { listOf("manifest validation threw: ${it.message}") }

    private fun totalMemBytes(): Long = runCatching {
        val manager = getSystemService(ActivityManager::class.java) ?: return 0L
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        info.totalMem
    }.getOrDefault(0L)

    private fun ensureGodotFragment(containerId: Int, onReady: () -> Unit): Boolean {
        val existing = godotFragment
        if (existing != null && existing.isAdded) return true
        // FM-restored instance (same tag) — reuse instead of double-adding.
        (supportFragmentManager.findFragmentByTag(GODOT_FRAGMENT_TAG) as? StoryWeaverGodotFragment)
            ?.let { restored ->
                godotFragment = restored
                if (godotBridge == null) {
                    godotBridge = GodotVirtualRoomBridge { restored.plugin }
                    godotBridge?.onVoiceTurnRequested = { handleVoiceTurn() }
                }
                return true
            }
        // Container view must exist in the hierarchy before add(): adding to a
        // not-yet-composed AndroidView id records the fragment but its view
        // creation then crashes FM on the next dispatchPause
        // ("No view found for id", verified on Moto G 2025). Caller retries.
        findViewById<View>(containerId) ?: return false
        if (StoryWeaverGodotFragment.engineInitAttempted) {
            // Engine already initialized once in this process (e.g. after an
            // Activity recreation): a second native init aborts. Stay on the
            // Compose fallback rather than crashing.
            Log.w(TAG, "Godot engine already initialized in this process; not re-mounting")
            godotInitFailed = true
            return false
        }
        return runCatching {
            val fragment = StoryWeaverGodotFragment()
            fragment.onPluginReady = onReady
            supportFragmentManager.beginTransaction()
                .add(containerId, fragment, GODOT_FRAGMENT_TAG)
                .commitNowAllowingStateLoss()
            supportFragmentManager.executePendingTransactions()
            godotFragment = fragment
            if (godotBridge == null) {
                godotBridge = GodotVirtualRoomBridge { fragment.plugin }
                godotBridge?.onVoiceTurnRequested = { handleVoiceTurn() }
            }
            Log.i(TAG, "Godot fragment mounted (container=$containerId)")
            true
        }.onFailure {
            Log.e(TAG, "Godot init failed; Compose fallback will be used", it)
            godotInitFailed = true
        }.getOrDefault(false)
    }

    // NOTE: the Godot fragment is intentionally never removed/re-added within
    // a process (engine init is once-per-process; re-init aborts natively).
    // Minimal Mode and backgrounding use lifecycle caps + container visibility.

    /** WO-002 §2 screen-off/background suspension via explicit lifecycle caps. */
    private fun setGodotMaxLifecycle(state: Lifecycle.State) {
        val fragment = godotFragment?.takeIf { it.isAdded } ?: return
        runCatching {
            supportFragmentManager.beginTransaction()
                .setMaxLifecycle(fragment, state)
                .commitAllowingStateLoss()
        }.onFailure { Log.w(TAG, "setMaxLifecycle($state) failed", it) }
    }

    /**
     * WO-006 §1.3 voice Q&A turn (orb tap / TalkBack mirror): pause narration +
     * duck −18 dB in the service, LISTENING → capture (speech, typed Ask-bar
     * fallback) → THINKING → spoiler-safe QA → speak reply on Bus 1 → resume
     * narration (1.5 s rewind rule inside the service). When the tap yields
     * no question (WO-005), it also speaks the sentence at the cursor through
     * the GGUF-directed narration engine when a model is loaded (LLM directs,
     * Android TTS speaks); with no model loaded there is no second TTS path
     * and the tap is exactly WO-004's pulse. Open follow-up (WO-005 doc):
     * unify the two TTS paths / route GGUF-directed PCM through Bus 1 via
     * the service.
     */
    private fun handleVoiceTurn() {
        Log.i(TAG, "Companion voice turn requested")
        orbOverrideUntilElapsedMs = SystemClock.elapsedRealtime() + 1600
        fallbackBridge.setCompanionState(CompanionVisualState.LISTENING)
        godotBridge?.setCompanionState(CompanionVisualState.LISTENING)
        onCompanionStateUi?.invoke(CompanionVisualState.LISTENING.name)
        val bookId = currentBookIdField
        val cursor = currentCursorField
        // A fresh tap cancels any in-flight QA/narration turn (WO-005).
        narrationJob?.cancel()
        narrationJob = lifecycleScope.launch {
            val wasPlaying = PlaybackCoordinator.state.value.isPlaying
            var question: String? = null
            var narrated = false
            try {
                if (bookId.isBlank() || currentIsComicField) {
                    Log.i(TAG, "QA unavailable: no text book open")
                } else {
                    PlaybackCoordinator.qaBegin(this@MainActivity)
                    question = speechCapturer.captureOnce()
                        ?: latestAskTextField.takeIf { it.isNotBlank() }
                    if (!question.isNullOrBlank()) {
                        fallbackBridge.setCompanionState(CompanionVisualState.THINKING)
                        godotBridge?.setCompanionState(CompanionVisualState.THINKING)
                        onCompanionStateUi?.invoke(CompanionVisualState.THINKING.name)
                        when (val outcome = qaCoordinator.ask(bookId, question, cursor)) {
                            is QaOutcome.Answered -> PlaybackCoordinator.speakText(
                                this@MainActivity, outcome.reply.spokenText, resumeAfter = wasPlaying
                            )
                            is QaOutcome.Refused -> PlaybackCoordinator.speakText(
                                this@MainActivity, outcome.message, resumeAfter = wasPlaying
                            )
                            is QaOutcome.Failed -> {
                                Log.e(TAG, "QA failed: ${outcome.message}")
                                PlaybackCoordinator.speakText(
                                    this@MainActivity,
                                    "I couldn't reach the Q&A service just now.",
                                    resumeAfter = wasPlaying
                                )
                            }
                        }
                    }
                }
                // WO-005: an orb tap with no question speaks the sentence at the
                // cursor when a GGUF model is loaded; with no model loaded the
                // tap stays WO-004's pulse and the service stays the single
                // owner of audio.
                if (question.isNullOrBlank()) {
                    narrated = speakCursorSentence()
                }
            } finally {
                if (question.isNullOrBlank()) {
                    PlaybackCoordinator.qaEnd(this@MainActivity)
                    if (wasPlaying) PlaybackCoordinator.resume(this@MainActivity)
                }
                if (!narrated) delay(1600)
                settleCompanionToCoordinator()
            }
        }
    }

    /**
     * WO-005: speak the sentence at the cursor through the GGUF-directed
     * narration engine (LLM directs, Android TTS speaks). Returns true if
     * anything was spoken; false when no model is loaded or there is no
     * sentence at the cursor (caller keeps the WO-004 pulse).
     */
    private suspend fun speakCursorSentence(): Boolean {
        val modelLoaded = ::ggufModelManager.isInitialized &&
            ggufModelManager.uiState.value.loadedFile != null
        if (!modelLoaded) return false
        // The sentence at the cursor (text books only). Comics and the
        // no-book state have nothing to speak: keep the WO-002 pulse.
        val sentence = currentSentences.firstOrNull { it.globalOrder == currentCursorOrder }
            ?: currentSentences.firstOrNull()
        if (sentence == null) return false
        return try {
            ggufModelManager.narrationEngine.synthesizeStream(
                DirectedSentence(
                    sentenceId = sentence.sentenceId,
                    speakerKey = sentence.speakerKey,
                    // Default narrator profile (manifests/voice_profiles.json).
                    voiceProfileId = "narrator_warm_baritone",
                    text = sentence.text,
                    style = sentence.styleHint,
                    paceMultiplier = 1.0f,
                    pauseBeforeMs = 0,
                    pauseAfterMs = 220
                )
            ).collect { event ->
                when (event) {
                    is VoiceEvent.PcmChunk -> {
                        // Real RMS from the bytes being played (WO-002 room feed).
                        val rms = PcmAudioPlayer.computeRms(event.pcm)
                        fallbackBridge.updateVoiceAmplitude(rms)
                        godotBridge?.updateVoiceAmplitude(rms)
                        withContext(Dispatchers.IO) {
                            pcmPlayer.play(event.pcm, event.sampleRateHz, event.channels)
                        }
                    }
                    is VoiceEvent.SentenceDone -> Unit
                    is VoiceEvent.Error -> Log.w(TAG, "Local narration failed: ${event.code}")
                }
            }
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Log.e(TAG, "Narration collection failed", failure)
            false
        }
    }

    /** Settle the companion visual state back to the PlaybackCoordinator's state (WO-004 service state). */
    private fun settleCompanionToCoordinator() {
        val settled = PlaybackCoordinator.companionState.value
        fallbackBridge.setCompanionState(settled)
        godotBridge?.setCompanionState(settled)
        onCompanionStateUi?.invoke(settled.name)
    }

    private fun registerThermalListener() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val powerManager = getSystemService(PowerManager::class.java) ?: return
        val listener = PowerManager.OnThermalStatusChangedListener { status ->
            lastThermalDecision = ThermalPolicy.evaluate(status)
            Log.i(TAG, "Thermal status=$status decision=$lastThermalDecision")
            godotBridge?.setThermalMode(lastThermalDecision)
        }
        thermalListener = listener
        powerManager.addThermalStatusListener(listener)
    }

    override fun onStart() {
        super.onStart()
        if (godotShouldRender) {
            setGodotMaxLifecycle(Lifecycle.State.RESUMED)
        }
    }

    override fun onStop() {
        setGodotMaxLifecycle(Lifecycle.State.CREATED)
        super.onStop()
    }

    override fun onPause() {
        super.onPause()
        val progress = currentProgress ?: return
        if (!::databases.isInitialized) return
        // WO-001 §1.4: persist reading_progress onPause (cursor moves save eagerly too).
        // persistScope (not lifecycleScope): a JobCancellation here previously
        // dropped the write when the Activity was recreated mid-save.
        persistScope.launch {
            runCatching {
                databases.userStateRepository.save(progress)
            }.onFailure { Log.e(TAG, "Failed to persist progress onPause", it) }
        }
    }

    override fun onDestroy() {
        persistScope.cancel()
        narrationJob?.cancel()
        pcmPlayer.release()
        if (::ggufModelManager.isInitialized) ggufModelManager.shutdown()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val powerManager = getSystemService(PowerManager::class.java)
            thermalListener?.let { powerManager?.removeThermalStatusListener(it) }
        }
        thermalListener = null
        super.onDestroy()
    }

    private data class Loaded(
        val seedBookId: String,
        val prefs: UserStateRepository.RoomPrefs,
        val manifestErrors: List<String>,
        val audioPrefs: UserStateRepository.AudioPrefs
    )

    private data class LoadedText(
        val chapters: List<ChapterRange>,
        val sentences: List<CanonicalSentence>,
        val progress: ReadingProgress?
    )

    private companion object {
        const val TAG = "StoryWeaver"
        const val GODOT_FRAGMENT_TAG = "storyweaver-godot-room"
        const val GODOT_PACK_ASSET = "sovereign_room.pck"
        const val GODOT_SCENE_REL = "rooms/cozy_study_2d.tscn"
        val SAF_MIME_TYPES = arrayOf(
            "application/epub+zip",
            "application/x-cbz",
            "application/vnd.comicbook+zip",
            "application/zip",
            "text/plain"
        )
    }
}
