package com.sovereign.storyweaver.data

import java.io.File

/**
 * Clean-room panel detection (copy-C C1) — IDEAS-ONLY from:
 * - KOReader `koptinterface.lua` L797–812 (`getPanelFromPage`: page-bitmap-in
 *   → panel-rect-out) + `readerhighlight.lua` L1683 (long-press → zoom the
 *   panel rect), AGPL-3.0.
 * - Google Play Books Bubble Zoom (proprietary): ordered rect list
 *   `{x,y,w,h, readingOrder}`, bubble width ≈ 85–95% of viewport, capped
 *   ~4×, full page visible underneath, past last bubble → next page.
 *
 * Nothing was ported: no KOReader Lua/C, no Play Books code (none is
 * public). The contract reimplemented here is only "bitmap in, rects out"
 * plus the ordered-zoom sequence shape. The detector below is StoryWeaver's
 * own heuristic, written from the spec in the REA report (§2, §8 A1, §9 #3).
 *
 * v1 detector: enclosed-white-region contours. Comic panels and speech
 * bubbles are white regions fully surrounded by dark outline ink; a
 * border flood-fill marks outside-white, and whatever white remains is
 * enclosed. Each enclosed component's bounding box is a candidate rect,
 * filtered by minimum area and sane aspect, then ordered for reading.
 * This is deliberately a heuristic: it needs no model, runs on-device at
 * import, and its output is stored as a per-book sidecar (see
 * [ComicLayoutStore]) so a better detector can replace it without
 * re-reading the book. v2 (on-device GGUF/vision model) is spec'd in
 * docs/rea-copy-c/C1-panel-zoom.md and NOT built here.
 *
 * Pure Kotlin — no Android dependencies, JVM-testable. Callers supply a
 * downsampled grayscale grid (a full-res page bitmap is never needed:
 * detection runs on a ≤ 800px-wide luminance grid).
 */
data class NormalizedRect(
    val x: Float, // left, 0..1 of page width
    val y: Float, // top, 0..1 of page height
    val w: Float, // width, 0..1
    val h: Float // height, 0..1
) {
    init {
        require(x in 0f..1f && y in 0f..1f) { "rect origin must be normalized: ($x,$y)" }
        require(w > 0f && w <= 1f && h > 0f && h <= 1f) { "rect size must be normalized: ($w,$h)" }
        require(x + w <= 1f + 1e-6f && y + h <= 1f + 1e-6f) { "rect must stay inside the page" }
    }

    val centerX: Float get() = x + w / 2f
    val centerY: Float get() = y + h / 2f
    val area: Float get() = w * h

    fun contains(px: Float, py: Float): Boolean =
        px >= x && px <= x + w && py >= y && py <= y + h

    /** Compact `[x,y,w,h]` JSON, matching the existing `comic_panels.rect_norm_json` shape. */
    fun toJsonArray(): String = "[%.4f,%.4f,%.4f,%.4f]".format(x, y, w, h)

    companion object {
        fun fromJsonArray(json: String): NormalizedRect? = runCatching {
            val parts = json.trim().removePrefix("[").removeSuffix("]")
                .split(",").map { it.trim().toFloat() }
            require(parts.size == 4)
            NormalizedRect(parts[0], parts[1], parts[2], parts[3])
        }.getOrNull()
    }
}

/**
 * One detected panel on a page. [readingOrder] is 0-based within the page,
 * assigned by [PanelDetector.orderForReading].
 */
data class DetectedPanel(val rect: NormalizedRect, val readingOrder: Int)

object PanelDetector {

    /** Ink threshold on the 0..255 luminance scale (0 = black). */
    const val INK_THRESHOLD = 128

    /** Minimum panel area as a fraction of the page (kills specks and gutters). */
    const val MIN_PANEL_AREA_FRACTION = 0.015f

    /** Minimum bubble area as a fraction of its panel (kills specks, keeps tails out). */
    const val MIN_BUBBLE_AREA_FRACTION = 0.005f

    /** Maximum bubble area as a fraction of its panel (a bubble is not the panel). */
    const val MAX_BUBBLE_AREA_FRACTION = 0.40f

    /**
     * Detects panels in a grayscale page.
     *
     * @param gray row-major luminance, 0 (black) .. 255 (white), size width*height.
     * @param width grid width in pixels; @param height grid height in pixels.
     * @param rtl true for manga (right-to-left) reading order.
     * @return panels in reading order (empty when the page has no detectable
     *   enclosed regions — the caller keeps the full-page fallback rect).
     */
    fun detectPanels(gray: IntArray, width: Int, height: Int, rtl: Boolean = false): List<DetectedPanel> {
        require(gray.size == width * height) { "gray grid ${gray.size} != ${width}x$height" }
        require(width > 0 && height > 0)
        val boxes = enclosedBoxes(gray, width, height)
            .filter { it.area >= MIN_PANEL_AREA_FRACTION }
            .filter { it.w >= 0.05f && it.h >= 0.05f }
        val outermost = dropNested(boxes)
        return orderForReading(outermost, rtl).mapIndexed { index, rect ->
            DetectedPanel(rect, index)
        }
    }

    /**
     * Detects speech bubbles inside one already-detected [panelRect].
     * Same enclosed-region idea, restricted to the panel bounds and with a
     * bubble-sized area window; a bubble tail is a dark protrusion off the
     * oval and does not change the enclosing box materially at v1 fidelity.
     */
    fun detectBubbles(
        gray: IntArray,
        width: Int,
        height: Int,
        panelRect: NormalizedRect,
        rtl: Boolean = false
    ): List<NormalizedRect> {
        require(gray.size == width * height)
        val x0 = (panelRect.x * width).toInt().coerceIn(0, width - 1)
        val y0 = (panelRect.y * height).toInt().coerceIn(0, height - 1)
        val x1 = ((panelRect.x + panelRect.w) * width).toInt().coerceIn(x0 + 1, width)
        val y1 = ((panelRect.y + panelRect.h) * height).toInt().coerceIn(y0 + 1, height)
        val subW = x1 - x0
        val subH = y1 - y0
        val sub = IntArray(subW * subH) { i -> gray[(y0 + i / subW) * width + (x0 + i % subW)] }
        val panelArea = panelRect.area
        return enclosedBoxes(sub, subW, subH)
            .map { box ->
                // Re-express the sub-grid box in page-normalized coordinates.
                NormalizedRect(
                    x = (x0 + box.x * subW) / width.toFloat(),
                    y = (y0 + box.y * subH) / height.toFloat(),
                    w = box.w * subW / width.toFloat(),
                    h = box.h * subH / height.toFloat()
                )
            }
            .filter { it.area / panelArea in MIN_BUBBLE_AREA_FRACTION..MAX_BUBBLE_AREA_FRACTION }
            .filter { ratio -> ratio.w / ratio.h in 0.4f..3.0f }
            .let { orderForReading(it, rtl) }
    }

    /**
     * Bounding boxes of white components NOT reachable from the page border
     * without crossing ink — i.e. white fully surrounded by a dark outline.
     * Border flood-fill over non-ink pixels, then connected components over
     * the unvisited white pixels (4-connectivity).
     */
    internal fun enclosedBoxes(gray: IntArray, width: Int, height: Int): List<NormalizedRect> {
        val isInk = BooleanArray(gray.size) { gray[it] < INK_THRESHOLD }
        val outside = BooleanArray(gray.size)
        val queue = ArrayDeque<Int>()
        fun visit(index: Int) {
            if (!outside[index] && !isInk[index]) {
                outside[index] = true
                queue.add(index)
            }
        }
        for (x in 0 until width) {
            visit(x)
            visit((height - 1) * width + x)
        }
        for (y in 0 until height) {
            visit(y * width)
            visit(y * width + width - 1)
        }
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            val cx = cur % width
            val cy = cur / width
            if (cx > 0) visit(cur - 1)
            if (cx < width - 1) visit(cur + 1)
            if (cy > 0) visit(cur - width)
            if (cy < height - 1) visit(cur + width)
        }
        val seen = BooleanArray(gray.size)
        val boxes = mutableListOf<NormalizedRect>()
        for (start in gray.indices) {
            if (isInk[start] || outside[start] || seen[start]) continue
            var minX = width
            var maxX = -1
            var minY = height
            var maxY = -1
            val component = ArrayDeque<Int>()
            component.add(start)
            seen[start] = true
            while (component.isNotEmpty()) {
                val cur = component.removeFirst()
                val cx = cur % width
                val cy = cur / width
                if (cx < minX) minX = cx
                if (cx > maxX) maxX = cx
                if (cy < minY) minY = cy
                if (cy > maxY) maxY = cy
                fun step(next: Int) {
                    if (!isInk[next] && !outside[next] && !seen[next]) {
                        seen[next] = true
                        component.add(next)
                    }
                }
                if (cx > 0) step(cur - 1)
                if (cx < width - 1) step(cur + 1)
                if (cy > 0) step(cur - width)
                if (cy < height - 1) step(cur + width)
            }
            if (maxX >= minX && maxY >= minY) {
                boxes += NormalizedRect(
                    x = minX / width.toFloat(),
                    y = minY / height.toFloat(),
                    w = (maxX - minX + 1) / width.toFloat(),
                    h = (maxY - minY + 1) / height.toFloat()
                )
            }
        }
        return boxes
    }

    /** Keeps only outermost boxes (a panel containing a bubble must not also list the bubble). */
    internal fun dropNested(boxes: List<NormalizedRect>): List<NormalizedRect> =
        boxes.filter { candidate ->
            boxes.none { other ->
                other !== candidate &&
                    other.x <= candidate.x && other.y <= candidate.y &&
                    other.x + other.w >= candidate.x + candidate.w &&
                    other.y + other.h >= candidate.y + candidate.h &&
                    other.area > candidate.area
            }
        }

    /**
     * Reading order, v1: rows top-to-bottom; within a row, left-to-right
     * (LTR) or right-to-left (RTL/manga). Rows are formed by grouping rects
     * whose vertical centres lie within half the tallest rect's height —
     * good enough for grid layouts; irregular layouts fall back to plain
     * top-then-side ordering, which the per-book sidecar lets a later
     * detector (or manual order) correct.
     */
    fun orderForReading(rects: List<NormalizedRect>, rtl: Boolean = false): List<NormalizedRect> =
        orderForReading(rects, { it }, rtl)

    /**
     * Generic form of [orderForReading]: sorts any items by the rect each
     * one carries (copy-C C1 round 3: [BubbleOcrIndexer] orders OCR blocks
     * and bubble clusters with the same row-banding rule).
     */
    fun <T> orderForReading(items: List<T>, rectOf: (T) -> NormalizedRect, rtl: Boolean = false): List<T> {
        if (items.isEmpty()) return items
        val sorted = items.sortedWith(compareBy({ rectOf(it).centerY }, { rectOf(it).centerX }))
        val rows = mutableListOf<MutableList<T>>()
        for (item in sorted) {
            val rect = rectOf(item)
            val row = rows.firstOrNull { row ->
                val band = row.maxOf { rectOf(it).h } / 2f
                kotlin.math.abs(rectOf(row.first()).centerY - rect.centerY) <= band
            }
            if (row != null) row += item else rows += mutableListOf(item)
        }
        return rows.flatMap { row ->
            if (rtl) row.sortedByDescending { rectOf(it).centerX } else row.sortedBy { rectOf(it).centerX }
        }
    }
}

/**
 * Shared on-device model store (copy-C C1/C2). The canonical GGUF folder
 * for ALL StoryWeaver AI models is `Documents/.Sovereign_GGUFs` (Glenn,
 * 6 Dec 2026 — same store WO-005 wires for narration). Any ML model —
 * the v2 panel/bubble vision detector, the X-Ray description model — loads
 * ONLY from here and degrades gracefully when no model is present: the
 * heuristic detector / first-mention excerpt is the fallback, and reading
 * never blocks on a missing model.
 *
 * Callers supply the Documents directory (on Android:
 * `Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)`);
 * this object never touches Android APIs itself, so it stays JVM-testable.
 */
object SharedModelStore {
    const val GGUF_DIR_RELATIVE = "Documents/.Sovereign_GGUFs"

    /** Returns the model file only when it exists on disk; null otherwise (degrade, don't crash). */
    fun findModel(documentsDir: File, fileName: String): File? {
        if (fileName.isBlank() || fileName.contains('/') || fileName.contains('\\')) return null
        return File(documentsDir, ".Sovereign_GGUFs/$fileName")
            .takeIf { it.isFile && it.canRead() }
    }

    /** Names of GGUF files present in the shared store (empty when the folder is absent). */
    fun availableModels(documentsDir: File): List<String> {
        val dir = File(documentsDir, ".Sovereign_GGUFs")
        return dir.listFiles()?.filter { it.isFile && it.name.endsWith(".gguf", ignoreCase = true) }
            ?.map { it.name }?.sorted() ?: emptyList()
    }
}
