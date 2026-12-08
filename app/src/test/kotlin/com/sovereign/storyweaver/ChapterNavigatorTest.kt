package com.sovereign.storyweaver

import com.sovereign.storyweaver.domain.ChapterRange
import com.sovereign.storyweaver.ui.chapterIndexForOrder
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * REA pass-2 copy (Komikku ChapterNavigator, Apache-2.0): pure chapter
 * resolution for the navigator. The composable itself is Android-only
 * and is covered by CI's assembleDebug leg; this pins the index math
 * the ReaderScreen wiring depends on.
 */
class ChapterNavigatorTest {

    private val chapters = listOf(
        ChapterRange(chapterIdx = 0, title = "One", startOrder = 0, endOrder = 9),
        ChapterRange(chapterIdx = 1, title = "Two", startOrder = 10, endOrder = 24),
        ChapterRange(chapterIdx = 2, title = "Three", startOrder = 25, endOrder = 30),
    )

    @Test
    fun orderInsideChapterResolvesToThatChapter() {
        assertEquals(0, chapterIndexForOrder(chapters, 0))
        assertEquals(0, chapterIndexForOrder(chapters, 9))
        assertEquals(1, chapterIndexForOrder(chapters, 10))
        assertEquals(1, chapterIndexForOrder(chapters, 24))
        assertEquals(2, chapterIndexForOrder(chapters, 25))
        assertEquals(2, chapterIndexForOrder(chapters, 30))
    }

    @Test
    fun orderPastLastChapterClampsToLast() {
        assertEquals(2, chapterIndexForOrder(chapters, 31))
        assertEquals(2, chapterIndexForOrder(chapters, 999))
    }

    @Test
    fun emptyChapterListResolvesToZero() {
        assertEquals(0, chapterIndexForOrder(emptyList(), 0))
        assertEquals(0, chapterIndexForOrder(emptyList(), 42))
    }
}
