package com.sovereign.storyweaver.audio

import com.sovereign.storyweaver.domain.AudioMixerEngine
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/**
 * Copy-B3 (clean-room from the Lectern narration pattern, proprietary —
 * IDEAS-ONLY, no Lectern code): the listen-mode ambient bed on WO-004's
 * 3-bus mixer.
 *
 * The bed is bus 2 (ambience), routed through the existing
 * [AudioMixerEngine.setAmbienceBed] — this file adds no mixer, no
 * AudioTrack, and no new bus. Bed volume stays the user's ambience
 * slider; the sidechain ducking under voice is the mixer's own. New
 * tracks are procedural generators in the WO-004 style (seeded, so
 * they are deterministic); no audio files are bundled.
 *
 * Tracks: rain and fireplace reuse the WO-004 generators; forest and
 * brown noise are new here; NONE silences the bed via the `silence`
 * tag (a zero-rendering generator — the core always has a bed, so
 * "off" is a silent bed, not a missing one).
 *
 * Pure Kotlin except for the thin [AudioMixerEngine] seam — JVM-testable.
 */
enum class AmbientTrack { NONE, RAIN, FIREPLACE, FOREST, BROWN_NOISE }

object AmbientBedTracks {
    /** Mixer tag for [track], or `silence` for NONE. */
    fun mixerTag(track: AmbientTrack): String = when (track) {
        AmbientTrack.NONE -> "silence"
        AmbientTrack.RAIN -> "rain_on_window_night"
        AmbientTrack.FIREPLACE -> "cozy_hearth_fireplace"
        AmbientTrack.FOREST -> "forest_wind"
        AmbientTrack.BROWN_NOISE -> "brown_noise"
    }
}

/** `silence`: renders zeros — the bed-off state for the 3-bus mixer. */
class SilentBedGenerator : AmbienceGenerator {
    override fun renderInto(out: FloatArray, offset: Int, count: Int, startIndex: Long) {
        for (i in 0 until count) out[offset + i] = 0f
    }
}

/** `brown_noise`: leaky-integrator brown noise (seeded, deterministic). */
class BrownNoiseGenerator(seed: Long = 4404L) : AmbienceGenerator {
    private val random = Random(seed)
    private var last = 0f

    override fun renderInto(out: FloatArray, offset: Int, count: Int, startIndex: Long) {
        for (i in 0 until count) {
            val white = random.nextFloat() * 2f - 1f
            last = (last + 0.02f * white) * 0.998f
            out[offset + i] = (last * 3.5f).coerceIn(-1f, 1f)
        }
    }
}

/**
 * `forest_wind`: slow-modulated lowpassed wind plus sparse soft bird
 * chirps (short sine blips with a fast decay). StoryWeaver's own
 * design for the forest track — the reference app names the track
 * only; the synthesis here is original.
 */
class ForestWindGenerator(seed: Long = 5505L) : AmbienceGenerator {
    private val random = Random(seed)
    private var low = 0f
    private var chirpAmp = 0f
    private var chirpPhase = 0.0
    private var chirpFreqHz = 2800.0

    override fun renderInto(out: FloatArray, offset: Int, count: Int, startIndex: Long) {
        for (i in 0 until count) {
            val t = (startIndex + i).toDouble() / ThreeBusMixerCore.SAMPLE_RATE
            // Slow swell (0.05 Hz) over lowpassed noise = wind gusts.
            val gust = 0.7 + 0.3 * sin(2.0 * PI * 0.05 * t)
            val white = random.nextFloat() * 2f - 1f
            low += 0.08f * (white - low)
            var sample = (low * gust * 1.4f).toDouble()
            // Sparse chirp: ~1 every 2–4 s at 24 kHz.
            if (chirpAmp <= 0.001f && random.nextFloat() < 0.000012f) {
                chirpAmp = 0.25f + random.nextFloat() * 0.2f
                chirpPhase = 0.0
                chirpFreqHz = 2400.0 + random.nextDouble() * 900.0
            }
            if (chirpAmp > 0.001f) {
                chirpPhase += 2.0 * PI * chirpFreqHz / ThreeBusMixerCore.SAMPLE_RATE
                sample += chirpAmp * sin(chirpPhase)
                chirpAmp *= 0.9995f
            }
            out[offset + i] = sample.toFloat().coerceIn(-1f, 1f)
        }
    }
}

/**
 * Listen-mode bed control. One instance per playback service; the
 * track is the only state. Start/stop crossfade through the mixer
 * (3500 ms default, the mixer's own default).
 */
class AmbientBed(private val mixer: AudioMixerEngine) {

    var currentTrack: AmbientTrack = AmbientTrack.NONE
        private set

    /** Starts [track]. Returns false for NONE (use [stop] instead). */
    fun start(track: AmbientTrack, crossfadeMs: Int = 3500): Boolean {
        if (track == AmbientTrack.NONE) return false
        mixer.setAmbienceBed(AmbientBedTracks.mixerTag(track), crossfadeMs)
        currentTrack = track
        return true
    }

    /** Silences the bed (crossfades to the silent bed). */
    fun stop(crossfadeMs: Int = 3500) {
        mixer.setAmbienceBed(AmbientBedTracks.mixerTag(AmbientTrack.NONE), crossfadeMs)
        currentTrack = AmbientTrack.NONE
    }
}
