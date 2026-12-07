package com.sovereign.storyweaver.audio

import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** Stateful procedural ambience source rendering Float blocks at 24 kHz (WO-004). */
interface AmbienceGenerator {
    fun renderInto(out: FloatArray, offset: Int, count: Int, startIndex: Long)
}

/** White noise through a one-pole lowpass (stateful, seeded = deterministic). */
class LowpassNoise(private val seed: Long, private val alpha: Float = 0.3f) {
    private val random = Random(seed)
    private var state = 0f

    fun next(): Float {
        state += alpha * (random.nextFloat() * 2f - 1f - state)
        return state
    }

    fun renderInto(out: FloatArray, offset: Int, count: Int) {
        for (i in 0 until count) out[offset + i] = next()
    }
}

/** Kellett pink-noise filter over seeded white noise. */
class PinkNoise(seed: Long) {
    private val random = Random(seed)
    private var b0 = 0f; private var b1 = 0f; private var b2 = 0f
    private var b3 = 0f; private var b4 = 0f; private var b5 = 0f; private var b6 = 0f

    fun next(): Float {
        val white = random.nextFloat() * 2f - 1f
        b0 = 0.99886f * b0 + white * 0.0555179f
        b1 = 0.99332f * b1 + white * 0.0750759f
        b2 = 0.96900f * b2 + white * 0.1538520f
        b3 = 0.86650f * b3 + white * 0.3104856f
        b4 = 0.55000f * b4 + white * 0.5329522f
        b5 = -0.7616f * b5 - white * 0.0168980f
        val pink = b0 + b1 + b2 + b3 + b4 + b5 + b6 + white * 0.5362f
        b6 = white * 0.115926f
        return pink * 0.11f
    }

    fun renderInto(out: FloatArray, offset: Int, count: Int) {
        for (i in 0 until count) out[offset + i] = next()
    }
}

/** `cozy_hearth_fireplace`: warm pink-noise bed + sparse decaying crackle pops. */
class HearthCrackleGenerator(seed: Long = 1101L) : AmbienceGenerator {
    private val pink = PinkNoise(seed)
    private val random = Random(seed + 7)
    private var popAmp = 0f

    override fun renderInto(out: FloatArray, offset: Int, count: Int, startIndex: Long) {
        for (i in 0 until count) {
            if (random.nextFloat() < 0.0012f) popAmp = 0.5f + random.nextFloat() * 0.5f
            popAmp *= 0.94f
            val pop = if (popAmp > 0.001f) popAmp * (random.nextFloat() * 2f - 1f) else 0f
            out[offset + i] = pink.next() * 0.7f + pop
        }
    }
}

/** `rain_on_window_night`: twice-lowpassed noise body + light patter layer. */
class RainBedGenerator(seed: Long = 2202L) : AmbienceGenerator {
    private val body = LowpassNoise(seed, alpha = 0.16f)
    private val body2 = LowpassNoise(seed + 3, alpha = 0.22f)
    private val patter = LowpassNoise(seed + 5, alpha = 0.85f)

    override fun renderInto(out: FloatArray, offset: Int, count: Int, startIndex: Long) {
        for (i in 0 until count) {
            out[offset + i] = (body.next() + body2.next()) * 0.55f + patter.next() * 0.10f
        }
    }
}

/** `starship_bridge_hum`: low harmonic drone (55/110/165 Hz) with slow AM. */
class StarshipHumGenerator : AmbienceGenerator {
    override fun renderInto(out: FloatArray, offset: Int, count: Int, startIndex: Long) {
        for (i in 0 until count) {
            val t = (startIndex + i).toDouble() / ThreeBusMixerCore.SAMPLE_RATE
            val am = 0.85 + 0.15 * sin(2.0 * PI * 0.07 * t)
            val sample = sin(2.0 * PI * 55.0 * t) * 0.5 +
                sin(2.0 * PI * 110.0 * t + 0.4) * 0.28 +
                sin(2.0 * PI * 165.0 * t + 1.1) * 0.12
            out[offset + i] = (sample * am * 0.42).toFloat()
        }
    }
}

/** `quiet_library_roomtone`: very soft warm pink bed. */
class QuietRoomtoneGenerator(seed: Long = 3303L) : AmbienceGenerator {
    private val pink = PinkNoise(seed)
    override fun renderInto(out: FloatArray, offset: Int, count: Int, startIndex: Long) {
        for (i in 0 until count) out[offset + i] = pink.next() * 0.45f
    }
}

object AmbienceGenerators {
    val TAGS = listOf(
        "cozy_hearth_fireplace",
        "rain_on_window_night",
        "quiet_library_roomtone",
        "starship_bridge_hum"
    )

    fun forTag(tag: String): AmbienceGenerator = when (tag) {
        "rain_on_window_night" -> RainBedGenerator()
        "starship_bridge_hum" -> StarshipHumGenerator()
        "quiet_library_roomtone" -> QuietRoomtoneGenerator()
        // Copy-B3 (Lectern listen-mode bed): new procedural tracks.
        "forest_wind" -> ForestWindGenerator()
        "brown_noise" -> BrownNoiseGenerator()
        "silence" -> SilentBedGenerator()
        else -> HearthCrackleGenerator() // cozy_hearth_fireplace + unknown → hearth
    }
}
