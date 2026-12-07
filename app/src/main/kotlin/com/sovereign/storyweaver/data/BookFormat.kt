package com.sovereign.storyweaver.data

import com.sovereign.storyweaver.domain.BookFormat

/**
 * Copy-C C3: format descriptors for the existing [BookFormat] enum
 * (clean-room from KOReader `documentregistry.lua`, AGPL-3.0, and Librera
 * `BookType.java`, GPLv3 — IDEAS-ONLY).
 *
 * What was taken is the *shape* — a per-format table of extensions, MIME
 * types and a registry weight — not the code. KOReader's weights put
 * CBR/CBZ/PDF/XPS at 100 and EPUB at 50 for its crengine backend, and EPUB
 * at 100 for its own engine; StoryWeaver's weights below rank the formats
 * by the engine StoryWeaver actually has today: EPUB/CBZ/CBR 100 (real or
 * registered engines), PDF/TXT 50 (PDF has no text engine yet, TXT is the
 * last-resort fallback). A weight is only a default — [DocumentRegistry]
 * lets a later registration outbid it, and a per-file override beats any
 * weight, exactly as KOReader's `addProvider` + per-file override do.
 *
 * This file describes formats. It does not parse them; parsing lives
 * behind [FormatPlugin] in [DocumentRegistry.kt].
 */
data class BookFormatDescriptor(
    val format: BookFormat,
    val extensions: Set<String>,
    val mimeTypes: Set<String>,
    /** Default registry weight (higher wins when two providers claim a format). */
    val defaultWeight: Int,
    /** True when the format carries a reflowable text layer (narration/Q&A apply). */
    val textCapable: Boolean
)

object BookFormatDescriptors {

    val EPUB = BookFormatDescriptor(
        format = BookFormat.EPUB,
        extensions = setOf("epub"),
        mimeTypes = setOf("application/epub+zip"),
        defaultWeight = 100,
        textCapable = true
    )

    val PDF_TEXT = BookFormatDescriptor(
        format = BookFormat.PDF_TEXT,
        extensions = setOf("pdf"),
        mimeTypes = setOf("application/pdf"),
        defaultWeight = 50,
        textCapable = true
    )

    val PDF_COMIC = BookFormatDescriptor(
        format = BookFormat.PDF_COMIC,
        extensions = setOf("pdf"),
        mimeTypes = setOf("application/pdf"),
        defaultWeight = 50,
        textCapable = false
    )

    val CBZ = BookFormatDescriptor(
        format = BookFormat.CBZ,
        extensions = setOf("cbz", "zip"),
        mimeTypes = setOf("application/vnd.comicbook+zip", "application/zip"),
        defaultWeight = 100,
        textCapable = false
    )

    val CBR = BookFormatDescriptor(
        format = BookFormat.CBR,
        extensions = setOf("cbr", "rar"),
        mimeTypes = setOf("application/vnd.comicbook-rar", "application/x-rar-compressed"),
        defaultWeight = 100,
        textCapable = false
    )

    val TXT = BookFormatDescriptor(
        format = BookFormat.TXT,
        extensions = setOf("txt", "text"),
        mimeTypes = setOf("text/plain"),
        defaultWeight = 50,
        textCapable = true
    )

    val ALL: List<BookFormatDescriptor> = listOf(EPUB, PDF_TEXT, PDF_COMIC, CBZ, CBR, TXT)

    fun forFormat(format: BookFormat): BookFormatDescriptor =
        ALL.first { it.format == format }

    /** First descriptor claiming [extension] (lowercase, no dot). PDF maps to PDF_TEXT; the comic/text split needs content sniffing, not an extension. */
    fun forExtension(extension: String): BookFormatDescriptor? {
        val ext = extension.lowercase().removePrefix(".")
        return ALL.firstOrNull { ext in it.extensions }
    }

    fun forMimeType(mimeType: String): BookFormatDescriptor? {
        val mime = mimeType.lowercase().substringBefore(';').trim()
        return ALL.firstOrNull { mime in it.mimeTypes }
    }
}
