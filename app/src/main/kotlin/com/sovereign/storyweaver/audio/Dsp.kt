package com.sovereign.storyweaver.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** Sample-accurate PCM16 LE conversion + linear resampling (pure, WO-004). */
object Pcm16 {
    fun toFloatArray(bytes: ByteArray): FloatArray {
        val count = bytes.size / 2
        val out = FloatArray(count)
        for (i in 0 until count) {
            val lo = bytes[i * 2].toInt() and 0xFF
            val hi = bytes[i * 2 + 1].toInt()
            out[i] = ((hi shl 8) or lo) / 32768f
        }
        return out
    }

    fun toBytes(samples: FloatArray): ByteArray {
        val out = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val clamped = samples[i].coerceIn(-1f, 1f)
            val value = kotlin.math.round(clamped * 32767f).toInt().coerceIn(-32768, 32767)
            out[i * 2] = (value and 0xFF).toByte()
            out[i * 2 + 1] = ((value shr 8) and 0xFF).toByte()
        }
        return out
    }

    fun resampleLinear(input: FloatArray, inRate: Int, outRate: Int): FloatArray {
        if (inRate == outRate || input.isEmpty()) return input
        val outCount = (input.size.toLong() * outRate / inRate).toInt().coerceAtLeast(1)
        val out = FloatArray(outCount)
        val step = inRate.toDouble() / outRate
        for (i in 0 until outCount) {
            val pos = i * step
            val idx = pos.toInt()
            val frac = (pos - idx).toFloat()
            val a = input[idx]
            val b = input[minOf(idx + 1, input.lastIndex)]
            out[i] = a + (b - a) * frac
        }
        return out
    }

    fun durationMs(sampleCount: Int, sampleRate: Int): Long =
        if (sampleRate <= 0) 0 else sampleCount * 1000L / sampleRate

    /**
     * RMS amplitude 0..1 of 16-bit little-endian [pcm] (0 for empty input).
     * Moved here from the superseded PcmAudioPlayer (WO-008 dead-code pass):
     * the 3-bus mixer plays audio, this is the pure room-bridge amplitude math.
     */
    fun computeRms(pcm: ByteArray): Float {
        if (pcm.size < 2) return 0f
        var sumSquares = 0.0
        var samples = 0
        var i = 0
        while (i + 1 < pcm.size) {
            val sample = (pcm[i].toInt() and 0xFF) or (pcm[i + 1].toInt() shl 8)
            val normalized = sample / 32768.0
            sumSquares += normalized * normalized
            samples++
            i += 2
        }
        if (samples == 0) return 0f
        return sqrt(sumSquares / samples).toFloat().coerceIn(0f, 1f)
    }
}

/**
 * Soft-clip master limiter: identity below the knee, exponential approach to
 * the −1.0 dBFS ceiling (0.891 linear) above it — output never exceeds ceiling.
 */
object Limiter {
    const val CEILING = 0.891f // 10^(-1/20)
    private const val KNEE = CEILING * 0.8f

    fun apply(x: Float): Float {
        val ax = kotlin.math.abs(x)
        if (ax <= KNEE) return x
        val sign = if (x < 0) -1f else 1f
        val over = ax - KNEE
        val span = CEILING - KNEE
        return sign * (KNEE + span * (1f - exp(-over / span)))
    }
}

/** Equal-power crossfade gains: gA² + gB² = 1 for all t in [0,1]. */
object EqualPowerCrossfade {
    fun gainA(t01: Float): Float = cos(t01.coerceIn(0f, 1f) * (PI.toFloat() / 2f))
    fun gainB(t01: Float): Float = sin(t01.coerceIn(0f, 1f) * (PI.toFloat() / 2f))
}

/**
 * Post-pause context rewind (WO-004 §1.4): after any pause longer than 10 s,
 * resume 1.5 s BEFORE the paused position (clamped at 0). Pure math.
 */
object ResumeRewind {
    const val LONG_PAUSE_THRESHOLD_MS = 10_000L
    const val REWIND_MS = 1_500L

    fun resumePositionMs(positionMs: Long, pausedForMs: Long): Long =
        if (pausedForMs > LONG_PAUSE_THRESHOLD_MS) {
            maxOf(0L, positionMs - REWIND_MS)
        } else {
            positionMs
        }
}

/** Night Mode clamp (WO-004 §1.1 bus 3): startle-class SFX suppressed at night. */
object SfxPolicy {
    const val STARTLE_CATEGORY = "startle_clamped_in_night_mode"

    fun shouldPlay(category: String?, nightMode: Boolean): Boolean =
        !(nightMode && category == STARTLE_CATEGORY)
}
