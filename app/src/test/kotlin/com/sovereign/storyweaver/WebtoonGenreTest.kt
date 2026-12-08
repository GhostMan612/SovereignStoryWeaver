package com.sovereign.storyweaver

import com.sovereign.storyweaver.data.ReadingMode
import com.sovereign.storyweaver.data.WebtoonGenreClassifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * REA pass-2 copy (Komikku auto-webtoon, Apache-2.0): genre → reading
 * mode classification. Pins Komikku's MangaType.kt check order
 * (manga first, then webtoon, comic, manhua, manhwa) and the
 * defaultReaderType() mapping (manhua/manhwa/webtoon → WEBTOON).
 */
class WebtoonGenreTest {

    @Test
    fun webtoonTagMapsToWebtoonMode() {
        assertEquals(ReadingMode.WEBTOON, WebtoonGenreClassifier.defaultReadingMode("Webtoon"))
        assertTrue(WebtoonGenreClassifier.isWebtoonType("Action, Webtoon"))
    }

    @Test
    fun longStripTagMapsToWebtoonMode() {
        assertEquals(ReadingMode.WEBTOON, WebtoonGenreClassifier.defaultReadingMode("Long Strip"))
        assertTrue(WebtoonGenreClassifier.isWebtoonType("long strip, fantasy"))
    }

    @Test
    fun manhwaAndManhuaMapToWebtoonMode() {
        assertEquals(ReadingMode.WEBTOON, WebtoonGenreClassifier.defaultReadingMode("Manhwa"))
        assertEquals(ReadingMode.WEBTOON, WebtoonGenreClassifier.defaultReadingMode("MANHUA, Drama"))
        assertTrue(WebtoonGenreClassifier.isWebtoonType("manhwa"))
        assertTrue(WebtoonGenreClassifier.isWebtoonType("manhua"))
    }

    @Test
    fun mangaAndPlainGenresStayDefault() {
        assertEquals(ReadingMode.DEFAULT, WebtoonGenreClassifier.defaultReadingMode("Manga"))
        assertEquals(ReadingMode.DEFAULT, WebtoonGenreClassifier.defaultReadingMode("Action, Adventure"))
        assertEquals(ReadingMode.DEFAULT, WebtoonGenreClassifier.defaultReadingMode("Comic"))
        assertFalse(WebtoonGenreClassifier.isWebtoonType("Manga"))
        assertFalse(WebtoonGenreClassifier.isWebtoonType("Action"))
    }

    @Test
    fun blankGenreStaysDefault() {
        assertEquals(ReadingMode.DEFAULT, WebtoonGenreClassifier.defaultReadingMode(null))
        assertEquals(ReadingMode.DEFAULT, WebtoonGenreClassifier.defaultReadingMode(""))
        assertEquals(ReadingMode.DEFAULT, WebtoonGenreClassifier.defaultReadingMode("   "))
    }

    @Test
    fun mangaTagWinsOverWebtoonMarkerAsInKomikku() {
        // Komikku checks isMangaTag first, so a genre containing both
        // still classifies as manga and does not get the webtoon default.
        assertEquals(ReadingMode.DEFAULT, WebtoonGenreClassifier.defaultReadingMode("Manga, Webtoon"))
        assertFalse(WebtoonGenreClassifier.isWebtoonType("Manga, Webtoon"))
    }
}
