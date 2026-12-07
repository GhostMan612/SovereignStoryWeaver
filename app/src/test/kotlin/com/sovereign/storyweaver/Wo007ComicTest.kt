package com.sovereign.storyweaver

import com.sovereign.storyweaver.comic.ComicTextNormalizer
import com.sovereign.storyweaver.comic.PanelSegmenter
import com.sovereign.storyweaver.comic.VisualSfxClassifier
import com.sovereign.storyweaver.data.BookContentDatabase
import com.sovereign.storyweaver.data.SqliteFts5RagEngine
import com.sovereign.storyweaver.domain.ReadingDirection
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection

/** WO-007 gates: panel LTR/RTL sort, splash fallback, text normalization, SFX classify, DB persistence, dead assets. */
class Wo007ComicTest {

    private lateinit var bookConn: Connection
    private lateinit var bookExec: JdbcSqlExecutor
    private lateinit var bookDb: BookContentDatabase

    @Before
    fun setUp() {
        val (bc, be) = TestDb.openInMemory()
        bookConn = bc; bookExec = be
        bookDb = BookContentDatabase(be, TestDb.schemaStatements("book_content_v1.sql"))
        bookDb.ensureSchema()
    }

    @After
    fun tearDown() {
        bookConn.close()
    }

    private data class Rect(val x0: Int, val y0: Int, val x1: Int, val y1: Int)

    private fun grid(width: Int, height: Int, inkRects: List<Rect>): IntArray {
        val lum = IntArray(width * height) { 255 }
        inkRects.forEach { r ->
            for (y in r.y0 until r.y1) {
                for (x in r.x0 until r.x1) lum[y * width + x] = 30
            }
        }
        return lum
    }

    private val quadrants = listOf(
        Rect(40, 40, 180, 180),
        Rect(220, 40, 360, 180),
        Rect(40, 220, 180, 360),
        Rect(220, 220, 360, 360)
    )

    @Test
    fun segmenterSortsPanelsLeftToRight() {
        val boxes = PanelSegmenter.segment(400, 400, grid(400, 400, quadrants), ReadingDirection.LTR)
        assertEquals(4, boxes.size)
        // TL, TR, BL, BR
        assertTrue(boxes[0].centerX < 0.5f && boxes[0].centerY < 0.5f)
        assertTrue(boxes[1].centerX > 0.5f && boxes[1].centerY < 0.5f)
        assertTrue(boxes[2].centerX < 0.5f && boxes[2].centerY > 0.5f)
        assertTrue(boxes[3].centerX > 0.5f && boxes[3].centerY > 0.5f)
    }

    @Test
    fun segmenterSortsPanelsRightToLeftForManga() {
        val boxes = PanelSegmenter.segment(400, 400, grid(400, 400, quadrants), ReadingDirection.RTL)
        assertEquals(4, boxes.size)
        // TR, TL, BR, BL
        assertTrue(boxes[0].centerX > 0.5f && boxes[0].centerY < 0.5f)
        assertTrue(boxes[1].centerX < 0.5f && boxes[1].centerY < 0.5f)
        assertTrue(boxes[2].centerX > 0.5f && boxes[2].centerY > 0.5f)
        assertTrue(boxes[3].centerX < 0.5f && boxes[3].centerY > 0.5f)
    }

    @Test
    fun segmenterFallsBackToFullPageForSplashAndBlank() {
        val splash = PanelSegmenter.segment(
            400, 400, grid(400, 400, listOf(Rect(10, 10, 390, 390))), ReadingDirection.LTR
        )
        assertEquals(1, splash.size)
        assertEquals(0f, splash[0].x, 0.001f)
        assertEquals(1f, splash[0].width, 0.001f)

        val blank = PanelSegmenter.segment(400, 400, IntArray(400 * 400) { 255 }, ReadingDirection.LTR)
        assertEquals(1, blank.size)
        assertEquals(1f, blank[0].width, 0.001f)
    }

    @Test
    fun comicTextNormalizerDehyphenatesAndSentenceCases() {
        assertEquals("Example", ComicTextNormalizer.normalize("EXAM-\nPLE"))
        assertEquals("The key is here!", ComicTextNormalizer.normalize("THE KEY IS HERE!"))
        assertEquals("example word", ComicTextNormalizer.normalize("exam-\nple word"))
        assertEquals("Elena lit the Lamp.", ComicTextNormalizer.normalize("Elena lit the Lamp."))
        assertEquals("Hello there friend.", ComicTextNormalizer.normalize("HELLO\nTHERE   FRIEND."))
    }

    @Test
    fun visualSfxClassifierMapsLetteringToTags() {
        assertEquals("distant_thunder_roll", VisualSfxClassifier.classify("BOOM!"))
        assertEquals("distant_thunder_roll", VisualSfxClassifier.classify("the walls crack... CRACK!"))
        assertEquals("heavy_wood_door_creak", VisualSfxClassifier.classify("CREAK"))
        assertEquals("page_turn_soft", VisualSfxClassifier.classify("whoosh"))
        assertEquals(null, VisualSfxClassifier.classify("Hello there friend"))
    }

    @Test
    fun comicPageReplacementPersistsPanelsSentencesAndChunks() = runBlocking {
        bookDb.importComic("comic-1", "Gate Comic", "Unknown", "CBZ", "content://gate.cbz", pageCount = 3)
        val specs = listOf(
            BookContentDatabase.ComicPanelSpec(
                x = 0.05f, y = 0.05f, width = 0.9f, height = 0.4f,
                dialogue = "Elena found the brass key. It was cold."
            ),
            BookContentDatabase.ComicPanelSpec(
                x = 0.05f, y = 0.55f, width = 0.9f, height = 0.4f,
                dialogue = "", sfxTag = "distant_thunder_roll"
            )
        )
        bookDb.replaceComicPage("comic-1", pageIdx = 0, panels = specs)
        assertTrue(bookDb.isPageSegmented("comic-1", 0))

        val panels = bookDb.comicPanels("comic-1").filter { it.pageIdx == 0 }
        assertEquals(2, panels.size)
        assertEquals(0.05f, panels[0].x, 0.001f)
        assertTrue(panels[0].hasDialogue)
        assertTrue(panels[1].hasDialogue) // SFX sentence counts as dialogue row flag

        val sentences = bookDb.sentences("comic-1")
        assertEquals(3, sentences.size) // 2 dialogue + 1 sfx
        assertEquals(listOf(0, 1, 10), sentences.map { it.globalOrder })
        assertEquals("sfx:distant_thunder_roll", sentences[2].speakerKey)
        assertEquals(0, sentences[0].pageIdx)
        assertTrue(sentences[0].bboxNormJson!!.contains("0.0500"))

        // Spoiler gate over comic sentences: page-1 twist invisible at page-0 cursor.
        bookDb.replaceComicPage(
            "comic-1", pageIdx = 1,
            panels = listOf(
                BookContentDatabase.ComicPanelSpec(
                    x = 0f, y = 0f, width = 1f, height = 1f,
                    dialogue = "The emberglass key glowed in her palm."
                )
            )
        )
        val rag = SqliteFts5RagEngine(bookExec)
        assertTrue(rag.searchUpToCursor("comic-1", "emberglass", currentGlobalOrder = 10).isEmpty())
        assertTrue(rag.searchUpToCursor("comic-1", "emberglass", currentGlobalOrder = 1000).isNotEmpty())
        // Panel chunk spans orders 0..1: gated out at cursor 0, visible at cursor 1.
        assertTrue(rag.searchUpToCursor("comic-1", "brass", currentGlobalOrder = 0).isEmpty())
        assertTrue(rag.searchUpToCursor("comic-1", "brass", currentGlobalOrder = 1).isNotEmpty())

        // Re-processing a page replaces rows instead of duplicating.
        bookDb.replaceComicPage("comic-1", pageIdx = 0, panels = specs)
        assertEquals(4, bookDb.sentences("comic-1").size) // 3 (p0) + 1 (p1), no duplicates
    }

    @Test
    fun everyAssetFileIsReferencedInManifest() {
        val manifest = RepoPaths.repoFile("manifests/assets_manifest.json").readText()
        val missing = mutableListOf<String>()
        fun walk(dir: File, manifestPrefix: String) {
            dir.walkTopDown().filter { it.isFile }.forEach { file ->
                val rel = file.relativeTo(dir).path.replace("\\", "/")
                val manifestPath = "$manifestPrefix$rel"
                if (manifestPath.endsWith(".uid")) return@forEach
                if (!manifest.contains(manifestPath)) missing += manifestPath
            }
        }
        walk(RepoPaths.assetFile(""), "assets/")
        val godotRoot = RepoPaths.root.resolve("godot_room")
        godotRoot.walkTopDown()
            .filter { it.isFile && !it.path.contains(".godot") && !it.name.endsWith(".uid") }
            .forEach { file ->
                val rel = "godot_room/" + file.relativeTo(godotRoot).path.replace("\\", "/")
                if (!manifest.contains(rel)) missing += rel
            }
        assertTrue("Unreferenced assets: $missing", missing.isEmpty())
    }
}
