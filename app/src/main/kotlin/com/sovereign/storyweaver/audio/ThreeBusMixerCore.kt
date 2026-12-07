package com.sovereign.storyweaver.audio

import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure 3-bus mixing core (WO-004 §1.1): voice (master) + ambience bed with
 * sidechain ducking + spot SFX, all through a soft-clip master limiter.
 * No Android dependencies — the AudioTrack shell feeds it and renders blocks.
 * All entry points are synchronized; rendering happens on one audio thread.
 */
class ThreeBusMixerCore {

    companion object {
        const val SAMPLE_RATE = 24_000
        const val BLOCK_SAMPLES = 480 // 20 ms at 24 kHz
        const val BLOCK_MS = 20
        const val DUCK_IDLE = 1.0f
        const val DUCK_ACTIVE = 0.32f
        const val DUCK_ATTACK_MS = 40f
        const val DUCK_RELEASE_MS = 450f
        private const val DUCK_THRESHOLD = 0.03f
        private const val RMS_SMOOTH_MS = 120f

        fun dbToLinear(db: Float): Float = 10f.pow(db / 20f)
    }

    @Volatile
    var voiceGain: Float = 1.0f
        private set

    @Volatile
    var ambienceGain: Float = 0.8f
        private set

    @Volatile
    var sfxGain: Float = 1.0f
        private set

    @Volatile
    var focusDuckFactor: Float = 1.0f
        private set

    @Volatile
    var nightMode: Boolean = false
        private set

    /** Q&A turn duck (WO-006): −18 dB on the ambience bed while listening/thinking/speaking. */
    @Volatile
    var qaDuckFactor: Float = 1.0f
        private set

    /** Smoothed voice RMS 0..1, updated per rendered block. */
    @Volatile
    var voiceRms: Float = 0f
        private set

    /** Current ducking gain applied to the ambience bus (1 idle → 0.32 active). */
    @Volatile
    var duckGain: Float = DUCK_IDLE
        private set

    private data class SfxItem(val samples: FloatArray, val gain: Float)

    private val voiceQueue = ArrayDeque<FloatArray>()
    private var voiceOffset = 0
    private val sfxQueue = ArrayDeque<SfxItem>()
    private var sfxOffset = 0

    private var currentTag: String = "cozy_hearth_fireplace"
    private var currentAmb: AmbienceGenerator? = AmbienceGenerators.forTag(currentTag)
    private var fadeFrom: AmbienceGenerator? = null
    private var fadeTotalMs = 3500
    private var fadePosMs = 0
    private var ambIndex = 0L
    private var fadeAmbIndex = 0L

    private var smoothedRms = 0f
    private var masterGain = 1f
    private var masterFrom = 1f
    private var masterTarget = 1f
    private var masterFadeMs = 1
    private var masterElapsedMs = 0

    private val voiceBuf = FloatArray(BLOCK_SAMPLES)
    private val ambBuf = FloatArray(BLOCK_SAMPLES)
    private val ambFadeBuf = FloatArray(BLOCK_SAMPLES)
    private val sfxBuf = FloatArray(BLOCK_SAMPLES)

    @Synchronized
    fun setBusGains(voice: Float, ambience: Float, sfx: Float) {
        voiceGain = voice.coerceIn(0f, 1.5f)
        ambienceGain = ambience.coerceIn(0f, 1.5f)
        sfxGain = sfx.coerceIn(0f, 1.5f)
    }

    @Synchronized
    fun setFocusDuckFactor(factor: Float) {
        focusDuckFactor = factor.coerceIn(0f, 1f)
    }

    @Synchronized
    fun setNightMode(enabled: Boolean) {
        nightMode = enabled
    }

    @Synchronized
    fun setQaDuckFactor(factor: Float) {
        qaDuckFactor = factor.coerceIn(0f, 1f)
    }

    @Synchronized
    fun setAmbienceBed(tag: String, crossfadeMs: Int = 3500) {
        if (tag == currentTag && fadeFrom == null) return
        val previous = currentAmb
        fadeFrom = if (crossfadeMs > 0) previous else null
        currentAmb = AmbienceGenerators.forTag(tag)
        currentTag = tag
        fadePosMs = 0
        fadeTotalMs = crossfadeMs.coerceAtLeast(1)
        fadeAmbIndex = ambIndex
    }

    @Synchronized
    fun pushVoice(samples: FloatArray) {
        if (samples.isNotEmpty()) voiceQueue.addLast(samples)
    }

    /** Seek flush: drop all queued voice audio immediately (zero double-voice). */
    @Synchronized
    fun clearVoice() {
        voiceQueue.clear()
        voiceOffset = 0
    }

    /** Queues a one-shot SFX; startle-class cues are dropped in Night Mode. */
    @Synchronized
    fun triggerSfx(samples: FloatArray, category: String?, gainDb: Float) {
        if (!SfxPolicy.shouldPlay(category, nightMode)) return
        if (samples.isEmpty()) return
        sfxQueue.addLast(SfxItem(samples, dbToLinear(gainDb)))
    }

    /** Master fade (pause fades): ramps master gain to [target] over [fadeMs]. */
    @Synchronized
    fun setMasterFade(target: Float, fadeMs: Int) {
        masterFrom = masterGain
        masterTarget = target.coerceIn(0f, 1f)
        masterFadeMs = fadeMs.coerceAtLeast(1)
        masterElapsedMs = 0
    }

    @Synchronized
    fun renderBlock(): ShortArray {
        pullVoice()
        updateDuckingAndRms()
        renderAmbience()
        pullSfx()
        updateMasterGain()

        val out = ShortArray(BLOCK_SAMPLES)
        val ambGain = ambienceGain * duckGain * focusDuckFactor * qaDuckFactor
        for (i in 0 until BLOCK_SAMPLES) {
            val mixed = (voiceBuf[i] * voiceGain +
                ambBuf[i] * ambGain +
                sfxBuf[i] * sfxGain) * masterGain
            val limited = Limiter.apply(mixed)
            out[i] = (limited * 32767f).roundToInt().coerceIn(-32768, 32767).toShort()
        }
        return out
    }

    private fun pullVoice() {
        voiceBuf.fill(0f)
        var filled = 0
        while (filled < BLOCK_SAMPLES && voiceQueue.isNotEmpty()) {
            val head = voiceQueue.first()
            val take = minOf(BLOCK_SAMPLES - filled, head.size - voiceOffset)
            head.copyInto(voiceBuf, filled, voiceOffset, voiceOffset + take)
            filled += take
            voiceOffset += take
            if (voiceOffset >= head.size) {
                voiceQueue.removeFirst()
                voiceOffset = 0
            }
        }
    }

    private fun pullSfx() {
        sfxBuf.fill(0f)
        var filled = 0
        while (filled < BLOCK_SAMPLES && sfxQueue.isNotEmpty()) {
            val head = sfxQueue.first()
            val take = minOf(BLOCK_SAMPLES - filled, head.samples.size - sfxOffset)
            for (i in 0 until take) {
                sfxBuf[filled + i] = head.samples[sfxOffset + i] * head.gain
            }
            filled += take
            sfxOffset += take
            if (sfxOffset >= head.samples.size) {
                sfxQueue.removeFirst()
                sfxOffset = 0
            }
        }
    }

    private fun updateDuckingAndRms() {
        var sumSq = 0.0
        for (sample in voiceBuf) sumSq += (sample * sample).toDouble()
        val blockRms = sqrt(sumSq / BLOCK_SAMPLES).toFloat()
        val rmsCoef = 1f - kotlin.math.exp(-BLOCK_MS / RMS_SMOOTH_MS)
        smoothedRms += (blockRms - smoothedRms) * rmsCoef
        voiceRms = smoothedRms.coerceIn(0f, 1f)

        val target = if (smoothedRms > DUCK_THRESHOLD) DUCK_ACTIVE else DUCK_IDLE
        val timeConstant = if (target < duckGain) DUCK_ATTACK_MS else DUCK_RELEASE_MS
        val coef = 1f - kotlin.math.exp(-BLOCK_MS / timeConstant)
        duckGain += (target - duckGain) * coef
    }

    private fun renderAmbience() {
        val current = currentAmb
        if (current == null) {
            ambBuf.fill(0f)
            return
        }
        current.renderInto(ambBuf, 0, BLOCK_SAMPLES, ambIndex)
        ambIndex += BLOCK_SAMPLES

        val fading = fadeFrom
        if (fading != null) {
            fading.renderInto(ambFadeBuf, 0, BLOCK_SAMPLES, fadeAmbIndex)
            fadeAmbIndex += BLOCK_SAMPLES
            fadePosMs += BLOCK_MS
            val t = (fadePosMs.toFloat() / fadeTotalMs).coerceIn(0f, 1f)
            val gainNew = EqualPowerCrossfade.gainB(t)
            val gainOld = EqualPowerCrossfade.gainA(t)
            for (i in 0 until BLOCK_SAMPLES) {
                ambBuf[i] = ambBuf[i] * gainNew + ambFadeBuf[i] * gainOld
            }
            if (t >= 1f) fadeFrom = null
        }
    }

    private fun updateMasterGain() {
        if (masterGain == masterTarget && masterElapsedMs >= masterFadeMs) return
        masterElapsedMs += BLOCK_MS
        val t = (masterElapsedMs.toFloat() / masterFadeMs).coerceIn(0f, 1f)
        masterGain = masterFrom + (masterTarget - masterFrom) * t
    }
}
