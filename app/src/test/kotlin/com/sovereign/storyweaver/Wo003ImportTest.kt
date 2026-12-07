package com.sovereign.storyweaver

import com.sovereign.storyweaver.data.BookContentDatabase
import com.sovereign.storyweaver.data.CbzParser
import com.sovereign.storyweaver.data.EpubParser
import com.sovereign.storyweaver.data.HtmlTextExtractor
import com.sovereign.storyweaver.data.ImageDownsampling
import com.sovereign.storyweaver.data.NaturalOrder
import com.sovereign.storyweaver.data.ParsedBook
import com.sovereign.storyweaver.data.ParsedChapter
import com.sovereign.storyweaver.data.SentenceSplitter
import com.sovereign.storyweaver.data.SqliteFts5RagEngine
import com.sovereign.storyweaver.data.TextSniffer
import com.sovereign.storyweaver.data.TxtBookImporter
import com.sovereign.storyweaver.data.UserStateDatabase
import com.sovereign.storyweaver.domain.BookFormat
import com.sovereign.storyweaver.domain.ReadingProgress
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** WO-003 gates: splitter, HTML extraction, EPUB parse, CBZ order, library+DB, sampling. */
class Wo003ImportTest {

    private lateinit var bookConn: Connection
    private lateinit var bookExec: JdbcSqlExecutor
    private lateinit var userConn: Connection
    private lateinit var userExec: JdbcSqlExecutor
    private lateinit var bookDb: BookContentDatabase
    private lateinit var userDb: UserStateDatabase

    @Before
    fun setUp() {
        val (bc, be) = TestDb.openInMemory()
        bookConn = bc; bookExec = be
        val (uc, ue) = TestDb.openInMemory()
        userConn = uc; userExec = ue
        bookDb = BookContentDatabase(be, TestDb.schemaStatements("book_content_v1.sql"))
        userDb = UserStateDatabase(ue, TestDb.schemaStatements("user_state_v1.sql"))
        bookDb.ensureSchema()
        userDb.ensureSchema()
    }

    @After
    fun tearDown() {
        bookConn.close()
        userConn.close()
    }

    private fun tempZip(entries: Map<String, ByteArray>): File {
        val file = File.createTempFile("wo003-fixture-", ".zip")
        ZipOutputStream(file.outputStream()).use { out ->
            entries.forEach { (name, bytes) ->
                out.putNextEntry(java.util.zip.ZipEntry(name))
                out.write(bytes)
                out.closeEntry()
            }
        }
        file.deleteOnExit()
        return file
    }

    private fun epubFixtureZip(): File {
        val container = """<?xml version="1.0"?>
            <container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>"""
        val opf = """<?xml version="1.0"?>
            <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:title>Lantern Test</dc:title>
                <dc:creator>E. Tester</dc:creator>
              </metadata>
              <manifest>
                <item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
                <item id="ch2" href="ch2.xhtml" media-type="application/xhtml+xml"/>
              </manifest>
              <spine>
                <itemref idref="ch1"/>
                <itemref idref="ch2"/>
              </spine>
            </package>"""
        val ch1 = """<html><head><title>ignored</title></head><body>
            <h1>The Arrival</h1>
            <p>Dr. Mara lit the lamp. The bay was calm &amp; bright.</p>
            <script>var secret = "must not appear";</script>
            <p>She waited 3.5 hours for the ferry.</p>
            </body></html>"""
        val ch2 = """<html><body>
            <h1>The Emberglass Secret</h1>
            <p>Inside the vault she found the emberglass key.</p>
            </body></html>"""
        return tempZip(
            linkedMapOf(
                "META-INF/container.xml" to container.toByteArray(Charsets.UTF_8),
                "OEBPS/content.opf" to opf.toByteArray(Charsets.UTF_8),
                "OEBPS/ch1.xhtml" to ch1.toByteArray(Charsets.UTF_8),
                "OEBPS/ch2.xhtml" to ch2.toByteArray(Charsets.UTF_8)
            )
        )
    }

    @Test
    fun sentenceSplitterHandlesAbbreviationsDecimalsAndQuotes() {
        assertEquals(
            listOf("Dr. Mara lit the lamp.", "The bay was calm."),
            SentenceSplitter.split("Dr. Mara lit the lamp. The bay was calm.")
        )
        assertEquals(
            listOf("She waited 3.5 hours.", "Then she slept."),
            SentenceSplitter.split("She waited 3.5 hours. Then she slept.")
        )
        assertEquals(
            listOf("\"Go home now.\"", "He whispered."),
            SentenceSplitter.split("\"Go home now.\" He whispered.")
        )
        assertTrue(SentenceSplitter.split("   ").isEmpty())
    }

    @Test
    fun htmlExtractorStripsScriptsDecodesEntitiesAndSplitsParagraphs() {
        val doc = HtmlTextExtractor.extract(
            """<html><body><h2>Heading &amp; Title</h2>
               <p>First &lt;para&gt; with &amp;lt; literal.</p>
               <script>evil()</script><p>Second para.</p></body></html>"""
        )
        assertEquals("Heading & Title", doc.title)
        assertEquals(2, doc.paragraphs.size)
        assertTrue(doc.paragraphs[0].contains("First <para> with &lt; literal."))
        assertTrue(doc.paragraphs.none { it.contains("evil") })
    }

    @Test
    fun epubParserReadsOpfSpineInOrder() {
        val parsed = ZipFile(epubFixtureZip()).use { EpubParser.parse(it) }
        assertEquals("Lantern Test", parsed.title)
        assertEquals("E. Tester", parsed.author)
        assertEquals("EPUB", parsed.format)
        assertEquals(2, parsed.chapters.size)
        assertEquals("The Arrival", parsed.chapters[0].title)
        assertEquals("The Emberglass Secret", parsed.chapters[1].title)
        val chapter1Sentences = parsed.chapters[0].paragraphs.flatten()
        assertTrue(chapter1Sentences.contains("Dr. Mara lit the lamp."))
        assertTrue(chapter1Sentences.none { it.contains("must not appear") })
        assertTrue(parsed.chapters[1].paragraphs.flatten().any { it.contains("emberglass") })
        // m-04: no language/direction in the OPF → defaults, not hardcoded
        // garbage — and the import persists them (was 'LTR', 'en' always).
        assertEquals("en", parsed.languageTag)
        assertEquals("LTR", parsed.readingDirection)
    }

    @Test
    fun epubParserReadsLanguageAndDirectionAndImportPersistsThem() {
        // m-04: Arabic RTL book — dc:language ar-EG + rtl spine.
        val container = """<?xml version="1.0"?>
            <container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>"""
        val opf = """<?xml version="1.0"?>
            <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:title>RTL Test</dc:title>
                <dc:creator>A. Tester</dc:creator>
                <dc:language>ar-EG</dc:language>
              </metadata>
              <manifest>
                <item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
              </manifest>
              <spine page-progression-direction="rtl">
                <itemref idref="ch1"/>
              </spine>
            </package>"""
        val ch1 = """<html><body><h1>Chapter One</h1><p>First sentence here. Second one follows.</p></body></html>"""
        val zip = tempZip(
            linkedMapOf(
                "META-INF/container.xml" to container.toByteArray(Charsets.UTF_8),
                "OEBPS/content.opf" to opf.toByteArray(Charsets.UTF_8),
                "OEBPS/ch1.xhtml" to ch1.toByteArray(Charsets.UTF_8)
            )
        )
        val parsed = ZipFile(zip).use { EpubParser.parse(it) }
        assertEquals("ar", parsed.languageTag)
        assertEquals("RTL", parsed.readingDirection)
        bookDb.importParsedBook(parsed, "rtl-book", "test://rtl")
        val row = bookExec.query(
            "SELECT reading_direction, language_tag FROM books WHERE book_id = ?",
            listOf("rtl-book")
        ).single()
        assertEquals("RTL", row["reading_direction"])
        assertEquals("ar", row["language_tag"])
    }

    @Test
    fun epubEntryOverEightMbIsRejected() {
        // m-05: a single XHTML chapter over the 8 MB bound fails with a
        // clear error instead of OOMing the import (readBytes was unbounded).
        val container = """<?xml version="1.0"?>
            <container><rootfiles><rootfile full-path="OEBPS/content.opf"/></rootfiles></container>"""
        val opf = """<?xml version="1.0"?>
            <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:title>Big Test</dc:title>
                <dc:creator>A. Tester</dc:creator>
              </metadata>
              <manifest>
                <item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
              </manifest>
              <spine><itemref idref="ch1"/></spine>
            </package>"""
        val big = "<html><body><p>" + "x".repeat(8 * 1024 * 1024 + 1) + "</p></body></html>"
        val zip = tempZip(
            linkedMapOf(
                "META-INF/container.xml" to container.toByteArray(Charsets.UTF_8),
                "OEBPS/content.opf" to opf.toByteArray(Charsets.UTF_8),
                "OEBPS/ch1.xhtml" to big.toByteArray(Charsets.UTF_8)
            )
        )
        val error = runCatching { ZipFile(zip).use { EpubParser.parse(it) } }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(error!!.message!!.contains("too large"))
    }

    @Test
    fun naturalOrderSortsPagesByValue() {
        assertTrue(NaturalOrder.compare("page2.jpg", "page10.jpg") < 0)
        assertTrue(NaturalOrder.compare("p1", "p02") < 0)
        assertTrue(NaturalOrder.compare("Page3", "page20") < 0)
        val sorted = listOf("page10.jpg", "page2.jpg", "page1.jpg").sortedWith(NaturalOrder)
        assertEquals(listOf("page1.jpg", "page2.jpg", "page10.jpg"), sorted)
    }

    @Test
    fun cbzParserListsOnlyImagesInReadingOrder() {
        val zipFile = tempZip(
            linkedMapOf(
                "page10.jpg" to byteArrayOf(1),
                "page2.jpg" to byteArrayOf(2),
                "page1.jpg" to byteArrayOf(3),
                "__MACOSX/page1.jpg" to byteArrayOf(4),
                "Thumbs.db" to byteArrayOf(5),
                "notes.txt" to byteArrayOf(6),
                "sub/page3.png" to byteArrayOf(7)
            )
        )
        val pages = ZipFile(zipFile).use { CbzParser.pageEntries(it) }
        assertEquals(
            listOf("page1.jpg", "page2.jpg", "page10.jpg", "sub/page3.png"),
            pages.map { it.name }
        )
    }

    @Test
    fun downsamplingNeverUpsamplesAndHalvesBothAxes() {
        assertEquals(1, ImageDownsampling.calculateInSampleSize(800, 600, 1000, 1000))
        assertEquals(2, ImageDownsampling.calculateInSampleSize(4000, 3000, 1000, 1000))
        assertEquals(2, ImageDownsampling.calculateInSampleSize(4000, 6000, 1080, 1080))
        assertEquals(8, ImageDownsampling.calculateInSampleSize(8000, 8000, 1000, 1000))
        assertEquals(1, ImageDownsampling.calculateInSampleSize(0, 0, 1000, 1000))
    }

    @Test
    fun libraryListsEpubAndComicWithProgressAndSpoilerGateIntact() = runBlocking {
        val parsed = ZipFile(epubFixtureZip()).use { EpubParser.parse(it) }
        val epubCount = bookDb.importParsedBook(parsed, "epub-book-id", "content://test.epub")
        assertEquals(4, epubCount) // 2 sentences ch1 p1 + 1 ch1 p2 + 1 ch2
        val comicPages = bookDb.importComic(
            bookId = "comic-book-id",
            title = "Test Comic",
            author = "Unknown",
            format = "CBZ",
            sourceUri = "content://test.cbz",
            pageCount = 12
        )
        assertEquals(12, comicPages)

        userDb.saveProgress(ReadingProgress("epub-book-id", 2, "ch00:001:000"))
        userDb.saveProgress(ReadingProgress("comic-book-id", 7, "page:7"))

        val library = bookDb.libraryBooks()
        assertEquals(2, library.size)
        val epub = library.first { it.bookId == "epub-book-id" }
        assertEquals(BookFormat.EPUB, epub.format)
        assertEquals(4, epub.totalSentences)
        assertFalse(epub.isComic)
        val comic = library.first { it.bookId == "comic-book-id" }
        assertEquals(BookFormat.CBZ, comic.format)
        assertEquals(12, comic.totalPages)
        assertTrue(comic.isComic)

        val progress = userDb.allProgress().associateBy { it.bookId }
        assertEquals(2, progress["epub-book-id"]!!.currentGlobalOrder)
        assertEquals(7, progress["comic-book-id"]!!.currentGlobalOrder)

        // Re-import is a no-op and preserves progress (WO-001 rule, generalized).
        assertEquals(4, bookDb.importParsedBook(parsed, "epub-book-id", "content://test.epub"))
        assertEquals(4, bookDb.sentences("epub-book-id").size)
        assertEquals(2, userDb.readingProgress("epub-book-id")!!.currentGlobalOrder)

        // Spoiler barrier still enforced by SQL on imported EPUB text:
        // chapter 2 twist token at end-of-chapter-1 cursor (order 2) → no hits.
        val rag = SqliteFts5RagEngine(bookExec)
        val endOfChapter1 = bookDb.chapters("epub-book-id").first { it.chapterIdx == 0 }.endOrder
        assertTrue(rag.searchUpToCursor("epub-book-id", "emberglass", endOfChapter1).isEmpty())
        assertTrue(rag.searchUpToCursor("epub-book-id", "emberglass", 99).isNotEmpty())
    }

    @Test
    fun txtImporterProducesSentencesThroughSharedPath() {
        val importer = TxtBookImporter(bookDb)
        val bookId = importer.import(
            text = "First para has two sentences. Yes it does.\n\nSecond para here.",
            title = "Plain Text",
            bookId = "txt-book-id",
            sourceUri = "content://test.txt"
        )
        assertEquals("txt-book-id", bookId)
        val sentences = bookDb.sentences("txt-book-id")
        assertEquals(3, sentences.size)
        assertEquals("First para has two sentences.", sentences[0].text)
    }

    @Test
    fun nonZipBinaryIsRejectedAndReimportAfterRejectionSucceeds() {
        // Fake-PDF blob: %PDF- header + binary junk with NUL bytes (B-01).
        val fakePdf = "%PDF-1.7\n%\u00e2\u00e3\u00cf\u00d3\n".toByteArray(Charsets.UTF_8) +
            ByteArray(64) { 0 } +
            "binary junk stream".toByteArray(Charsets.UTF_8)
        try {
            TextSniffer.requirePlainText(fakePdf)
            fail("Fake-PDF bytes must be rejected, not imported as TXT")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("Unsupported file"))
        }
        assertFalse(TextSniffer.isPlainText(fakePdf))
        // Random binary bytes (no NUL, invalid UTF-8) are rejected too.
        assertFalse(TextSniffer.isPlainText(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x41, 0x80.toByte())))

        // The rejection inserted nothing, so the book_id is not poisoned:
        // a later valid import under the SAME book id succeeds.
        assertFalse(bookDb.bookExists("pdf-book-id"))
        val importer = TxtBookImporter(bookDb)
        importer.import(
            text = "A real sentence here. And another one.",
            title = "Plain Text",
            bookId = "pdf-book-id",
            sourceUri = "content://test.txt"
        )
        assertEquals(2, bookDb.sentences("pdf-book-id").size)
    }

    @Test
    fun plainTextSnifferAcceptsCleanUtf8AndStripsBom() {
        val text = "First sentence here. Second sentence here."
        assertEquals(text, TextSniffer.requirePlainText(text.toByteArray(Charsets.UTF_8)))
        assertTrue(TextSniffer.isPlainText(text.toByteArray(Charsets.UTF_8)))
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
            text.toByteArray(Charsets.UTF_8)
        assertEquals(text, TextSniffer.requirePlainText(bom))
    }
}
