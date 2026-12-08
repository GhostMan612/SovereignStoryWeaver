package com.sovereign.storyweaver.data

/**
 * Clean-room Bubble Zoom index (copy-C C1) — IDEAS-ONLY from Google Play
 * Books Bubble Zoom (proprietary, §8 A1 of the REA report): an ordered rect
 * list `{x,y,w,h, readingOrder}`; scale so the bubble width is ≈ 85–95% of
 * the viewport, capped ~4×; the full page stays visible underneath (the
 * zoom is a transform of the whole-page bitmap, never a crop); advancing
 * past the last bubble goes to the next page.
 *
 * The zoom math, the session state machine, and the sidecar store below are
 * StoryWeaver's own code, written from that spec. Detection itself lives in
 * [PanelDetector] (v1 grid heuristic) and [BubbleOcrIndexer] (v1 OCR-block
 * clustering — the production producer, wired to the WO-007 pipeline),
 * with the v2 GGUF/vision detector spec'd in docs/rea-copy-c/C1-panel-zoom.md
 * — NOT built here.
 *
 * Spoiler rule for bubble OCR text: text indexed from a bubble carries its
 * page/bubble position and is never surfaced from bubbles the reader has
 * not reached ([BubbleOcrText.visibleUpTo] is the gate; the store query
 * enforces the same bound in SQL).
 */

/** One speech bubble on a page, in reading order. */
data class BubbleRect(
    val rect: NormalizedRect,
    val readingOrder: Int,
    /** 'heuristic' | 'gguf-vision' | 'manual' — which detector produced this rect. */
    val source: String = "heuristic"
)

/** Result of advancing the zoom sequence. */
sealed interface BubbleAdvance {
    /** Zoom to the next bubble on this page. */
    data class NextBubble(val bubble: BubbleRect) : BubbleAdvance

    /** No more bubbles on this page — the reader moves to the next page. */
    data object NextPage : BubbleAdvance
}

/**
 * Pure zoom-session state machine for one page. Holds no bitmaps and no
 * Android state; the Compose viewport renders [currentScale] /
 * [currentTranslation] as a graphicsLayer transform over the whole-page
 * image, so the full page stays visible underneath the zoom.
 */
class BubbleZoomSession(
    val bubbles: List<BubbleRect>,
    val viewportWidthPx: Int,
    val viewportHeightPx: Int
) {
    init {
        require(viewportWidthPx > 0 && viewportHeightPx > 0) { "viewport must be non-empty" }
        require(bubbles == bubbles.sortedBy { it.readingOrder }) { "bubbles must be in reading order" }
    }

    /** Index of the bubble currently zoomed, or -1 for the full page. */
    var currentIndex: Int = -1
        private set

    val currentBubble: BubbleRect? get() = bubbles.getOrNull(currentIndex)
    val isZoomed: Boolean get() = currentIndex >= 0

    /**
     * Scale for [bubble]: bubble width lands at [TARGET_WIDTH_FRACTION] of
     * the viewport (85–95% band; 90% target), capped at [MAX_SCALE]×, and
     * reduced further when the bubble would otherwise overflow the viewport
     * height. Scale 1.0 means "no zoom".
     */
    fun scaleFor(bubble: BubbleRect): Float {
        val bubbleWpx = (bubble.rect.w * viewportWidthPx).coerceAtLeast(1f)
        val bubbleHpx = (bubble.rect.h * viewportHeightPx).coerceAtLeast(1f)
        val byWidth = TARGET_WIDTH_FRACTION * viewportWidthPx / bubbleWpx
        val byHeight = MAX_HEIGHT_FRACTION * viewportHeightPx / bubbleHpx
        return minOf(byWidth, byHeight, MAX_SCALE).coerceAtLeast(1f)
    }

    /**
     * Translation (px) that centres [bubble] in the viewport at [scale].
     * First value is X, second is Y. The page image is scaled about its
     * top-left origin by graphicsLayer, so the translation is
     * viewportCentre − scale × bubbleCentre.
     */
    fun translationFor(bubble: BubbleRect, scale: Float): Pair<Float, Float> {
        val cx = bubble.rect.centerX * viewportWidthPx
        val cy = bubble.rect.centerY * viewportHeightPx
        return (viewportWidthPx / 2f - scale * cx) to (viewportHeightPx / 2f - scale * cy)
    }

    /** Long-press enters the zoom on the first bubble (no-op when there are none). */
    fun enter(): BubbleRect? {
        if (bubbles.isEmpty()) return null
        currentIndex = 0
        return bubbles[0]
    }

    /** Advance one bubble; past the last bubble the session ends and the page turns. */
    fun advance(): BubbleAdvance {
        if (currentIndex < 0) return enter()?.let { BubbleAdvance.NextBubble(it) } ?: BubbleAdvance.NextPage
        val next = currentIndex + 1
        return if (next < bubbles.size) {
            currentIndex = next
            BubbleAdvance.NextBubble(bubbles[next])
        } else {
            currentIndex = -1
            BubbleAdvance.NextPage
        }
    }

    /** Exit the zoom back to the full page. */
    fun exit() {
        currentIndex = -1
    }

    /**
     * Play Books double-tap mechanism (round 3): the tap point, in
     * normalized page coordinates, hit-tests the stored bubble rects by
     * rectangle containment. Returns the first bubble in reading order
     * containing the point, or null when the tap lands on no bubble (the
     * caller falls back to a plain zoom / page tap). The Compose
     * double-tap gesture that calls this is laptop-only; this function is
     * the pure, JVM-tested half.
     */
    fun hitTest(x: Float, y: Float): BubbleRect? =
        bubbles.firstOrNull { it.rect.contains(x, y) }

    /**
     * Enter the zoom directly on [bubble] (the double-tap path: hit-test,
     * then zoom to the hit bubble). Returns false and changes nothing when
     * the bubble is not in this session.
     */
    fun zoomTo(bubble: BubbleRect): Boolean {
        val idx = bubbles.indexOf(bubble)
        if (idx < 0) return false
        currentIndex = idx
        return true
    }

    companion object {
        const val TARGET_WIDTH_FRACTION = 0.90f
        const val MAX_HEIGHT_FRACTION = 0.95f
        const val MAX_SCALE = 4.0f
    }
}

/** OCR text captured from one bubble, anchored to its page/bubble position. */
data class BubbleOcrText(
    val bookId: String,
    val pageIdx: Int,
    val bubbleOrder: Int,
    val text: String
) {
    companion object {
        /**
         * Spoiler gate for bubble OCR: only text from bubbles the reader has
         * actually reached (same page and bubble order at or before the
         * reached bubble; any earlier page entirely) may be surfaced — to
         * narration, Q&A, or search. Unreached bubbles stay invisible.
         */
        fun visibleUpTo(
            texts: List<BubbleOcrText>,
            reachedPageIdx: Int,
            reachedBubbleOrder: Int
        ): List<BubbleOcrText> = texts.filter { text ->
            text.pageIdx < reachedPageIdx ||
                (text.pageIdx == reachedPageIdx && text.bubbleOrder <= reachedBubbleOrder)
        }
    }
}

/**
 * Per-book sidecar store for detected panels + bubbles (book_content.db).
 * Panels reuse the existing `comic_panels` table (replacing the full-page
 * placeholder rows `importComic` writes); bubbles live in the new
 * `comic_bubbles` table (schema/book_content_v1.sql, copy-C C1). Detection
 * runs once at import; the sidecar is keyed by book_id so a re-import
 * rebuilds it, and a better detector can overwrite it without touching
 * the book bytes.
 *
 * All functions are blocking; callers must dispatch on Dispatchers.IO,
 * like [BookContentDatabase].
 */
class ComicLayoutStore(private val sql: SqlExecutor) {

    /** Replace the panel rows for one page with the detected panels (reading order kept). */
    fun putPanels(bookId: String, pageIdx: Int, panels: List<DetectedPanel>) {
        sql.inTransaction {
            sql.execute("DELETE FROM comic_panels WHERE book_id = ? AND page_idx = ?", listOf(bookId, pageIdx))
            panels.forEach { panel ->
                sql.execute(
                    """
                    INSERT INTO comic_panels (book_id, page_idx, panel_order, rect_norm_json, has_dialogue, scene_caption)
                    VALUES (?, ?, ?, ?, 1, NULL)
                    """.trimIndent(),
                    listOf(bookId, pageIdx, panel.readingOrder, panel.rect.toJsonArray())
                )
            }
            if (panels.isEmpty()) {
                // No detectable panels: keep the full-page fallback so the
                // viewport still has exactly one panel row per page.
                sql.execute(
                    """
                    INSERT INTO comic_panels (book_id, page_idx, panel_order, rect_norm_json, has_dialogue, scene_caption)
                    VALUES (?, ?, 0, '[0,0,1,1]', 1, NULL)
                    """.trimIndent(),
                    listOf(bookId, pageIdx)
                )
            }
        }
    }

    fun panelsForPage(bookId: String, pageIdx: Int): List<DetectedPanel> =
        sql.query(
            """
            SELECT panel_order, rect_norm_json FROM comic_panels
            WHERE book_id = ? AND page_idx = ? ORDER BY panel_order ASC
            """.trimIndent(),
            listOf(bookId, pageIdx)
        ).mapNotNull { row ->
            NormalizedRect.fromJsonArray(row.stringAt("rect_norm_json"))?.let { rect ->
                DetectedPanel(rect, row.intAt("panel_order"))
            }
        }

    /** Replace the bubble rows for one page with the detected bubbles. */
    fun putBubbles(bookId: String, pageIdx: Int, bubbles: List<BubbleRect>) {
        sql.inTransaction {
            sql.execute("DELETE FROM comic_bubbles WHERE book_id = ? AND page_idx = ?", listOf(bookId, pageIdx))
            bubbles.forEach { bubble ->
                sql.execute(
                    """
                    INSERT INTO comic_bubbles (book_id, page_idx, bubble_order, rect_norm_json, ocr_text, source)
                    VALUES (?, ?, ?, ?, NULL, ?)
                    """.trimIndent(),
                    listOf(bookId, pageIdx, bubble.readingOrder, bubble.rect.toJsonArray(), bubble.source)
                )
            }
        }
    }

    fun bubblesForPage(bookId: String, pageIdx: Int): List<BubbleRect> =
        sql.query(
            """
            SELECT bubble_order, rect_norm_json, source FROM comic_bubbles
            WHERE book_id = ? AND page_idx = ? ORDER BY bubble_order ASC
            """.trimIndent(),
            listOf(bookId, pageIdx)
        ).mapNotNull { row ->
            NormalizedRect.fromJsonArray(row.stringAt("rect_norm_json"))?.let { rect ->
                BubbleRect(rect, row.intAt("bubble_order"), row.stringAt("source"))
            }
        }

    /**
     * L-08 wiring: every indexed bubble of [bookId], grouped by page in
     * reading order (one query instead of a per-page round trip). Pages with
     * no bubbles are absent from the map; the caller feeds it straight into
     * `ComicViewport(bubblesByPage = ...)`.
     */
    fun bubblesForBook(bookId: String): Map<Int, List<BubbleRect>> =
        sql.query(
            """
            SELECT page_idx, bubble_order, rect_norm_json, source FROM comic_bubbles
            WHERE book_id = ? ORDER BY page_idx ASC, bubble_order ASC
            """.trimIndent(),
            listOf(bookId)
        ).mapNotNull { row ->
            NormalizedRect.fromJsonArray(row.stringAt("rect_norm_json"))?.let { rect ->
                row.intAt("page_idx") to BubbleRect(rect, row.intAt("bubble_order"), row.stringAt("source"))
            }
        }.groupBy({ it.first }, { it.second })

    /** Store OCR text for one bubble (position-anchored; see [BubbleOcrText]). */
    fun putBubbleText(bookId: String, pageIdx: Int, bubbleOrder: Int, text: String) {
        sql.execute(
            "UPDATE comic_bubbles SET ocr_text = ? WHERE book_id = ? AND page_idx = ? AND bubble_order = ?",
            listOf(text, bookId, pageIdx, bubbleOrder)
        )
    }

    /**
     * Bubble OCR text the reader has reached — SQL enforces the same bound
     * as [BubbleOcrText.visibleUpTo] (defense in depth: the caller filters
     * again before surfacing).
     */
    fun bubbleTextsUpTo(bookId: String, reachedPageIdx: Int, reachedBubbleOrder: Int): List<BubbleOcrText> =
        sql.query(
            """
            SELECT page_idx, bubble_order, ocr_text FROM comic_bubbles
            WHERE book_id = ? AND ocr_text IS NOT NULL
              AND (page_idx < ? OR (page_idx = ? AND bubble_order <= ?))
            ORDER BY page_idx ASC, bubble_order ASC
            """.trimIndent(),
            listOf(bookId, reachedPageIdx, reachedPageIdx, reachedBubbleOrder)
        ).map { row ->
            BubbleOcrText(bookId, row.intAt("page_idx"), row.intAt("bubble_order"), row.stringAt("ocr_text"))
        }

    /**
     * Per-page bubble-index version stamp (round 3 — the Play Books
     * panelization-version concept: region data is versioned with the
     * content so a detector upgrade invalidates stale regions). The stamp
     * is per page because indexing runs lazily per page; the pipeline
     * re-indexes a page whose stored version differs from
     * [BubbleOcrIndexer.BUBBLE_INDEX_VERSION]. A page with no bubbles at
     * all still gets a stamp, so "indexed, none found" is distinguishable
     * from "never indexed".
     */
    fun putBubbleIndexVersion(bookId: String, pageIdx: Int, version: String, indexedAtEpochMs: Long = System.currentTimeMillis()) {
        sql.execute(
            """
            INSERT INTO bubble_index_versions (book_id, page_idx, detector_version, indexed_at_epoch_ms)
            VALUES (?, ?, ?, ?)
            ON CONFLICT(book_id, page_idx) DO UPDATE SET
                detector_version = excluded.detector_version,
                indexed_at_epoch_ms = excluded.indexed_at_epoch_ms
            """.trimIndent(),
            listOf(bookId, pageIdx, version, indexedAtEpochMs)
        )
    }

    /** Stored bubble-index version for one page, or null when never indexed. */
    fun bubbleIndexVersion(bookId: String, pageIdx: Int): String? =
        sql.query(
            "SELECT detector_version FROM bubble_index_versions WHERE book_id = ? AND page_idx = ?",
            listOf(bookId, pageIdx)
        ).firstOrNull()?.stringAt("detector_version")
}
