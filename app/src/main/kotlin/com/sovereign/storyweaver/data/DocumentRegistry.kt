package com.sovereign.storyweaver.data

import com.sovereign.storyweaver.domain.BookFormat
import java.util.zip.ZipFile

/**
 * Copy-C C3: format-plugin seam + weighted provider registry (clean-room
 * from KOReader `frontend/document/documentregistry.lua`, AGPL-3.0, and
 * FBReader `fbreader/formats/FormatPlugin.java` / `PluginCollection.java`,
 * GPL-2.0-or-later — IDEAS-ONLY, no code ported).
 *
 * What was taken is the *shape*:
 * - FBReader's `FormatPlugin` (supportedType / readMetainfo /
 *   detectLanguageAndEncoding / readModel, with Builtin/Native/External
 *   kinds): a parser sits behind one interface, so CBZ/CBR/EPUB/PDF are
 *   interchangeable backends and adding a format is a registration, not
 *   a branch in the importer.
 * - KOReader's `addProvider(ext, mime, provider, weight)` + per-file
 *   override: when two providers claim a format, the higher weight wins;
 *   a per-file override beats any weight.
 *
 * What was NOT taken: any engine. MuPDF/PDFium (AGPL) and Foliate are
 * explicitly out; CBR has no RAR engine on this VM and PDF has no text
 * engine yet, so both register as *unavailable* providers — present in
 * the registry so the dispatch shape is real, refusing loudly at
 * readModel time instead of pretending to work. The CBR engine is a
 * dependency decision (libarchive license check pending, per the REA
 * report §1), not a code gap to paper over.
 *
 * The registry is pure Kotlin and JVM-testable. It does not replace
 * [SafBookImporter]'s dispatch yet: that class is Android-dependent and
 * its content-sniffing (container.xml → EPUB, page entries → CBZ) stays
 * the importer of record until the registry is wired in as a follow-up
 * (see docs/rea-copy-c/C3-registry.md). The registry's [resolve] is the
 * seam that wiring will call.
 */

/** Input to a [FormatPlugin]: a zip archive or plain text, with a display name for titles. */
sealed interface BookSource {
    val displayName: String

    data class ZipSource(val zip: ZipFile, override val displayName: String) : BookSource
    data class TextSource(val text: String, override val displayName: String) : BookSource
}

/** Lightweight metadata without a full parse (what a library row needs). */
data class BookMetainfo(
    val title: String,
    val author: String,
    val format: BookFormat,
    val languageTag: String = "en"
)

/** What a provider produces: reflowable text, or a comic page list. */
sealed interface BookModel {
    data class Text(val book: ParsedBook) : BookModel
    data class Comic(val pageNames: List<String>) : BookModel {
        val pageCount: Int get() = pageNames.size
    }
}

/**
 * One format backend, FBReader `FormatPlugin`-shaped.
 * `supportedType` is the [BookFormat] this plugin claims. A plugin may be
 * registered while [isAvailable] is false (no engine yet); callers must
 * check availability before [readModel], which throws
 * [UnsupportedOperationException] for an unavailable engine.
 */
interface FormatPlugin {
    val supportedType: BookFormat
    val isAvailable: Boolean get() = true

    fun readMetainfo(source: BookSource): BookMetainfo?

    /**
     * Language/encoding detection (FBReader `detectLanguageAndEncoding`).
     * Default is unknown (null) — the book keeps the importer's 'en'
     * default. EPUB `dc:language` extraction is a follow-up; no provider
     * overrides this in v1.
     */
    fun detectLanguageAndEncoding(source: BookSource): String? = null

    fun readModel(source: BookSource): BookModel
}

/** EPUB backend over the shipped pure-Kotlin [EpubParser]. */
object EpubFormatPlugin : FormatPlugin {
    override val supportedType: BookFormat = BookFormat.EPUB

    override fun readMetainfo(source: BookSource): BookMetainfo? {
        val zip = (source as? BookSource.ZipSource)?.zip ?: return null
        // v1 cost note: EpubParser has no metadata-only path, so metainfo
        // runs the full parse and projects it. Import parses anyway; a
        // metadata-only OPF read is a follow-up, not a correctness gap.
        val parsed = runCatching { EpubParser.parse(zip) }.getOrNull() ?: return null
        return BookMetainfo(title = parsed.title, author = parsed.author, format = BookFormat.EPUB)
    }

    override fun readModel(source: BookSource): BookModel {
        val zip = (source as? BookSource.ZipSource)?.zip
            ?: throw IllegalArgumentException("EPUB model requires a ZipSource")
        return BookModel.Text(EpubParser.parse(zip))
    }
}

/** CBZ backend over the shipped pure-Kotlin [CbzParser]. */
object CbzFormatPlugin : FormatPlugin {
    override val supportedType: BookFormat = BookFormat.CBZ

    override fun readMetainfo(source: BookSource): BookMetainfo? {
        val zip = (source as? BookSource.ZipSource)?.zip ?: return null
        if (CbzParser.pageEntries(zip).isEmpty()) return null
        val title = source.displayName.substringBeforeLast('.', source.displayName).trim()
            .ifEmpty { "Unknown Title" }
        return BookMetainfo(title = title, author = "Unknown", format = BookFormat.CBZ)
    }

    override fun readModel(source: BookSource): BookModel {
        val zip = (source as? BookSource.ZipSource)?.zip
            ?: throw IllegalArgumentException("CBZ model requires a ZipSource")
        val pages = CbzParser.pageEntries(zip)
        require(pages.isNotEmpty()) { "No comic pages found in CBZ" }
        return BookModel.Comic(pages.map { it.name })
    }
}

/** Plain-text backend over [SentenceSplitter] (same shape as [TxtBookImporter]). */
object TxtFormatPlugin : FormatPlugin {
    override val supportedType: BookFormat = BookFormat.TXT

    override fun readMetainfo(source: BookSource): BookMetainfo? {
        val text = (source as? BookSource.TextSource)?.text ?: return null
        if (text.isBlank()) return null
        val title = source.displayName.substringBeforeLast('.', source.displayName).trim()
            .ifEmpty { "Unknown Title" }
        return BookMetainfo(title = title, author = "Unknown", format = BookFormat.TXT)
    }

    override fun readModel(source: BookSource): BookModel {
        val text = (source as? BookSource.TextSource)?.text
            ?: throw IllegalArgumentException("TXT model requires a TextSource")
        val paragraphs = text.split(Regex("\\r?\\n\\s*\\r?\\n"))
            .map { SentenceSplitter.split(it) }
            .filter { it.isNotEmpty() }
        require(paragraphs.isNotEmpty()) { "No readable text found" }
        val title = source.displayName.substringBeforeLast('.', source.displayName).trim()
            .ifEmpty { "Unknown Title" }
        return BookModel.Text(
            ParsedBook(
                title = title,
                author = "Unknown",
                format = "TXT",
                chapters = listOf(ParsedChapter(title = "Full text", paragraphs = paragraphs))
            )
        )
    }
}

/**
 * CBR backend: a registration, not an engine. RAR extraction needs a
 * native/library decision (libarchive license check pending, REA §1);
 * until an engine lands this provider is present so dispatch treats CBR
 * as a first-class format, and refuses loudly instead of misreading it.
 */
object CbrFormatPlugin : FormatPlugin {
    override val supportedType: BookFormat = BookFormat.CBR
    override val isAvailable: Boolean = false

    override fun readMetainfo(source: BookSource): BookMetainfo? = null

    override fun readModel(source: BookSource): BookModel =
        throw UnsupportedOperationException(
            "CBR engine not yet available — RAR extraction needs a licensed engine decision (libarchive dep-check pending)"
        )
}

/**
 * PDF backend: a registration, not an engine. No PDF text engine is
 * bundled (MuPDF/PDFium are AGPL and out); until one lands this provider
 * is present so dispatch treats PDF as a first-class format, and refuses
 * loudly instead of misreading it.
 */
object PdfFormatPlugin : FormatPlugin {
    override val supportedType: BookFormat = BookFormat.PDF_TEXT
    override val isAvailable: Boolean = false

    override fun readMetainfo(source: BookSource): BookMetainfo? = null

    override fun readModel(source: BookSource): BookModel =
        throw UnsupportedOperationException(
            "PDF engine not yet available — no PDF text engine is bundled (MuPDF/PDFium are AGPL and out)"
        )
}

/**
 * Weighted provider registry (KOReader `documentregistry.lua` shape).
 * Register providers per format with a weight; the highest-weight
 * *available* provider wins. A per-file override (keyed by bookId or
 * source URI — the caller's stable key) beats any weight, exactly as
 * KOReader's per-file override does. Overrides select the provider even
 * when it is unavailable; availability is the caller's check before
 * [FormatPlugin.readModel].
 */
class DocumentRegistry {
    private data class Registration(val plugin: FormatPlugin, val weight: Int)

    private val providers = mutableMapOf<BookFormat, MutableList<Registration>>()
    private val perFileOverrides = mutableMapOf<String, BookFormat>()

    /** Fluent registration; a later provider may outbid an earlier one by weight. */
    fun register(format: BookFormat, plugin: FormatPlugin, weight: Int = BookFormatDescriptors.forFormat(format).defaultWeight): DocumentRegistry {
        require(plugin.supportedType == format) {
            "Plugin claims ${plugin.supportedType} but was registered for $format"
        }
        providers.getOrPut(format) { mutableListOf() } += Registration(plugin, weight)
        return this
    }

    fun setPerFileOverride(key: String, format: BookFormat) {
        perFileOverrides[key] = format
    }

    fun clearPerFileOverride(key: String): Boolean = perFileOverrides.remove(key) != null

    fun perFileOverride(key: String): BookFormat? = perFileOverrides[key]

    /** Available providers for [format], highest weight first. */
    fun providersFor(format: BookFormat): List<FormatPlugin> =
        (providers[format] ?: emptyList())
            .filter { it.plugin.isAvailable }
            .sortedByDescending { it.weight }
            .map { it.plugin }

    /** Highest-weight available provider for [format], or null when none is available. */
    fun providerFor(format: BookFormat): FormatPlugin? = providersFor(format).firstOrNull()

    /**
     * Resolves the provider for a source: per-file override first, then the
     * explicit [formatHint], then an extension sniff of the display name.
     * Returns null when no available provider claims the resolved format
     * (callers surface that as "unsupported file", as the importer does today).
     */
    fun resolve(source: BookSource, formatHint: BookFormat? = null, overrideKey: String? = null): FormatPlugin? {
        val override = overrideKey?.let { perFileOverrides[it] }
        val format = override
            ?: formatHint
            ?: BookFormatDescriptors.forExtension(source.displayName.substringAfterLast('.', ""))?.format
            ?: return null
        return providerFor(format)
    }

    companion object {
        /** The shipped registry: EPUB + CBZ + TXT available; CBR + PDF registered but unavailable. */
        fun default(): DocumentRegistry = DocumentRegistry()
            .register(BookFormat.EPUB, EpubFormatPlugin)
            .register(BookFormat.CBZ, CbzFormatPlugin)
            .register(BookFormat.TXT, TxtFormatPlugin)
            .register(BookFormat.CBR, CbrFormatPlugin)
            .register(BookFormat.PDF_TEXT, PdfFormatPlugin)
    }
}
