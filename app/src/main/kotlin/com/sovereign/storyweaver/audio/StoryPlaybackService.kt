package com.sovereign.storyweaver.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.media3.session.MediaStyleNotificationHelper
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.sovereign.storyweaver.BuildConfig
import com.sovereign.storyweaver.ai.GgufModelManager
import com.sovereign.storyweaver.data.StoryWeaverDatabases
import com.sovereign.storyweaver.domain.CanonicalSentence
import com.sovereign.storyweaver.domain.CompanionVisualState
import com.sovereign.storyweaver.domain.DeliveryStyle
import com.sovereign.storyweaver.domain.DirectedSentence
import com.sovereign.storyweaver.domain.NARRATOR_VOICE_PROFILE_ID
import com.sovereign.storyweaver.domain.NarrationEngine
import com.sovereign.storyweaver.domain.ReadingProgress
import com.sovereign.storyweaver.domain.VoiceEvent
import com.sovereign.storyweaver.network.InstallUid
import com.sovereign.storyweaver.network.ProxyClient
import com.sovereign.storyweaver.network.ProxyEntitlementProvider
import com.sovereign.storyweaver.network.ProxyNarrationEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * WO-004 foreground playback service: owns the 3-bus mixer, narration engine
 * (offline Android TTS with FakeSine fallback), prefetch queue and rule-based
 * director. Audio keeps playing with the screen off / app backgrounded;
 * progress flushes to user_state.db on every sentence advance. The
 * [MediaSession] player is a thin [SimpleBasePlayer] state bridge — all real
 * audio flows through [ThreeBusAudioMixer]; notification/lock-screen buttons
 * route into the same control paths as the reader UI.
 */
class StoryPlaybackService : MediaSessionService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private lateinit var databases: StoryWeaverDatabases
    private lateinit var mixer: ThreeBusAudioMixer
    private lateinit var ttsEngine: AndroidLocalTtsNarrationEngine
    private lateinit var narrationEngine: NarrationEngine
    private lateinit var entitlementProvider: ProxyEntitlementProvider
    private lateinit var prefetchQueue: PrefetchNarrationQueue
    private lateinit var director: RuleBasedMoodDirector
    private lateinit var audioManager: AudioManager

    /** Serializes pause/speak/resume control paths (Q&A speak vs narration). */
    private val controlMutex = Mutex()

    private lateinit var player: MixerPlayer
    private lateinit var session: MediaSession

    private var playbackJob: Job? = null

    // Copy-B3 listen mode (now wired): sleep timer + awake-bookmark.
    @Volatile
    private var listenSession: ListenModeSession? = null
    private var sleepTimerJob: Job? = null
    private var lastPlayedChapterIdx = -1

    // Book / playback state (IO scope confined)
    private var bookId: String? = null
    private var bookTitle: String = ""
    private var bookAuthor: String = ""
    // m-11: bounded windowed views, not the whole book.
    private var sentences: List<CanonicalSentence> = emptyList()
    private var cues: List<DirectedSentence> = emptyList()
    private var durationIndex: DurationIndex? = null

    @Volatile
    private var currentSentence: CanonicalSentence? = null

    /** Duration of the sentence at [currentIndex] (actual when rendered). */
    @Volatile
    private var currentDurationMs = 0L

    /** Estimated ms of all sentences before [trackedIndex] (O(1) position math). */
    @Volatile
    private var playedMsBeforeCurrent = 0L
    private var trackedIndex = 0

    @Volatile
    private var totalDurationMsCache = 0L

    @Volatile
    private var currentIndex = 0

    @Volatile
    private var sentenceStartedAtElapsedMs = 0L

    @Volatile
    private var pausedAtElapsedMs = 0L

    @Volatile
    private var pausedByTransientLoss = false

    private var focusRequest: AudioFocusRequest? = null

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                mixer.setFocusDuckFactor(1f)
                if (pausedByTransientLoss) {
                    pausedByTransientLoss = false
                    resumePlayback()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                pausedByTransientLoss = false
                pausePlayback(fadeMs = 35)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                pausedByTransientLoss = true
                pausePlayback(fadeMs = 35)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                mixer.setFocusDuckFactor(DUCK_FOCUS_FACTOR)
            }
        }
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            // Headphones unplugged: immediate pause, never auto-resume.
            pausedByTransientLoss = false
            pausePlayback(fadeMs = 35)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        databases = StoryWeaverDatabases(applicationContext)
        audioManager = getSystemService(AudioManager::class.java)

        val ttsTempDir = File(cacheDir, "tts")
        // WO-004 edge case: clean stale temp WAVs from any previous run.
        runCatching { ttsTempDir.listFiles()?.forEach { it.delete() } }
        ttsTempDir.mkdirs()

        mixer = ThreeBusAudioMixer()
        ttsEngine = AndroidLocalTtsNarrationEngine(applicationContext, ttsTempDir)
        val sessionStore = com.sovereign.storyweaver.auth.SessionStore(applicationContext)
        val installUid = sessionStore.subject()
            ?: InstallUid.get(applicationContext)
        val proxyClient = ProxyClient(BuildConfig.PROXY_BASE_URL) { sessionStore.idToken() }
        entitlementProvider = ProxyEntitlementProvider(
            client = proxyClient,
            userStateDb = databases.userStateDatabase,
            uidProvider = { installUid }
        )
        narrationEngine = ProxyNarrationEngine(
            client = proxyClient,
            entitlement = entitlementProvider,
            uidProvider = { installUid },
            // L-06: the local fallback is the unified engine — GGUF-directed
            // narration while a model is loaded, otherwise exactly the
            // WO-004 engine. Chain: proxy (premium) -> GGUF-directed
            // (model loaded) -> Android TTS (no model).
            fallback = UnifiedLocalNarrationEngine(
                ggufEngineProvider = { GgufModelManager.sharedNarrationEngine() },
                plainEngine = ttsEngine
            )
        )
        // m-01: metered cloud TTS prefetches 1 sentence ahead, local 2.
        prefetchQueue = PrefetchNarrationQueue(narrationEngine, scope, narrationEngine.prefetchDepth)
        director = RuleBasedMoodDirector(databases.bookContentDatabase)

        player = MixerPlayer(Looper.getMainLooper())
        session = MediaSession.Builder(this, player)
            .setCallback(object : MediaSession.Callback {})
            .build()

        scope.launch { collectCoordinatorSettings() }
        scope.launch {
            mixer.voiceRms.collect { rms -> PlaybackCoordinator.publishVoiceRms(rms) }
        }

        val noisyFilter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(noisyReceiver, noisyFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(noisyReceiver, noisyFilter)
        }
        Log.i(TAG, "StoryPlaybackService created")
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // m-02: custom actions require the in-process token (attached by
        // PlaybackCoordinator.send). Anything else — any app on the device —
        // is rejected here. Intents that are NOT custom actions (the
        // MediaSession surface, media buttons) pass through to super
        // untouched, so playback controls keep working.
        val action = intent?.action
        if (action in CUSTOM_ACTIONS &&
            !ServiceAuthToken.isValid(intent?.getStringExtra(EXTRA_AUTH_TOKEN))
        ) {
            Log.w(TAG, "Rejected unauthenticated custom action: $action")
            return super.onStartCommand(intent, flags, startId)
        }
        when (action) {
            ACTION_LOAD_BOOK -> {
                ensureForegroundStarted()
                val id = intent.getStringExtra(EXTRA_BOOK_ID)
                val order = intent.getIntExtra(EXTRA_START_ORDER, 0)
                if (id != null) {
                    scope.launch { loadBook(id, order, autoplay = true) }
                }
            }
            ACTION_PLAY_PAUSE -> {
                if (PlaybackCoordinator.state.value.isPlaying) pausePlayback(35) else resumePlayback()
            }
            ACTION_PAUSE -> pausePlayback(35)
            ACTION_NEXT -> seekToIndex(currentIndex + 1, autoplay = PlaybackCoordinator.state.value.isPlaying)
            ACTION_PREV -> seekToIndex(currentIndex - 1, autoplay = PlaybackCoordinator.state.value.isPlaying)
            ACTION_REWIND_15 -> rewind15Seconds()
            ACTION_RESUME -> resumePlayback()
            ACTION_QA_BEGIN -> scope.launch {
                controlMutex.withLock {
                    pauseInternalLocked(fadeMs = 35)
                    mixer.setQaDuckFactor(QA_DUCK_FACTOR)
                }
            }
            ACTION_QA_END -> mixer.setQaDuckFactor(1f)
            ACTION_SPEAK_TEXT -> {
                val text = intent.getStringExtra(EXTRA_TEXT).orEmpty()
                val resumeAfter = intent.getBooleanExtra(EXTRA_RESUME_AFTER, false)
                if (text.isNotBlank()) {
                    scope.launch {
                        controlMutex.withLock { speakTextLocked(text, resumeAfter) }
                    }
                }
            }
            ACTION_SLEEP_TIMER -> armSleepTimer(
                mode = intent.getStringExtra(EXTRA_SLEEP_MODE) ?: "OFF",
                minutes = intent.getIntExtra(EXTRA_SLEEP_MINUTES, 0)
            )
            ACTION_SEEK_ORDER -> {
                val order = intent.getIntExtra(EXTRA_START_ORDER, 0)
                val id = bookId
                if (id != null) {
                    scope.launch {
                        // m-11: resolve the index in SQL (COUNT before order),
                        // never by scanning the whole book in memory.
                        val idx = databases.bookContentRepository
                            .sentenceIndexAtOrAfterOrder(id, order)
                        if (idx < sentences.size) {
                            seekToIndex(idx, autoplay = PlaybackCoordinator.state.value.isPlaying)
                        }
                    }
                }
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!PlaybackCoordinator.state.value.isPlaying) {
            stopSelf()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        cancelPlaybackAndFlush()
        runCatching { unregisterReceiver(noisyReceiver) }
        abandonAudioFocus()
        runCatching { mixer.release() }
        runCatching { ttsEngine.close() }
        runCatching { session.release() }
        scope.cancel()
        super.onDestroy()
    }

    // ------------------------------------------------------------------
    // Book loading + playback loop
    // ------------------------------------------------------------------

    private suspend fun loadBook(id: String, startOrder: Int, autoplay: Boolean) {
        // m-11: the book is never materialized. Only a bounded window around
        // the playback index is resident (WindowedSentenceList), cues are
        // built on demand into a bounded LRU, and durations are estimated into
        // a bounded LRU. The media session's total duration is one Long,
        // scanned lazily off the main thread.
        val loaded = withContext(Dispatchers.IO) {
            val total = databases.bookContentRepository.sentenceCount(id)
            val window = WindowedSentenceList(total) { offset, limit ->
                databases.bookContentDatabase.sentencesWindowed(id, offset, limit)
            }
            val startIndex = databases.bookContentRepository
                .sentenceIndexAtOrAfterOrder(id, startOrder)
                .let { if (total > 0 && it >= total) 0 else it }
            val castOverrides = databases.userStateDatabase.castOverrides(id)
            val title = databases.bookContentRepository.title(id)
            val author = databases.bookContentRepository.libraryBooks()
                .firstOrNull { it.bookId == id }?.author.orEmpty()
            LoadedBook(window, castOverrides, startIndex, title, author)
        }
        if (loaded.window.size == 0) {
            Log.w(TAG, "No sentences for book $id (comic or empty?)")
            return
        }
        bookId = id
        bookTitle = loaded.title
        bookAuthor = loaded.author
        // Listen mode is per-book: a new load resets the timer + boundary state.
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        listenSession = ListenModeSession(id)
        lastPlayedChapterIdx = -1
        PlaybackCoordinator.publishSleepTimer(null)
        sentences = loaded.window
        // m-03: resolve the voice per sentence from the user's cast
        // overrides, narrator as default (resolution point: CastVoices).
        cues = WindowedCueList(sentences) { sentence ->
            CastVoices.voiceFor(sentence.speakerKey, loaded.castOverrides)
        }
        durationIndex = DurationIndex(sentences)
        totalDurationMsCache = 0L
        trackedIndex = loaded.startIndex
        playedMsBeforeCurrent = 0L
        currentIndex = loaded.startIndex
        currentSentence = sentences[loaded.startIndex]
        currentDurationMs = durationAt(loaded.startIndex)
        val scanned = durationIndex
        scope.launch {
            val total = scanned?.totalMs() ?: 0L
            // A newer loadBook may have replaced the index while scanning;
            // never publish a stale book's total.
            if (durationIndex === scanned) {
                totalDurationMsCache = total
                player.refreshState()
            }
        }
        runCatching { entitlementProvider.refreshEntitlement() }
        if (autoplay) {
            startPlaybackFrom(loaded.startIndex)
        } else {
            publishState()
            player.refreshState()
        }
    }

    /** m-11: what loadBook needs from the windowed book, loaded in one IO hop. */
    private data class LoadedBook(
        val window: WindowedSentenceList,
        val castOverrides: Map<String, String>,
        val startIndex: Int,
        val title: String,
        val author: String
    )

    private fun durationAt(index: Int): Long = durationIndex?.durationAt(index) ?: 0L

    /**
     * m-11: estimated ms before [target]. Local moves (next/prev, sequential
     * playback) only touch the bounded duration cache; a far jump falls back
     * to one windowed scan.
     */
    private fun positionBefore(target: Int): Long {
        val from = trackedIndex
        return when {
            target == from -> playedMsBeforeCurrent
            target > from && target - from <= WINDOW_JUMP ->
                playedMsBeforeCurrent + (from until target).sumOf { durationAt(it) }
            target < from && from - target <= WINDOW_JUMP ->
                playedMsBeforeCurrent - (target until from).sumOf { durationAt(it) }
            else -> durationIndex?.cumulativeBefore(target) ?: 0L
        }
    }

    /**
     * Foremost: the default MediaNotification provider only foregrounds once
     * the player reports playing, which lagged past the FGS ANR window on
     * device (ForegroundServiceDidNotStartInTimeException, verified). Start
     * foreground immediately with a session-styled notification under the
     * provider's own notification id; the provider replaces it in place.
     */
    private fun ensureForegroundStarted() {
        val notification = NotificationCompat.Builder(this, PLAYBACK_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(bookTitle.ifEmpty { "SovereignStoryWeaver" })
            .setContentText(bookAuthor.ifEmpty { null })
            .setStyle(MediaStyleNotificationHelper.MediaStyle(session))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            @Suppress("DEPRECATION")
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            PLAYBACK_CHANNEL_ID,
            "Playback",
            NotificationManager.IMPORTANCE_LOW
        )
        manager.createNotificationChannel(channel)
    }

    private fun startPlaybackFrom(index: Int) {
        ensureForegroundStarted()
        if (!requestAudioFocus()) {
            Log.w(TAG, "Audio focus denied; not starting playback")
            return
        }
        mixer.ensureStarted()
        mixer.resumePlayback()
        playbackJob?.cancel()
        playbackJob = scope.launch {
            prefetchQueue.start(cues, index)
            while (currentIndex in cues.indices) {
                val item = prefetchQueue.next()
                currentIndex = item.index
                durationIndex?.putActual(item.index, item.durationMs)
                onSentenceStarted(item)
                val session = listenSession
                val played = sentences[item.index]
                if (session != null && lastPlayedChapterIdx >= 0 &&
                    played.chapterIdx != lastPlayedChapterIdx
                ) {
                    // The previous chapter just ended; AFTER_CHAPTER stops here.
                    session.onChapterDone(lastPlayedChapterIdx)
                    if (session.stoppedOnTimer) {
                        finishSleepStop(session)
                        return@launch
                    }
                }
                lastPlayedChapterIdx = played.chapterIdx
                val sfxTag = item.cue.speakerKey
                    .removePrefix("sfx:")
                    .takeIf { item.cue.speakerKey.startsWith("sfx:") }
                if (sfxTag != null) {
                    // WO-007: visual SFX lettering rides Bus 3, never the voice.
                    mixer.triggerSpotSfx(sfxTag, -6f)
                    delay(900)
                } else {
                    mixer.pushVoicePcm16(item.pcm)
                    delay(item.durationMs.coerceAtLeast(1))
                }
                if (session != null) {
                    // Sentence fully heard: the awake position moves; AFTER_SENTENCE stops here.
                    session.onSentenceDone(played.sentenceId, played.globalOrder, played.chapterIdx)
                    if (session.stoppedOnTimer) {
                        finishSleepStop(session)
                        return@launch
                    }
                }
            }
            // End of book.
            PlaybackCoordinator.publishState(
                PlaybackCoordinator.state.value.copy(isPlaying = false)
            )
            PlaybackCoordinator.publishCompanion(CompanionVisualState.IDLE)
            player.refreshState()
        }
    }

    private suspend fun onSentenceStarted(item: PrefetchedSentence) {
        playedMsBeforeCurrent = positionBefore(item.index)
        trackedIndex = item.index
        val sentence = sentences[item.index]
        currentSentence = sentence
        currentDurationMs = item.durationMs
        sentenceStartedAtElapsedMs = SystemClock.elapsedRealtime()
        PlaybackCoordinator.publishState(
            PlaybackCoordinator.UiState(
                isPlaying = true,
                bookId = bookId,
                currentOrder = sentence.globalOrder,
                currentSentenceId = sentence.sentenceId
            )
        )
        PlaybackCoordinator.publishCompanion(CompanionVisualState.NARRATING)
        // Flush progress on every sentence advance (screen-off safe).
        val progress = ReadingProgress(bookId.orEmpty(), sentence.globalOrder, sentence.sentenceId)
        scope.launch {
            runCatching { databases.userStateRepository.save(progress) }
                .onFailure { Log.e(TAG, "Progress save failed", it) }
        }
        // Director window (m-10: current sentence ONLY — a 5-sentence
        // look-ahead switched room lighting/ambience on keywords up to 5
        // sentences before the user heard them, a mood spoiler).
        val windowEnd = minOf(item.index + DIRECTOR_WINDOW, sentences.size)
        val cue = director.directWindow(bookId.orEmpty(), sentences.subList(item.index, windowEnd))
        PlaybackCoordinator.publishRoomPreset(cue.roomPreset)
        mixer.setAmbienceBed(cue.ambienceTag)
        cue.sfxCues.filter { it.sentenceId == sentence.sentenceId }
            .forEach { mixer.triggerSpotSfx(it.tag, it.gainDb) }
        player.refreshState()
    }

    // ------------------------------------------------------------------
    // Controls
    // ------------------------------------------------------------------

    private fun pausePlayback(fadeMs: Int) {
        scope.launch { controlMutex.withLock { pauseInternalLocked(fadeMs) } }
    }

    /** Caller must hold [controlMutex] (or be the QA speak sequence). */
    private suspend fun pauseInternalLocked(fadeMs: Int) {
        playbackJob?.cancel()
        playbackJob = null
        runCatching { prefetchQueue.pauseFlush() }
        mixer.pauseAll(fadeMs)
        pausedAtElapsedMs = SystemClock.elapsedRealtime()
        PlaybackCoordinator.publishState(
            PlaybackCoordinator.state.value.copy(isPlaying = false)
        )
        PlaybackCoordinator.publishCompanion(CompanionVisualState.IDLE)
        player.refreshState()
    }

    private fun resumePlayback() {
        scope.launch { controlMutex.withLock { resumeInternalLocked() } }
    }

    /** Caller must hold [controlMutex]; runs on the IO scope (index scan is DB-backed). */
    private suspend fun resumeInternalLocked() {
        if (cues.isEmpty()) return
        if (!requestAudioFocus()) return
        val pausedForMs = SystemClock.elapsedRealtime() - pausedAtElapsedMs
        val targetPosMs = ResumeRewind.resumePositionMs(
            positionMs = estimatedPositionMs(),
            pausedForMs = pausedForMs
        )
        val targetIndex = indexForPosition(targetPosMs)
        startPlaybackFrom(targetIndex)
    }

    /**
     * WO-006 Q&A reply speech on Bus 1 (mutex held by caller): pause narration,
     * duck ambience −18 dB, speak the reply (proxy/local engine per tier),
     * restore duck, and optionally resume narration (1.5 s rewind rule inside
     * [resumeInternalLocked]).
     */
    private suspend fun speakTextLocked(text: String, resumeAfter: Boolean) {
        pauseInternalLocked(fadeMs = 35)
        mixer.setQaDuckFactor(QA_DUCK_FACTOR)
        mixer.resumePlayback()
        PlaybackCoordinator.publishCompanion(CompanionVisualState.NARRATING)
        val cue = DirectedSentence(
            sentenceId = "qa-reply",
            speakerKey = "narrator",
            voiceProfileId = NARRATOR_VOICE_PROFILE_ID,
            text = text,
            style = DeliveryStyle.CALM,
            paceMultiplier = 1.0f
        )
        try {
            narrationEngine.synthesizeStream(cue).collect { event ->
                if (event is VoiceEvent.PcmChunk) mixer.pushVoicePcm16(event.pcm)
            }
        } finally {
            mixer.setQaDuckFactor(1f)
        }
        if (resumeAfter) {
            resumeInternalLocked()
        } else {
            PlaybackCoordinator.publishCompanion(CompanionVisualState.IDLE)
            player.refreshState()
        }
    }

    private fun seekToIndex(index: Int, autoplay: Boolean) {
        if (cues.isEmpty()) return
        val target = index.coerceIn(0, cues.lastIndex)
        scope.launch {
            playbackJob?.cancel()
            playbackJob = null
            runCatching { prefetchQueue.seek(cues, target) }
            mixer.clearVoiceQueue()
            currentIndex = target
            lastPlayedChapterIdx = -1 // a seek is not a chapter completion
            sentenceStartedAtElapsedMs = SystemClock.elapsedRealtime()
            val sentence = sentences[target]
            currentSentence = sentence
            currentDurationMs = durationAt(target)
            playedMsBeforeCurrent = positionBefore(target)
            trackedIndex = target
            PlaybackCoordinator.publishState(
                PlaybackCoordinator.UiState(
                    isPlaying = autoplay,
                    bookId = bookId,
                    currentOrder = sentence.globalOrder,
                    currentSentenceId = sentence.sentenceId
                )
            )
            val progress = ReadingProgress(bookId.orEmpty(), sentence.globalOrder, sentence.sentenceId)
            runCatching { databases.userStateRepository.save(progress) }
            if (autoplay) {
                startPlaybackFrom(target)
            } else {
                player.refreshState()
            }
        }
    }

    /**
     * Listen mode (Copy-B3): arms the sleep timer. The wall clock lives here
     * (coroutine delay); boundary decisions stay in the pure, tested
     * [ListenModeSession]. Stops at a sentence/chapter boundary, never
     * mid-sentence.
     */
    private fun armSleepTimer(mode: String, minutes: Int) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        val session = listenSession ?: return
        val parsed = runCatching { ListenModeSession.SleepTimerMode.valueOf(mode) }
            .getOrDefault(ListenModeSession.SleepTimerMode.OFF)
        if (mode == "OFF" || minutes <= 0 || parsed == ListenModeSession.SleepTimerMode.OFF) {
            session.disarm()
            PlaybackCoordinator.publishSleepTimer(null)
            return
        }
        session.arm(parsed)
        val clamped = ListenModeSession.clampMinutes(minutes)
        PlaybackCoordinator.publishSleepTimer("Sleep in $clamped min")
        sleepTimerJob = scope.launch {
            delay(clamped * 60_000L)
            if (listenSession !== session) return@launch
            if (session.onTimerFired()) {
                finishSleepStop(session)
            } else {
                PlaybackCoordinator.publishSleepTimer("Sleep at next boundary")
            }
        }
    }

    /** Stops on the timer: persists the awake-bookmark and pauses playback. */
    private fun finishSleepStop(session: ListenModeSession) {
        PlaybackCoordinator.publishSleepTimer("Sleep timer stopped playback")
        // The bookmark write races the STOPPED flag by design; fall back to
        // the sentence actually playing so a stop never loses the position.
        val bookmark = session.awakeBookmark ?: currentSentence?.let { s ->
            ReadingProgress(bookId.orEmpty(), s.globalOrder, s.sentenceId)
        }
        if (bookmark != null) {
            scope.launch { runCatching { databases.userStateRepository.save(bookmark) } }
        }
        pausePlayback(fadeMs = 35)
    }

    private fun rewind15Seconds() {
        // m-11: the position → index lookup is a windowed scan, so it runs on
        // the IO scope, never the caller's thread.
        scope.launch {
            val targetPosMs = maxOf(0L, estimatedPositionMs() - REWIND_15_MS)
            seekToIndex(
                index = indexForPosition(targetPosMs),
                autoplay = PlaybackCoordinator.state.value.isPlaying
            )
        }
    }

    private fun indexForPosition(positionMs: Long): Int =
        durationIndex?.indexForPosition(positionMs) ?: 0

    private fun estimatedPositionMs(): Long {
        val offset = (SystemClock.elapsedRealtime() - sentenceStartedAtElapsedMs)
            .coerceIn(0L, currentDurationMs)
        return playedMsBeforeCurrent + if (PlaybackCoordinator.state.value.isPlaying) offset else 0L
    }

    /** One Long for the media session; scanned lazily by loadBook (windowed). */
    private fun totalDurationMs(): Long = totalDurationMsCache

    private suspend fun collectCoordinatorSettings() {
        scope.launch {
            PlaybackCoordinator.gains.collectLatest { applyMixerSettings() }
        }
        scope.launch {
            PlaybackCoordinator.voiceOnly.collectLatest { applyMixerSettings() }
        }
        scope.launch {
            PlaybackCoordinator.nightMode.collectLatest { applyMixerSettings() }
        }
    }

    private fun applyMixerSettings() {
        val gains = PlaybackCoordinator.gains.value
        val voiceOnly = PlaybackCoordinator.voiceOnly.value
        mixer.setBusGains(
            voice = gains.voice,
            ambience = if (voiceOnly) 0f else gains.ambience,
            sfx = if (voiceOnly) 0f else gains.sfx
        )
        mixer.setNightMode(PlaybackCoordinator.nightMode.value)
    }

    private fun publishState() {
        val sentence = currentSentence
        PlaybackCoordinator.publishState(
            PlaybackCoordinator.UiState(
                isPlaying = PlaybackCoordinator.state.value.isPlaying,
                bookId = bookId,
                currentOrder = sentence?.globalOrder ?: -1,
                currentSentenceId = sentence?.sentenceId
            )
        )
    }

    private fun cancelPlaybackAndFlush() {
        playbackJob?.cancel()
        playbackJob = null
        val progress = bookId?.let { id ->
            currentSentence?.let { s ->
                ReadingProgress(id, s.globalOrder, s.sentenceId)
            }
        }
        if (progress != null) {
            runCatching {
                // Synchronous best-effort flush during teardown.
                databases.userStateDatabase.saveProgress(progress)
            }
        }
    }

    // ------------------------------------------------------------------
    // Audio focus
    // ------------------------------------------------------------------

    private fun requestAudioFocus(): Boolean {
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener(focusChangeListener)
            .setWillPauseWhenDucked(false)
            .build()
        focusRequest = request
        val result = audioManager.requestAudioFocus(request)
        return result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonAudioFocus() {
        focusRequest?.let { runCatching { audioManager.abandonAudioFocusRequest(it) } }
        focusRequest = null
    }

    /**
     * Minimal [SimpleBasePlayer] state bridge for the media notification:
     * one playlist item (the book), sentence-estimated position, and the
     * Play/Pause + prev/next sentence + rewind commands routed back into
     * the same control paths as the reader UI.
     */
    private inner class MixerPlayer(looper: Looper) : SimpleBasePlayer(looper) {

        private val mainHandler = android.os.Handler(looper)

        /** Safe from any thread: SimpleBasePlayer requires its application (main) thread. */
        fun refreshState() {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                invalidateState()
            } else {
                mainHandler.post { runCatching { invalidateState() } }
            }
        }

        override fun getState(): State {
            val state = PlaybackCoordinator.state.value
            val item = MediaItem.Builder()
                .setMediaId(bookId.orEmpty())
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(bookTitle.ifEmpty { null })
                        // U8: author + chapter + sentence position on the media card.
                        .setArtist(
                            currentSentence?.let { s ->
                                MediaPositionLabel.format(
                                    bookAuthor, s.chapterIdx, currentIndex, sentences.size
                                )
                            } ?: bookAuthor.ifEmpty { null }
                        )
                        .build()
                )
                .build()
            val itemDataBuilder = MediaItemData.Builder(item)
                .setIsSeekable(true)
            val totalMs = totalDurationMs()
            if (totalMs > 0) itemDataBuilder.setDurationUs(totalMs * 1000)
            val positionMs = estimatedPositionMs()
            return State.Builder()
                .setAvailableCommands(
                    Player.Commands.Builder()
                        .addAll(
                            Player.COMMAND_PLAY_PAUSE,
                            Player.COMMAND_SEEK_TO_PREVIOUS,
                            Player.COMMAND_SEEK_TO_NEXT,
                            Player.COMMAND_SEEK_BACK,
                            Player.COMMAND_STOP
                        )
                        .build()
                )
                .setPlayWhenReady(state.isPlaying, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                .setPlaybackState(
                    when {
                        state.isPlaying -> Player.STATE_READY
                        bookId != null -> Player.STATE_READY
                        else -> Player.STATE_IDLE
                    }
                )
                .setPlaylist(listOf(itemDataBuilder.build()))
                .setCurrentMediaItemIndex(0)
                .setContentPositionMs(positionMs)
                .setContentBufferedPositionMs { positionMs }
                .setSeekBackIncrementMs(REWIND_15_MS)
                .setSeekForwardIncrementMs(REWIND_15_MS)
                .setMaxSeekToPreviousPositionMs(0)
                .setAudioAttributes(
                    androidx.media3.common.AudioAttributes.Builder()
                        .setUsage(androidx.media3.common.C.USAGE_MEDIA)
                        .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_SPEECH)
                        .build()
                )
                .build()
        }

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
            if (playWhenReady) resumePlayback() else pausePlayback(fadeMs = 35)
            return Futures.immediateFuture(null)
        }

        override fun handleSeek(windowIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
            when (seekCommand) {
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> seekToIndex(
                    currentIndex - 1,
                    autoplay = PlaybackCoordinator.state.value.isPlaying
                )
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> seekToIndex(
                    currentIndex + 1,
                    autoplay = PlaybackCoordinator.state.value.isPlaying
                )
                // m-11: position → index is a windowed DB scan; keep it off
                // the main (player) thread.
                else -> scope.launch {
                    seekToIndex(
                        indexForPosition(positionMs),
                        autoplay = PlaybackCoordinator.state.value.isPlaying
                    )
                }
            }
            return Futures.immediateFuture(null)
        }

        override fun handleStop(): ListenableFuture<*> {
            pausePlayback(fadeMs = 35)
            seekToIndex(0, autoplay = false)
            return Futures.immediateFuture(null)
        }

        override fun handleRelease(): ListenableFuture<*> {
            pausePlayback(fadeMs = 0)
            return Futures.immediateFuture(null)
        }
    }

    companion object {
        private const val TAG = "StoryWeaver"

        const val ACTION_LOAD_BOOK = "com.sovereign.storyweaver.audio.LOAD_BOOK"
        const val ACTION_PLAY_PAUSE = "com.sovereign.storyweaver.audio.PLAY_PAUSE"
        const val ACTION_PAUSE = "com.sovereign.storyweaver.audio.PAUSE"
        const val ACTION_NEXT = "com.sovereign.storyweaver.audio.NEXT"
        const val ACTION_PREV = "com.sovereign.storyweaver.audio.PREV"
        const val ACTION_REWIND_15 = "com.sovereign.storyweaver.audio.REWIND_15"
        const val ACTION_SEEK_ORDER = "com.sovereign.storyweaver.audio.SEEK_ORDER"
        const val ACTION_RESUME = "com.sovereign.storyweaver.audio.RESUME"
        const val ACTION_QA_BEGIN = "com.sovereign.storyweaver.audio.QA_BEGIN"
        const val ACTION_QA_END = "com.sovereign.storyweaver.audio.QA_END"
        const val ACTION_SPEAK_TEXT = "com.sovereign.storyweaver.audio.SPEAK_TEXT"
        const val ACTION_SLEEP_TIMER = "com.sovereign.storyweaver.audio.SLEEP_TIMER"

        const val EXTRA_BOOK_ID = "book_id"
        const val EXTRA_START_ORDER = "start_order"
        const val EXTRA_TEXT = "text"
        const val EXTRA_RESUME_AFTER = "resume_after"
        const val EXTRA_SLEEP_MINUTES = "sleep_minutes"
        const val EXTRA_SLEEP_MODE = "sleep_mode"
        /** m-02: per-process token carried by PlaybackCoordinator.send. */
        const val EXTRA_AUTH_TOKEN = "auth_token"

        /** m-02: every custom action the service dispatches in onStartCommand. */
        private val CUSTOM_ACTIONS = setOf(
            ACTION_LOAD_BOOK, ACTION_PLAY_PAUSE, ACTION_PAUSE, ACTION_NEXT,
            ACTION_PREV, ACTION_REWIND_15, ACTION_SEEK_ORDER, ACTION_RESUME,
            ACTION_QA_BEGIN, ACTION_QA_END, ACTION_SPEAK_TEXT, ACTION_SLEEP_TIMER
        )

        private const val QA_DUCK_FACTOR = 0.126f // −18 dB

        // m-10: director window is the current sentence only (was 5). The
        // director still needs a non-empty window (directWindow requires it);
        // a 1-sentence window satisfies that and cannot telegraph unheard text.
        private const val DIRECTOR_WINDOW = 1
        /** m-11: local position deltas up to this size reuse the duration cache. */
        private const val WINDOW_JUMP = 256
        private const val REWIND_15_MS = 15_000L
        private const val DUCK_FOCUS_FACTOR = 0.251f // -12 dB
        private const val PLAYBACK_CHANNEL_ID = "storyweaver_playback"
        private const val NOTIFICATION_ID = 1001 // DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID
    }
}
