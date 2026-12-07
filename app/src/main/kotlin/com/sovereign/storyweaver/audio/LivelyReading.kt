package com.sovereign.storyweaver.audio

/**
 * Copy-B3 (clean-room from the Lectern narration pattern, proprietary —
 * IDEAS-ONLY, no Lectern code): lively reading — dialogue voices and
 * narration styles.
 *
 * Rules, from the pattern description only:
 * - Styles set only speed + pauses. Four styles: Story / Brisk / Calm /
 *   Plain, each mapping to (speech rate, sentence pause, paragraph
 *   pause). Nothing else changes with the style.
 * - Dialogue voices are English-books-only and default OFF (dialogue
 *   went shrill in other languages in the reference app; StoryWeaver
 *   does not ship the experiment at all — it gates it to English).
 * - Pronunciation fixes are a user correction list applied to unlocked
 *   text only, after the spoiler gate: a fix only rewrites words that
 *   are already in the unlocked span, so it can never smuggle in text
 *   from beyond the cursor.
 * - Speaker attribution is a spoiler vector: a dialogue voice for a
 *   character not yet introduced leaks their existence. A dialogue
 *   voice is used only when the speaker's introduction position is at
 *   or before the reader's cursor; otherwise the narrator voice is
 *   used. Quote detection is sentence-level and English-only.
 *
 * Pure Kotlin, no Android dependency — JVM-testable. The GGUF director
 * (WO-005) is what supplies speaker attribution; this file only
 * consumes the introduction map and enforces the gate.
 */
object LivelyReading {

    /** Lively reading is off unless the user explicitly enables it. */
    const val DEFAULT_ENABLED: Boolean = false

    enum class ReadingStyle { STORY, BRISK, CALM, PLAIN }

    data class StyleTiming(
        val rate: Float,
        val sentencePauseMs: Int,
        val paragraphPauseMs: Int
    )

    object ReadingStyles {
        fun timing(style: ReadingStyle): StyleTiming = when (style) {
            ReadingStyle.STORY -> StyleTiming(rate = 1.0f, sentencePauseMs = 350, paragraphPauseMs = 700)
            ReadingStyle.BRISK -> StyleTiming(rate = 1.15f, sentencePauseMs = 180, paragraphPauseMs = 400)
            ReadingStyle.CALM -> StyleTiming(rate = 0.9f, sentencePauseMs = 500, paragraphPauseMs = 1000)
            ReadingStyle.PLAIN -> StyleTiming(rate = 1.0f, sentencePauseMs = 220, paragraphPauseMs = 450)
        }
    }

    /** One user pronunciation correction: whole-word replacement. */
    data class PronunciationFix(val pattern: String, val replacement: String)

    object PronunciationFixes {
        /**
         * Applies [fixes] in order, whole-word only (`\b` boundaries),
         * so "read" never rewrites the "read" inside "already". Runs on
         * unlocked text only — the caller must have gated the input.
         */
        fun apply(text: String, fixes: List<PronunciationFix>): String {
            var out = text
            for (fix in fixes) {
                if (fix.pattern.isBlank()) continue
                val regex = Regex("\\b${Regex.escape(fix.pattern)}\\b")
                out = regex.replace(out, fix.replacement)
            }
            return out
        }
    }

    /** A span of text: narration or quoted dialogue. */
    data class TextSpan(val text: String, val isDialogue: Boolean)

    object DialogueDetector {
        private val quoteChars = setOf('"', '“', '”')

        /**
         * Splits [text] into narration/dialogue spans on double-quote
         * pairs (ASCII and curly). English-only by contract — the caller
         * gates on [LanguageTags.isEnglish] and passes everything
         * through as one narration span otherwise.
         */
        fun splitDialogue(text: String): List<TextSpan> {
            val spans = ArrayList<TextSpan>()
            val current = StringBuilder()
            var inDialogue = false
            var i = 0
            while (i < text.length) {
                val c = text[i]
                if (c in quoteChars) {
                    // An opening quote starts dialogue; a closing quote
                    // ends it. A quote with a space before it opens; a
                    // quote with a space/punctuation after it closes.
                    val opens = !inDialogue &&
                        (i == 0 || text[i - 1].isWhitespace() || text[i - 1] in "([—–")
                    val closes = inDialogue &&
                        (i + 1 >= text.length || text[i + 1].isWhitespace() || text[i + 1] in ".,!?;:)]—–")
                    if (opens) {
                        if (current.isNotEmpty()) {
                            spans += TextSpan(current.toString(), isDialogue = false)
                            current.clear()
                        }
                        inDialogue = true
                    } else if (closes) {
                        if (current.isNotEmpty()) {
                            spans += TextSpan(current.toString(), isDialogue = true)
                            current.clear()
                        }
                        inDialogue = false
                    } else if (inDialogue) {
                        // Ambiguous quote inside dialogue: keep it as text.
                        current.append(c)
                    } else {
                        current.append(c)
                    }
                    i++
                    continue
                }
                current.append(c)
                i++
            }
            if (current.isNotEmpty()) spans += TextSpan(current.toString(), isDialogue = inDialogue)
            return spans
        }
    }

    object DialogueVoiceAssigner {
        /**
         * Picks the voice profile for a span.
         * - Returns [narratorVoiceProfileId] unless ALL of: lively
         *   reading is enabled, the book is English, the span is
         *   dialogue, and the speaker's introduction position
         *   (`introducedSpeakers[speakerKey]`) is at or before
         *   [cursorGlobalOrder].
         * - An unintroduced, unknown, or future speaker falls back to
         *   the narrator voice — a distinct voice for them would leak
         *   that the character exists and speaks.
         */
        fun assign(
            isDialogue: Boolean,
            speakerKey: String,
            introducedSpeakers: Map<String, Int>,
            cursorGlobalOrder: Int,
            livelyEnabled: Boolean,
            languageTag: String,
            narratorVoiceProfileId: String,
            dialogueVoiceProfileId: (String) -> String
        ): String {
            if (!livelyEnabled) return narratorVoiceProfileId
            if (!LanguageTags.isEnglish(languageTag)) return narratorVoiceProfileId
            if (!isDialogue) return narratorVoiceProfileId
            val introducedAt = introducedSpeakers[speakerKey] ?: return narratorVoiceProfileId
            if (introducedAt > cursorGlobalOrder) return narratorVoiceProfileId
            return dialogueVoiceProfileId(speakerKey)
        }
    }
}
