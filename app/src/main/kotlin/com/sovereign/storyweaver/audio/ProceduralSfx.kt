package com.sovereign.storyweaver.audio

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Procedural spot-SFX fallbacks keyed to manifests/assets_manifest.json (WO-004).
 * Deterministic per tag (seeded), rendered at 24 kHz float.
 */
object ProceduralSfx {
    /** Manifest category per sfx tag (Night Mode clamp input). */
    val CATEGORIES: Map<String, String> = mapOf(
        "page_turn_soft" to "ui",
        "heavy_wood_door_creak" to "scene",
        "distant_thunder_roll" to SfxPolicy.STARTLE_CATEGORY
    )

    fun categoryFor(tag: String): String? = CATEGORIES[tag]

    fun forTag(tag: String): FloatArray = when (tag) {
        "heavy_wood_door_creak" -> creak()
        "distant_thunder_roll" -> thunder()
        "page_turn_soft" -> pageTurn()
        else -> chime() // e.g. soft chime UI cues
    }

    fun pageTurn(): FloatArray {
        val sr = ThreeBusMixerCore.SAMPLE_RATE
        val count = sr * 35 / 100
        val random = Random(4242)
        val out = FloatArray(count)
        var lp = 0f
        var prev = 0f
        for (i in 0 until count) {
            val t = i.toFloat() / count
            val env = sin(PI.toFloat() * t.coerceIn(0f, 1f))
            val white = random.nextFloat() * 2f - 1f
            lp += 0.35f * (white - lp)
            val hp = lp - prev
            prev = lp
            out[i] = hp * env * 0.9f
        }
        return out
    }

    fun chime(): FloatArray {
        val sr = ThreeBusMixerCore.SAMPLE_RATE
        val count = sr * 14 / 10
        val out = FloatArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / sr
            val env = exp(-3.0 * t)
            out[i] = (sin(2.0 * PI * 880.0 * t) * 0.30 + sin(2.0 * PI * 1320.0 * t) * 0.14).toFloat() * env.toFloat()
        }
        return out
    }

    fun creak(): FloatArray {
        val sr = ThreeBusMixerCore.SAMPLE_RATE
        val count = sr * 7 / 10
        val out = FloatArray(count)
        var phase = 0.0
        val random = Random(777)
        for (i in 0 until count) {
            val t = i.toDouble() / count
            val freq = 95.0 - 35.0 * t + sin(t * 40.0) * 6.0
            phase += 2.0 * PI * freq / sr
            val env = sin(PI * t).toFloat()
            val roughness = 0.8f + random.nextFloat() * 0.4f
            out[i] = (sin(phase) * 0.5 + sin(phase * 2.7) * 0.18).toFloat() * env * roughness * 0.7f
        }
        return out
    }

    fun thunder(): FloatArray {
        val sr = ThreeBusMixerCore.SAMPLE_RATE
        val count = sr * 25 / 10
        val random = Random(999)
        val out = FloatArray(count)
        var brown = 0f
        for (i in 0 until count) {
            val t = i.toDouble() / count
            brown += (random.nextFloat() * 2f - 1f) * 0.04f
            brown *= 0.995f
            val env = (sin(PI * t.coerceIn(0.0, 1.0)) * exp(-1.2 * t)).toFloat()
            out[i] = brown * env * 2.4f
        }
        return out
    }
}
