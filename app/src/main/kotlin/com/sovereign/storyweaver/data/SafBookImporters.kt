package com.sovereign.storyweaver.data

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.sovereign.storyweaver.domain.BookImporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.ZipFile

/** m-05: whole-file cap for the TXT import path (see [SafBookImporter.importFromTempFile]). */
const val MAX_TXT_BYTES: Int = 8 * 1024 * 1024

/** WO-008 (M2): cap on the SAF temp copy — a picked file larger than this is
 * refused before any parse, bounding temp-disk use on the import path. */
const val MAX_IMPORT_BYTES: Long = 512L * 1024 * 1024

/** WO-008 (M2): comic extraction caps (pages, per-page bytes, total bytes). */
const val MAX_COMIC_PAGES: Int = 2000
const val MAX_COMIC_PAGE_BYTES: Long = 64L * 1024 * 1024
const val MAX_COMIC_EXTRACTED_BYTES: Long = 1024L * 1024 * 1024

/** On-disk comic page store: filesDir/books/<bookId>/p0000.<ext> (WO-003 §1). */
class FileComicPageStore(private val rootDir: File) {
    fun dirFor(bookId: String): File = File(rootDir, bookId).apply { mkdirs() }

    /**
     * WO-008 (M1/L2): the extension is attacker-controlled (it comes from the
     * archive entry name), so it is whitelisted against
     * [CbzParser.IMAGE_EXTENSIONS] — anything else (path separators, `..`,
     * executables) is rejected instead of being interpolated into a filename.
     * Bytes land in a `.tmp` sibling under a hard [maxBytes] cap and are
     * published by same-directory rename, so a crash or over-cap stream never
     * leaves a corrupt page at the final path.
     */
    fun storePage(
        bookId: String,
        pageIdx: Int,
        extension: String,
        input: InputStream,
        maxBytes: Long = MAX_COMIC_PAGE_BYTES,
    ): File {
        val ext = extension.lowercase().removePrefix(".")
        require(ext in CbzParser.IMAGE_EXTENSIONS) {
            "Unsupported comic page extension: $extension"
        }
        val dir = dirFor(bookId)
        val file = File(dir, "p%04d.%s".format(pageIdx, ext))
        val tmp = File(dir, "${file.name}.tmp")
        var written = 0L
        try {
            input.use { inp ->
                tmp.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = inp.read(buffer)
                        if (read < 0) break
                        written += read
                        require(written <= maxBytes) {
                            "Comic page too large: exceeds $maxBytes bytes"
                        }
                        out.write(buffer, 0, read)
                    }
                }
            }
        } catch (t: Throwable) {
            tmp.delete()
            throw t
        }
        try {
            Files.move(
                tmp.toPath(), file.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (_: AtomicMoveNotSupportedException) {
            try {
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } catch (e: Exception) {
                tmp.delete()
                throw IOException("Failed to publish comic page ${file.name}", e)
            }
        }
        return file
    }

    fun pageFile(bookId: String, pageIdx: Int): File? = listPages(bookId).getOrNull(pageIdx)

    fun listPages(bookId: String): List<File> =
        dirFor(bookId).listFiles()
            ?.filter { it.isFile }
            ?.sortedWith(compareBy(NaturalOrder) { it.name })
            ?: emptyList()
}

class EpubBookImporter(private val bookContentDb: BookContentDatabase) {
    fun import(zip: ZipFile, bookId: String, sourceUri: String): String {
        val parsed = EpubParser.parse(zip)
        bookContentDb.importParsedBook(parsed, bookId, sourceUri)
        return bookId
    }
}

class CbzBookImporter(
    private val bookContentDb: BookContentDatabase,
    private val pageStore: FileComicPageStore
) {
    fun import(zip: ZipFile, bookId: String, sourceUri: String, title: String): String =
        importFromArchive(ZipArchiveReader(zip), bookId, sourceUri, title, "CBZ")

    /**
     * Archive-reader import (copy-A A2): the same page-store + books-row
     * write for any engine — ZipFile-backed CBZ and libarchive-backed CBR
     * share this path. [format] must be one of the books CHECK values
     * (CBZ/CBR); CB7/7z archives are stored as CBR.
     */
    fun importFromArchive(
        reader: ArchiveReader,
        bookId: String,
        sourceUri: String,
        title: String,
        format: String,
    ): String {
        val pages = ArchivePageLoader.getPages(reader)
        require(pages.isNotEmpty()) { "No comic pages found in archive" }
        // WO-008 (M2): bound extraction — page count, per-page size (enforced
        // in storePage), and cumulative extracted bytes (zip-bomb guard).
        require(pages.size <= MAX_COMIC_PAGES) {
            "Comic too large: ${pages.size} pages exceeds $MAX_COMIC_PAGES"
        }
        var extractedBytes = 0L
        pages.forEachIndexed { pageIdx, page ->
            val ext = page.name.substringAfterLast('.', "jpg")
            val remaining = MAX_COMIC_EXTRACTED_BYTES - extractedBytes
            require(remaining > 0) { "Comic extraction exceeds $MAX_COMIC_EXTRACTED_BYTES bytes" }
            val stored = page.stream().use { input ->
                pageStore.storePage(
                    bookId, pageIdx, ext, input,
                    maxBytes = minOf(MAX_COMIC_PAGE_BYTES, remaining),
                )
            }
            extractedBytes += stored.length()
        }
        // ComicInfo.xml metadata (copy-A A3): series becomes the title and
        // writer the author, as in Mihon's copyFromComicInfo. Without a
        // ComicInfo.xml the chapter number is still recognized from the
        // file name (ChapterRecognition) and stored number-only.
        val metadata = readComicInfo(reader)?.toBookMetadata()
            ?: ChapterRecognition.parseChapterNumbers(
                "", listOf(ChapterRecognition.ChapterInput(title)),
            ).firstOrNull()?.chapter?.let { ComicBookMetadata(number = it) }
        bookContentDb.importComic(
            bookId = bookId,
            title = metadata?.series?.takeIf { it.isNotBlank() } ?: title,
            author = metadata?.writer?.takeIf { it.isNotBlank() } ?: "Unknown",
            format = format,
            sourceUri = sourceUri,
            pageCount = pages.size,
            metadata = metadata,
        )
        return bookId
    }
}

class TxtBookImporter(private val bookContentDb: BookContentDatabase) {
    fun import(text: String, title: String, bookId: String, sourceUri: String): String {
        val paragraphs = text.split(Regex("\\r?\\n\\s*\\r?\\n"))
            .map { SentenceSplitter.split(it) }
            .filter { it.isNotEmpty() }
        require(paragraphs.isNotEmpty()) { "No readable text found" }
        val parsed = ParsedBook(
            title = title,
            author = "Unknown",
            format = "TXT",
            chapters = listOf(ParsedChapter(title = "Full text", paragraphs = paragraphs))
        )
        bookContentDb.importParsedBook(parsed, bookId, sourceUri)
        return bookId
    }
}

/**
 * WO-003 SAF entry point behind the Phase-0 [BookImporter] contract.
 * Streams the picked document to a temp file while SHA-256 hashing it
 * (the book_id), sniffs the format from content (never trusts the
 * extension), and dispatches to EPUB / CBZ / CBR / TXT importers. A non-ZIP
 * file that is not clean UTF-8 text (PDF/MOBI/...) is rejected with a
 * user-visible error instead of importing as garbage TXT (B-01).
 * Temp file is always deleted; failed parses insert nothing (DB writes are transactional).
 */
class SafBookImporter(
    private val contentResolver: ContentResolver,
    private val bookContentDb: BookContentDatabase,
    private val cacheDir: File,
    val pageStore: FileComicPageStore
) : BookImporter {

    private val epubImporter = EpubBookImporter(bookContentDb)
    private val cbzImporter = CbzBookImporter(bookContentDb, pageStore)
    private val txtImporter = TxtBookImporter(bookContentDb)

    override suspend fun importFromUri(uriString: String): String = withContext(Dispatchers.IO) {
        val uri = Uri.parse(uriString)
        val (tempFile, bookId) = copyUriToTemp(uri)
        try {
            val displayName = queryDisplayName(uri) ?: "Untitled"
            val title = displayName.substringBeforeLast('.', displayName)
                .replace('_', ' ').replace('-', ' ').trim()
                .ifEmpty { "Untitled" }
            importFromTempFile(tempFile, bookId, uriString, title)
        } finally {
            tempFile.delete()
        }
    }

    private fun importFromTempFile(tempFile: File, bookId: String, sourceUri: String, title: String): String {
        val zip = runCatching { ZipFile(tempFile) }.getOrNull()
        if (zip == null) {
            // Not a zip at all: RAR/7z (incl. .cbr/.cb7) go through the
            // libarchive engine (copy-A A2); anything else is plain text.
            // Sniffed by magic bytes, never by extension. Tar has no magic
            // and is not routed here (see Archive.sniffFormat).
            val prefix = tempFile.inputStream().use { it.readNBytes(8) }
            if (Archive.sniffFormat(prefix) == Archive.ArchiveEngine.LIBARCHIVE) {
                ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    LibArchiveReader(pfd).use { reader ->
                        return cbzImporter.importFromArchive(reader, bookId, sourceUri, title, "CBR")
                    }
                }
            }
            // Not a zip at all → plain-text book ONLY if the bytes decode as
            // clean UTF-8 (B-01). A PDF/MOBI is not a ZIP either, and must
            // throw here instead of importing as garbage TXT: the throw happens
            // before any DB write, so the book_id is never poisoned and a
            // re-import after converting to UTF-8 succeeds.
            // m-05: bound the read — a whole-file readBytes() on an unbounded
            // file is the zero-OOM gap; refuse files over 8 MB up front.
            require(tempFile.length() <= MAX_TXT_BYTES) {
                "Text file too large: exceeds 8 MB"
            }
            return txtImporter.import(
                TextSniffer.requirePlainText(tempFile.readBytes()), title, bookId, sourceUri
            )
        }
        zip.use {
            return when {
                it.getEntry("META-INF/container.xml") != null ->
                    epubImporter.import(it, bookId, sourceUri)
                CbzParser.pageEntries(it).isNotEmpty() ->
                    cbzImporter.import(it, bookId, sourceUri, title)
                else -> throw IllegalArgumentException(
                    "Unsupported file: no EPUB structure or comic pages found"
                )
            }
        }
    }

    private fun copyUriToTemp(uri: Uri): Pair<File, String> {
        val input = contentResolver.openInputStream(uri)
            ?: throw IllegalArgumentException("Could not open picked file")
        val temp = File(cacheDir, "import-${System.nanoTime()}.bin")
        val digest = MessageDigest.getInstance("SHA-256")
        var copied = 0L
        try {
            input.use { inp ->
                temp.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = inp.read(buffer)
                        if (read < 0) break
                        copied += read
                        require(copied <= MAX_IMPORT_BYTES) {
                            "Picked file too large: exceeds $MAX_IMPORT_BYTES bytes"
                        }
                        digest.update(buffer, 0, read)
                        out.write(buffer, 0, read)
                    }
                }
            }
        } catch (t: Throwable) {
            temp.delete()
            throw t
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        return temp to hex
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
}
