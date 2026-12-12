package com.sovereign.storyweaver.audio

import com.sovereign.storyweaver.domain.ReadingProgress

/**
 * Copy-B3 (clean-room from the Lectern narration pattern, proprietary —
 * IDEAS-ONLY, no Lectern code): listen-mode session — sleep timer with
 * an awake-bookmark.
 *
 * Rules, from the pattern description only:
 * - The timer fires only at sentence/chapter boundaries, never
 *   mid-sentence. Modes: stop now, after the sentence, after the
 *   chapter.
 * - When the timer fires, a bookmark is dropped where the reader was
 *   last awake: the last sentence fully heard before the stop. That
 *   bookmark is a [ReadingProgress] the service persists with the
 *   existing progress store, so resume lands exactly there.
 * - The timer itself (wall-clock) lives with the caller (Handler /
 *   coroutine delay); this class is the boundary decision logic, so it
 *   stays pure and JVM-testable with no clock dependency beyond the
 *   bookmark timestamp.
 *
 * Pure Kotlin, no Android dependency — JVM-testable.
 */
class ListenModeSession(private val bookId: String) {
    enum class SleepTimerMode { OFF, STOP_NOW, AFTER_SENTENCE, AFTER_CHAPTER }

    enum class State { IDLE, ARMED, PENDING_STOP, STOPPED }

    // The wall-clock coroutine, the playback coroutine and the UI/main
    // thread all touch this session, so the decision fields are volatile.
    @Volatile
    var state: State = State.IDLE
        private set

    @Volatile
    var mode: SleepTimerMode = SleepTimerMode.OFF
        private set

    /** Last sentence fully heard (the awake position). Null if none yet. */
    var lastCompletedSentenceId: String? = null
        private set
    var lastCompletedGlobalOrder: Int = -1
        private set
    var lastCompletedChapterIdx: Int = -1
        private set

    /** The awake-bookmark, set when the session stops on the timer. */
    @Volatile
    var awakeBookmark: ReadingProgress? = null
        private set

    /** Arms the timer. The caller starts its wall-clock countdown. */
    fun arm(mode: SleepTimerMode) {
        require(mode != SleepTimerMode.OFF) { "arm() needs a real timer mode" }
        this.mode = mode
        state = State.ARMED
        awakeBookmark = null
    }

    fun disarm() {
        mode = SleepTimerMode.OFF
        state = State.IDLE
        awakeBookmark = null
    }

    /** The engine finished a sentence: the reader was awake through it. */
    fun onSentenceDone(sentenceId: String, globalOrder: Int, chapterIdx: Int) {
        lastCompletedSentenceId = sentenceId
        lastCompletedGlobalOrder = globalOrder
        lastCompletedChapterIdx = chapterIdx
        if (state == State.PENDING_STOP && mode == SleepTimerMode.AFTER_SENTENCE) {
            stopNow()
        }
    }

    /** The engine finished a chapter. */
    fun onChapterDone(chapterIdx: Int) {
        if (state == State.PENDING_STOP && mode == SleepTimerMode.AFTER_CHAPTER) {
            stopNow()
        }
    }

    /**
     * The wall-clock timer fired. STOP_NOW stops immediately (bookmark =
     * last completed sentence); the boundary modes wait for their
     * boundary and stop there instead. Returns true when playback
     * should stop right now.
     */
    fun onTimerFired(): Boolean = when (mode) {
        SleepTimerMode.OFF -> false
        SleepTimerMode.STOP_NOW -> {
            stopNow()
            true
        }
        SleepTimerMode.AFTER_SENTENCE, SleepTimerMode.AFTER_CHAPTER -> {
            if (state == State.ARMED) state = State.PENDING_STOP
            false
        }
    }

    /** True once the session has stopped on the timer. */
    val stoppedOnTimer: Boolean get() = state == State.STOPPED

    private fun stopNow() {
        state = State.STOPPED
        mode = SleepTimerMode.OFF
        awakeBookmark = lastCompletedSentenceId?.let {
            ReadingProgress(
                bookId = bookId,
                currentGlobalOrder = lastCompletedGlobalOrder,
                currentSentenceId = it,
                playbackOffsetMs = 0L
            )
        }
    }

    companion object {
        /** Upper bound for the UI countdown (4 h). */
        const val MAX_SLEEP_MINUTES = 240

        /** Clamps a requested countdown to 1..[MAX_SLEEP_MINUTES]. */
        fun clampMinutes(minutes: Int): Int = minutes.coerceIn(1, MAX_SLEEP_MINUTES)

        /** Preference key marking a progress row as an awake-bookmark. */
        fun awakeBookmarkKey(bookId: String): String = "awake_bookmark_$bookId"
    }
}
