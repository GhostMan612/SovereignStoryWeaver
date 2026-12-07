package com.sovereign.storyweaver.audio

/**
 * Copy-B2 (clean-room from the Librera read-along pattern, GPLv3 —
 * IDEAS-ONLY, no Librera code): sentence-highlight rect recovery by
 * backward prefix matching over laid-out words.
 *
 * The engine never reports word positions, so the highlight is recovered
 * from the layout: the sentence's first [PREFIX_CHARS] characters are
 * matched against the laid-out words by scanning *backward* from the
 * expected position — backward, so a repeated word ("the") resolves to
 * its nearest preceding occurrence, not the first in the book. Once the
 * prefix anchors, the match extends forward word by word; the matched
 * words are merged into per-line rects.
 *
 * No match → null, never a guessed rect: a missing highlight is better
 * than a wrong one. Coordinates are unit-agnostic (whatever the layout
 * layer uses); this file only groups words into runs.
 *
 * Pure Kotlin, no Android dependency — JVM-testable. The Compose
 * rendering of the returned runs is laptop/CI-only.
 */
object ReadAlongHighlighter {

    /** Characters of sentence prefix used for the backward anchor search. */
    const val PREFIX_CHARS: Int = 24

    /** One laid-out word with its box in layout coordinates. */
    data class WordBox(
        val text: String,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float
    )

    /** A sentence's highlight: one merged rect per visual line. */
    data class SentenceRects(val sentenceIndex: Int, val runs: List<WordBox>)

    /**
     * Locates [sentenceText] in [words], searching backward from
     * [searchFromWord] (the word index where the sentence is expected to
     * start, usually the end of the previous sentence). Returns null when
     * the sentence cannot be anchored.
     */
    fun locate(
        sentenceText: String,
        words: List<WordBox>,
        searchFromWord: Int,
        sentenceIndex: Int = 0
    ): SentenceRects? = locateInternal(sentenceText, words, searchFromWord, sentenceIndex).first

    /**
     * Locates every sentence of a page in order. Each sentence searches
     * backward from the end of the previous sentence's match, so repeated
     * words resolve to the nearest occurrence.
     */
    fun locatePage(sentences: List<String>, words: List<WordBox>): List<SentenceRects?> {
        val out = ArrayList<SentenceRects?>()
        var cursor = 0
        for ((index, sentence) in sentences.withIndex()) {
            val (rects, endExclusive) = locateInternal(sentence, words, cursor, index)
            out += rects
            if (rects != null) cursor = endExclusive
        }
        return out
    }

    private fun locateInternal(
        sentenceText: String,
        words: List<WordBox>,
        searchFromWord: Int,
        sentenceIndex: Int
    ): Pair<SentenceRects?, Int> {
        val sentenceWords = tokenize(sentenceText)
        if (sentenceWords.isEmpty() || words.isEmpty()) return null to searchFromWord
        val prefixTarget = normalize(sentenceText).take(PREFIX_CHARS)
        // How many leading sentence words cover the prefix.
        var covered = 0
        var prefixWordCount = 0
        while (prefixWordCount < sentenceWords.size && covered < PREFIX_CHARS) {
            covered += sentenceWords[prefixWordCount].length + 1 // +1 for the space
            prefixWordCount++
        }
        val normalizedWords = words.map { normalizeWord(it.text) }
        val startMax = searchFromWord.coerceIn(0, words.lastIndex)
        var anchor = findAnchor(
            normalizedWords, sentenceWords, prefixWordCount, prefixTarget,
            startMax downTo 0
        )
        if (anchor < 0) {
            // Backward found nothing (the cursor can sit a word or two
            // before the sentence, e.g. after a heading word the page
            // model does not own). Fall back to a bounded forward scan —
            // the multi-word prefix is still specific enough that a
            // later repeat cannot win over an earlier one that exists.
            anchor = findAnchor(
                normalizedWords, sentenceWords, prefixWordCount, prefixTarget,
                (startMax + 1)..minOf(startMax + FORWARD_SCAN_WORDS, words.lastIndex)
            )
        }
        if (anchor < 0) return null to searchFromWord
        // Extend forward word by word over the whole sentence.
        var end = anchor
        var k = 0
        while (end < words.size && k < sentenceWords.size && normalizedWords[end] == sentenceWords[k]) {
            end++
            k++
        }
        if (k < prefixWordCount) return null to searchFromWord
        val matched = words.subList(anchor, end)
        return SentenceRects(sentenceIndex, mergeIntoLineRuns(matched)) to end
    }

    /** Merges consecutive words on the same visual line into one rect. */
    private fun mergeIntoLineRuns(words: List<WordBox>): List<WordBox> {
        if (words.isEmpty()) return emptyList()
        val runs = ArrayList<WordBox>()
        var runLeft = words[0].left
        var runRight = words[0].right
        var runTop = words[0].top
        var runBottom = words[0].bottom
        var runText = StringBuilder(words[0].text)
        for (i in 1 until words.size) {
            val w = words[i]
            val sameLine = kotlin.math.abs(w.top - runTop) <= LINE_TOLERANCE
            if (sameLine) {
                runLeft = minOf(runLeft, w.left)
                runRight = maxOf(runRight, w.right)
                runTop = minOf(runTop, w.top)
                runBottom = maxOf(runBottom, w.bottom)
                runText.append(' ').append(w.text)
            } else {
                runs += WordBox(runText.toString(), runLeft, runTop, runRight, runBottom)
                runLeft = w.left
                runRight = w.right
                runTop = w.top
                runBottom = w.bottom
                runText = StringBuilder(w.text)
            }
        }
        runs += WordBox(runText.toString(), runLeft, runTop, runRight, runBottom)
        return runs
    }

    private const val LINE_TOLERANCE: Float = 1.0f

    /** Words scanned forward when the backward anchor search misses. */
    private const val FORWARD_SCAN_WORDS: Int = 16

    /**
     * Anchor search over [candidates] (tried in order): the first index
     * whose next [prefixWordCount] words match the sentence's leading
     * words and cover the prefix text. Returns -1 on no match. Callers
     * scan backward first (nearest preceding occurrence wins for
     * repeated words) and forward only as a fallback.
     */
    private fun findAnchor(
        normalizedWords: List<String>,
        sentenceWords: List<String>,
        prefixWordCount: Int,
        prefixTarget: String,
        candidates: IntProgression
    ): Int {
        for (a in candidates) {
            if (a + prefixWordCount > normalizedWords.size) continue
            var matches = true
            for (k in 0 until prefixWordCount) {
                if (normalizedWords[a + k] != sentenceWords[k]) {
                    matches = false
                    break
                }
            }
            if (!matches) continue
            // Confirm the matched words actually cover the prefix text.
            val joined = sentenceWords.take(prefixWordCount).joinToString(" ")
            if (joined.startsWith(prefixTarget) || prefixTarget.startsWith(joined)) {
                return a
            }
        }
        return -1
    }

    /** Lowercase, punctuation stripped, whitespace collapsed. */
    private fun normalize(text: String): String =
        text.lowercase()
            .map { if (it.isLetterOrDigit()) it else ' ' }
            .joinToString("")
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .joinToString(" ")

    private fun tokenize(text: String): List<String> =
        normalize(text).split(' ').filter { it.isNotEmpty() }

    private fun normalizeWord(word: String): String =
        word.lowercase().filter { it.isLetterOrDigit() }
}
