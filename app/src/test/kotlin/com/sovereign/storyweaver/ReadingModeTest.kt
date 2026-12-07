/*
 * Copyright 2026 GhostMan612 (SovereignStoryWeaver)
 *
 * JVM tests for the Mihon reading-mode / flag port (copy-A A4). Pure
 * Kotlin: no Android classes involved.
 */

package com.sovereign.storyweaver

import com.sovereign.storyweaver.data.ChapterDisplay
import com.sovereign.storyweaver.data.ChapterSorting
import com.sovereign.storyweaver.data.FilterState
import com.sovereign.storyweaver.data.ReaderFlags
import com.sovereign.storyweaver.data.ReaderOrientation
import com.sovereign.storyweaver.data.ReadingMode
import com.sovereign.storyweaver.data.ViewerKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingModeTest {

    @Test
    fun `flag values match Mihon ReadingMode`() {
        assertEquals(0x00, ReadingMode.DEFAULT.flagValue)
        assertEquals(0x01, ReadingMode.LEFT_TO_RIGHT.flagValue)
        assertEquals(0x02, ReadingMode.RIGHT_TO_LEFT.flagValue)
        assertEquals(0x03, ReadingMode.VERTICAL.flagValue)
        assertEquals(0x04, ReadingMode.WEBTOON.flagValue)
        assertEquals(0x05, ReadingMode.CONTINUOUS_VERTICAL.flagValue)
        assertEquals(0x07, ReadingMode.MASK)
    }

    @Test
    fun `fromFlag resolves every value and defaults unknown to DEFAULT`() {
        assertEquals(ReadingMode.WEBTOON, ReadingMode.fromFlag(0x04))
        assertEquals(ReadingMode.CONTINUOUS_VERTICAL, ReadingMode.fromFlag(0x05))
        assertEquals(ReadingMode.DEFAULT, ReadingMode.fromFlag(null))
        assertEquals(ReadingMode.DEFAULT, ReadingMode.fromFlag(0x06))
        assertEquals(ReadingMode.DEFAULT, ReadingMode.fromFlag(0x07))
    }

    @Test
    fun `factory maps every mode to its viewer kind`() {
        assertEquals(ViewerKind.PAGER_LTR, ReadingMode.toViewerKind(0x01))
        assertEquals(ViewerKind.PAGER_RTL, ReadingMode.toViewerKind(0x02))
        assertEquals(ViewerKind.PAGER_VERTICAL, ReadingMode.toViewerKind(0x03))
        assertEquals(ViewerKind.WEBTOON_SEAMLESS, ReadingMode.toViewerKind(0x04))
        // CONTINUOUS_VERTICAL is the GAPPED strip (verified: isContinuous=false
        // only adds a 15dp bottom margin per page) — NOT inverted.
        assertEquals(ViewerKind.WEBTOON_GAPPED, ReadingMode.toViewerKind(0x05))
    }

    @Test
    fun `factory resolves DEFAULT against the global default`() {
        assertEquals(ViewerKind.PAGER_LTR, ReadingMode.toViewerKind(0x00))
        assertEquals(ViewerKind.PAGER_LTR, ReadingMode.toViewerKind(null))
        assertEquals(
            ViewerKind.WEBTOON_SEAMLESS,
            ReadingMode.toViewerKind(0x00, ReadingMode.WEBTOON),
        )
        assertEquals(
            ViewerKind.WEBTOON_GAPPED,
            ReadingMode.toViewerKind(null, ReadingMode.CONTINUOUS_VERTICAL),
        )
    }

    @Test
    fun `isPagerType matches Mihon`() {
        assertTrue(ReadingMode.isPagerType(0x01))
        assertTrue(ReadingMode.isPagerType(0x02))
        assertTrue(ReadingMode.isPagerType(0x03))
        assertFalse(ReadingMode.isPagerType(0x04))
        assertFalse(ReadingMode.isPagerType(0x05))
    }

    @Test
    fun `orientation flag values match Mihon ReaderOrientation`() {
        assertEquals(0x00, ReaderOrientation.DEFAULT.flagValue)
        assertEquals(0x08, ReaderOrientation.FREE.flagValue)
        assertEquals(0x10, ReaderOrientation.PORTRAIT.flagValue)
        assertEquals(0x18, ReaderOrientation.LANDSCAPE.flagValue)
        assertEquals(0x20, ReaderOrientation.LOCKED_PORTRAIT.flagValue)
        assertEquals(0x28, ReaderOrientation.LOCKED_LANDSCAPE.flagValue)
        assertEquals(0x30, ReaderOrientation.REVERSE_PORTRAIT.flagValue)
        assertEquals(0x38, ReaderOrientation.MASK)
    }

    @Test
    fun `viewerFlags pack mode and orientation without overlap`() {
        var flags = 0L
        flags = ReaderFlags.withReadingMode(flags, ReadingMode.RIGHT_TO_LEFT)
        flags = ReaderFlags.withOrientation(flags, ReaderOrientation.LANDSCAPE)
        assertEquals(ReadingMode.RIGHT_TO_LEFT, ReaderFlags.readingModeOf(flags))
        assertEquals(ReaderOrientation.LANDSCAPE, ReaderFlags.orientationOf(flags))
        // Changing the mode leaves the orientation bits alone, and vice versa.
        flags = ReaderFlags.withReadingMode(flags, ReadingMode.WEBTOON)
        assertEquals(ReaderOrientation.LANDSCAPE, ReaderFlags.orientationOf(flags))
        assertEquals(ReadingMode.WEBTOON, ReaderFlags.readingModeOf(flags))
        flags = ReaderFlags.withOrientation(flags, ReaderOrientation.PORTRAIT)
        assertEquals(ReadingMode.WEBTOON, ReaderFlags.readingModeOf(flags))
    }

    @Test
    fun `chapter sorting and display decode from chapterFlags`() {
        assertEquals(ChapterSorting.SOURCE, ReaderFlags.sortingOf(0L))
        assertEquals(ChapterSorting.NUMBER, ReaderFlags.sortingOf(0x100L))
        assertEquals(ChapterSorting.UPLOAD_DATE, ReaderFlags.sortingOf(0x200L))
        assertEquals(ChapterSorting.ALPHABET, ReaderFlags.sortingOf(0x300L))
        assertEquals(ChapterDisplay.NAME, ReaderFlags.displayOf(0L))
        assertEquals(ChapterDisplay.NUMBER, ReaderFlags.displayOf(0x100000L))
    }

    @Test
    fun `chapter sort direction and filters decode`() {
        assertTrue(ReaderFlags.sortDescending(0L))
        assertFalse(ReaderFlags.sortDescending(0x01L))
        assertEquals(FilterState.DISABLED, ReaderFlags.unreadFilterOf(0L))
        assertEquals(FilterState.ENABLED_IS, ReaderFlags.unreadFilterOf(0x02L))
        assertEquals(FilterState.ENABLED_NOT, ReaderFlags.unreadFilterOf(0x04L))
        assertEquals(FilterState.DISABLED, ReaderFlags.bookmarkedFilterOf(0L))
        assertEquals(FilterState.ENABLED_IS, ReaderFlags.bookmarkedFilterOf(0x20L))
        assertEquals(FilterState.ENABLED_NOT, ReaderFlags.bookmarkedFilterOf(0x40L))
    }
}
