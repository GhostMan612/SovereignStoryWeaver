package com.sovereign.storyweaver.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.sovereign.storyweaver.domain.AudioMixerEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Android shell for WO-004's 3-bus mixer: owns the [AudioTrack] render loop
 * (24 kHz mono PCM16, USAGE_MEDIA / CONTENT_TYPE_SPEECH) and feeds blocks
 * from the pure [ThreeBusMixerCore]. All DSP math lives in the core.
 */
class ThreeBusAudioMixer(
    private val core: ThreeBusMixerCore = ThreeBusMixerCore()
) : AudioMixerEngine {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _isPlaying = MutableStateFlow(false)
    override val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _voiceRms = MutableStateFlow(0f)
    override val voiceRms: StateFlow<Float> = _voiceRms.asStateFlow()

    private var track: AudioTrack? = null
    private var renderJob: Job? = null

    @Volatile
    private var released = false

    val mixerCore: ThreeBusMixerCore get() = core

    fun ensureStarted() {
        if (track != null || released) return
        val minBuffer = AudioTrack.getMinBufferSize(
            ThreeBusMixerCore.SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(ThreeBusMixerCore.SAMPLE_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuffer * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        renderJob = scope.launch {
            while (isActive) {
                if (!_isPlaying.value) {
                    delay(10)
                    continue
                }
                val block = core.renderBlock()
                _voiceRms.value = core.voiceRms
                track?.write(block, 0, block.size)
            }
        }
    }

    override fun setBusGains(voice: Float, ambience: Float, sfx: Float) {
        core.setBusGains(voice, ambience, sfx)
    }

    override fun setAmbienceBed(ambienceTag: String, crossfadeMs: Int) {
        core.setAmbienceBed(ambienceTag, crossfadeMs)
    }

    override fun triggerSpotSfx(sfxTag: String, gainDb: Float) {
        core.triggerSfx(
            samples = ProceduralSfx.forTag(sfxTag),
            category = ProceduralSfx.categoryFor(sfxTag),
            gainDb = gainDb
        )
    }

    override fun pauseAll(fadeMs: Int) {
        core.setMasterFade(0f, fadeMs)
        scope.launch {
            delay(fadeMs.toLong() + 50)
            runCatching { track?.pause() }
            _isPlaying.value = false
        }
    }

    /** Resumes the render thread + track (paired with [pauseAll]). */
    fun resumePlayback() {
        if (released) return
        ensureStarted()
        core.setMasterFade(1f, 35)
        runCatching { track?.play() }
        _isPlaying.value = true
    }

    fun pushVoicePcm16(pcmBytes: ByteArray) {
        core.pushVoice(Pcm16.toFloatArray(pcmBytes))
    }

    fun clearVoiceQueue() {
        core.clearVoice()
    }

    fun setNightMode(enabled: Boolean) {
        core.setNightMode(enabled)
    }

    fun setFocusDuckFactor(factor: Float) {
        core.setFocusDuckFactor(factor)
    }

    fun setQaDuckFactor(factor: Float) {
        core.setQaDuckFactor(factor)
    }

    fun release() {
        released = true
        renderJob?.cancel()
        renderJob = null
        runCatching { track?.stop() }
        runCatching { track?.release() }
        track = null
        _isPlaying.value = false
        scope.cancel()
    }
}
