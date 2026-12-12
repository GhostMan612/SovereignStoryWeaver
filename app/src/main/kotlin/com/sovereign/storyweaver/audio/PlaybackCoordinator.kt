package com.sovereign.storyweaver.audio

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.sovereign.storyweaver.domain.CompanionVisualState
import com.sovereign.storyweaver.domain.RoomPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Persisted mixer preferences (WO-004 §1.5), mirrored into service via coordinator flows. */
data class MixerGains(
    val voice: Float = 1.0f,
    val ambience: Float = 0.8f,
    val sfx: Float = 1.0f
)

/**
 * In-process bridge between the UI and [StoryPlaybackService] (WO-004):
 * UI state the service publishes (playing/highlight/RMS/room/companion) and
 * intent commands the UI sends. The service is the single owner of audio.
 */
object PlaybackCoordinator {

    data class UiState(
        val isPlaying: Boolean = false,
        val bookId: String? = null,
        val currentOrder: Int = -1,
        val currentSentenceId: String? = null
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val _voiceRms = MutableStateFlow(0f)
    val voiceRms: StateFlow<Float> = _voiceRms.asStateFlow()

    private val _companionState = MutableStateFlow(CompanionVisualState.IDLE)
    val companionState: StateFlow<CompanionVisualState> = _companionState.asStateFlow()

    private val _roomPreset = MutableStateFlow<RoomPreset?>(null)
    val roomPreset: StateFlow<RoomPreset?> = _roomPreset.asStateFlow()

    private val _gains = MutableStateFlow(MixerGains())
    val gains: StateFlow<MixerGains> = _gains.asStateFlow()

    private val _voiceOnly = MutableStateFlow(false)
    val voiceOnly: StateFlow<Boolean> = _voiceOnly.asStateFlow()

    private val _nightMode = MutableStateFlow(false)
    val nightMode: StateFlow<Boolean> = _nightMode.asStateFlow()

    private val _sleepTimer = MutableStateFlow<String?>(null)

    /** Human-readable sleep-timer state (null = off), published by the service. */
    val sleepTimer: StateFlow<String?> = _sleepTimer.asStateFlow()

    fun publishState(newState: UiState) {
        _state.value = newState
    }

    fun publishVoiceRms(rms: Float) {
        _voiceRms.value = rms
    }

    fun publishCompanion(state: CompanionVisualState) {
        _companionState.value = state
    }

    fun publishRoomPreset(preset: RoomPreset) {
        _roomPreset.value = preset
    }

    fun setGains(gains: MixerGains) {
        _gains.value = gains
    }

    fun setVoiceOnly(enabled: Boolean) {
        _voiceOnly.value = enabled
    }

    fun setNightMode(enabled: Boolean) {
        _nightMode.value = enabled
    }

    fun publishSleepTimer(label: String?) {
        _sleepTimer.value = label
    }

    /** Sleep timer: minutes <= 0 cancels; otherwise stops at the next sentence boundary. */
    fun setSleepTimer(context: Context, minutes: Int) = send(
        context,
        StoryPlaybackService.ACTION_SLEEP_TIMER,
        extras = {
            putExtra(StoryPlaybackService.EXTRA_SLEEP_MINUTES, minutes)
            putExtra(
                StoryPlaybackService.EXTRA_SLEEP_MODE,
                if (minutes <= 0) "OFF" else "AFTER_SENTENCE"
            )
        }
    )

    // --- Commands (intents to StoryPlaybackService) ---

    fun playPause(context: Context) = send(context, StoryPlaybackService.ACTION_PLAY_PAUSE)

    fun loadAndPlay(context: Context, bookId: String, startOrder: Int) = send(
        context,
        StoryPlaybackService.ACTION_LOAD_BOOK,
        foreground = true,
        extras = {
            putExtra(StoryPlaybackService.EXTRA_BOOK_ID, bookId)
            putExtra(StoryPlaybackService.EXTRA_START_ORDER, startOrder)
        }
    )

    fun seekToOrder(context: Context, order: Int) = send(
        context,
        StoryPlaybackService.ACTION_SEEK_ORDER,
        extras = { putExtra(StoryPlaybackService.EXTRA_START_ORDER, order) }
    )

    fun nextSentence(context: Context) = send(context, StoryPlaybackService.ACTION_NEXT)

    fun previousSentence(context: Context) = send(context, StoryPlaybackService.ACTION_PREV)

    fun rewind15(context: Context) = send(context, StoryPlaybackService.ACTION_REWIND_15)

    fun pause(context: Context) = send(context, StoryPlaybackService.ACTION_PAUSE)

    fun resume(context: Context) = send(context, StoryPlaybackService.ACTION_RESUME)

    /** WO-006 Q&A: duck ambience −18 dB + pause narration (service-side). */
    fun qaBegin(context: Context) = send(context, StoryPlaybackService.ACTION_QA_BEGIN)

    fun qaEnd(context: Context) = send(context, StoryPlaybackService.ACTION_QA_END)

    fun speakText(context: Context, text: String, resumeAfter: Boolean) = send(
        context,
        StoryPlaybackService.ACTION_SPEAK_TEXT,
        extras = {
            putExtra(StoryPlaybackService.EXTRA_TEXT, text)
            putExtra(StoryPlaybackService.EXTRA_RESUME_AFTER, resumeAfter)
        }
    )

    private fun send(
        context: Context,
        action: String,
        foreground: Boolean = false,
        extras: (Intent.() -> Unit)? = null
    ) {
        val intent = Intent(context, StoryPlaybackService::class.java).apply {
            this.action = action
            // m-02: prove this intent came from our process — the service
            // rejects custom actions without a matching token.
            putExtra(StoryPlaybackService.EXTRA_AUTH_TOKEN, ServiceAuthToken.token)
            extras?.invoke(this)
        }
        if (foreground) {
            ContextCompat.startForegroundService(context, intent)
        } else {
            runCatching { context.startService(intent) }
                .onFailure { ContextCompat.startForegroundService(context, intent) }
        }
    }
}
