package com.sovereign.storyweaver.audio

/**
 * Copy-B1 (clean-room from the Librera TTS-to-file pattern, GPLv3 —
 * IDEAS-ONLY, no Librera code): sentence-boundary chunking of page text
 * under the TTS engine's input limit.
 *
 * Rules, derived from the pattern description only:
 * - A chunk never crosses a sentence boundary unless a single sentence is
 *   longer than [maxChars] on its own.
 * - An over-long sentence is first split at clause boundaries (`, ; :` and
 *   dashes); only as a last resort is it hard-split, at a space if one
 *   exists inside the limit, otherwise mid-word.
 * - Output chunks are trimmed and never empty; blank input yields no chunks.
 *
 * Pure Kotlin, no Android dependency — JVM-testable.
 */
object SentenceChunker {

    private val sentenceEnders = setOf('.', '!', '?', '…')

    /**
     * Splits [text] into chunks of at most [maxChars] characters.
     * [maxChars] must be positive; values below 32 are clamped to 32 so a
     * chunk can always hold a short sentence.
     */
    fun chunk(text: String, maxChars: Int): List<String> {
        val limit = maxChars.coerceAtLeast(32)
        val sentences = splitSentences(text)
        val out = ArrayList<String>()
        for (sentence in sentences) {
            if (sentence.length <= limit) {
                out += sentence
            } else {
                out += splitLongSentence(sentence, limit)
            }
        }
        return out
    }

    /** Splits [text] at sentence terminators (`. ! ? …`), keeping the terminator. */
    fun splitSentences(text: String): List<String> {
        val out = ArrayList<String>()
        var start = 0
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c in sentenceEnders) {
                // Consume a run of terminators plus closing quotes/brackets.
                var j = i + 1
                while (j < text.length && text[j] in sentenceEnders) j++
                while (j < text.length && text[j] in "\"'”’)]}") j++
                // A boundary needs whitespace (or end of text) after the closer.
                if (j >= text.length || text[j].isWhitespace()) {
                    val piece = text.substring(start, j).trim()
                    if (piece.isNotEmpty()) out += piece
                    start = j
                    i = j
                    continue
                }
            }
            i++
        }
        val tail = text.substring(start).trim()
        if (tail.isNotEmpty()) out += tail
        return out
    }

    private fun splitLongSentence(sentence: String, limit: Int): List<String> {
        // 1. Clause boundaries: ", ; :" and em/en dashes followed by space.
        val clauses = splitClauses(sentence)
        val out = ArrayList<String>()
        var current = StringBuilder()
        for (clause in clauses) {
            if (clause.length > limit) {
                if (current.isNotEmpty()) {
                    out += current.toString().trim()
                    current = StringBuilder()
                }
                out += hardSplit(clause, limit)
            } else if (current.isEmpty()) {
                current.append(clause)
            } else if (current.length + 1 + clause.length <= limit) {
                current.append(' ').append(clause)
            } else {
                out += current.toString().trim()
                current = StringBuilder(clause)
            }
        }
        if (current.isNotEmpty()) out += current.toString().trim()
        return out.filter { it.isNotEmpty() }
    }

    private fun splitClauses(sentence: String): List<String> {
        val out = ArrayList<String>()
        var start = 0
        var i = 0
        while (i < sentence.length) {
            val c = sentence[i]
            val isClauseBreak = (c == ',' || c == ';' || c == ':') ||
                ((c == '—' || c == '–') && i + 1 < sentence.length && sentence[i + 1] == ' ')
            if (isClauseBreak) {
                val end = if (c == '—' || c == '–') i + 1 else i + 1
                val piece = sentence.substring(start, end).trim()
                if (piece.isNotEmpty()) out += piece
                start = end
                // Skip the space after the break; the dash itself stays attached.
                while (start < sentence.length && sentence[start] == ' ') start++
                i = start
                continue
            }
            i++
        }
        val tail = sentence.substring(start).trim()
        if (tail.isNotEmpty()) out += tail
        return out.ifEmpty { listOf(sentence) }
    }

    private fun hardSplit(text: String, limit: Int): List<String> {
        val out = ArrayList<String>()
        var start = 0
        while (start < text.length) {
            val end = minOf(start + limit, text.length)
            if (end == text.length) {
                out += text.substring(start, end).trim()
                break
            }
            // Prefer a space inside the window so words stay whole.
            val space = text.lastIndexOf(' ', end - 1).let { if (it > start) it else -1 }
            val cut = if (space > start) space else end
            val piece = text.substring(start, cut).trim()
            if (piece.isNotEmpty()) out += piece
            start = if (space > start) space + 1 else end
        }
        return out.filter { it.isNotEmpty() }
    }
}
