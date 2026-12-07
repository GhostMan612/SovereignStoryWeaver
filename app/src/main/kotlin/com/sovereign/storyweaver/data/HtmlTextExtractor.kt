package com.sovereign.storyweaver.data

data class ExtractedDoc(
    val title: String?,
    val paragraphs: List<String>
)

/**
 * Dependency-free XHTML → paragraphs extraction for EPUB import (WO-003).
 * Strips script/style, turns block elements into paragraph breaks, decodes
 * HTML entities (single-pass semantics: `&amp;lt;` → `&lt;`, not `<`).
 * Pure + JVM-testable.
 */
object HtmlTextExtractor {

    fun extract(xhtml: String): ExtractedDoc {
        val docTitle = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(xhtml)
            ?.let { cleanText(it.groupValues[1]) }
            ?.takeIf { it.isNotEmpty() }
        val headingTitle = Regex("<h[12][^>]*>(.*?)</h[12]>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
            .find(xhtml)
            ?.let { cleanText(it.groupValues[1]) }
            ?.takeIf { it.isNotEmpty() }

        var text = xhtml.replace(
            Regex("<head[^>]*>.*?</head>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)),
            ""
        )
        text = text.replace(
            Regex("<(script|style)[^>]*>.*?</\\1>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)),
            ""
        )
        text = text.replace(
            Regex("</(p|div|h[1-6]|li|tr|blockquote|section|article)>|<br\\s*/?>|<hr[^>]*>",
                setOf(RegexOption.IGNORE_CASE)),
            "\n"
        )
        text = text.replace(Regex("<[^>]+>"), "")
        text = decodeEntities(text)

        val numbered = text.lineSequence()
            .map { line -> line.replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotEmpty() }
            .toMutableList()
        // The first heading line becomes the chapter title (rendered separately
        // from the chapters table) — drop its duplicate body occurrence.
        if (headingTitle != null) {
            val duplicateIndex = numbered.indexOfFirst { it == headingTitle }
            if (duplicateIndex >= 0) numbered.removeAt(duplicateIndex)
        }
        return ExtractedDoc(title = headingTitle ?: docTitle, paragraphs = numbered)
    }

    private fun cleanText(htmlFragment: String): String =
        decodeEntities(htmlFragment.replace(Regex("<[^>]+>"), ""))

    internal fun decodeEntities(text: String): String {
        var out = text
        out = out.replace(Regex("&#x([0-9a-fA-F]+);")) { m ->
            m.groupValues[1].toInt(16).let { runCatching { String(Character.toChars(it)) }.getOrDefault("") }
        }
        out = out.replace(Regex("&#(\\d+);")) { m ->
            m.groupValues[1].toInt().let { runCatching { String(Character.toChars(it)) }.getOrDefault("") }
        }
        out = out
            .replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&amp;", "&")
        return out
    }
}
