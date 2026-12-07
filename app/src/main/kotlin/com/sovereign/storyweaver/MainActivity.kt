package com.sovereign.storyweaver

import android.app.ActivityManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.util.Log
import android.view.View
import android.widget.FrameLayout
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import com.sovereign.storyweaver.data.StoryWeaverDatabases
import com.sovereign.storyweaver.data.UserStateRepository
import com.sovereign.storyweaver.domain.CanonicalSentence
import com.sovereign.storyweaver.domain.ChapterRange
import com.sovereign.storyweaver.domain.CompanionVisualState
import com.sovereign.storyweaver.domain.ReadingProgress
import com.sovereign.storyweaver.domain.RoomPreset
import com.sovereign.storyweaver.godot.ComposeFallbackRoomBridge
import com.sovereign.storyweaver.godot.GodotVirtualRoomBridge
import com.sovereign.storyweaver.godot.RoomMode
import com.sovereign.storyweaver.godot.RoomModeSelector
import com.sovereign.storyweaver.godot.RoomPresets
import com.sovereign.storyweaver.godot.StoryWeaverGodotFragment
import com.sovereign.storyweaver.godot.ThermalPolicy
import com.sovereign.storyweaver.ui.ReaderScreen
import com.sovereign.storyweaver.ui.RoomSettingsSheet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Entry point (WO-001 + WO-002): opens the two databases, imports the seed
 * book, restores progress + room prefs, then mounts either the Godot 4
 * virtual room ([StoryWeaverGodotFragment] behind the translucent reader)
 * or the Compose fallback backdrop per [RoomModeSelector].
 * WO-001 invariants preserved: bundled SQLite, two-DB split, SQL spoiler
 * barrier, zero keys.
 */
class MainActivity : FragmentActivity() {
    private val fallbackBridge = ComposeFallbackRoomBridge()
    private lateinit var databases: StoryWeaverDatabases

    /** Survives onPause/onDestroy races: progress MUST persist even if the Activity is torn down. */
    private val persistScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var godotFragment: StoryWeaverGodotFragment? = null
    private var godotBridge: GodotVirtualRoomBridge? = null
    private var godotInitFailed = false

    @Volatile private var currentProgress: ReadingProgress? = null
    @Volatile private var currentPresetKey: String = "cozy_hearth"
    @Volatile private var lastThermalDecision = ThermalPolicy.Decision(
        fpsCap = ThermalPolicy.DEFAULT_FPS_CAP,
        disableParticles = false
    )

    private var thermalListener: PowerManager.OnThermalStatusChangedListener? = null
    private var onCompanionStateUi: ((String) -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        databases = StoryWeaverDatabases(applicationContext)
        registerThermalListener()

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    var loading by remember { mutableStateOf(true) }
                    var title by remember { mutableStateOf("SovereignStoryWeaver") }
                    var chapters by remember { mutableStateOf<List<ChapterRange>>(emptyList()) }
                    var sentences by remember { mutableStateOf<List<CanonicalSentence>>(emptyList()) }
                    var cursorOrder by remember { mutableStateOf(0) }
                    var loadedBookId by remember { mutableStateOf("") }
                    var roomMode by remember { mutableStateOf(RoomMode.COMPOSE_FALLBACK) }
                    var minimalMode by remember { mutableStateOf(false) }
                    var presetKey by remember { mutableStateOf("cozy_hearth") }
                    var showSettings by remember { mutableStateOf(false) }
                    var companionLabel by remember { mutableStateOf(CompanionVisualState.IDLE.name) }
                    val godotContainerId = remember { View.generateViewId() }

                    SideEffect {
                        onCompanionStateUi = { label -> companionLabel = label }
                        currentPresetKey = presetKey
                    }

                    fun applyPreset(preset: RoomPreset) {
                        fallbackBridge.applyRoomPreset(preset)
                        godotBridge?.applyRoomPreset(preset)
                    }

                    fun pushPresetAndThermal() {
                        applyPreset(RoomPresets.byKey(currentPresetKey) ?: RoomPresets.catalog.first())
                        godotBridge?.setThermalMode(lastThermalDecision)
                    }

                    LaunchedEffect(Unit) {
                        try {
                            val loaded = withContext(Dispatchers.IO) {
                                databases.bookContentDatabase.ensureSchema()
                                databases.userStateDatabase.ensureSchema()
                                val seedBytes = assets.open("seed/seed_book.json").use { it.readBytes() }
                                val id = databases.bookContentRepository.importSeedIfNeeded(seedBytes)
                                val chs = databases.bookContentRepository.chapters(id)
                                val sents = databases.bookContentRepository.sentences(id)
                                val saved = databases.userStateRepository.load(id)
                                val prefs = databases.userStateRepository.loadRoomPrefs()
                                val bookTitle = databases.bookContentRepository.title(id)
                                val manifestErrors = validateRoomManifest()
                                Loaded(id, bookTitle, chs, sents, saved, prefs, manifestErrors)
                            }
                            if (loaded.manifestErrors.isNotEmpty()) {
                                Log.w(TAG, "Room manifest validation: ${loaded.manifestErrors}")
                            }
                            loadedBookId = loaded.bookId
                            chapters = loaded.chapters
                            sentences = loaded.sentences
                            val progress = loaded.progress ?: ReadingProgress(
                                bookId = loaded.bookId,
                                currentGlobalOrder = 0,
                                currentSentenceId = loaded.sentences.firstOrNull()?.sentenceId ?: "ch00:000:000"
                            )
                            currentProgress = progress
                            cursorOrder = progress.currentGlobalOrder
                            title = loaded.bookTitle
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
                            loading = false
                        } catch (t: Throwable) {
                            Log.e(TAG, "Seed load failed", t)
                            loading = false
                        }
                    }

                    // Mount the Godot fragment once the container view exists.
                    LaunchedEffect(roomMode) {
                        if (roomMode == RoomMode.GODOT) {
                            var mounted = false
                            repeat(10) {
                                if (ensureGodotFragment(godotContainerId, onReady = ::pushPresetAndThermal)) {
                                    mounted = true
                                    return@repeat
                                }
                                delay(200)
                            }
                            if (!mounted) {
                                Log.e(TAG, "Godot mount failed after retries; Compose fallback active")
                                roomMode = RoomMode.COMPOSE_FALLBACK
                            }
                            // Success path intentionally does NOT emit yet: signals
                            // before native registration are dropped by GodotPlugin.
                            // pushPresetAndThermal runs from onGodotMainLoopStarted.
                        }
                    }

                    if (loading) {
                        Text(
                            "Loading seed book…",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(24.dp)
                        )
                    } else if (sentences.isEmpty()) {
                        Text(
                            "Seed book failed to load. See logcat (StoryWeaver tag).",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(24.dp)
                        )
                    } else {
                        ReaderScreen(
                            title = title,
                            chapters = chapters,
                            sentences = sentences,
                            cursorOrder = cursorOrder,
                            bookId = loadedBookId,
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
                            },
                            backdrop = if (roomMode == RoomMode.GODOT) {
                                {
                                    // Fragment stays mounted for the process lifetime
                                    // (engine init is once-per-process); Minimal Mode
                                    // hides the container + caps lifecycle instead of
                                    // remove/re-add (which aborts natively on re-init).
                                    AndroidView(
                                        factory = { ctx ->
                                            FrameLayout(ctx).apply { id = godotContainerId }
                                        },
                                        update = { view ->
                                            view.visibility =
                                                if (minimalMode) View.GONE else View.VISIBLE
                                            view.isEnabled = !minimalMode
                                        },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            } else {
                                null
                            },
                            roomStatusSuffix = if (roomMode == RoomMode.GODOT && !minimalMode) {
                                "Godot 4 room"
                            } else {
                                "Compose fallback"
                            },
                            companionLabel = companionLabel,
                            onOpenSettings = { showSettings = true },
                            onVoiceTurn = { handleVoiceTurn() }
                        )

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
                                if (newMinimal) {
                                    setGodotMaxLifecycle(Lifecycle.State.CREATED)
                                } else {
                                    roomMode = RoomModeSelector.select(
                                        totalMemBytes = totalMemBytes(),
                                        minimalMode = false,
                                        godotInitFailed = godotInitFailed
                                    )
                                    if (roomMode == RoomMode.GODOT) {
                                        setGodotMaxLifecycle(Lifecycle.State.RESUMED)
                                    }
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
                            onDismiss = { showSettings = false }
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

    /** Orb tap (in-room or accessibility mirror): pulse LISTENING, then settle to IDLE. */
    private fun handleVoiceTurn() {
        Log.i(TAG, "Companion voice turn requested")
        fallbackBridge.setCompanionState(CompanionVisualState.LISTENING)
        godotBridge?.setCompanionState(CompanionVisualState.LISTENING)
        onCompanionStateUi?.invoke(CompanionVisualState.LISTENING.name)
        lifecycleScope.launch {
            delay(1600)
            fallbackBridge.setCompanionState(CompanionVisualState.IDLE)
            godotBridge?.setCompanionState(CompanionVisualState.IDLE)
            onCompanionStateUi?.invoke(CompanionVisualState.IDLE.name)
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
        setGodotMaxLifecycle(Lifecycle.State.RESUMED)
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val powerManager = getSystemService(PowerManager::class.java)
            thermalListener?.let { powerManager?.removeThermalStatusListener(it) }
        }
        thermalListener = null
        super.onDestroy()
    }

    private data class Loaded(
        val bookId: String,
        val bookTitle: String,
        val chapters: List<ChapterRange>,
        val sentences: List<CanonicalSentence>,
        val progress: ReadingProgress?,
        val prefs: UserStateRepository.RoomPrefs,
        val manifestErrors: List<String>
    )

    private companion object {
        const val TAG = "StoryWeaver"
        const val GODOT_FRAGMENT_TAG = "storyweaver-godot-room"
        const val GODOT_PACK_ASSET = "sovereign_room.pck"
        const val GODOT_SCENE_REL = "rooms/cozy_study_2d.tscn"
    }
}
