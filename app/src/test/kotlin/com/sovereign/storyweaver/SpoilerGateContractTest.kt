package com.sovereign.storyweaver

import com.sovereign.storyweaver.data.BookContentDatabase
import com.sovereign.storyweaver.data.ParsedBook
import com.sovereign.storyweaver.data.ParsedChapter
import com.sovereign.storyweaver.data.SqliteFts5RagEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection

/**
 * m-13: the old contract test hand-rolled a filter over a local list and
 * proved nothing about the engine. This version drives the real
 * [SqliteFts5RagEngine] over a small hand-built book: a Ch.3-only token is
 * invisible at a Ch.1 cursor and visible at the end of the book, and every
 * hit respects the SQL barrier. (The seed-book gate lives in
 * SeedImportAndSpoilerGateTest; this one is the engine-level contract on a
 * minimal book.)
 */
class SpoilerGateContractTest {

    private lateinit var bookConn: Connection
    private lateinit var bookExec: JdbcSqlExecutor
    private lateinit var bookDb: BookContentDatabase
    private lateinit var ragEngine: SqliteFts5RagEngine

    private val bookId = "contract-book"

    @Before
    fun setUp() {
        val (bc, be) = TestDb.openInMemory()
        bookConn = bc; bookExec = be
        bookDb = BookContentDatabase(be, TestDb.schemaStatements("book_content_v1.sql"))
        bookDb.ensureSchema()
        ragEngine = SqliteFts5RagEngine(be)
        // 3 chapters × 1 paragraph × 2 sentences; the Ch.3 token "quillvault"
        // first appears at global order 4 (chapter 2, sentence 0).
        val book = ParsedBook(
            title = "Contract Book",
            author = "Test",
            format = "TXT",
            chapters = listOf(
                ParsedChapter("One", listOf(listOf("The harbour bell rang.", "Elena checked the tide."))),
                ParsedChapter("Two", listOf(listOf("Bram mended the nets.", "The gulls returned early."))),
                ParsedChapter("Three", listOf(listOf("The quillvault opened at last.", "Elena kept the key.")))
            )
        )
        bookDb.importParsedBook(book, bookId, "test://contract")
    }

    @After
    fun tearDown() {
        bookConn.close()
    }

    @Test
    fun engineRejectsFutureChunksAtCursor() = runBlocking {
        // End of chapter 1 = order 1: the Ch.3 token is invisible.
        val early = ragEngine.searchUpToCursor(bookId, "quillvault", 1)
        assertTrue(early.isEmpty())
        // End of the book = order 5: the same query hits, and every hit
        // respects the barrier in SQL.
        val late = ragEngine.searchUpToCursor(bookId, "quillvault", 5)
        assertTrue(late.isNotEmpty())
        assertTrue(late.all { it.endOrder <= 5 && it.text.contains("quillvault") })
        // Chapter 1 content IS searchable at the chapter 1 cursor.
        val harbour = ragEngine.searchUpToCursor(bookId, "harbour", 1)
        assertTrue(harbour.isNotEmpty())
        assertEquals(0, harbour.first().chapterIdx)
    }
}
