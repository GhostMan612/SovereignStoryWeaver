package com.sovereign.storyweaver.comic

import com.sovereign.storyweaver.domain.ReadingDirection

/** Normalized panel rectangle (0f..1f page-relative). */
data class PanelBox(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float
) {
    val right: Float get() = x + width
    val bottom: Float get() = y + height
    val centerX: Float get() = x + width / 2f
    val centerY: Float get() = y + height / 2f
}

/**
 * Pure gutter-based panel segmentation (WO-007 §1.1): operates on a
 * downscaled luminance grid (no Android types — JVM-testable). Ink rows/
 * columns separated by near-white gutter runs form row bands, then cells
 * within bands. Splash/bleedless pages with no usable gutters fall back to
 * one full-page box. Reading order: LTR left→right per band, RTL reversed.
 */
object PanelSegmenter {

    private const val INK_LUMINANCE_THRESHOLD = 200
    private const val MIN_ROW_DENSITY = 0.02f
    private const val MIN_GUTTER_FRACTION = 0.015f
    private const val MIN_CELL_AREA_FRACTION = 0.008f
    private const val SPLASH_AREA_FRACTION = 0.85f

    fun segment(
        width: Int,
        height: Int,
        luminance: IntArray,
        direction: ReadingDirection
    ): List<PanelBox> {
        require(width > 0 && height > 0 && luminance.size >= width * height) {
            "luminance grid ${luminance.size} too small for ${width}x$height"
        }
        val fullPage = listOf(PanelBox(0f, 0f, 1f, 1f))

        fun inkAt(x: Int, y: Int): Boolean = luminance[y * width + x] < INK_LUMINANCE_THRESHOLD

        // Row bands separated by white runs.
        val rowDensity = FloatArray(height) { y ->
            var ink = 0
            for (x in 0 until width) if (inkAt(x, y)) ink++
            ink.toFloat() / width
        }
        val minGutterRows = maxOf(2, (height * MIN_GUTTER_FRACTION).toInt())
        val rowRuns = runs(rowDensity, MIN_ROW_DENSITY, minGutterRows)
        if (rowRuns.isEmpty()) return fullPage

        val cells = mutableListOf<PanelBox>()
        val bandCells = mutableListOf<List<PanelBox>>()
        for ((bandTop, bandBottom) in rowRuns) {
            val bandHeight = bandBottom - bandTop
            val colDensity = FloatArray(width) { x ->
                var ink = 0
                for (y in bandTop until bandBottom) if (inkAt(x, y)) ink++
                ink.toFloat() / bandHeight.coerceAtLeast(1)
            }
            val minGutterCols = maxOf(2, (width * MIN_GUTTER_FRACTION).toInt())
            val colRuns = runs(colDensity, MIN_ROW_DENSITY, minGutterCols)
            val effectiveCols = if (colRuns.isEmpty()) listOf(0 to width) else colRuns
            val rowCells = effectiveCols.map { (left, right) ->
                PanelBox(
                    x = left.toFloat() / width,
                    y = bandTop.toFloat() / height,
                    width = (right - left).toFloat() / width,
                    height = bandHeight.toFloat() / height
                )
            }
            bandCells += rowCells
        }
        // LTR: bands top→bottom, cells in natural order. RTL: reverse per band.
        bandCells.forEach { rowCells ->
            cells += if (direction == ReadingDirection.RTL) rowCells.reversed() else rowCells
        }

        val meaningful = cells.filter { it.width * it.height >= MIN_CELL_AREA_FRACTION }
        val result = if (meaningful.isNotEmpty()) meaningful else cells
        if (result.isEmpty()) return fullPage
        if (result.size == 1 && result.first().width * result.first().height > SPLASH_AREA_FRACTION) {
            return fullPage
        }
        return result
    }

    /**
     * Reading-order sort for display: row bands top→bottom; within a band
     * LTR left→right, RTL right→left. Bands are recovered by overlapping
     * y-ranges so stored panels can be re-sorted after a direction flip.
     */
    fun sortForReading(panels: List<PanelBox>, direction: ReadingDirection): List<PanelBox> {
        val sortedByY = panels.sortedBy { it.y }
        val bands = mutableListOf<MutableList<PanelBox>>()
        for (panel in sortedByY) {
            val band = bands.lastOrNull { overlap(it.last(), panel) }
            if (band != null) band += panel else bands += mutableListOf(panel)
        }
        return bands.flatMap { band ->
            if (direction == ReadingDirection.RTL) {
                band.sortedByDescending { it.x }
            } else {
                band.sortedBy { it.x }
            }
        }
    }

    private fun overlap(a: PanelBox, b: PanelBox): Boolean =
        a.y < b.bottom && b.y < a.bottom

    /** Runs of indices where density > threshold, split by white runs ≥ minGutter. */
    private fun runs(density: FloatArray, threshold: Float, minGutter: Int): List<Pair<Int, Int>> {
        val out = mutableListOf<Pair<Int, Int>>()
        var start = -1
        var whiteRun = 0
        for (i in density.indices) {
            if (density[i] > threshold) {
                if (start < 0) start = i
                whiteRun = 0
            } else if (start >= 0) {
                whiteRun++
                if (whiteRun >= minGutter) {
                    out += start to (i - whiteRun + 1)
                    start = -1
                    whiteRun = 0
                }
            }
        }
        if (start >= 0) {
            val end = density.size - whiteRun
            if (end > start) out += start to end
        }
        return out
    }
}
