package com.sovereign.storyweaver.data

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
        return ParsedBook(title = title, author = author, format = "EPUB", chapters = chapters)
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

    internal fun readEntryText(zip: ZipFile, entryName: String): String? {
        val entry = zip.getEntry(entryName) ?: return null
        return zip.getInputStream(entry).use { input ->
            input.readBytes().toString(StandardCharsets.UTF_8)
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
