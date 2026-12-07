package com.sovereign.storyweaver.comic

/**
 * Comic lettering normalization (WO-007 §1.2): de-hyphenates line breaks,
 * collapses whitespace, and converts ALL-CAPS lettering into natural
 * sentence case so TTS never spells words or shouts every line.
 */
object ComicTextNormalizer {

    fun normalize(raw: String): String {
        var text = raw
        // De-hyphenate: word split across lines "exam-\nple" / "exam- ple".
        text = text.replace(Regex("-\\s*\n\\s*"), "")
        text = text.replace(Regex("\\s+"), " ").trim()
        if (isAllCaps(text)) {
            text = sentenceCase(text.lowercase())
        }
        return text
    }

    /** ≥80% of letters uppercase → treat as shouted lettering. */
    fun isAllCaps(text: String): Boolean {
        val letters = text.filter { it.isLetter() }
        if (letters.isEmpty()) return false
        val upper = letters.count { it.isUpperCase() }
        return upper.toFloat() / letters.length >= 0.8f
    }

    private fun sentenceCase(text: String): String {
        if (text.isEmpty()) return text
        val result = StringBuilder()
        var capitalizeNext = true
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (capitalizeNext && ch.isLetter()) {
                result.append(ch.uppercaseChar())
                capitalizeNext = false
            } else {
                result.append(ch)
            }
            if (ch == '.' || ch == '!' || ch == '?') {
                capitalizeNext = true
            }
            i++
        }
        var out = result.toString()
        // Standalone pronoun "i" stays capitalized.
        out = out.replace(Regex("\\bi\\b")) { "I" }
        return out
    }
}

/**
 * Visual SFX classification (WO-007 §1.2): large lettered sound effects in
 * bubbles/artwork become Bus 3 spot cues instead of narrator speech.
 * Classification runs on the RAW OCR text (before sentence-casing).
 */
object VisualSfxClassifier {
    private val THUNDER = setOf("BOOM", "CRACK", "THUNDER", "KRAKOOM", "KABOOM", "BANG")
    private val CREAK = setOf("CREAK", "SCREECH", "GROAN", "Creak")
    private val WHOOSH = setOf("WHOOSH", "SWISH", "FWOOSH", "WHAM")

    fun classify(rawOcrText: String): String? {
        val words = Regex("[A-Za-z]{3,}").findAll(rawOcrText).map { it.value.uppercase() }.toList()
        for (word in words) {
            when (word) {
                in THUNDER -> return "distant_thunder_roll"
                in CREAK -> return "heavy_wood_door_creak"
                in WHOOSH -> return "page_turn_soft"
            }
        }
        return null
    }
}
