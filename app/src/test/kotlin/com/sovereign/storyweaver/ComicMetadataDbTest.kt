/*
 * Copyright 2026 GhostMan612 (SovereignStoryWeaver)
 *
 * JVM tests for the comic_metadata table + importComic metadata wiring
 * (copy-A A3). Runs the real schema + BookContentDatabase SQL over
 * sqlite-jdbc, like Wo003ImportTest.
 */

package com.sovereign.storyweaver

import com.sovereign.storyweaver.data.BookContentDatabase
import com.sovereign.storyweaver.data.ComicBookMetadata
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection

class ComicMetadataDbTest {

    private lateinit var bookConn: Connection
    private lateinit var bookExec: JdbcSqlExecutor
    private lateinit var bookDb: BookContentDatabase

    @Before
    fun setUp() {
        val (bc, be) = TestDb.openInMemory()
        bookConn = bc; bookExec = be
        bookDb = BookContentDatabase(be, TestDb.schemaStatements("book_content_v1.sql"))
        bookDb.ensureSchema()
    }

    @After
    fun tearDown() {
        bookConn.close()
    }

    @Test
    fun `importComic stores and returns ComicInfo metadata`() {
        val metadata = ComicBookMetadata(
            series = "Bleach",
            number = "567",
            summary = "A twist nobody saw coming.",
            writer = "Tite Kubo",
            artist = "Tite Kubo",
            genre = "Action, Shonen",
            year = 2013,
            month = 6,
            day = 12,
            publishingStatus = "Ongoing",
            hasComicInfo = true,
        )
        val pages = bookDb.importComic(
            bookId = "comic-1", title = "Bleach", author = "Tite Kubo", format = "CBZ",
            sourceUri = "content://test.cbz", pageCount = 3, metadata = metadata,
        )
        assertEquals(3, pages)
        val stored = bookDb.comicMetadata("comic-1")!!
        assertEquals("Bleach", stored.series)
        assertEquals("567", stored.number)
        assertEquals("A twist nobody saw coming.", stored.summary)
        assertEquals("Tite Kubo", stored.writer)
        assertEquals("Action, Shonen", stored.genre)
        assertEquals(2013, stored.year)
        assertTrue(stored.hasComicInfo)
        // And the library row surfaces the display-safe fields.
        val book = bookDb.libraryBooks().first { it.bookId == "comic-1" }
        assertEquals("Bleach", book.comicSeries)
        assertEquals("567", book.comicNumber)
        assertEquals("Tite Kubo", book.comicWriter)
        assertEquals("Action, Shonen", book.comicGenre)
        assertEquals(2013, book.comicYear)
    }

    @Test
    fun `importComic without metadata leaves no row and null library fields`() {
        bookDb.importComic(
            bookId = "comic-2", title = "Plain", author = "Unknown", format = "CBZ",
            sourceUri = "content://plain.cbz", pageCount = 1,
        )
        assertNull(bookDb.comicMetadata("comic-2"))
        val book = bookDb.libraryBooks().first { it.bookId == "comic-2" }
        assertNull(book.comicSeries)
        assertNull(book.comicNumber)
        assertNull(book.comicWriter)
        assertNull(book.comicGenre)
        assertNull(book.comicYear)
    }

    @Test
    fun `number-only metadata row stores with has_comic_info false`() {
        bookDb.importComic(
            bookId = "comic-3", title = "One Piece 300", author = "Unknown", format = "CBZ",
            sourceUri = "content://op.cbz", pageCount = 1,
            metadata = ComicBookMetadata(number = "300"),
        )
        val stored = bookDb.comicMetadata("comic-3")!!
        assertEquals("300", stored.number)
        assertNull(stored.series)
        assertEquals(false, stored.hasComicInfo)
    }

    @Test
    fun `re-import keeps the first metadata row`() {
        val metadata = ComicBookMetadata(series = "Bleach", number = "567", hasComicInfo = true)
        bookDb.importComic(
            bookId = "comic-4", title = "Bleach", author = "Tite Kubo", format = "CBZ",
            sourceUri = "content://b.cbz", pageCount = 2, metadata = metadata,
        )
        bookDb.importComic(
            bookId = "comic-4", title = "Other", author = "Other", format = "CBZ",
            sourceUri = "content://b.cbz", pageCount = 2,
            metadata = ComicBookMetadata(series = "Other", hasComicInfo = true),
        )
        assertEquals("Bleach", bookDb.comicMetadata("comic-4")!!.series)
        assertEquals("Bleach", bookDb.bookTitle("comic-4"))
    }
}
