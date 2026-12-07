package com.sovereign.storyweaver.data

import com.sovereign.storyweaver.domain.ReadingProgress
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.zip.ZipFile

/**
 * Pure EPUB2/3 parser (WO-003): container.xml → OPF spine → XHTML text.
 * No Android dependencies — callers supply a [ZipFile] (importer streams the
 * SAF source to a temp file first, so no whole-book byte array is held).
 * Regex-based metadata extraction avoids XML-parser quirks across devices;
 * malformed/missing OPF falls back to naturally-sorted XHTML documents.
 */
object EpubParser {

    private val ROOTFILE_REGEX = Regex("""full-path\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
    private val TITLE_REGEX = Regex("""<dc:title[^>]*>([^<]+)</dc:title>""", RegexOption.IGNORE_CASE)
    private val CREATOR_REGEX = Regex("""<dc:creator[^>]*>([^<]+)</dc:creator>""", RegexOption.IGNORE_CASE)
    private val ITEM_REGEX = Regex("""<item\s+([^>]*?)/?>""", RegexOption.IGNORE_CASE)
    private val ITEMREF_REGEX = Regex("""<itemref\s+([^>]*?)/?>""", RegexOption.IGNORE_CASE)
    private val ATTR_REGEX = Regex("""([\w:-]+)\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)

    // m-04: OPF language + reading direction (dc:language, spine page-progression-direction).
    private val LANGUAGE_REGEX = Regex("""<dc:language[^>]*>([^<]+)</dc:language>""", RegexOption.IGNORE_CASE)
    private val SPINE_DIRECTION_REGEX = Regex(
        """<spine[^>]*page-progression-direction\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE
    )

    fun parse(zip: ZipFile): ParsedBook {
        val opfPath = readEntryText(zip, "META-INF/container.xml")
            ?.let { ROOTFILE_REGEX.find(it)?.groupValues?.get(1) }
        if (opfPath != null) {
            runCatching { return parseWithOpf(zip, opfPath) }
        }
        return parseFallback(zip)
    }

    private fun parseWithOpf(zip: ZipFile, opfPath: String): ParsedBook {
        val opfText = readEntryText(zip, opfPath)
            ?: throw IllegalArgumentException("OPF entry missing: $opfPath")
        val title = TITLE_REGEX.find(opfText)?.groupValues?.get(1)?.trim()
            ?.takeIf { it.isNotEmpty() } ?: "Unknown Title"
        val author = CREATOR_REGEX.find(opfText)?.groupValues?.get(1)?.trim()
            ?.takeIf { it.isNotEmpty() } ?: "Unknown"
        val opfDir = opfPath.substringBeforeLast('/', "").let { if (it.isEmpty()) it else "$it/" }

        val manifest = mutableMapOf<String, ManifestItem>()
        ITEM_REGEX.findAll(opfText).forEach { match ->
            val attrs = ATTR_REGEX.findAll(match.groupValues[1])
                .associate { it.groupValues[1].lowercase() to it.groupValues[2] }
            val id = attrs["id"] ?: return@forEach
            val href = attrs["href"] ?: return@forEach
            manifest[id] = ManifestItem(href, attrs["media-type"].orEmpty())
        }

        val spineIds = ITEMREF_REGEX.findAll(opfText).mapNotNull { match ->
            val attrs = ATTR_REGEX.findAll(match.groupValues[1])
                .associate { it.groupValues[1].lowercase() to it.groupValues[2] }
            if (attrs["linear"] == "no") null else attrs["idref"]
        }.toList()

        val chapters = mutableListOf<ParsedChapter>()
        spineIds.forEach { idRef ->
            val item = manifest[idRef] ?: return@forEach
            if (!isXhtml(item)) return@forEach
            val entryPath = normalizePath(opfDir, item.href)
            val xhtml = readEntryText(zip, entryPath) ?: return@forEach
            val chapter = chapterFromXhtml(xhtml, chapters.size + 1)
            if (chapter != null) chapters += chapter
        }
        require(chapters.isNotEmpty()) { "EPUB spine produced no text chapters" }
        // m-04: language = dc:language primary subtag ("ar" from "ar-EG",
        // "en" from "en-US"); anything unparseable falls back to "en".
        // Direction = spine page-progression-direction="rtl" → "RTL".
        val languageTag = LANGUAGE_REGEX.find(opfText)?.groupValues?.get(1)?.trim()
            ?.substringBefore('-')?.substringBefore('_')?.lowercase()
            ?.takeIf { it.matches(Regex("[a-z]{2,3}")) } ?: "en"
        val readingDirection =
            if (SPINE_DIRECTION_REGEX.find(opfText)?.groupValues?.get(1)?.trim()
                    .equals("rtl", ignoreCase = true)
            ) "RTL" else "LTR"
        return ParsedBook(
            title = title, author = author, format = "EPUB", chapters = chapters,
            languageTag = languageTag, readingDirection = readingDirection
        )
    }

    private fun parseFallback(zip: ZipFile): ParsedBook {
        val docs = zip.entries().toList()
            .filter { entry ->
                val name = entry.name.lowercase()
                !entry.isDirectory && (name.endsWith(".xhtml") || name.endsWith(".html") || name.endsWith(".htm"))
            }
            .sortedWith(compareBy(NaturalOrder) { it.name })
        val chapters = docs.mapNotNull { entry ->
            val xhtml = readEntryText(zip, entry.name) ?: return@mapNotNull null
            chapterFromXhtml(xhtml, docs.indexOf(entry) + 1)
        }
        require(chapters.isNotEmpty()) { "No XHTML documents found in EPUB" }
        return ParsedBook(title = "Unknown Title", author = "Unknown", format = "EPUB", chapters = chapters)
    }

    private data class ManifestItem(val href: String, val mediaType: String)

    private fun isXhtml(item: ManifestItem): Boolean {
        val path = item.href.lowercase()
        return item.mediaType.contains("html") ||
            path.endsWith(".xhtml") || path.endsWith(".html") || path.endsWith(".htm")
    }

    private fun chapterFromXhtml(xhtml: String, fallbackIndex: Int): ParsedChapter? {
        val extracted = HtmlTextExtractor.extract(xhtml)
        val paragraphs = extracted.paragraphs
            .map { SentenceSplitter.split(it) }
            .filter { it.isNotEmpty() }
        if (paragraphs.isEmpty()) return null
        return ParsedChapter(
            title = extracted.title ?: "Chapter $fallbackIndex",
            paragraphs = paragraphs
        )
    }

    /** m-05: whole-entry cap. `readBytes()` on an unbounded stream is the
     * zero-OOM gap on the import path; a single huge XHTML chapter must fail
     * with a clear error instead of OOMing the import. Entries over 8 MB
     * throw [IllegalArgumentException]; a missing entry still returns null
     * (callers skip it). */
    const val MAX_ENTRY_BYTES: Int = 8 * 1024 * 1024

    internal fun readEntryText(zip: ZipFile, entryName: String): String? {
        val entry = zip.getEntry(entryName) ?: return null
        return zip.getInputStream(entry).use { input ->
            val bytes = input.readNBytes(MAX_ENTRY_BYTES + 1)
            require(bytes.size <= MAX_ENTRY_BYTES) {
                "EPUB entry too large: $entryName exceeds 8 MB"
            }
            bytes.toString(StandardCharsets.UTF_8)
        }
    }

    /** Resolves an OPF-relative href (with ../, ./, %XX) to a zip entry path. */
    internal fun normalizePath(baseDir: String, href: String): String {
        val decoded = percentDecode(href.substringBefore('#'))
        val combined = baseDir + decoded
        val parts = mutableListOf<String>()
        for (part in combined.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts += part
            }
        }
        return parts.joinToString("/")
    }

    private fun percentDecode(value: String): String = runCatching {
        URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")
    }.getOrDefault(value)
}

/**
 * Copy-C C3: word-cursor reading position (clean-room from FBReader
 * `zlibrary/text/view/ZLTextView.java` + `ZLTextWordCursor.java` and
 * `SQLiteBooksDatabase.java` (`BookState` paragraph/word/char +
 * `BookReadingProgress` numerator/denominator), GPL-2.0-or-later —
 * IDEAS-ONLY).
 *
 * What was taken is the *shape* — one coordinate system for reading,
 * narration, resume, scrub and Q&A anchors — not FBReader's pagination
 * engine. StoryWeaver's cursor is paragraph/word/char inside the
 * sentence the reader is on, plus a progress numerator/denominator
 * (sentences read / total sentences, FBReader's `BookReadingProgress`
 * shape), all anchored to the same `global_order` the FTS5 spoiler
 * barrier already uses. The word cursor is the position type the
 * narration plugin seam ([ReaderPlugin]) and the scrub/Q&A callers share;
 * [ReadingPosition] is its persistence-friendly form, and
 * [com.sovereign.storyweaver.domain.ReadingProgress] carries the same
 * fields as primitives so the domain layer never imports this file.
 *
 * Comics carry no word cursor: their [ReadingPosition] sets [pageIdx]
 * instead (a page is the position), and `wordCursor` stays null.
 */
data class WordCursor(val paragraphIdx: Int, val wordIdx: Int, val charIdx: Int) {
    init {
        require(paragraphIdx >= 0) { "paragraphIdx must be >= 0" }
        require(wordIdx >= 0) { "wordIdx must be >= 0" }
        require(charIdx >= 0) { "charIdx must be >= 0" }
    }

    companion object {
        /** Cursor at the first word of a paragraph. */
        fun startOf(paragraphIdx: Int): WordCursor = WordCursor(paragraphIdx, 0, 0)

        /** Words of one sentence (whitespace split, empties dropped). */
        fun wordsIn(sentenceText: String): List<String> =
            sentenceText.split(Regex("\\s+")).filter { it.isNotEmpty() }
    }

    /** True when this cursor lands on a real word/char inside [sentenceText]. */
    fun isWithin(sentenceText: String): Boolean {
        val words = wordsIn(sentenceText)
        if (wordIdx >= words.size) return false
        return charIdx <= words[wordIdx].length
    }
}

/**
 * One reading position, shared by narration, scrub and Q&A.
 * [globalOrder] is the spoiler-gate anchor (same value as
 * `reading_progress.current_global_order`); [progressNumerator] /
 * [progressDenominator] are sentences read / total sentences (0/0 when
 * the total is unknown — never a fabricated fraction).
 */
data class ReadingPosition(
    val bookId: String,
    val globalOrder: Int,
    val sentenceId: String,
    val wordCursor: WordCursor?,
    val pageIdx: Int?,
    val progressNumerator: Int,
    val progressDenominator: Int
) {
    val progressFraction: Float
        get() = if (progressDenominator > 0) {
            progressNumerator.coerceIn(0, progressDenominator).toFloat() / progressDenominator
        } else 0f

    /** Persistable form (playback offset is audio state, not position — callers pass it in). */
    fun toReadingProgress(playbackOffsetMs: Long = 0L): com.sovereign.storyweaver.domain.ReadingProgress =
        com.sovereign.storyweaver.domain.ReadingProgress(
            bookId = bookId,
            currentGlobalOrder = globalOrder,
            currentSentenceId = sentenceId,
            playbackOffsetMs = playbackOffsetMs,
            paragraphIdx = wordCursor?.paragraphIdx ?: 0,
            wordIdx = wordCursor?.wordIdx ?: 0,
            charIdx = wordCursor?.charIdx ?: 0,
            progressNumerator = progressNumerator,
            progressDenominator = progressDenominator
        )

    companion object {
        /** Position at the start of one sentence; numerator is 1-based sentences read. */
        fun forSentence(
            bookId: String,
            globalOrder: Int,
            sentenceId: String,
            paragraphIdx: Int,
            totalSentences: Int
        ): ReadingPosition = ReadingPosition(
            bookId = bookId,
            globalOrder = globalOrder,
            sentenceId = sentenceId,
            wordCursor = WordCursor.startOf(paragraphIdx),
            pageIdx = null,
            progressNumerator = globalOrder + 1,
            progressDenominator = totalSentences
        )

        /** Position on a comic page (no word cursor — the page is the position). */
        fun forComicPage(
            bookId: String,
            pageIdx: Int,
            totalPages: Int
        ): ReadingPosition = ReadingPosition(
            bookId = bookId,
            globalOrder = pageIdx,
            sentenceId = "page:$pageIdx",
            wordCursor = null,
            pageIdx = pageIdx,
            progressNumerator = pageIdx + 1,
            progressDenominator = totalPages
        )
    }
}

/**
 * Rebuilds the word cursor a [ReadingProgress] row persisted.
 * Null for the sentence start: (0, 0, 0) doubles as "no cursor" because
 * both mean "start of the sentence", and legacy rows (pre-cursor) also
 * read as 0s. Callers that need "start of sentence" use
 * [WordCursor.startOf] with the sentence's paragraph.
 */
fun ReadingProgress.toWordCursor(): WordCursor? =
    if (paragraphIdx == 0 && wordIdx == 0 && charIdx == 0) null
    else WordCursor(paragraphIdx, wordIdx, charIdx)

/** Rebuilds the shared position type from a persisted progress row. */
fun ReadingProgress.toReadingPosition(): ReadingPosition = ReadingPosition(
    bookId = bookId,
    globalOrder = currentGlobalOrder,
    sentenceId = currentSentenceId,
    wordCursor = toWordCursor(),
    pageIdx = null,
    progressNumerator = progressNumerator,
    progressDenominator = progressDenominator
)
