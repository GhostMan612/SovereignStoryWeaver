package com.sovereign.storyweaver

import com.sovereign.storyweaver.data.BookContentDatabase
import com.sovereign.storyweaver.data.SeedBookParser
import com.sovereign.storyweaver.data.UserStateDatabase
import com.sovereign.storyweaver.data.sha256Hex
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection

/**
 * m-11 pure-DB half (L-07): windowed/paged loadBook query. The service
 * still loads the whole book today; this is the DB half only — the
 * service/prefetch/director/seek restructure is the Gradle+device
 * follow-up, specced in the PR body.
 */
class BookContentWindowTest {
    private lateinit var bookConn: Connection
    private lateinit var bookExec: JdbcSqlExecutor
    private lateinit var bookDb: BookContentDatabase

    private val seedBytes: ByteArray by lazy { RepoPaths.assetFile("seed/seed_book.json").readBytes() }
    private val bookId: String by lazy { sha256Hex(seedBytes) }

    @Before
    fun setUp() {
        val (bc, be) = TestDb.openInMemory()
        bookConn = bc; bookExec = be
        bookDb = BookContentDatabase(be, TestDb.schemaStatements("book_content_v1.sql"))
        bookDb.ensureSchema()
        bookDb.importSeed(SeedBookParser.parse(seedBytes.decodeToString()), bookId, "assets/seed/seed_book.json")
    }

    @After
    fun tearDown() {
        bookConn.close()
    }

    @Test
    fun `window equals the same slice of the full list`() {
        val full = bookDb.sentences(bookId)
        assertTrue(full.size >= 60)
        val window = bookDb.sentencesWindowed(bookId, offset = 10, limit = 5)
        assertEquals(full.subList(10, 15), window)
    }

    @Test
    fun `first window is the head of the full list`() {
        val full = bookDb.sentences(bookId)
        assertEquals(full.take(10), bookDb.sentencesWindowed(bookId, offset = 0, limit = 10))
    }

    @Test
    fun `windows tile the book exactly`() {
        val full = bookDb.sentences(bookId)
        val tiled = (0 until full.size step 7).flatMap { offset ->
            bookDb.sentencesWindowed(bookId, offset = offset, limit = 7)
        }
        assertEquals(full, tiled)
    }

    @Test
    fun `window past the end is empty`() {
        val full = bookDb.sentences(bookId)
        assertTrue(bookDb.sentencesWindowed(bookId, offset = full.size, limit = 10).isEmpty())
        assertTrue(bookDb.sentencesWindowed(bookId, offset = full.size + 100, limit = 10).isEmpty())
    }

    @Test
    fun `limit larger than the remainder returns the remainder only`() {
        val full = bookDb.sentences(bookId)
        assertEquals(full.subList(55, full.size), bookDb.sentencesWindowed(bookId, offset = 55, limit = 1000))
    }

    @Test
    fun `zero or negative limit returns empty without querying`() {
        assertTrue(bookDb.sentencesWindowed(bookId, offset = 0, limit = 0).isEmpty())
        assertTrue(bookDb.sentencesWindowed(bookId, offset = 0, limit = -5).isEmpty())
    }

    @Test
    fun `negative offset is coerced to zero`() {
        val full = bookDb.sentences(bookId)
        assertEquals(full.take(3), bookDb.sentencesWindowed(bookId, offset = -4, limit = 3))
    }

    @Test
    fun `window global orders ascend and match the full list`() {
        val full = bookDb.sentences(bookId)
        val window = bookDb.sentencesWindowed(bookId, offset = 20, limit = 10)
        assertEquals((20 until 30).toList(), window.map { it.globalOrder })
        assertEquals(full.subList(20, 30).map { it.sentenceId }, window.map { it.sentenceId })
    }
}
