package com.sovereign.storyweaver.domain

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

sealed interface VoiceEvent {
    data class PcmChunk(val sentenceId: String, val pcm: ByteArray, val wordOffsetsMs: IntArray) : VoiceEvent
    data class SentenceDone(val sentenceId: String) : VoiceEvent
    data class Error(val retryable: Boolean, val code: String) : VoiceEvent
}

interface NarrationEngine {
    val providerId: String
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
