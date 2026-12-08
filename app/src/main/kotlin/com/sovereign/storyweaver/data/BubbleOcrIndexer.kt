package com.sovereign.storyweaver.data

/**
 * Copy-C C1 round 3 — v1 per-book bubble-index producer from WO-007 OCR output.
 *
 * The sidecar storage ([ComicLayoutStore], `comic_bubbles` table) and the
 * zoom session ([BubbleZoomSession]) shipped in copy-C C1 / WO-007, but
 * nothing in production ever populated the table: [comic.ComicOcrPipeline]
 * wrote panels + sentences only, and `PanelDetector.detectBubbles`
 * (luminance-grid heuristic) had no production caller. This object is the
 * missing producer, built on the output WO-007 already produces: ML Kit
 * text blocks with bounding boxes, assigned to panels.
 *
 * v1 producer rule (heuristic, deterministic, no model): OCR blocks whose
 * centres fall in a panel are clustered into bubbles. Blocks that nearly
 * touch — a bubble split into two ML Kit blocks — merge; blocks separated
 * by clear white space stay separate bubbles. Each bubble rect is the
 * union of its member block rects, padded slightly (the OCR box hugs the
 * lettering; the bubble outline is a little larger) and clamped to the
 * page. Bubble text is the member texts in reading order, joined with
 * newlines. Reading order is panel-major, then [PanelDetector.orderForReading]
 * within the panel — the same order the zoom session advances in.
 *
 * Limits of the v1 rule, stated plainly: a bubble whose text ML Kit splits
 * into blocks that are NOT adjacent in reading order (e.g. interleaved
 * columns) clusters by pairwise proximity instead, so it still merges when
 * the blocks nearly touch; a bubble with no detected text (empty bubble,
 * unrecognised lettering) produces no rect — the grid-based
 * [PanelDetector.detectBubbles] remains the fallback for that case and is
 * NOT wired here. Reading order within a panel uses
 * [PanelDetector.orderForReading] (centre-banded rows): a tall multi-line
 * bubble next to a short single-line bubble sorts after it, because its
 * centre sits lower even when the tops align. SFX lettering must be
 * filtered out by the caller ([comic.VisualSfxClassifier]) before calling
 * [buildBubbles]; this builder clusters whatever blocks it is given.
 *
 * Pure Kotlin — no Android dependencies, JVM-testable. The Android side
 * ([comic.ComicOcrPipeline]) adapts ML Kit block bounding boxes to
 * [OcrBlock] and persists the result via [ComicLayoutStore].
 */
data class OcrBlock(val rect: NormalizedRect, val text: String)

/** One indexed bubble: its zoom rect (with page-global reading order) plus its OCR text. */
data class IndexedBubble(val bubble: BubbleRect, val text: String)

object BubbleOcrIndexer {

    /** Sidecar version stamp (see [ComicLayoutStore.putBubbleIndexVersion]). */
    const val BUBBLE_INDEX_VERSION = "ocr-blocks-v1"

    /** Two blocks merge when the vertical gap between them is at most this fraction of the panel height. */
    const val MERGE_VERTICAL_GAP_FRACTION = 0.03f

    /** …and their horizontal intervals overlap by at least this fraction of the narrower block width. */
    const val MERGE_HORIZONTAL_OVERLAP_FRACTION = 0.5f

    /** Bubble rects are padded by this fraction of the page dimensions, then clamped to the panel. */
    const val BUBBLE_PAD_FRACTION = 0.01f

    /**
     * Builds the bubble index for one page.
     *
     * @param panels panels in reading order ([DetectedPanel.readingOrder]).
     * @param blocks OCR blocks for the page (dialogue only — SFX filtered by the caller).
     * @param rtl true for manga (right-to-left) reading order within a panel.
     * @return bubbles in page-global reading order, empty when there is nothing to index.
     */
    fun buildBubbles(
        panels: List<DetectedPanel>,
        blocks: List<OcrBlock>,
        rtl: Boolean = false
    ): List<IndexedBubble> {
        val usableBlocks = blocks.filter { it.text.isNotBlank() }
        if (panels.isEmpty() || usableBlocks.isEmpty()) return emptyList()
        val orderedPanels = panels.sortedBy { it.readingOrder }

        // Assign each block to a panel: centre-in-panel, else nearest panel
        // centre — the same rule ComicOcrPipeline.buildSpecs uses for text.
        val byPanel = Array(orderedPanels.size) { mutableListOf<OcrBlock>() }
        for (block in usableBlocks) {
            val cx = block.rect.centerX
            val cy = block.rect.centerY
            val idx = orderedPanels.indexOfFirst { panel ->
                cx in panel.rect.x..panel.rect.x + panel.rect.w &&
                    cy in panel.rect.y..panel.rect.y + panel.rect.h
            }.takeIf { it >= 0 } ?: orderedPanels.indices.minByOrNull { i ->
                val dx = orderedPanels[i].rect.centerX - cx
                val dy = orderedPanels[i].rect.centerY - cy
                dx * dx + dy * dy
            } ?: continue
            byPanel[idx] += block
        }

        val out = mutableListOf<IndexedBubble>()
        var order = 0
        orderedPanels.forEachIndexed { panelIdx, panel ->
            val panelBlocks = byPanel[panelIdx]
            if (panelBlocks.isEmpty()) return@forEachIndexed
            // Clusters are unordered (union-find); order them for reading
            // before assigning page-global bubble order.
            val orderedClusters = PanelDetector.orderForReading(
                clusterBlocks(panelBlocks, panel.rect),
                { cluster -> unionRect(cluster.map { it.rect }) },
                rtl
            )
            for (cluster in orderedClusters) {
                val ordered = PanelDetector.orderForReading(cluster, { it.rect }, rtl)
                val union = unionRect(ordered.map { it.rect })
                // Pad on all sides, then clamp to the page. (Clamping to
                // the panel would be wrong for a block assigned to its
                // nearest panel by centre: its rect may sit outside that
                // panel entirely. The bubble rect is the block's actual
                // location, so it may bleed slightly into a neighbouring
                // panel — acceptable at v1 fidelity.)
                val left = (union.x - BUBBLE_PAD_FRACTION).coerceAtLeast(0f)
                val top = (union.y - BUBBLE_PAD_FRACTION).coerceAtLeast(0f)
                val right = (union.x + union.w + BUBBLE_PAD_FRACTION).coerceAtMost(1f)
                val bottom = (union.y + union.h + BUBBLE_PAD_FRACTION).coerceAtMost(1f)
                val padded = NormalizedRect(left, top, right - left, bottom - top)
                out += IndexedBubble(
                    BubbleRect(padded, order++, source = "heuristic"),
                    ordered.joinToString("\n") { it.text }
                )
            }
        }
        return out
    }

    /**
     * Clusters blocks into bubbles by pairwise proximity (union-find):
     * two blocks merge when the lower one starts just below the upper one
     * with a small vertical gap and the two overlap horizontally. Order
     * does not matter, so interleaved blocks from one bubble still merge.
     */
    private fun clusterBlocks(blocks: List<OcrBlock>, panel: NormalizedRect): List<List<OcrBlock>> {
        val parent = IntArray(blocks.size) { it }
        fun find(i: Int): Int {
            var root = i
            while (parent[root] != root) root = parent[root]
            return root
        }
        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[rb] = ra
        }
        for (i in blocks.indices) {
            for (j in i + 1 until blocks.size) {
                if (mergesWith(blocks[i].rect, blocks[j].rect, panel)) union(i, j)
            }
        }
        return blocks.indices.groupBy { find(it) }.values.map { idxs -> idxs.map { blocks[it] } }
    }

    /** True when [b] continues [a]: [b] starts just below [a] (or vice versa) with horizontal overlap. */
    private fun mergesWith(a: NormalizedRect, b: NormalizedRect, panel: NormalizedRect): Boolean {
        val (upper, lower) = if (a.centerY <= b.centerY) a to b else b to a
        val verticalGap = lower.y - (upper.y + upper.h)
        if (verticalGap < 0f || verticalGap > MERGE_VERTICAL_GAP_FRACTION * panel.h) return false
        val overlapX = minOf(a.x + a.w, b.x + b.w) - maxOf(a.x, b.x)
        val narrower = minOf(a.w, b.w)
        return overlapX >= MERGE_HORIZONTAL_OVERLAP_FRACTION * narrower
    }

    private fun unionRect(rects: List<NormalizedRect>): NormalizedRect {
        val x = rects.minOf { it.x }
        val y = rects.minOf { it.y }
        val right = rects.maxOf { it.x + it.w }
        val bottom = rects.maxOf { it.y + it.h }
        return NormalizedRect(x, y, right - x, bottom - y)
    }
}
