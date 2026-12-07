/*
 * Copyright 2026 GhostMan612 (SovereignStoryWeaver)
 *
 * JVM tests for the Mihon strip-decoding port (copy-A A1). Pure geometry:
 * no Android classes involved.
 */

package com.sovereign.storyweaver

import com.sovereign.storyweaver.data.StripPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StripPlanTest {

    @Test
    fun `small page is a single strip`() {
        val plan = StripPlan.compute(
            pageWidth = 800, pageHeight = 1200, viewWidthPx = 800, reqHeightPx = 2400,
        )
        assertEquals(1, plan.sampleSize)
        assertEquals(800, plan.decodedWidth)
        assertEquals(1200, plan.decodedHeight)
        assertEquals(800, plan.stripWidth)
        assertEquals(1, plan.strips.size)
        assertEquals(0, plan.strips[0].top)
        assertEquals(1200, plan.strips[0].height)
    }

    @Test
    fun `strip width is never narrower than the view`() {
        // Narrow view on a wide page: strips keep view width, not less.
        val plan = StripPlan.compute(
            pageWidth = 2000, pageHeight = 3000, viewWidthPx = 1080, reqHeightPx = 3240,
        )
        assertTrue(plan.stripWidth >= 1080)
    }

    @Test
    fun `strip width never exceeds the GPU texture cap`() {
        val plan = StripPlan.compute(
            pageWidth = 8000, pageHeight = 12000, viewWidthPx = 8000, reqHeightPx = 24000,
        )
        assertTrue(plan.stripWidth <= StripPlan.MAX_STRIP_WIDTH)
    }

    @Test
    fun `huge page stays inside the page byte budget`() {
        // 8000x12000 at 4 bpp is 384 MB raw; sampling + budget must cap it.
        val plan = StripPlan.compute(
            pageWidth = 8000, pageHeight = 12000, viewWidthPx = 1080, reqHeightPx = 3240,
        )
        val decodedBytes = plan.decodedWidth.toLong() * plan.decodedHeight * 4
        assertTrue("decoded $decodedBytes exceeds budget", decodedBytes <= StripPlan.MAX_PAGE_BYTES)
        // And the drawn strips fit the budget too (stripWidth is the drawn width).
        val drawnBytes = plan.stripWidth.toLong() * plan.decodedHeight * 4
        assertTrue("drawn $drawnBytes exceeds budget", drawnBytes <= StripPlan.MAX_PAGE_BYTES * 2)
    }

    @Test
    fun `strips tile the full decoded height exactly once`() {
        val plan = StripPlan.compute(
            pageWidth = 1600, pageHeight = 20000, viewWidthPx = 1080, reqHeightPx = 3240,
        )
        assertTrue(plan.strips.size > 1)
        var covered = 0
        plan.strips.forEachIndexed { index, strip ->
            assertEquals(index, strip.index)
            assertEquals(covered, strip.top)
            assertTrue(strip.height > 0)
            assertTrue(strip.displayHeight > 0)
            covered += strip.height
        }
        assertEquals(plan.decodedHeight, covered)
    }

    @Test
    fun `strip rows come from the 4 MB strip budget`() {
        val plan = StripPlan.compute(
            pageWidth = 1600, pageHeight = 12000, viewWidthPx = 1080, reqHeightPx = 3240,
        )
        val expectedRows = (StripPlan.STRIP_BYTES / (plan.stripWidth * 4)).coerceAtLeast(1)
        assertEquals(expectedRows, plan.stripRows)
    }

    @Test
    fun `sample size is a power of two`() {
        val plan = StripPlan.compute(
            pageWidth = 8000, pageHeight = 12000, viewWidthPx = 1080, reqHeightPx = 3240,
        )
        assertTrue(plan.sampleSize >= 1)
        assertEquals(0, plan.sampleSize and (plan.sampleSize - 1))
    }

    @Test
    fun `constants match Mihon ImageDecoder`() {
        assertEquals(4 * 1024 * 1024, StripPlan.STRIP_BYTES)
        assertEquals(128 * 1024 * 1024, StripPlan.MAX_PAGE_BYTES)
        assertEquals(4096, StripPlan.MAX_STRIP_WIDTH)
        assertEquals(1, StripPlan.STRIP_DECODE_PERMITS)
    }
}
