package com.sovereign.storyweaver.data

/**
 * Format-agnostic parsed book (WO-003): the single shape every importer
 * (seed fixture, EPUB, TXT) produces before insertion into book_content.db.
 * Comic imports bypass sentences and use BookContentDatabase.importComic.
 */
data class ParsedChapter(
    val title: String,
    val paragraphs: List<List<String>> // paragraph -> sentences
)

data class ParsedBook(
    val title: String,
    val author: String,
    val format: String,
    val chapters: List<ParsedChapter>,
    /** m-04: OPF `dc:language` primary subtag (e.g. "ar", "en"); default "en". */
    val languageTag: String = "en",
    /** m-04: OPF spine `page-progression-direction` ("LTR" or "RTL"). */
    val readingDirection: String = "LTR"
)

/**
 * Deterministic paragraph → sentences splitter shared by EPUB/TXT import.
 * Splits after `. ! ? …` (+ closing quotes/brackets) followed by space/end,
 * skipping common abbreviations and decimals. Pure + JVM-testable.
 */
object SentenceSplitter {
    private val ABBREVIATIONS = setOf(
        "mr", "mrs", "ms", "dr", "st", "vs", "etc", "no", "fig", "dept", "est",
        "inc", "ltd", "jr", "sr", "approx", "e.g", "i.e", "u.s", "u.k"
    )
    private val TERMINATORS = charArrayOf('.', '!', '?', '…')
    private val CLOSERS = charArrayOf('"', '\'', '’', '”', ')', ']', '}')

    fun split(paragraph: String): List<String> {
        val text = paragraph.replace(Regex("\\s+"), " ").trim()
        if (text.isEmpty()) return emptyList()
        val sentences = mutableListOf<String>()
        var start = 0
        var i = 0
        while (i < text.length) {
            if (text[i] in TERMINATORS) {
                var j = i + 1
                while (j < text.length && text[j] in CLOSERS) j++
                val atBoundary = j >= text.length || text[j] == ' '
                if (atBoundary) {
                    if (text[i] == '.' && isAbbreviation(text, i)) {
                        i = j
                        continue
                    }
                    val sentence = text.substring(start, j).trim()
                    if (sentence.isNotEmpty()) sentences += sentence
                    start = j
                    i = j
                    continue
                }
            }
            i++
        }
        val tail = text.substring(start).trim()
        if (tail.isNotEmpty()) sentences += tail
        return sentences
    }

    private fun isAbbreviation(text: String, dotIndex: Int): Boolean {
        val from = maxOf(0, dotIndex - 16)
        val word = text.substring(from, dotIndex)
            .split(' ', '\n')
            .lastOrNull()
            ?.lowercase()
            ?.trim('"', '\'', '(', '[', '“')
            ?: return false
        return word in ABBREVIATIONS
    }
}
