package com.sovereign.storyweaver

import android.Manifest
import android.app.ActivityManager
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.provider.DocumentsContract
import android.util.Log
import android.view.View
import android.widget.FrameLayout
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.sovereign.storyweaver.audio.MixerGains
import com.sovereign.storyweaver.audio.PlaybackCoordinator
import com.sovereign.storyweaver.ai.GgufModelManager
import com.sovereign.storyweaver.ai.PickedFolderValidation
import com.sovereign.storyweaver.ai.SharedGgufStoreLogic
import android.app.Activity
import com.sovereign.storyweaver.audio.VoiceProfileCatalog
import com.sovereign.storyweaver.auth.GoogleSignIn
import com.sovereign.storyweaver.auth.SessionStore
import com.sovereign.storyweaver.billing.BillingManager
import com.sovereign.storyweaver.billing.BillingPlanConfig
import com.sovereign.storyweaver.ui.CastVoiceRow
import com.sovereign.storyweaver.data.BubbleRect
import com.sovereign.storyweaver.data.FileComicPageStore
import com.sovereign.storyweaver.data.ReadingMode
import com.sovereign.storyweaver.data.SafBookImporter
import com.sovereign.storyweaver.data.StoryWeaverDatabases
import com.sovereign.storyweaver.data.WebtoonGenreClassifier
import com.sovereign.storyweaver.network.InstallUid
import com.sovereign.storyweaver.network.ProxyClient
import com.sovereign.storyweaver.network.ProxyEntitlementProvider
import com.sovereign.storyweaver.qa.QaContextSource
import com.sovereign.storyweaver.qa.QaOutcome
import com.sovereign.storyweaver.qa.SpeechCapturer
import com.sovereign.storyweaver.qa.VoiceQaCoordinator
import com.sovereign.storyweaver.comic.ComicOcrPipeline
import com.sovereign.storyweaver.data.BookContentDatabase
import com.sovereign.storyweaver.data.UserStateRepository
import com.sovereign.storyweaver.domain.ReadingDirection
import com.sovereign.storyweaver.ui.flattenPanels
import com.sovereign.storyweaver.domain.CanonicalSentence
import com.sovereign.storyweaver.domain.ChapterRange
import com.sovereign.storyweaver.domain.CompanionVisualState
import com.sovereign.storyweaver.domain.LibraryBook
import com.sovereign.storyweaver.domain.ReadingProgress
import com.sovereign.storyweaver.domain.RoomPreset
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
import com.sovereign.storyweaver.ui.StorageOnboardingState
import com.sovereign.storyweaver.ui.StorageOnboardingStep
import com.sovereign.storyweaver.ui.ThemePrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
    // GGUF hosting (WO-005 wiring): owns the shared model store, the fd
    // loader, the native runtime and the narration engine; the Models
    // screen reads its uiState. Constructed once in onCreate, shut down
    // in onDestroy. Never null after onCreate.
    private lateinit var ggufModelManager: GgufModelManager
    // M-01: runtime RECORD_AUDIO request for the voice-input path. Registered
    // in onCreate; the result re-enters the voice turn (with speech) or runs
    // it typed-only (denied) — never a silent recognizer attempt.
    private lateinit var recordAudioPermissionLauncher: ActivityResultLauncher<String>

    private lateinit var speechCapturer: SpeechCapturer
    private lateinit var ocrPipeline: ComicOcrPipeline

    @Volatile private var comicPrefetchRunning: Boolean = false
    private lateinit var installUidStr: String
    private lateinit var sessionStore: SessionStore
    private lateinit var proxyClient: ProxyClient

    // Compose mirrors for the orb/QA flow (WO-006), updated via SideEffect.
    @Volatile private var currentBookIdField: String = ""
    @Volatile private var currentCursorField: Int = 0
    @Volatile private var currentIsComicField: Boolean = false
    @Volatile private var latestAskTextField: String = ""

    /** Survives onPause/onDestroy races: progress MUST persist even if the Activity is torn down. */
    private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var godotFragment: StoryWeaverGodotFragment? = null
    private var godotBridge: GodotVirtualRoomBridge? = null
    private var godotInitFailed = false

    @Volatile private var currentProgress: ReadingProgress? = null
    @Volatile private var currentPresetKey: String = "cozy_hearth"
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
        sessionStore = SessionStore(applicationContext)
        // m-15/WO-010: once signed in, the durable Google `sub` keys state
        // (the proxy derives it from the verified token regardless).
        val durableUid = { sessionStore.subject() ?: installUidStr }
        proxyClient = ProxyClient(BuildConfig.PROXY_BASE_URL) { sessionStore.idToken() }
        entitlementProvider = ProxyEntitlementProvider(
            client = proxyClient,
            userStateDb = databases.userStateDatabase,
            uidProvider = durableUid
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
            uidProvider = durableUid,
            futureEntities = { bookId, cursor ->
                databases.bookContentDatabase.futureEntityNames(bookId, cursor)
            }
        )
        speechCapturer = SpeechCapturer(applicationContext)
        ocrPipeline = ComicOcrPipeline(pageStore, databases.bookContentDatabase, databases.layoutStore)
        // GGUF hosting: construct the model manager once per process. The
        // Models screen (hosted below) is its UI; the picker bridges the
        // stored GGUF folder pref into the grant store through it.
        ggufModelManager = GgufModelManager(
            applicationContext,
            totalRamBytes = { totalMemBytes() },
            freeDataBytes = { freeDataBytes() }
        )
        // M-01: register the RECORD_AUDIO request before any voice turn can
        // run; the launcher result re-enters the turn (see handleVoiceTurn).
        recordAudioPermissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (granted) {
                Log.i(TAG, "RECORD_AUDIO granted; starting voice turn with speech input")
                handleVoiceTurnInternal(useSpeech = true)
            } else {
                // Denied: no recognizer attempt (it would fail silently).
                // The typed Ask bar is permanently visible in the reader, so
                // run the turn typed-only with whatever text is already there.
                Log.i(TAG, "RECORD_AUDIO denied; voice Q&A uses the typed Ask bar only")
                handleVoiceTurnInternal(useSpeech = false)
            }
        }
        registerThermalListener()

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    var loading by remember { mutableStateOf(true) }
                    var title by remember { mutableStateOf("SovereignStoryWeaver") }
                    var libraryBooks by remember { mutableStateOf<List<LibraryBook>>(emptyList()) }
                    var showLibrary by remember { mutableStateOf(false) }
                    var showModels by remember { mutableStateOf(false) }
                    var importing by remember { mutableStateOf(false) }
                    var importStatus by remember { mutableStateOf<String?>(null) }
                    var currentBookId by remember { mutableStateOf<String?>(null) }
                    var isComic by remember { mutableStateOf(false) }
                    var chapters by remember { mutableStateOf<List<ChapterRange>>(emptyList()) }
                    var sentences by remember { mutableStateOf<List<CanonicalSentence>>(emptyList()) }
                    var cursorOrder by remember { mutableStateOf(0) }
                    var comicPages by remember { mutableStateOf<List<File>>(emptyList()) }
                    var comicCursorPage by remember { mutableStateOf(0) }
                    var openedComic by remember { mutableStateOf<LibraryBook?>(null) }
                    var comicPanels by remember { mutableStateOf<List<BookContentDatabase.ComicPanel>>(emptyList()) }
                    var comicSentences by remember { mutableStateOf<List<CanonicalSentence>>(emptyList()) }
                    // L-08: per-page bubble rects from the persisted sidecar,
                    // fed into ComicViewport's bubble zoom/hit-test.
                    var comicBubbles by remember { mutableStateOf<Map<Int, List<BubbleRect>>>(emptyMap()) }
                    var guidedMode by remember { mutableStateOf(false) }
                    var readingDirection by remember { mutableStateOf(ReadingDirection.LTR) }
    // copy-A A4: per-book reading mode (Mihon viewerFlags).
    var readerMode by remember { mutableStateOf(ReadingMode.DEFAULT) }
                    var roomMode by remember { mutableStateOf(RoomMode.COMPOSE_FALLBACK) }
                    var godotMounted by remember { mutableStateOf(false) }
                    var minimalMode by remember { mutableStateOf(false) }
                    var presetKey by remember { mutableStateOf("cozy_hearth") }
                    var showSettings by remember { mutableStateOf(false) }
                    // WO-010: optional sign-in; the free reader never prompts.
                    var signedInEmail by remember { mutableStateOf(sessionStore.signedInEmail()) }
                    val signInScope = rememberCoroutineScope()
                    val appContext = LocalContext.current
                    var storagePrefs by remember { mutableStateOf(UserStateRepository.StoragePrefs()) }
                    // D5 theme wiring (L-05): reader theme profiles live in
                    // user_state.db preference rows via ThemePrefs; the
                    // settings sheet edits them, the reader consumes them.
                    var themePrefs by remember { mutableStateOf(ThemePrefs()) }
                    var showStorageOnboarding by remember { mutableStateOf(false) }
                    var companionLabel by remember { mutableStateOf(CompanionVisualState.IDLE.name) }
                    var mixerGains by remember { mutableStateOf(MixerGains()) }
                    var voiceOnly by remember { mutableStateOf(false) }
                    var nightMode by remember { mutableStateOf(false) }
                    val playbackUi by PlaybackCoordinator.state.collectAsState()
                    // Listen mode (Copy-B3): sleep-timer label published by the service.
                    val sleepTimerLabel by PlaybackCoordinator.sleepTimer.collectAsState()
                    // Optional Play Billing: hidden unless product ids are configured.
                    val billingManager = remember {
                        val ids = BillingPlanConfig.plans(
                            BuildConfig.BILLING_PRODUCT_STANDARD,
                            BuildConfig.BILLING_PRODUCT_ULTRA
                        )
                        if (ids.isEmpty()) {
                            null
                        } else {
                            BillingManager(
                                context = appContext,
                                productIds = ids,
                                scope = signInScope,
                                verifyOnProxy = { token, productId ->
                                    proxyClient.verifyPurchase(token, productId)
                                },
                                onVerified = {
                                    lifecycleScope.launch {
                                        runCatching { entitlementProvider.refreshEntitlement() }
                                    }
                                }
                            )
                        }
                    }
                    LaunchedEffect(billingManager) { billingManager?.connect() }
                    DisposableEffect(billingManager) {
                        onDispose { billingManager?.release() }
                    }
                    // Cast picker: only introduced characters (G-06), loaded
                    // when the sheet opens and refreshed as the cursor moves.
                    var castRows by remember { mutableStateOf<List<CastVoiceRow>>(emptyList()) }
                    val castVoiceProfiles = remember {
                        runCatching {
                            appContext.assets.open("manifests/voice_profiles.json")
                                .bufferedReader().use { it.readText() }
                        }.getOrNull()?.let { VoiceProfileCatalog.parse(it) }
                            ?: VoiceProfileCatalog.FALLBACK
                    }
                    LaunchedEffect(showSettings, currentBookId, playbackUi.currentOrder, cursorOrder) {
                        val bookId = currentBookId
                        if (!showSettings || bookId == null) {
                            castRows = emptyList()
                            return@LaunchedEffect
                        }
                        val cursor = playbackUi.currentOrder.takeIf { it >= 0 } ?: cursorOrder
                        val (characters, overrides) = withContext(Dispatchers.IO) {
                            databases.bookContentDatabase.introducedEntities(bookId, cursor) to
                                databases.userStateDatabase.castOverrides(bookId)
                        }
                        castRows = characters.map {
                            CastVoiceRow(it.entityKey, it.displayName, overrides[it.entityKey])
                        }
                    }
                    val playingPanelIndex = remember(
                        comicPanels, comicSentences, playbackUi.currentOrder,
                        playbackUi.bookId, currentBookId, readingDirection
                    ) {
                        val sentence = comicSentences.firstOrNull {
                            it.globalOrder == playbackUi.currentOrder
                        }
                        if (sentence == null || playbackUi.bookId != currentBookId) {
                            -1
                        } else {
                            flattenPanels(comicPanels, readingDirection).indexOfFirst { panel ->
                                panel.pageIdx == sentence.pageIdx &&
                                    panel.panelIndexInPage == sentence.paragraphIdx
                            }
                        }
                    }
                    val entitlementTier by entitlementProvider.tier.collectAsState()
                    val trialDaysRemaining by entitlementProvider.trialDaysRemaining.collectAsState()
                    val modelsUiState by ggufModelManager.uiState.collectAsState()
                    var simulatedTrial by remember { mutableStateOf(false) }
                    val godotContainerId = remember { View.generateViewId() }

                    SideEffect {
                        onCompanionStateUi = { label -> companionLabel = label }
                        currentPresetKey = presetKey
                        currentBookIdField = currentBookId.orEmpty()
                        currentCursorField = cursorOrder
                        currentIsComicField = isComic
                        godotShouldRender =
                            godotMounted && roomMode == RoomMode.GODOT && !minimalMode && !showLibrary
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

                    fun prefetchComicPanels(bookId: String, fromPage: Int, totalPages: Int, direction: ReadingDirection) {
                        if (comicPrefetchRunning) return
                        comicPrefetchRunning = true
                        lifecycleScope.launch {
                            try {
                                ocrPipeline.processAhead(bookId, fromPage, totalPages, direction)
                                val refreshed = withContext(Dispatchers.IO) {
                                    Triple(
                                        databases.bookContentDatabase.comicPanels(bookId),
                                        databases.bookContentRepository.sentences(bookId),
                                        databases.layoutStore.bubblesForBook(bookId)
                                    )
                                }
                                if (currentBookId == bookId) {
                                    comicPanels = refreshed.first
                                    comicSentences = refreshed.second
                                    comicBubbles = refreshed.third
                                }
                            } finally {
                                comicPrefetchRunning = false
                            }
                        }
                    }

                    fun openBook(book: LibraryBook) {
                        lifecycleScope.launch {
                            currentBookId = book.bookId
                            title = book.title
                            openedComic = if (book.isComic) book else null
                            // copy-A A4: per-book reading mode (Mihon viewerFlags).
                            readerMode = withContext(Dispatchers.IO) {
                                databases.userStateDatabase.readerSettingsStore.getReadingMode(book.bookId)
                            }
                            // REA pass-2 copy (Komikku auto-webtoon, Apache-2.0):
                            // a comic whose ComicInfo genre classifies as
                            // webtoon / manhwa / manhua opens in the webtoon
                            // strip by default — but only when no explicit
                            // per-book mode is stored yet (DEFAULT), so a
                            // user's own choice is never overridden. The
                            // default is persisted, so it sticks on later
                            // opens. EPUBs carry no ComicInfo genre, so this
                            // applies to comics only.
                            if (book.isComic && readerMode == ReadingMode.DEFAULT &&
                                WebtoonGenreClassifier.isWebtoonType(book.comicGenre)
                            ) {
                                readerMode = ReadingMode.WEBTOON
                                withContext(Dispatchers.IO) {
                                    databases.userStateDatabase.readerSettingsStore
                                        .setReadingMode(book.bookId, ReadingMode.WEBTOON)
                                }
                            }
                            if (book.isComic) {
                                val loaded = withContext(Dispatchers.IO) {
                                    val pages = pageStore.listPages(book.bookId)
                                    val progress = databases.userStateRepository.load(book.bookId)
                                    val panels = databases.bookContentDatabase.comicPanels(book.bookId)
                                    val sents = databases.bookContentRepository.sentences(book.bookId)
                                    val guided = databases.userStateDatabase.preference(
                                        "comic_guided:${book.bookId}"
                                    ) == "true"
                                    val dir = if (databases.userStateDatabase.preference(
                                            "comic_dir:${book.bookId}"
                                        ) == "RTL") ReadingDirection.RTL else ReadingDirection.LTR
                                    val bubbles = databases.layoutStore.bubblesForBook(book.bookId)
                                    LoadedComic(pages, progress, panels, sents, bubbles, guided, dir)
                                }
                                comicPages = loaded.pages
                                comicPanels = loaded.panels
                                comicSentences = loaded.sentences
                                comicBubbles = loaded.bubbles
                                guidedMode = loaded.guided
                                readingDirection = loaded.direction
                                // Progress may be legacy pageIdx (full-page taps) or
                                // sentence-space order (playback/OCR): derive the page.
                                val progressOrder = loaded.progress?.currentGlobalOrder ?: 0
                                comicCursorPage = when {
                                    loaded.sentences.isEmpty() ->
                                        progressOrder.coerceIn(0, (loaded.pages.size - 1).coerceAtLeast(0))
                                    progressOrder < loaded.pages.size ->
                                        progressOrder
                                    else ->
                                        (loaded.sentences.firstOrNull { it.globalOrder >= progressOrder }
                                            ?: loaded.sentences.last()).pageIdx ?: 0
                                }
                                isComic = true
                                currentProgress = loaded.progress ?: ReadingProgress(
                                    bookId = book.bookId,
                                    currentGlobalOrder = comicCursorPage,
                                    currentSentenceId = "page:$comicCursorPage"
                                )
                                prefetchComicPanels(
                                    book.bookId, comicCursorPage,
                                    loaded.pages.size, loaded.direction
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

                    // copy-A A4: apply + persist a per-book reading mode (Mihon viewerFlags).
    fun onReaderModeChange(mode: ReadingMode) {
        readerMode = mode
        val bookId = openedComic?.bookId ?: return
        lifecycleScope.launch(Dispatchers.IO) {
            databases.userStateDatabase.readerSettingsStore.setReadingMode(bookId, mode)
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

                    // Copy-D D4: SAF folder pickers (Mihon StorageStep shape). The
                    // grant is persisted per folder (takePersistableUriPermission)
                    // so it survives process death; the GGUF pick is the model
                    // folder itself, never its parent (minimal grant).
                    fun saveStoragePrefsNow(prefs: UserStateRepository.StoragePrefs) {
                        storagePrefs = prefs
                        lifecycleScope.launch {
                            databases.userStateRepository.saveStoragePrefs(prefs)
                        }
                    }

                    // D5 theme wiring: persist the theme prefs as preference
                    // rows (ThemePrefs.encode); decode is tolerant — missing
                    // or malformed rows read as defaults.
                    fun saveThemePrefsNow(prefs: ThemePrefs) {
                        themePrefs = prefs
                        lifecycleScope.launch(Dispatchers.IO) {
                            prefs.encode().forEach { (key, value) ->
                                databases.userStateDatabase.setPreference(key, value)
                            }
                        }
                    }

                    val libraryFolderLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.OpenDocumentTree()
                    ) { uri ->
                        if (uri != null) {
                            runCatching {
                                contentResolver.takePersistableUriPermission(
                                    uri,
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                                )
                            }
                            saveStoragePrefsNow(storagePrefs.copy(libraryFolderUri = uri.toString()))
                        }
                    }

                    val ggufFolderLauncher = rememberLauncherForActivityResult(
                        ActivityResultContracts.OpenDocumentTree()
                    ) { uri ->
                        if (uri != null) {
                            runCatching {
                                contentResolver.takePersistableUriPermission(
                                    uri,
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                                )
                            }
                            saveStoragePrefsNow(storagePrefs.copy(ggufFolderUri = uri.toString()))
                            // Bridge the pick into the grant store: the pref
                            // alone never reached SharedGgufStore, so the
                            // Models screen saw no grant. A rejection leaves
                            // the pref stored but no grant — the user re-picks.
                            lifecycleScope.launch {
                                val validation = withContext(Dispatchers.IO) {
                                    ggufModelManager.adoptPickedFolder(uri)
                                }
                                when (validation) {
                                    is PickedFolderValidation.Valid -> {
                                        ggufModelManager.refresh()
                                    }
                                    is PickedFolderValidation.Rejected -> {
                                        ggufModelManager.reportError(validation.reason)
                                    }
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
                                val storage = databases.userStateRepository.loadStoragePrefs()
                                val themeValues = ThemePrefs.KEYS.associateWith {
                                    databases.userStateDatabase.preference(it)
                                }
                                val manifestErrors = validateRoomManifest()
                                Loaded(seedId, prefs, manifestErrors, audioPrefs, storage, ThemePrefs.decode(themeValues))
                            }
                            if (loaded.manifestErrors.isNotEmpty()) {
                                Log.w(TAG, "Room manifest validation: ${loaded.manifestErrors}")
                            }
                            libraryBooks = refreshLibrary()
                            presetKey = loaded.prefs.presetKey
                            currentPresetKey = loaded.prefs.presetKey
                            minimalMode = loaded.prefs.minimalMode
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
                            storagePrefs = loaded.storagePrefs
                            themePrefs = loaded.themePrefs
                            // Bridge a GGUF folder picked before this wiring
                            // existed: the pref was stored but never reached
                            // the grant store. No-op when a grant is stored.
                            loaded.storagePrefs.ggufFolderUri?.let { pref ->
                                lifecycleScope.launch(Dispatchers.IO) {
                                    ggufModelManager.bridgePrefFolder(pref)
                                }
                            }
                            // First-run flow: show the SAF onboarding step until
                            // both folders are picked. Dismissing it ("Later")
                            // re-prompts on the next launch; it never marks
                            // itself complete.
                            showStorageOnboarding = !loaded.storagePrefs.isComplete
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

                    // GGUF Models screen: refresh the scan each time it opens
                    // (grant recovery + folder state are re-checked there).
                    LaunchedEffect(showModels) {
                        if (showModels) ggufModelManager.refresh()
                    }

                    // Mount the Godot fragment once the container view exists.
                    LaunchedEffect(roomMode) {
                        if (roomMode == RoomMode.GODOT && !godotMounted) {
                            godotMounted = true
                            var mounted = false
                            repeat(25) {
                                if (ensureGodotFragment(
                                        godotContainerId,
                                        onReady = {
                                            pushPresetAndThermal()
                                            // GodotIO applies the Godot project's
                                            // handheld orientation (default:
                                            // landscape) to the host Activity. The
                                            // reader must follow the device, so take
                                            // the orientation back after mount.
                                            requestedOrientation =
                                                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                                        }
                                    )
                                ) {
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
                    LaunchedEffect(roomMode, minimalMode, showLibrary, godotMounted) {
                        if (godotMounted) {
                            val active = roomMode == RoomMode.GODOT && !minimalMode && !showLibrary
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
                                roomMode == RoomMode.GODOT && !minimalMode && !showLibrary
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
                                onPickFolderClick = {
                                    ggufFolderLauncher.launch(canonicalGgufFolderUri())
                                },
                                onChangeFolderClick = {
                                    lifecycleScope.launch { ggufModelManager.changeFolder() }
                                },
                                onRescanClick = {
                                    lifecycleScope.launch { ggufModelManager.rescanAndRebuildIndex() }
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
                                onBack = { showLibrary = false },
                                onOpenModels = { showModels = true }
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
                                onOpenLibrary = { showLibrary = true },
                                readingMode = readerMode,
                                onReadingModeChange = { mode -> onReaderModeChange(mode) },
                                guidedMode = guidedMode,
                                readingDirection = readingDirection,
                                panels = comicPanels,
                                bubblesByPage = comicBubbles,
                                playingPanelIndex = playingPanelIndex,
                                isPlaying = playbackUi.isPlaying && playbackUi.bookId == currentBookId,
                                onPlayPause = { onPlayPauseClicked() },
                                onToggleGuided = {
                                    guidedMode = !guidedMode
                                    val bookId = currentBookId
                                    if (bookId != null) {
                                        lifecycleScope.launch {
                                            databases.userStateDatabase.setPreference(
                                                "comic_guided:$bookId", guidedMode.toString()
                                            )
                                        }
                                    }
                                },
                                onToggleDirection = {
                                    readingDirection = if (readingDirection == ReadingDirection.RTL) {
                                        ReadingDirection.LTR
                                    } else {
                                        ReadingDirection.RTL
                                    }
                                    val bookId = currentBookId
                                    if (bookId != null) {
                                        lifecycleScope.launch {
                                            databases.userStateDatabase.setPreference(
                                                "comic_dir:$bookId", readingDirection.name
                                            )
                                        }
                                    }
                                },
                                onPrefetchPanels = { fromPage ->
                                    currentBookId?.let { bookId ->
                                        prefetchComicPanels(
                                            bookId, fromPage, comicPages.size, readingDirection
                                        )
                                    }
                                }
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
                                onOpenLibrary = { showLibrary = true },
                                readingMode = readerMode,
                                onReadingModeChange = { mode -> onReaderModeChange(mode) },
                                themeProfile = themePrefs.profile,
                                typography = themePrefs.typography,
                                footerSettings = themePrefs.footerSettings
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
                            onDismiss = { showSettings = false },
                            signedInEmail = signedInEmail,
                            signInAvailable = BuildConfig.GOOGLE_OAUTH_CLIENT_ID.isNotBlank(),
                            onSignIn = {
                                signInScope.launch {
                                    GoogleSignIn(
                                        appContext,
                                        BuildConfig.GOOGLE_OAUTH_CLIENT_ID
                                    ).signIn()
                                        .onSuccess { user ->
                                            sessionStore.save(user)
                                            signedInEmail = user.email
                                        }
                                        .onFailure { error ->
                                            // Never log the token or its claims.
                                            Log.w(TAG, "Google sign-in failed: ${error.javaClass.simpleName}")
                                        }
                                }
                            },
                            onSignOut = {
                                sessionStore.clear()
                                signedInEmail = null
                            },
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
                            billingAvailable = billingManager != null,
                            onPurchasePlan = { plan ->
                                (appContext as? Activity)?.let { activity ->
                                    billingManager?.launch(activity, plan)
                                }
                            },
                            castRows = castRows,
                            castVoiceProfiles = castVoiceProfiles,
                            onCastVoiceChange = { characterKey, voiceProfileId ->
                                val bookId = currentBookId
                                if (bookId != null) {
                                    castRows = castRows.map { row ->
                                        if (row.characterKey == characterKey) {
                                            row.copy(voiceProfileId = voiceProfileId)
                                        } else {
                                            row
                                        }
                                    }
                                    lifecycleScope.launch {
                                        withContext(Dispatchers.IO) {
                                            if (voiceProfileId == null) {
                                                databases.userStateDatabase
                                                    .clearCastOverride(bookId, characterKey)
                                            } else {
                                                databases.userStateDatabase
                                                    .setCastOverride(bookId, characterKey, voiceProfileId)
                                            }
                                        }
                                    }
                                }
                            },
                            sleepTimerLabel = sleepTimerLabel,
                            onSleepTimerSelected = { minutes ->
                                PlaybackCoordinator.setSleepTimer(appContext, minutes)
                            },
                            onSleepTimerOff = {
                                PlaybackCoordinator.setSleepTimer(appContext, 0)
                            },
                            trialTierLabel = entitlementTier.name,
                            trialDaysRemaining = trialDaysRemaining,
                            storageState = StorageOnboardingState(
                                libraryFolderPicked = storagePrefs.libraryFolderUri != null,
                                ggufFolderPicked = storagePrefs.ggufFolderUri != null,
                            ),
                            onPickLibraryFolder = { libraryFolderLauncher.launch(null) },
                            onPickGgufFolder = { ggufFolderLauncher.launch(canonicalGgufFolderUri()) },
                            themeProfileKey = themePrefs.profileKey,
                            typography = themePrefs.typography,
                            footerSettings = themePrefs.footerSettings,
                            onThemeProfileSelected = { profile ->
                                saveThemePrefsNow(themePrefs.copy(profileKey = profile.key))
                            },
                            onTypographyChange = { typo ->
                                saveThemePrefsNow(themePrefs.copy(typography = typo))
                            },
                            onFooterSettingsChange = { footer ->
                                saveThemePrefsNow(themePrefs.copy(footerSettings = footer))
                            },
                            onOpenModels = {
                                showSettings = false
                                showModels = true
                            },
                            showDebugTrialToggle = BuildConfig.DEBUG,
                            simulatedTrialActive = simulatedTrial,
                            onSimulatedTrialChange = { simulated ->
                                simulatedTrial = simulated
                                entitlementProvider.debugSimulatedTrial = simulated
                                lifecycleScope.launch { entitlementProvider.refreshEntitlement() }
                            }
                        )

                        if (showStorageOnboarding) {
                            StorageOnboardingSheet(
                                state = StorageOnboardingState(
                                    libraryFolderPicked = storagePrefs.libraryFolderUri != null,
                                    ggufFolderPicked = storagePrefs.ggufFolderUri != null,
                                ),
                                onPickLibraryFolder = { libraryFolderLauncher.launch(null) },
                                onPickGgufFolder = { ggufFolderLauncher.launch(canonicalGgufFolderUri()) },
                                onDismiss = { showStorageOnboarding = false },
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * Convergence hint (SPEC D9): the document URI of the canonical shared
     * model folder, passed as the picker input so `OpenDocumentTree` puts it
     * in `EXTRA_INITIAL_URI` and the picker opens at
     * `Documents/.Sovereign_GGUFs` when the folder exists. A display hint
     * only — it grants nothing, does not force the pick, and does not
     * validate that the user picked the same folder. Device leg T1 confirms
     * the exact URI and the not-yet-created-folder case.
     */
    private fun canonicalGgufFolderUri(): Uri =
        DocumentsContract.buildDocumentUri(
            SharedGgufStoreLogic.EXTERNAL_STORAGE_AUTHORITY,
            com.sovereign.storyweaver.ai.SHARED_GGUF_CANONICAL_DOCUMENT_ID
        )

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

    /** Free bytes on the app's internal data partition (model-fit advice). */
    private fun freeDataBytes(): Long = runCatching {
        StatFs(filesDir.path).availableBytes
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
     * narration (1.5 s rewind rule inside the service).
     */
    private fun handleVoiceTurn() {
        // M-01: never call the recognizer without RECORD_AUDIO — it would
        // fail silently. If not granted, ask; the launcher result re-enters
        // handleVoiceTurnInternal. (checkSelfPermission is the pre-Android-6
        // install-time-grant path; the launcher covers the runtime grant.)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            handleVoiceTurnInternal(useSpeech = true)
        } else {
            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun handleVoiceTurnInternal(useSpeech: Boolean) {
        Log.i(TAG, "Companion voice turn requested")
        orbOverrideUntilElapsedMs = SystemClock.elapsedRealtime() + 1600
        fallbackBridge.setCompanionState(CompanionVisualState.LISTENING)
        godotBridge?.setCompanionState(CompanionVisualState.LISTENING)
        onCompanionStateUi?.invoke(CompanionVisualState.LISTENING.name)

        val bookId = currentBookIdField
        val cursor = currentCursorField
        lifecycleScope.launch {
            val wasPlaying = PlaybackCoordinator.state.value.isPlaying
            var question: String? = null
            try {
                if (bookId.isBlank() || currentIsComicField) {
                    Log.i(TAG, "QA unavailable: no text book open")
                } else {
                    PlaybackCoordinator.qaBegin(this@MainActivity)
                    question = if (useSpeech) speechCapturer.captureOnce() else null
                    question = question ?: latestAskTextField.takeIf { it.isNotBlank() }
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
            } finally {
                if (question.isNullOrBlank()) {
                    PlaybackCoordinator.qaEnd(this@MainActivity)
                    if (wasPlaying) PlaybackCoordinator.resume(this@MainActivity)
                }
                delay(1600)
                val settled = PlaybackCoordinator.companionState.value
                fallbackBridge.setCompanionState(settled)
                godotBridge?.setCompanionState(settled)
                onCompanionStateUi?.invoke(settled.name)
            }
        }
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
        if (::ggufModelManager.isInitialized) ggufModelManager.shutdown()
        persistScope.cancel()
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
        val audioPrefs: UserStateRepository.AudioPrefs,
        val storagePrefs: UserStateRepository.StoragePrefs,
        val themePrefs: ThemePrefs
    )

    private data class LoadedComic(
        val pages: List<java.io.File>,
        val progress: ReadingProgress?,
        val panels: List<BookContentDatabase.ComicPanel>,
        val sentences: List<CanonicalSentence>,
        val bubbles: Map<Int, List<BubbleRect>>,
        val guided: Boolean,
        val direction: ReadingDirection
    )

    private data class LoadedText(
        val chapters: List<ChapterRange>,
        val sentences: List<CanonicalSentence>,
        val progress: ReadingProgress?
    )

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun StorageOnboardingSheet(
        state: StorageOnboardingState,
        onPickLibraryFolder: () -> Unit,
        onPickGgufFolder: () -> Unit,
        onDismiss: () -> Unit,
    ) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
            StorageOnboardingStep(
                state = state,
                onPickLibraryFolder = onPickLibraryFolder,
                onPickGgufFolder = onPickGgufFolder,
                onDismiss = onDismiss,
            )
        }
    }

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
