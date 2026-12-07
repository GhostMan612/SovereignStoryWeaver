package com.sovereign.storyweaver

import com.sovereign.storyweaver.data.BookFormatDescriptors
import com.sovereign.storyweaver.data.BookModel
import com.sovereign.storyweaver.data.BookSource
import com.sovereign.storyweaver.data.CbrFormatPlugin
import com.sovereign.storyweaver.data.DocumentRegistry
import com.sovereign.storyweaver.data.FormatPlugin
import com.sovereign.storyweaver.data.PdfFormatPlugin
import com.sovereign.storyweaver.data.PluginSpan
import com.sovereign.storyweaver.data.ReaderPlugin
import com.sovereign.storyweaver.data.ReaderPluginRegistry
import com.sovereign.storyweaver.data.ReadingPosition
import com.sovereign.storyweaver.data.UserStateDatabase
import com.sovereign.storyweaver.data.WordCursor
import com.sovereign.storyweaver.data.toReadingPosition
import com.sovereign.storyweaver.data.toWordCursor
import com.sovereign.storyweaver.domain.BookFormat
import com.sovereign.storyweaver.domain.ReadingProgress
import java.io.File
import java.sql.Connection
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** Copy-C C3: weighted provider registry + FormatPlugin seam + word-cursor position. */
class CopyCDocumentRegistryTest {

    // --- Fixtures (same EPUB shape as Wo003ImportTest). ---

    private fun tempZip(entries: Map<String, ByteArray>): File {
        val file = File.createTempFile("copyc-c3-", ".zip")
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
              </manifest>
              <spine>
                <itemref idref="ch1"/>
              </spine>
            </package>"""
        val ch1 = """<html><body>
            <h1>The Arrival</h1>
            <p>Dr. Mara lit the lamp. The bay was calm.</p>
            </body></html>"""
        return tempZip(
            linkedMapOf(
                "META-INF/container.xml" to container.toByteArray(Charsets.UTF_8),
                "OEBPS/content.opf" to opf.toByteArray(Charsets.UTF_8),
                "OEBPS/ch1.xhtml" to ch1.toByteArray(Charsets.UTF_8)
            )
        )
    }

    private fun cbzFixtureZip(): File = tempZip(
        linkedMapOf(
            "page2.jpg" to byteArrayOf(1, 2),
            "page10.jpg" to byteArrayOf(3),
            "page1.jpg" to byteArrayOf(4),
            "notes.txt" to "not a page".toByteArray(Charsets.UTF_8)
        )
    )

    // --- Registry: weights, override, resolution. ---

    @Test
    fun defaultRegistryResolvesEpubCbzAndTxt() {
        val registry = DocumentRegistry.default()
        assertNotNull(registry.providerFor(BookFormat.EPUB))
        assertNotNull(registry.providerFor(BookFormat.CBZ))
        assertNotNull(registry.providerFor(BookFormat.TXT))
        // CBR and PDF are registered but have no engine: no available provider.
        assertNull(registry.providerFor(BookFormat.CBR))
        assertNull(registry.providerFor(BookFormat.PDF_TEXT))
    }

    @Test
    fun higherWeightProviderOutbidsDefault() {
        val registry = DocumentRegistry.default()
        val custom = object : FormatPlugin {
            override val supportedType: BookFormat = BookFormat.EPUB
            override fun readMetainfo(source: BookSource) = null
            override fun readModel(source: BookSource): BookModel =
                BookModel.Text(com.sovereign.storyweaver.data.ParsedBook("Custom", "X", "EPUB", emptyList()))
        }
        registry.register(BookFormat.EPUB, custom, weight = 200)
        assertEquals(custom, registry.providerFor(BookFormat.EPUB))
        // The default is still listed second.
        assertEquals(2, registry.providersFor(BookFormat.EPUB).size)
    }

    @Test
    fun registerRejectsMismatchedFormat() {
        val registry = DocumentRegistry.default()
        try {
            registry.register(BookFormat.CBZ, CbrFormatPlugin)
            fail("plugin claiming CBR must not register for CBZ")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun perFileOverrideBeatsWeight() {
        val registry = DocumentRegistry.default()
        // A .txt file that is really an EPUB (wrong extension): override wins.
        registry.setPerFileOverride("book-1", BookFormat.EPUB)
        val resolved = registry.resolve(
            BookSource.TextSource("not a zip", "book.txt"),
            overrideKey = "book-1"
        )
        assertEquals(BookFormat.EPUB, resolved?.supportedType)
        assertTrue(registry.clearPerFileOverride("book-1"))
        assertNull(registry.perFileOverride("book-1"))
        // Without the override the extension sniff resolves TXT.
        assertEquals(
            BookFormat.TXT,
            registry.resolve(BookSource.TextSource("hello.", "book.txt"))?.supportedType
        )
    }

    @Test
    fun resolveSniffsExtensionWhenNoHint() {
        val registry = DocumentRegistry.default()
        val epub = ZipFile(epubFixtureZip())
        epub.use {
            assertEquals(
                BookFormat.EPUB,
                registry.resolve(BookSource.ZipSource(it, "lantern.epub"))?.supportedType
            )
        }
        val cbz = ZipFile(cbzFixtureZip())
        cbz.use {
            assertEquals(
                BookFormat.CBZ,
                registry.resolve(BookSource.ZipSource(it, "issue.cbz"))?.supportedType
            )
        }
        assertNull(registry.resolve(BookSource.TextSource("x", "mystery.xyz")))
    }

    // --- Providers: readModel / readMetainfo. ---

    @Test
    fun epubProviderReadsModelAndMetainfo() {
        val registry = DocumentRegistry.default()
        val zip = ZipFile(epubFixtureZip())
        zip.use {
            val source = BookSource.ZipSource(it, "lantern.epub")
            val model = registry.providerFor(BookFormat.EPUB)!!.readModel(source)
            assertTrue(model is BookModel.Text)
            val book = (model as BookModel.Text).book
            assertEquals("Lantern Test", book.title)
            assertEquals("E. Tester", book.author)
            assertEquals("The Arrival", book.chapters.single().title)
            val meta = registry.providerFor(BookFormat.EPUB)!!.readMetainfo(source)
            assertEquals("Lantern Test", meta?.title)
            assertEquals(BookFormat.EPUB, meta?.format)
        }
    }

    @Test
    fun cbzProviderListsPagesInNaturalOrder() {
        val registry = DocumentRegistry.default()
        val zip = ZipFile(cbzFixtureZip())
        zip.use {
            val source = BookSource.ZipSource(it, "issue.cbz")
            val model = registry.providerFor(BookFormat.CBZ)!!.readModel(source)
            assertTrue(model is BookModel.Comic)
            val comic = model as BookModel.Comic
            assertEquals(listOf("page1.jpg", "page2.jpg", "page10.jpg"), comic.pageNames)
            assertEquals(3, comic.pageCount)
            assertEquals("issue", registry.providerFor(BookFormat.CBZ)!!.readMetainfo(source)?.title)
        }
    }

    @Test
    fun txtProviderBuildsParsedBook() {
        val registry = DocumentRegistry.default()
        val source = BookSource.TextSource("First sentence here.\n\nSecond paragraph now.", "notes.txt")
        val model = registry.providerFor(BookFormat.TXT)!!.readModel(source)
        assertTrue(model is BookModel.Text)
        assertEquals(1, (model as BookModel.Text).book.chapters.size)
        assertEquals(2, model.book.chapters.single().paragraphs.size)
    }

    @Test
    fun cbrAndPdfProvidersRefuseLoudly() {
        try {
            CbrFormatPlugin.readModel(BookSource.TextSource("x", "issue.cbr"))
            fail("CBR without an engine must throw")
        } catch (expected: UnsupportedOperationException) {
            assertTrue(expected.message!!.contains("CBR engine"))
        }
        try {
            PdfFormatPlugin.readModel(BookSource.TextSource("x", "doc.pdf"))
            fail("PDF without an engine must throw")
        } catch (expected: UnsupportedOperationException) {
            assertTrue(expected.message!!.contains("PDF engine"))
        }
        assertNull(CbrFormatPlugin.readMetainfo(BookSource.TextSource("x", "issue.cbr")))
        assertFalse(CbrFormatPlugin.isAvailable)
        assertFalse(PdfFormatPlugin.isAvailable)
    }

    @Test
    fun descriptorsCarryWeightsAndTextCapability() {
        assertEquals(100, BookFormatDescriptors.forFormat(BookFormat.EPUB).defaultWeight)
        assertEquals(100, BookFormatDescriptors.forFormat(BookFormat.CBR).defaultWeight)
        assertEquals(50, BookFormatDescriptors.forFormat(BookFormat.PDF_TEXT).defaultWeight)
        assertTrue(BookFormatDescriptors.forFormat(BookFormat.EPUB).textCapable)
        assertFalse(BookFormatDescriptors.forFormat(BookFormat.CBZ).textCapable)
        assertEquals(BookFormat.EPUB, BookFormatDescriptors.forExtension("epub")?.format)
        assertEquals(BookFormat.CBR, BookFormatDescriptors.forExtension("cbr")?.format)
        assertEquals(BookFormat.TXT, BookFormatDescriptors.forMimeType("text/plain")?.format)
    }

    // --- Word cursor + reading position. ---

    @Test
    fun wordCursorValidatesAndChecksBounds() {
        assertEquals(listOf("Dr.", "Mara", "lit"), WordCursor.wordsIn("Dr. Mara lit"))
        assertTrue(WordCursor(0, 1, 2).isWithin("Dr. Mara lit"))
        assertFalse(WordCursor(0, 5, 0).isWithin("Dr. Mara lit"))
        assertFalse(WordCursor(0, 0, 99).isWithin("Dr. Mara lit"))
        assertEquals(WordCursor(2, 0, 0), WordCursor.startOf(2))
        try {
            WordCursor(0, -1, 0)
            fail("negative wordIdx must throw")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun readingPositionProgressFraction() {
        val pos = ReadingPosition.forSentence("b1", 4, "ch00:000:004", 0, 10)
        assertEquals(5, pos.progressNumerator)
        assertEquals(10, pos.progressDenominator)
        assertEquals(0.5f, pos.progressFraction)
        val unknown = ReadingPosition("b1", 0, "ch00:000:000", null, null, 0, 0)
        assertEquals(0f, unknown.progressFraction)
        val over = ReadingPosition("b1", 0, "ch00:000:000", null, null, 12, 10)
        assertEquals(1f, over.progressFraction)
        val comic = ReadingPosition.forComicPage("b2", 2, 5)
        assertEquals(3, comic.progressNumerator)
        assertEquals(2, comic.pageIdx)
        assertNull(comic.wordCursor)
    }

    @Test
    fun readingPositionRoundTripsThroughProgress() {
        val pos = ReadingPosition(
            bookId = "b1", globalOrder = 7, sentenceId = "ch01:002:000",
            wordCursor = WordCursor(2, 3, 4), pageIdx = null,
            progressNumerator = 8, progressDenominator = 40
        )
        val progress = pos.toReadingProgress(playbackOffsetMs = 1234L)
        assertEquals(WordCursor(2, 3, 4), progress.toWordCursor())
        assertEquals(1234L, progress.playbackOffsetMs)
        val back = progress.toReadingPosition()
        assertEquals(pos.copy(), back.copy())
        // Sentence start (0,0,0) reads back as no cursor — both mean "start of sentence".
        val start = ReadingPosition.forSentence("b1", 0, "ch00:000:000", 0, 10).toReadingProgress()
        assertNull(start.toWordCursor())
    }

    // --- Plugin seam. ---

    private class StepPlugin : ReaderPlugin {
        override val pluginId: String = "test-stepper"
        override fun spanAt(position: ReadingPosition): PluginSpan? {
            val next = advance(position)
            return PluginSpan(position, next, "span@${position.globalOrder}", position.globalOrder)
        }

        override fun advance(position: ReadingPosition): ReadingPosition =
            position.copy(globalOrder = position.globalOrder + 1, progressNumerator = position.progressNumerator + 1)
    }

    @Test
    fun pluginRegistryLooksUpAndAdvances() {
        val registry = ReaderPluginRegistry()
        val plugin = StepPlugin()
        registry.register(plugin)
        assertEquals(plugin, registry.plugin("test-stepper"))
        assertEquals(listOf(plugin), registry.plugins())
        val pos = ReadingPosition.forSentence("b1", 3, "ch00:000:003", 0, 10)
        val span = plugin.spanAt(pos)!!
        assertEquals(3, span.sentenceOrder)
        assertEquals(4, span.end.globalOrder)
        assertTrue(registry.unregister("test-stepper"))
        assertNull(registry.plugin("test-stepper"))
    }

    // --- Reading DB: cursor persistence + migration. ---

    private lateinit var userConn: Connection
    private lateinit var userExec: JdbcSqlExecutor
    private lateinit var userDb: UserStateDatabase

    @Before
    fun setUpDb() {
        val (uc, ue) = TestDb.openInMemory()
        userConn = uc; userExec = ue
        userDb = UserStateDatabase(userExec, TestDb.schemaStatements("user_state_v1.sql"))
        userDb.ensureSchema()
    }

    @After
    fun tearDownDb() {
        userConn.close()
    }

    @Test
    fun progressRoundTripsWordCursor() {
        val progress = ReadingProgress(
            bookId = "b1", currentGlobalOrder = 7, currentSentenceId = "ch01:002:000",
            playbackOffsetMs = 500L, paragraphIdx = 2, wordIdx = 3, charIdx = 4,
            progressNumerator = 8, progressDenominator = 40
        )
        userDb.saveProgress(progress)
        val loaded = userDb.readingProgress("b1")!!
        assertEquals(progress, loaded)
        assertEquals(WordCursor(2, 3, 4), loaded.toWordCursor())
        assertEquals(1, userDb.allProgress().size)
    }

    @Test
    fun migrationAddsCursorColumnsToOldTable() {
        // Simulate a pre-C3 device DB: old-shape table, one row, no cursor columns.
        val (conn2, exec2) = TestDb.openInMemory()
        try {
            exec2.execute(
                """
                CREATE TABLE reading_progress (
                    book_id TEXT PRIMARY KEY,
                    current_global_order INTEGER NOT NULL DEFAULT 0,
                    current_sentence_id TEXT NOT NULL DEFAULT 'ch00:000:000',
                    playback_offset_ms INTEGER NOT NULL DEFAULT 0,
                    reading_direction_override TEXT,
                    updated_at_epoch_ms INTEGER NOT NULL
                ) STRICT
                """.trimIndent()
            )
            exec2.execute(
                "INSERT INTO reading_progress (book_id, current_global_order, current_sentence_id, playback_offset_ms, updated_at_epoch_ms) " +
                    "VALUES ('old1', 3, 'ch00:000:003', 0, 0)"
            )
            val migrated = UserStateDatabase(exec2, TestDb.schemaStatements("user_state_v1.sql"))
            migrated.ensureSchema()
            val columns = exec2.query("SELECT name FROM pragma_table_info('reading_progress')")
                .map { it["name"] as String }.toSet()
            assertTrue(columns.containsAll(setOf("paragraph_idx", "word_idx", "char_idx", "progress_numerator", "progress_denominator")))
            // The old row survives, reads back with zeroed cursor fields.
            val loaded = migrated.readingProgress("old1")!!
            assertEquals(3, loaded.currentGlobalOrder)
            assertEquals(0, loaded.wordIdx)
            assertNull(loaded.toWordCursor())
            // And a cursor now saves fine on the migrated table.
            migrated.saveProgress(loaded.copy(wordIdx = 2, progressNumerator = 4, progressDenominator = 9))
            assertEquals(2, migrated.readingProgress("old1")!!.wordIdx)
            // ensureSchema is idempotent — a second run adds nothing.
            migrated.ensureSchema()
        } finally {
            conn2.close()
        }
    }

    @Test
    fun newTablesExistInSchema() {
        val columns = userExec.query("SELECT name FROM pragma_table_info('reading_progress')")
            .map { it["name"] as String }.toSet()
        assertTrue(columns.containsAll(setOf("paragraph_idx", "word_idx", "char_idx", "progress_numerator", "progress_denominator")))
    }
}
