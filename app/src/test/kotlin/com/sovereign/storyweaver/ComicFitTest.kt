package com.sovereign.storyweaver

import com.sovereign.storyweaver.ui.ComicFit
import com.sovereign.storyweaver.ui.ComicScaleType
import com.sovereign.storyweaver.ui.DualPageSettings
import com.sovereign.storyweaver.ui.DualPageView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComicFitTest {

    @Test
    fun `fit screen scales by the tighter axis`() {
        // 800x1200 page into 400x400 viewport: height is tighter (1/3).
        val (sx, sy) = ComicFit.fitScales(800, 1200, 400, 400, ComicScaleType.FIT_SCREEN)
        assertEquals(1f / 3, sx, 0.001f)
        assertEquals(1f / 3, sy, 0.001f)
    }

    @Test
    fun `stretch scales each axis independently`() {
        val (sx, sy) = ComicFit.fitScales(800, 1200, 400, 300, ComicScaleType.STRETCH)
        assertEquals(0.5f, sx, 0.001f)
        assertEquals(0.25f, sy, 0.001f)
    }

    @Test
    fun `fit width and fit height use one axis for both`() {
        val (wx, wy) = ComicFit.fitScales(800, 1200, 400, 300, ComicScaleType.FIT_WIDTH)
        assertEquals(0.5f, wx, 0.001f)
        assertEquals(0.5f, wy, 0.001f)
        val (hx, hy) = ComicFit.fitScales(800, 1200, 400, 300, ComicScaleType.FIT_HEIGHT)
        assertEquals(0.25f, hx, 0.001f)
        assertEquals(0.25f, hy, 0.001f)
    }

    @Test
    fun `original size is always one to one`() {
        val (sx, sy) = ComicFit.fitScales(800, 1200, 400, 300, ComicScaleType.ORIGINAL_SIZE)
        assertEquals(1f, sx, 0.001f)
        assertEquals(1f, sy, 0.001f)
    }

    @Test
    fun `smart fit uses width for wide pages and screen otherwise`() {
        // Wide page (1600x800) in a square viewport: width wins.
        val (wx, wy) = ComicFit.fitScales(1600, 800, 400, 400, ComicScaleType.SMART_FIT)
        assertEquals(0.25f, wx, 0.001f)
        assertEquals(0.25f, wy, 0.001f)
        // Tall page (800x1600) in a square viewport: screen fit (height tighter).
        val (tx, ty) = ComicFit.fitScales(800, 1600, 400, 400, ComicScaleType.SMART_FIT)
        assertEquals(0.25f, tx, 0.001f)
        assertEquals(0.25f, ty, 0.001f)
    }

    @Test
    fun `non-positive dimensions never divide by zero`() {
        assertEquals(1f to 1f, ComicFit.fitScales(0, 1200, 400, 400, ComicScaleType.FIT_SCREEN))
        assertEquals(1f to 1f, ComicFit.fitScales(800, 1200, 0, 400, ComicScaleType.STRETCH))
    }

    @Test
    fun `scale type round-trips through its stored value`() {
        for (type in ComicScaleType.entries) {
            assertEquals(type, ComicScaleType.fromValue(type.value))
        }
        assertEquals(ComicScaleType.FIT_SCREEN, ComicScaleType.fromValue(99))
        assertEquals(ComicScaleType.FIT_SCREEN, ComicScaleType.fromValue(1))
    }

    @Test
    fun `never view always shows singletons`() {
        val settings = DualPageSettings(view = DualPageView.NEVER)
        assertEquals(listOf(listOf(0), listOf(1), listOf(2)), ComicFit.pageGroups(3, settings, true, false))
        assertEquals(listOf(1), ComicFit.pagesForSpread(5, 1, settings, true, false))
    }

    @Test
    fun `always view pairs consecutive pages with a lone tail`() {
        val settings = DualPageSettings(view = DualPageView.ALWAYS)
        assertEquals(
            listOf(listOf(0, 1), listOf(2, 3), listOf(4)),
            ComicFit.pageGroups(5, settings, false, false),
        )
        assertEquals(listOf(2, 3), ComicFit.pagesForSpread(5, 2, settings, false, false))
        assertEquals(listOf(4), ComicFit.pagesForSpread(5, 4, settings, false, false))
    }

    @Test
    fun `invert swaps the pair order`() {
        val settings = DualPageSettings(view = DualPageView.ALWAYS, invertPaged = true)
        assertEquals(
            listOf(listOf(1, 0), listOf(3, 2), listOf(4)),
            ComicFit.pageGroups(5, settings, false, false),
        )
        assertEquals(listOf(3, 2), ComicFit.pagesForSpread(5, 2, settings, false, false))
    }

    @Test
    fun `wide view pairs only in landscape`() {
        val settings = DualPageSettings(view = DualPageView.WIDE)
        assertEquals(listOf(listOf(0), listOf(1)), ComicFit.pageGroups(2, settings, false, false))
        assertEquals(listOf(listOf(0, 1)), ComicFit.pageGroups(2, settings, true, false))
        assertFalse(ComicFit.spreadApplies(settings, false))
        assertTrue(ComicFit.spreadApplies(settings, true))
    }

    @Test
    fun `split applies only to wide pages with the toggle on`() {
        val on = DualPageSettings(splitPaged = true)
        val off = DualPageSettings(splitPaged = false)
        assertTrue(ComicFit.shouldSplitWidePage(2.0f, on, false))
        assertFalse(ComicFit.shouldSplitWidePage(1.2f, on, false))
        assertFalse(ComicFit.shouldSplitWidePage(2.0f, off, false))
        // Webtoon toggle does not apply to the paged viewer.
        assertFalse(ComicFit.shouldSplitWidePage(2.0f, DualPageSettings(splitWebtoon = true), false))
    }

    @Test
    fun `rotate to fit needs the toggle plus portrait page in landscape viewport`() {
        val on = DualPageSettings(rotateToFit = true)
        assertTrue(ComicFit.shouldRotateToFit(800, 1200, 1200, 800, on, false))
        assertFalse(ComicFit.shouldRotateToFit(1200, 800, 1200, 800, on, false))
        assertFalse(ComicFit.shouldRotateToFit(800, 1200, 800, 1200, on, false))
        assertFalse(ComicFit.shouldRotateToFit(800, 1200, 1200, 800, DualPageSettings(), false))
    }

    @Test
    fun `spread helpers handle empty and single-page books`() {
        val settings = DualPageSettings(view = DualPageView.ALWAYS)
        assertEquals(emptyList<List<Int>>(), ComicFit.pageGroups(0, settings, true, false))
        assertEquals(listOf(listOf(0)), ComicFit.pageGroups(1, settings, true, false))
        assertEquals(emptyList<Int>(), ComicFit.pagesForSpread(0, 0, settings, true, false))
    }
}
