package com.sovereign.storyweaver

import com.sovereign.storyweaver.domain.BookFormat
import com.sovereign.storyweaver.domain.LibraryBook
import com.sovereign.storyweaver.ui.LibraryBadge
import com.sovereign.storyweaver.ui.LibraryBadgeSettings
import com.sovereign.storyweaver.ui.LibraryFilterKind
import com.sovereign.storyweaver.ui.LibraryFilterRow
import com.sovereign.storyweaver.ui.LibraryFilterState
import com.sovereign.storyweaver.ui.TriState
import com.sovereign.storyweaver.ui.badgesFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryFiltersTest {

    private fun book(
        id: String,
        progress: Int,
        totalSentences: Int = 10,
        totalPages: Int = 0,
        format: BookFormat = BookFormat.EPUB,
    ) = LibraryBook(
        bookId = id,
        title = id,
        author = "Author",
        format = format,
        totalSentences = totalSentences,
        totalPages = totalPages,
        importedAtEpochMs = 0L,
        progressOrder = progress,
    )

    private fun comic(id: String, progress: Int, totalPages: Int) =
        book(id, progress, totalSentences = 0, totalPages = totalPages, format = BookFormat.CBZ)

    @Test
    fun `tristate cycles disabled-is-not-disabled`() {
        assertEquals(TriState.ENABLED_IS, TriState.DISABLED.next())
        assertEquals(TriState.ENABLED_NOT, TriState.ENABLED_IS.next())
        assertEquals(TriState.DISABLED, TriState.ENABLED_NOT.next())
    }

    @Test
    fun `tristate matches disabled always, is as flag, not as negation`() {
        assertTrue(TriState.DISABLED.matches(true))
        assertTrue(TriState.DISABLED.matches(false))
        assertTrue(TriState.ENABLED_IS.matches(true))
        assertFalse(TriState.ENABLED_IS.matches(false))
        assertFalse(TriState.ENABLED_NOT.matches(true))
        assertTrue(TriState.ENABLED_NOT.matches(false))
    }

    @Test
    fun `unread filter keeps only progress zero`() {
        val rows = listOf(LibraryFilterRow(book("a", 0)), LibraryFilterRow(book("b", 3)))
        val kept = LibraryFilterState(unread = TriState.ENABLED_IS).applyTo(rows)
        assertEquals(listOf("a"), kept.map { it.book.bookId })
        val excluded = LibraryFilterState(unread = TriState.ENABLED_NOT).applyTo(rows)
        assertEquals(listOf("b"), excluded.map { it.book.bookId })
    }

    @Test
    fun `started is progress above zero and below the end`() {
        // 10 sentences: progress 9 is the last sentence -> completed, not started.
        val rows = listOf(
            LibraryFilterRow(book("a", 0)),
            LibraryFilterRow(book("b", 3)),
            LibraryFilterRow(book("c", 9)),
        )
        val kept = LibraryFilterState(started = TriState.ENABLED_IS).applyTo(rows)
        assertEquals(listOf("b"), kept.map { it.book.bookId })
    }

    @Test
    fun `completed uses pages for comics and sentences for text`() {
        val rows = listOf(
            LibraryFilterRow(comic("comic-done", 11, 12)),
            LibraryFilterRow(comic("comic-mid", 5, 12)),
            LibraryFilterRow(book("text-done", 9)),
            LibraryFilterRow(book("text-mid", 5)),
        )
        val kept = LibraryFilterState(completed = TriState.ENABLED_IS).applyTo(rows)
        assertEquals(listOf("comic-done", "text-done"), kept.map { it.book.bookId })
    }

    @Test
    fun `downloaded is matches everything because every book is a local import`() {
        val rows = listOf(LibraryFilterRow(book("a", 0)), LibraryFilterRow(book("b", 3)))
        assertEquals(2, LibraryFilterState(downloaded = TriState.ENABLED_IS).applyTo(rows).size)
        assertEquals(0, LibraryFilterState(downloaded = TriState.ENABLED_NOT).applyTo(rows).size)
    }

    @Test
    fun `bookmarked matches nothing until a bookmark store exists`() {
        val rows = listOf(LibraryFilterRow(book("a", 0)), LibraryFilterRow(book("b", 3)))
        assertEquals(0, LibraryFilterState(bookmarked = TriState.ENABLED_IS).applyTo(rows).size)
        assertEquals(2, LibraryFilterState(bookmarked = TriState.ENABLED_NOT).applyTo(rows).size)
    }

    @Test
    fun `filters combine with AND`() {
        val rows = listOf(
            LibraryFilterRow(book("a", 0)),
            LibraryFilterRow(book("b", 3)),
            LibraryFilterRow(book("c", 9)),
        )
        val kept = LibraryFilterState(
            unread = TriState.ENABLED_NOT,
            completed = TriState.ENABLED_NOT,
        ).applyTo(rows)
        assertEquals(listOf("b"), kept.map { it.book.bookId })
    }

    @Test
    fun `cycle advances exactly one filter`() {
        val state = LibraryFilterState().cycle(LibraryFilterKind.UNREAD)
        assertEquals(TriState.ENABLED_IS, state.unread)
        assertEquals(TriState.DISABLED, state.started)
        assertEquals(TriState.ENABLED_IS, state.stateOf(LibraryFilterKind.UNREAD))
    }

    @Test
    fun `badge defaults match Mihon false true true false`() {
        val defaults = LibraryBadgeSettings()
        assertFalse(defaults.downloadBadge)
        assertTrue(defaults.unreadBadge)
        assertTrue(defaults.localBadge)
        assertFalse(defaults.languageBadge)
    }

    @Test
    fun `badges show unread and local by default, never language`() {
        val row = LibraryFilterRow(book("a", 0))
        assertEquals(
            listOf(LibraryBadge.UNREAD, LibraryBadge.LOCAL),
            badgesFor(row, LibraryBadgeSettings()),
        )
        // A started book shows only Local.
        val started = LibraryFilterRow(book("b", 3))
        assertEquals(listOf(LibraryBadge.LOCAL), badgesFor(started, LibraryBadgeSettings()))
        // Download badge appears only when its switch is on.
        val withDownload = badgesFor(row, LibraryBadgeSettings(downloadBadge = true))
        assertEquals(
            listOf(LibraryBadge.UNREAD, LibraryBadge.DOWNLOAD, LibraryBadge.LOCAL),
            withDownload,
        )
    }
}
