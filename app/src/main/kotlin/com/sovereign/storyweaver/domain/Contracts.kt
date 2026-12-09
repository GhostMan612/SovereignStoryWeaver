package com.sovereign.storyweaver.domain

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

sealed interface VoiceEvent {
    /**
     * Raw 16-bit PCM for one sentence (or one directed segment of it).
     * [sampleRateHz] / [channels] come from the producing speaker (TTS WAV
     * header, proxy stream metadata) — never assumed by the player.
     * [wordOffsetsMs] is empty when the producer has no word-level timing
     * (Android TTS `synthesizeToFile` gives none); empty means "no timing",
     * never a fabricated estimate.
     */
    data class PcmChunk(
        val sentenceId: String,
        val pcm: ByteArray,
        val wordOffsetsMs: IntArray,
        val sampleRateHz: Int,
        val channels: Int = 1
    ) : VoiceEvent
    data class SentenceDone(val sentenceId: String) : VoiceEvent
    data class Error(val retryable: Boolean, val code: String) : VoiceEvent
}

/**
 * m-03 mechanical half (single voice-resolution point): the one place that
 * names the narrator voice profile used for narration cues and QA replies.
 * Today this is the fixed WO-004 profile; speaker/style extraction and
 * cast resolution (G-06, Glenn's decision, still open) will resolve
 * through this point when they land — no call site names a profile
 * directly, and nothing here changes gating.
 */
const val NARRATOR_VOICE_PROFILE_ID = "narrator_warm_baritone"

interface NarrationEngine {
    val providerId: String

    /**
     * Sentences rendered ahead of playback. Metered cloud voices use 1
     * (WO-010 m-01: rapid skips must not burn paid TTS quota); local/free
     * engines keep 2.
     */
    val prefetchDepth: Int get() = 2
    fun synthesizeStream(cue: DirectedSentence): Flow<VoiceEvent>
    suspend fun cancelActive()
}

interface DirectorEngine {
    suspend fun directWindow(bookId: String, sentences: List<CanonicalSentence>): DirectorCue
}

interface AudioMixerEngine {
    val isPlaying: StateFlow<Boolean>
    val voiceRms: StateFlow<Float>
    fun setBusGains(voice: Float, ambience: Float, sfx: Float)
    fun setAmbienceBed(ambienceTag: String, crossfadeMs: Int = 3500)
    fun triggerSpotSfx(sfxTag: String, gainDb: Float = -6.0f)
    fun pauseAll(fadeMs: Int = 35)
}

interface BookImporter {
    suspend fun importFromUri(uriString: String): String // returns SHA-256 bookId
}

interface SpoilerSafeRagEngine {
    /**
     * HARD INVARIANT: Every returned RagChunkHit MUST satisfy hit.endOrder <= currentGlobalOrder.
     */
    suspend fun searchUpToCursor(
        bookId: String,
        query: String,
        currentGlobalOrder: Int,
        limit: Int = 6
    ): List<RagChunkHit>
}

interface VirtualRoomBridge {
    val isGodotActive: Boolean
    fun applyRoomPreset(preset: RoomPreset)
    fun updateVoiceAmplitude(rms: Float)
    fun setCompanionState(state: CompanionVisualState)
    fun pauseRendering()
    fun resumeRendering()
}

interface EntitlementProvider {
    val tier: StateFlow<EntitlementTier>
    val trialDaysRemaining: StateFlow<Int>
    suspend fun refreshEntitlement()
}
