package com.sovereign.storyweaver

import com.sovereign.storyweaver.data.BookContentDatabase
import com.sovereign.storyweaver.data.SeedBookParser
import com.sovereign.storyweaver.data.SqliteFts5RagEngine
import com.sovereign.storyweaver.data.UserStateDatabase
import com.sovereign.storyweaver.data.sha256Hex
import com.sovereign.storyweaver.domain.ReadingProgress
import com.sovereign.storyweaver.network.GroundedReply
import com.sovereign.storyweaver.qa.SpoilerVerifier
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection

/**
 * WO-001 exit criteria #1, executed against real SQLite + FTS5 (JVM):
 *  - monotonic global_order on seed import
 *  - HARD spoiler gate: Ch.3 twist keyword at cursor=end-of-Ch.1 returns 0 future chunks
 *  - FTS5 punctuation/injection sanitization
 *  - re-import idempotency without wiping reading_progress
 */
class SeedImportAndSpoilerGateTest {
    private lateinit var bookConn: Connection
    private lateinit var bookExec: JdbcSqlExecutor
    private lateinit var userConn: Connection
    private lateinit var userExec: JdbcSqlExecutor
    private lateinit var bookDb: BookContentDatabase
    private lateinit var userDb: UserStateDatabase
    private lateinit var ragEngine: SqliteFts5RagEngine

    private val seedBytes: ByteArray by lazy { RepoPaths.assetFile("seed/seed_book.json").readBytes() }
    private val bookId: String by lazy { sha256Hex(seedBytes) }

    /** global_order of the last sentence of chapter 1 in the seed fixture. */
    private val endOfChapter1 = 19
    private val endOfChapter2 = 39
    private val endOfChapter3 = 59

    @Before
    fun setUp() {
        val (bc, be) = TestDb.openInMemory()
        bookConn = bc; bookExec = be
        val (uc, ue) = TestDb.openInMemory()
        userConn = uc; userExec = ue
        bookDb = BookContentDatabase(be, TestDb.schemaStatements("book_content_v1.sql"))
        userDb = UserStateDatabase(ue, TestDb.schemaStatements("user_state_v1.sql"))
        bookDb.ensureSchema()
        userDb.ensureSchema()
        ragEngine = SqliteFts5RagEngine(be)
    }

    @After
    fun tearDown() {
        bookConn.close()
        userConn.close()
    }

    private fun importSeed(): Int =
        bookDb.importSeed(SeedBookParser.parse(seedBytes.decodeToString()), bookId, "assets/seed/seed_book.json")

    @Test
    fun seedImportAssignsStrictlyMonotonicGlobalOrder() {
        val total = importSeed()
        assertEquals(60, total)

        val sentences = bookDb.sentences(bookId)
        assertEquals(60, sentences.size)
        assertEquals((0..59).toList(), sentences.map { it.globalOrder })
        assertEquals("ch00:000:000", sentences.first().sentenceId)
        // First Clementine reveal: chapter 2 (idx), paragraph 0, sentence 3.
        assertEquals("ch02:000:003", sentences[43].sentenceId)

        val chapters = bookDb.chapters(bookId)
        assertEquals(
            listOf(
                Triple(0, 0, endOfChapter1),
                Triple(1, 20, endOfChapter2),
                Triple(2, 40, endOfChapter3)
            ),
            chapters.map { Triple(it.chapterIdx, it.startOrder, it.endOrder) }
        )
    }

    @Test
    fun reimportIsIdempotentAndPreservesProgress() {
        importSeed()
        userDb.saveProgress(
            ReadingProgress(bookId = bookId, currentGlobalOrder = 27, currentSentenceId = "ch01:001:003")
        )

        val totalSecond = importSeed()
        assertEquals(60, totalSecond)
        assertEquals(60, bookDb.sentences(bookId).size)

        val chunkCount = bookExec.query("SELECT COUNT(*) AS n FROM book_chunks WHERE book_id = ?", listOf(bookId))
            .single()["n"].let { (it as Number).toInt() }
        assertEquals("15 paragraphs -> 15 chunks, no duplicates on re-import", 15, chunkCount)

        val saved = userDb.readingProgress(bookId)
        assertNotNull(saved)
        assertEquals(27, saved!!.currentGlobalOrder)
    }

    @Test
    fun hardSpoilerGateBlocksChapter3TwistAtChapter1Cursor() = runBlocking {
        importSeed()

        // Ch.3-only twist tokens must be invisible before their chapters are read.
        assertTrue(ragEngine.searchUpToCursor(bookId, "Clementine", endOfChapter1).isEmpty())
        assertTrue(ragEngine.searchUpToCursor(bookId, "Clementine", endOfChapter2).isEmpty())
        assertTrue(ragEngine.searchUpToCursor(bookId, "emberglass", endOfChapter1).isEmpty())
        assertTrue(ragEngine.searchUpToCursor(bookId, "emberglass", endOfChapter2).isEmpty())

        // At end of Ch.3 the same queries hit, and every hit respects the barrier in SQL.
        val clementineHits = ragEngine.searchUpToCursor(bookId, "Clementine", endOfChapter3)
        assertTrue("expected Clementine hits at end of book", clementineHits.isNotEmpty())
        assertTrue(clementineHits.all { it.endOrder <= endOfChapter3 && it.text.contains("Clementine") })

        val emberHits = ragEngine.searchUpToCursor(bookId, "emberglass", endOfChapter3)
        assertTrue(emberHits.isNotEmpty())
        assertTrue(emberHits.all { it.endOrder <= endOfChapter3 })

        // Chapter 1 content IS searchable at the chapter 1 cursor.
        val earlyHits = ragEngine.searchUpToCursor(bookId, "Elena", endOfChapter1)
        assertTrue(earlyHits.isNotEmpty())
        assertTrue(earlyHits.all { it.chapterIdx == 0 && it.endOrder <= endOfChapter1 })
    }

    @Test
    fun ftsSanitizationNeverThrowsAndNeverInjects() = runBlocking {
        importSeed()
        val hostileQueries = listOf(
            "Clementine!!! ??? --",
            "\"Clementine\"; DROP TABLE books;--",
            "it's a test-case, really...",
            "'; DELETE FROM sentences; --",
            "*** ((( )))"
        )
        hostileQueries.forEach { q ->
            // Must complete without SQLiteException; may legitimately return hits or empty.
            ragEngine.searchUpToCursor(bookId, q, endOfChapter3)
        }

        // Punctuation-stripped query still finds the twist token at full cursor...
        val hits = ragEngine.searchUpToCursor(bookId, "Clementine!!!", endOfChapter3)
        assertTrue(hits.isNotEmpty())
        // ...but nothing leaks at the chapter 1 cursor even with hostile punctuation.
        // (Queries are OR-ranked since WO-006, so benign tokens like "table" may
        // legitimately hit pre-cursor chunks; the invariant is the SQL barrier:
        // every hit ends at/before the cursor and no hit contains the twist.)
        val hostileHits = ragEngine.searchUpToCursor(
            bookId, "\"Clementine\"; DROP TABLE books;--", endOfChapter1
        )
        assertTrue(hostileHits.all { it.endOrder <= endOfChapter1 })
        assertTrue(hostileHits.none { it.text.contains("Clementine", ignoreCase = true) })

        // Injection attempts left schema and data intact.
        assertEquals(60, bookDb.sentences(bookId).size)
        assertEquals(1, bookExec.query("SELECT COUNT(*) AS n FROM books").single()["n"].let { (it as Number).toInt() })

        // Sanitizer contract (pure function).
        assertEquals("\"clementine\"", SqliteFts5RagEngine.sanitizeFtsQuery("Clementine!!!"))
        assertEquals("", SqliteFts5RagEngine.sanitizeFtsQuery("*** ((( )))"))
    }

    @Test
    fun immediateContextReturnsLastFiveSentencesAtOrBeforeCursor() = runBlocking {
        importSeed()
        val context = ragEngine.immediateContext(bookId, currentGlobalOrder = 22)
        assertEquals(listOf(18, 19, 20, 21, 22), context.map { it.globalOrder })

        val atStart = ragEngine.immediateContext(bookId, currentGlobalOrder = 0)
        assertEquals(listOf(0), atStart.map { it.globalOrder })
    }

    @Test
    fun seedImportPopulatesEntityFactsSoSpoilerTrapIsLive() {
        importSeed()
        // M-07: the trap's unseen-entity input is no longer an empty table.
        // "Clementine Hale" is first revealed at order 43 (Ch. 2); at the
        // end-of-Ch.1 cursor it must be a future entity, while Ch.1 names
        // ("Elena Voss" order 0, "Bram Hale" order 4) must not be.
        val future = bookDb.futureEntityNames(bookId, endOfChapter1)
        assertTrue(future.contains("Clementine Hale"))
        assertTrue(future.none { it.equals("Elena Voss", ignoreCase = true) })
        assertTrue(future.none { it.equals("Bram Hale", ignoreCase = true) })
        // …and the verifier now refuses a reply naming her, using the real
        // future-entity set instead of a hand-injected one.
        val refused = SpoilerVerifier.verifyNoSpoilerLeak(
            reply = GroundedReply("Clementine Hale is waiting below.", listOf(10)),
            cursor = endOfChapter1,
            unseenFutureEntities = future
        )
        assertEquals(
            "That hasn't come up yet in what we've read so far.",
            refused.spokenText
        )
        // Re-import stays idempotent: no duplicate entity rows.
        importSeed()
        val factCount = bookExec.query(
            "SELECT COUNT(*) AS n FROM entity_facts WHERE book_id = ?", listOf(bookId)
        ).single()["n"].let { (it as Number).toInt() }
        assertEquals(3, factCount)
    }
}
