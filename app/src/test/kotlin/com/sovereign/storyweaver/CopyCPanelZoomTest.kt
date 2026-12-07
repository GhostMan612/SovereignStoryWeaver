package com.sovereign.storyweaver

import com.sovereign.storyweaver.data.BubbleAdvance
import com.sovereign.storyweaver.data.BubbleOcrText
import com.sovereign.storyweaver.data.BubbleRect
import com.sovereign.storyweaver.data.BubbleZoomSession
import com.sovereign.storyweaver.data.ComicLayoutStore
import com.sovereign.storyweaver.data.DetectedPanel
import com.sovereign.storyweaver.data.NormalizedRect
import com.sovereign.storyweaver.data.PanelDetector
import com.sovereign.storyweaver.data.SharedModelStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection

/** Copy-C C1: panel detection, Bubble Zoom math, sidecar store, GGUF-store degrade. */
class CopyCPanelZoomTest {

    // --- Synthetic page grids: white paper, black-ink hollow rectangles. ---

    private fun blankGrid(w: Int, h: Int): IntArray = IntArray(w * h) { 255 }

    /** Draws a 1px ink border rectangle; the interior stays enclosed white. */
    private fun drawHollowRect(grid: IntArray, w: Int, x0: Int, y0: Int, x1: Int, y1: Int) {
        for (x in x0..x1) {
            grid[y0 * w + x] = 0
            grid[y1 * w + x] = 0
        }
        for (y in y0..y1) {
            grid[y * w + x0] = 0
            grid[y * w + x1] = 0
        }
    }

    @Test
    fun enclosedWhiteRegionIsOnePanel() {
        val w = 40
        val h = 40
        val grid = blankGrid(w, h)
        drawHollowRect(grid, w, 5, 5, 34, 34)
        val panels = PanelDetector.detectPanels(grid, w, h)
        assertEquals(1, panels.size)
        val rect = panels[0].rect
        // Interior 6..33 in a 40px grid.
        assertTrue("x=${rect.x}", rect.x in 0.10f..0.20f)
        assertTrue("y=${rect.y}", rect.y in 0.10f..0.20f)
        assertTrue("w=${rect.w}", rect.w in 0.65f..0.75f)
        assertEquals(0, panels[0].readingOrder)
    }

    @Test
    fun blankPageHasNoPanels() {
        val panels = PanelDetector.detectPanels(blankGrid(30, 30), 30, 30)
        assertTrue(panels.isEmpty())
    }

    @Test
    fun twoPanelsOrderLeftToRightAndRightToLeft() {
        val w = 60
        val h = 30
        val grid = blankGrid(w, h)
        drawHollowRect(grid, w, 2, 2, 28, 27)
        drawHollowRect(grid, w, 32, 2, 58, 27)
        val ltr = PanelDetector.detectPanels(grid, w, h, rtl = false)
        assertEquals(2, ltr.size)
        assertTrue(ltr[0].rect.x < ltr[1].rect.x)
        val rtl = PanelDetector.detectPanels(grid, w, h, rtl = true)
        assertEquals(2, rtl.size)
        assertTrue(rtl[0].rect.x > rtl[1].rect.x)
    }

    @Test
    fun nestedBubbleIsNotAPanelButIsABubble() {
        val w = 40
        val h = 40
        val grid = blankGrid(w, h)
        drawHollowRect(grid, w, 2, 2, 37, 37) // panel
        drawHollowRect(grid, w, 8, 8, 20, 16) // bubble inside it
        val panels = PanelDetector.detectPanels(grid, w, h)
        assertEquals("bubble must not double as a panel", 1, panels.size)
        val bubbles = PanelDetector.detectBubbles(grid, w, h, panels[0].rect)
        assertEquals(1, bubbles.size)
        assertTrue(bubbles[0].w < panels[0].rect.w)
    }

    @Test
    fun normalizedRectJsonRoundTrip() {
        val rect = NormalizedRect(0.1f, 0.2f, 0.3f, 0.4f)
        assertEquals(rect, NormalizedRect.fromJsonArray(rect.toJsonArray()))
        assertNull(NormalizedRect.fromJsonArray("not-json"))
        assertNull(NormalizedRect.fromJsonArray("[0.1, 0.2]"))
    }

    @Test
    fun bubbleZoomScaleTargetsNinetyPercentCappedAtFour() {
        val viewport = 1000
        val session = BubbleZoomSession(
            bubbles = listOf(
                BubbleRect(NormalizedRect(0.05f, 0.05f, 0.20f, 0.10f), 0),
                BubbleRect(NormalizedRect(0.05f, 0.50f, 0.50f, 0.20f), 1)
            ),
            viewportWidthPx = viewport,
            viewportHeightPx = 1400
        )
        // Bubble 0: 0.90*1000/200 = 4.5 -> capped at 4x.
        assertEquals(4.0f, session.scaleFor(session.bubbles[0]), 0.001f)
        // Bubble 1: 0.90*1000/500 = 1.8x.
        assertEquals(1.8f, session.scaleFor(session.bubbles[1]), 0.001f)
    }

    @Test
    fun bubbleZoomAdvanceEndsAtNextPage() {
        val session = BubbleZoomSession(
            bubbles = listOf(
                BubbleRect(NormalizedRect(0.1f, 0.1f, 0.3f, 0.2f), 0),
                BubbleRect(NormalizedRect(0.1f, 0.5f, 0.3f, 0.2f), 1)
            ),
            viewportWidthPx = 1000,
            viewportHeightPx = 1400
        )
        assertEquals(session.bubbles[0], session.enter())
        assertTrue(session.isZoomed)
        val second = session.advance()
        assertTrue(second is BubbleAdvance.NextBubble)
        assertEquals(session.bubbles[1], (second as BubbleAdvance.NextBubble).bubble)
        assertEquals(BubbleAdvance.NextPage, session.advance())
        assertFalse(session.isZoomed)
    }

    @Test
    fun emptyBubbleListNeverZooms() {
        val session = BubbleZoomSession(emptyList(), 1000, 1400)
        assertNull(session.enter())
        assertEquals(BubbleAdvance.NextPage, session.advance())
    }

    @Test
    fun bubbleTranslationCentresTheBubble() {
        val session = BubbleZoomSession(
            bubbles = listOf(BubbleRect(NormalizedRect(0.4f, 0.4f, 0.2f, 0.2f), 0)),
            viewportWidthPx = 1000,
            viewportHeightPx = 1000
        )
        // Bubble centre is the viewport centre already: translation ~ 0 at scale 1.
        val (tx, ty) = session.translationFor(session.bubbles[0], 1f)
        assertEquals(0f, tx, 0.001f)
        assertEquals(0f, ty, 0.001f)
    }

    @Test
    fun bubbleOcrTextGatedToReachedBubbles() {
        val texts = listOf(
            BubbleOcrText("b", 0, 0, "first"),
            BubbleOcrText("b", 0, 1, "second"),
            BubbleOcrText("b", 1, 0, "next page")
        )
        val visible = BubbleOcrText.visibleUpTo(texts, reachedPageIdx = 0, reachedBubbleOrder = 0)
        assertEquals(listOf("first"), visible.map { it.text })
    }

    // --- Sidecar store (real SQLite via sqlite-jdbc, same SQL as on device). ---

    private lateinit var conn: Connection
    private lateinit var exec: JdbcSqlExecutor
    private lateinit var store: ComicLayoutStore

    @Before
    fun setUpDb() {
        val (c, e) = TestDb.openInMemory()
        conn = c
        exec = e
        TestDb.schemaStatements("book_content_v1.sql").forEach { exec.execute(it) }
        exec.execute(
            "INSERT INTO books (book_id, title, author, format, total_sentences, total_pages, source_uri, imported_at_epoch_ms) " +
                "VALUES ('book1', 'T', 'A', 'CBZ', 0, 2, 'u', 0)"
        )
        store = ComicLayoutStore(exec)
    }

    @After
    fun tearDownDb() {
        conn.close()
    }

    @Test
    fun layoutStoreRoundTripAndPanelReplace() {
        store.putPanels("book1", 0, listOf(DetectedPanel(NormalizedRect(0f, 0f, 0.5f, 0.5f), 0)))
        assertEquals(1, store.panelsForPage("book1", 0).size)
        store.putPanels("book1", 0, emptyList()) // no panels -> full-page fallback row
        val fallback = store.panelsForPage("book1", 0)
        assertEquals(1, fallback.size)
        assertEquals(NormalizedRect(0f, 0f, 1f, 1f), fallback[0].rect)
    }

    @Test
    fun bubbleTextOnlySurfacesUpToReachedBubble() {
        store.putBubbles(
            "book1", 0, listOf(
                BubbleRect(NormalizedRect(0.1f, 0.1f, 0.2f, 0.1f), 0),
                BubbleRect(NormalizedRect(0.1f, 0.5f, 0.2f, 0.1f), 1)
            )
        )
        store.putBubbleText("book1", 0, 0, "hello")
        store.putBubbleText("book1", 0, 1, "secret spoiler")
        assertEquals(listOf("hello"), store.bubbleTextsUpTo("book1", 0, 0).map { it.text })
        assertEquals(
            listOf("hello", "secret spoiler"),
            store.bubbleTextsUpTo("book1", 0, 1).map { it.text }
        )
    }

    @Test
    fun sharedModelStoreDegradesWithNoModel() {
        val tmp = File(System.getProperty("java.io.tmpdir"), "sw-no-gguf-${System.nanoTime()}")
        assertNull(SharedModelStore.findModel(tmp, "panel-detector.gguf"))
        assertTrue(SharedModelStore.availableModels(tmp).isEmpty())
        // Path traversal in a model name is never resolved.
        assertNull(SharedModelStore.findModel(tmp, "../secret.gguf"))
        assertEquals("Documents/.Sovereign_GGUFs", SharedModelStore.GGUF_DIR_RELATIVE)
    }
}
