package com.sovereign.storyweaver

import com.sovereign.storyweaver.data.BubbleOcrIndexer
import com.sovereign.storyweaver.data.BubbleRect
import com.sovereign.storyweaver.data.BubbleZoomSession
import com.sovereign.storyweaver.data.ComicLayoutStore
import com.sovereign.storyweaver.data.DetectedPanel
import com.sovereign.storyweaver.data.NormalizedRect
import com.sovereign.storyweaver.data.OcrBlock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection

/** Copy-C C1 round 3: v1 bubble-index producer, tap-point hit-test, version stamp. */
class BubbleSidecarTest {

    private fun panel(x: Float, y: Float, w: Float, h: Float, order: Int) =
        DetectedPanel(NormalizedRect(x, y, w, h), order)

    private fun block(x: Float, y: Float, w: Float, h: Float, text: String) =
        OcrBlock(NormalizedRect(x, y, w, h), text)

    private fun assertRect(expected: NormalizedRect, actual: NormalizedRect) {
        assertEquals(expected.x, actual.x, 0.001f)
        assertEquals(expected.y, actual.y, 0.001f)
        assertEquals(expected.w, actual.w, 0.001f)
        assertEquals(expected.h, actual.h, 0.001f)
    }

    @Test
    fun closeBlocksMergeAndFarBlocksStaySeparate() {
        val panels = listOf(panel(0f, 0f, 1f, 1f, 0))
        val blocks = listOf(
            block(0.10f, 0.10f, 0.30f, 0.05f, "Hello"),
            block(0.10f, 0.16f, 0.30f, 0.05f, "world"),
            block(0.60f, 0.60f, 0.20f, 0.05f, "Far away")
        )
        val bubbles = BubbleOcrIndexer.buildBubbles(panels, blocks)
        assertEquals(2, bubbles.size)
        // Lines 1+2 merge: union (0.10,0.10,0.30,0.11) + 0.01 pad.
        assertEquals(0, bubbles[0].bubble.readingOrder)
        assertEquals("Hello\nworld", bubbles[0].text)
        assertRect(NormalizedRect(0.09f, 0.09f, 0.32f, 0.13f), bubbles[0].bubble.rect)
        assertEquals(1, bubbles[1].bubble.readingOrder)
        assertEquals("Far away", bubbles[1].text)
        assertRect(NormalizedRect(0.59f, 0.59f, 0.22f, 0.07f), bubbles[1].bubble.rect)
    }

    @Test
    fun blocksAreAssignedToNearestPanel() {
        val panels = listOf(
            panel(0f, 0f, 0.4f, 0.4f, 0),
            panel(0.6f, 0.6f, 0.4f, 0.4f, 1)
        )
        val blocks = listOf(
            block(0.43f, 0.43f, 0.04f, 0.04f, "near p0"),
            block(0.75f, 0.75f, 0.04f, 0.04f, "near p1")
        )
        val bubbles = BubbleOcrIndexer.buildBubbles(panels, blocks)
        assertEquals(listOf("near p0", "near p1"), bubbles.map { it.text })
        assertEquals(listOf(0, 1), bubbles.map { it.bubble.readingOrder })
    }

    @Test
    fun rtlOrdersBubblesRightToLeft() {
        val panels = listOf(panel(0f, 0f, 1f, 1f, 0))
        val blocks = listOf(
            block(0.10f, 0.10f, 0.20f, 0.05f, "left"),
            block(0.60f, 0.10f, 0.20f, 0.05f, "right")
        )
        val ltr = BubbleOcrIndexer.buildBubbles(panels, blocks, rtl = false)
        assertEquals(listOf("left", "right"), ltr.map { it.text })
        val rtl = BubbleOcrIndexer.buildBubbles(panels, blocks, rtl = true)
        assertEquals(listOf("right", "left"), rtl.map { it.text })
    }

    @Test
    fun bubbleRectIsPaddedAndClampedToPage() {
        val panels = listOf(panel(0f, 0f, 1f, 1f, 0))
        val bubbles = BubbleOcrIndexer.buildBubbles(
            panels, listOf(block(0.98f, 0.10f, 0.02f, 0.05f, "edge"))
        )
        assertEquals(1, bubbles.size)
        // Right pad would reach 1.01: clamped to the page edge.
        assertRect(NormalizedRect(0.97f, 0.09f, 0.03f, 0.07f), bubbles[0].bubble.rect)
    }

    @Test
    fun emptyInputsProduceNoBubbles() {
        val panels = listOf(panel(0f, 0f, 1f, 1f, 0))
        assertTrue(BubbleOcrIndexer.buildBubbles(emptyList(), listOf(block(0.1f, 0.1f, 0.1f, 0.1f, "x"))).isEmpty())
        assertTrue(BubbleOcrIndexer.buildBubbles(panels, emptyList()).isEmpty())
        assertTrue(BubbleOcrIndexer.buildBubbles(panels, listOf(block(0.1f, 0.1f, 0.1f, 0.1f, "   "))).isEmpty())
    }

    @Test
    fun interleavedBlocksFromOneBubbleStillMerge() {
        // Two lines of one bubble, with another bubble's line between them
        // in input order: pairwise proximity still clusters them.
        val panels = listOf(panel(0f, 0f, 1f, 1f, 0))
        val blocks = listOf(
            block(0.10f, 0.10f, 0.30f, 0.05f, "line one"),
            block(0.60f, 0.10f, 0.20f, 0.05f, "other"),
            block(0.10f, 0.16f, 0.30f, 0.05f, "line two")
        )
        val bubbles = BubbleOcrIndexer.buildBubbles(panels, blocks)
        assertEquals(2, bubbles.size)
        // Membership is what this test pins: the two lines cluster together
        // despite the interleaved input order. (Their sequence order is the
        // shared centre-banded orderForReading: the single-line bubble's
        // centre sits higher than the two-line bubble's, so it sorts first.
        // Known v1 row-banding quirk for tall-next-to-short neighbours.)
        assertEquals(setOf("line one\nline two", "other"), bubbles.map { it.text }.toSet())
    }

    // --- Tap-point hit-test (Play Books double-tap mechanism). ---

    @Test
    fun hitTestFindsBubbleAndZoomToEntersIt() {
        val bubbles = listOf(
            BubbleRect(NormalizedRect(0.1f, 0.1f, 0.2f, 0.1f), 0),
            BubbleRect(NormalizedRect(0.1f, 0.5f, 0.2f, 0.1f), 1)
        )
        val session = BubbleZoomSession(bubbles, 1000, 1400)
        assertEquals(bubbles[1], session.hitTest(0.15f, 0.55f))
        assertNull(session.hitTest(0.5f, 0.5f))
        assertNull(session.hitTest(0.05f, 0.05f))
        assertTrue(session.zoomTo(bubbles[1]))
        assertTrue(session.isZoomed)
        assertEquals(1, session.currentIndex)
        assertEquals(bubbles[1], session.currentBubble)
        assertFalse(session.zoomTo(BubbleRect(NormalizedRect(0.7f, 0.7f, 0.1f, 0.1f), 99)))
        assertEquals(1, session.currentIndex)
    }

    // --- Version stamp + builder-to-store round trip (real SQLite). ---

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
    fun bubbleIndexVersionRoundTrip() {
        assertNull(store.bubbleIndexVersion("book1", 0))
        store.putBubbleIndexVersion("book1", 0, BubbleOcrIndexer.BUBBLE_INDEX_VERSION)
        assertEquals(BubbleOcrIndexer.BUBBLE_INDEX_VERSION, store.bubbleIndexVersion("book1", 0))
        assertNull(store.bubbleIndexVersion("book1", 1))
        // A detector upgrade overwrites the stamp for the same page.
        store.putBubbleIndexVersion("book1", 0, "ocr-blocks-v2")
        assertEquals("ocr-blocks-v2", store.bubbleIndexVersion("book1", 0))
    }

    @Test
    fun builderToStoreRoundTripKeepsRectsAndGatesText() {
        val panels = listOf(panel(0f, 0f, 1f, 1f, 0))
        val blocks = listOf(
            block(0.10f, 0.10f, 0.30f, 0.05f, "Hello"),
            block(0.10f, 0.16f, 0.30f, 0.05f, "world"),
            block(0.60f, 0.60f, 0.20f, 0.05f, "secret spoiler")
        )
        val built = BubbleOcrIndexer.buildBubbles(panels, blocks)
        store.putBubbles("book1", 0, built.map { it.bubble })
        built.forEach { store.putBubbleText("book1", 0, it.bubble.readingOrder, it.text) }
        store.putBubbleIndexVersion("book1", 0, BubbleOcrIndexer.BUBBLE_INDEX_VERSION)
        val stored = store.bubblesForPage("book1", 0)
        // Rects round-trip through %.4f JSON, so compare with tolerance
        // rather than exact Float equality.
        assertEquals(built.size, stored.size)
        built.zip(stored).forEach { (expected, actual) ->
            assertEquals(expected.bubble.readingOrder, actual.readingOrder)
            assertEquals(expected.bubble.source, actual.source)
            assertRect(expected.bubble.rect, actual.rect)
        }
        assertEquals(
            listOf("Hello\nworld"),
            store.bubbleTextsUpTo("book1", 0, 0).map { it.text }
        )
        assertEquals(
            listOf("Hello\nworld", "secret spoiler"),
            store.bubbleTextsUpTo("book1", 0, 1).map { it.text }
        )
        assertEquals(BubbleOcrIndexer.BUBBLE_INDEX_VERSION, store.bubbleIndexVersion("book1", 0))
    }

    @Test
    fun bubblesForBookGroupsPagesInReadingOrder() {
        store.putBubbles(
            "book1", 0,
            listOf(
                BubbleRect(NormalizedRect(0.1f, 0.1f, 0.2f, 0.1f), 0),
                BubbleRect(NormalizedRect(0.1f, 0.4f, 0.2f, 0.1f), 1)
            )
        )
        store.putBubbles("book1", 1, emptyList())
        store.putBubbles(
            "book1", 2,
            listOf(BubbleRect(NormalizedRect(0.5f, 0.5f, 0.3f, 0.2f), 0))
        )
        val byPage = store.bubblesForBook("book1")
        // Pages with no bubbles are absent; grouped rows keep bubble order.
        assertEquals(setOf(0, 2), byPage.keys)
        assertEquals(listOf(0, 1), byPage.getValue(0).map { it.readingOrder })
        assertEquals(1, byPage.getValue(2).size)
        // And the per-page query agrees with the batched one.
        assertEquals(store.bubblesForPage("book1", 0), byPage.getValue(0))
    }

    @Test
    fun indexedPageWithNoBubblesStillStamps() {
        val panels = listOf(panel(0f, 0f, 1f, 1f, 0))
        val built = BubbleOcrIndexer.buildBubbles(panels, emptyList())
        assertTrue(built.isEmpty())
        store.putBubbles("book1", 0, emptyList())
        store.putBubbleIndexVersion("book1", 0, BubbleOcrIndexer.BUBBLE_INDEX_VERSION)
        assertTrue(store.bubblesForPage("book1", 0).isEmpty())
        assertEquals(BubbleOcrIndexer.BUBBLE_INDEX_VERSION, store.bubbleIndexVersion("book1", 0))
    }
}
