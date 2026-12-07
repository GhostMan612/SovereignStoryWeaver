package com.sovereign.storyweaver.audio

import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import java.io.File
import java.util.Locale

/**
 * Copy-B3 (clean-room from the Lectern narration pattern, proprietary —
 * IDEAS-ONLY, no Lectern code): per-language voice binding with Auto
 * selection backed by an on-device speed benchmark.
 *
 * Rules, from the pattern description only:
 * - A voice belongs to a *language*, not to a book. Each language has
 *   either an explicit voice or AUTO.
 * - AUTO picks the most natural *downloaded* voice the phone can
 *   sustain, measured by a local throughput test: a voice whose
 *   measured synthesis rate is below the playback rate is rejected (or
 *   warned about — here, rejected for AUTO, since a stuttering narrator
 *   is worse than the system voice).
 * - Manual pick overrides per language; a missing/uninstalled explicit
 *   voice falls back to AUTO, then to the system default voice.
 * - The book's language comes from EPUB metadata, with a per-book
 *   override (detection is unreliable for some languages, so the user
 *   can correct it).
 *
 * Voice packs are ONNX, not GGUF: they are never stored in
 * `Documents/.Sovereign_GGUFs` and no pack is bundled. The download
 * manager is out of scope for this PR (follow-up).
 *
 * The selection math is pure Kotlin — JVM-testable. The benchmark
 * runner is a thin Android shell over [TextToSpeech].
 */
data class VoiceInfo(
    val id: String,
    /** BCP-47 tag, e.g. `en-US`. */
    val languageTag: String,
    val displayName: String,
    /** Installed on-device (downloaded pack or built-in voice data). */
    val isDownloaded: Boolean,
    /** Higher = more natural. Assigned at inventory time by the shell. */
    val naturalnessRank: Int,
    /** Chars/second from the last benchmark run, or null if unmeasured. */
    val measuredCharsPerSec: Float? = null
)

sealed interface VoiceChoice {
    object Auto : VoiceChoice
    data class Explicit(val voiceId: String) : VoiceChoice
}

data class VoiceSelection(
    /** Voice ID to use, or null for "system default voice". */
    val voiceId: String?,
    val reason: String
)

class VoiceInventory(val voices: List<VoiceInfo>) {
    /**
     * Voices for [languageTag]: exact BCP-47 match first, then any voice
     * sharing the primary subtag (`en-US` → `en`), so a book tagged
     * `en-GB` can still use an `en-US` voice.
     */
    fun voicesFor(languageTag: String): List<VoiceInfo> {
        val exact = voices.filter { it.languageTag.equals(languageTag, ignoreCase = true) }
        if (exact.isNotEmpty()) return exact
        val primary = languageTag.substringBefore('-')
        return voices.filter { it.languageTag.substringBefore('-').equals(primary, ignoreCase = true) }
    }
}

object VoiceSelector {

    /**
     * Selects the voice for [languageTag].
     * - Explicit: the named voice if it exists and is downloaded;
     *   otherwise falls through to AUTO.
     * - AUTO: the most natural downloaded voice whose measured
     *   throughput sustains [requiredCharsPerSec]. Unmeasured voices
     *   are never auto-picked — an unknown throughput is not a
     *   sustainable one; they become eligible only after a benchmark
     *   run, or via an explicit pick. Measured-slow voices are
     *   rejected outright.
     * - Nothing usable: null (system default voice) with the reason.
     */
    fun select(
        languageTag: String,
        choice: VoiceChoice,
        inventory: VoiceInventory,
        requiredCharsPerSec: Float
    ): VoiceSelection {
        val candidates = inventory.voicesFor(languageTag).filter { it.isDownloaded }
        if (choice is VoiceChoice.Explicit) {
            val explicit = candidates.firstOrNull { it.id == choice.voiceId }
            if (explicit != null) {
                return VoiceSelection(explicit.id, "explicit voice ${explicit.displayName}")
            }
        }
        val sustainable = candidates.filter { voice ->
            voice.measuredCharsPerSec?.let { VoiceBenchmark.isSustainable(it, requiredCharsPerSec) } ?: false
        }
        // Most natural first.
        val best = sustainable.sortedByDescending { it.naturalnessRank }.firstOrNull()
        if (best != null) {
            return VoiceSelection(best.id, "auto: most natural benchmarked voice (${best.displayName})")
        }
        return if (candidates.isEmpty()) {
            VoiceSelection(null, "no downloaded voice for $languageTag; system default")
        } else {
            VoiceSelection(null, "all downloaded voices for $languageTag are slower than playback; system default")
        }
    }
}

object VoiceBenchmark {
    /** Average English speech is ~800–900 chars/min at 1.0x rate. */
    const val BASE_CHARS_PER_SEC: Float = 15f

    /** Playback-rate-scaled throughput a voice must sustain. */
    fun requiredCharsPerSec(speechRate: Float): Float =
        BASE_CHARS_PER_SEC * speechRate.coerceIn(0.5f, 2f)

    fun isSustainable(measuredCharsPerSec: Float, requiredCharsPerSec: Float): Boolean =
        measuredCharsPerSec >= requiredCharsPerSec

    /** Throughput of a probe run: chars synthesized per wall-clock second. */
    fun throughputCharsPerSec(charsSynthesized: Int, elapsedMs: Long): Float {
        if (charsSynthesized <= 0 || elapsedMs <= 0) return 0f
        return charsSynthesized * 1000f / elapsedMs
    }
}

/**
 * Runs the on-device throughput probe for one voice: synthesizes
 * [probeText] to a temp file with that voice selected and times it.
 * Returns null when the run fails. The caller stores the result back
 * into the inventory's [VoiceInfo.measuredCharsPerSec].
 */
class VoiceBenchmarkRunner(private val tts: TextToSpeech, private val tempDir: File) {
    fun measure(voice: Voice, probeText: String): Float? {
        tempDir.mkdirs()
        val outFile = File(tempDir, "voice-bench-${voice.name.hashCode()}.wav")
        return try {
            tts.voice = voice
            val startedMs = System.currentTimeMillis()
            val result = tts.synthesizeToFile(probeText, null, outFile, "sw-voice-bench")
            if (result != TextToSpeech.SUCCESS) return null
            // The call returns after synthesis completes for file output.
            val elapsedMs = System.currentTimeMillis() - startedMs
            VoiceBenchmark.throughputCharsPerSec(probeText.length, elapsedMs)
        } catch (e: Exception) {
            null
        } finally {
            runCatching { outFile.delete() }
        }
    }
}

/** Minimal preference seam so voice choices stay JVM-testable. */
interface PreferenceStore {
    fun get(key: String): String?
    fun set(key: String, value: String)
}

/**
 * Persists per-language voice choices and per-book language overrides
 * as plain preferences (`AUTO` or a voice ID; overrides are BCP-47
 * tags). The service wires this to `UserStateDatabase` preferences.
 */
class VoiceChoiceStore(private val prefs: PreferenceStore) {

    fun voiceChoice(languageTag: String): VoiceChoice {
        val raw = prefs.get(keyFor(languageTag)) ?: return VoiceChoice.Auto
        return if (raw == AUTO_VALUE) VoiceChoice.Auto else VoiceChoice.Explicit(raw)
    }

    fun setVoiceChoice(languageTag: String, choice: VoiceChoice) {
        prefs.set(
            keyFor(languageTag),
            when (choice) {
                is VoiceChoice.Auto -> AUTO_VALUE
                is VoiceChoice.Explicit -> choice.voiceId
            }
        )
    }

    fun bookLanguageOverride(bookId: String): String? = prefs.get(overrideKeyFor(bookId))

    fun setBookLanguageOverride(bookId: String, languageTag: String) {
        prefs.set(overrideKeyFor(bookId), languageTag)
    }

    fun clearBookLanguageOverride(bookId: String) {
        prefs.set(overrideKeyFor(bookId), "")
    }

    companion object {
        const val AUTO_VALUE: String = "AUTO"
        fun keyFor(languageTag: String): String = "voice_choice_$languageTag"
        fun overrideKeyFor(bookId: String): String = "book_language_override_$bookId"
    }
}

/** Locale helpers for BCP-47 tags (no Android dependency). */
object LanguageTags {
    fun primarySubtag(tag: String): String = tag.substringBefore('-').lowercase(Locale.ROOT)

    /** English (any region) — the only language lively reading supports. */
    fun isEnglish(tag: String): Boolean = primarySubtag(tag) == "en"
}
