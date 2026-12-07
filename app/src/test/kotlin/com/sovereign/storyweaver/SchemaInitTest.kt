package com.sovereign.storyweaver

import com.sovereign.storyweaver.data.SqlScriptSplitter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import java.sql.SQLException

/** WO-001 exit criteria: schema init tests for both databases. */
class SchemaInitTest {
    private lateinit var bookConn: Connection
    private lateinit var bookExec: JdbcSqlExecutor
    private lateinit var userConn: Connection
    private lateinit var userExec: JdbcSqlExecutor

    @Before
    fun setUp() {
        val (bc, be) = TestDb.openInMemory()
        bookConn = bc; bookExec = be
        val (uc, ue) = TestDb.openInMemory()
        userConn = uc; userExec = ue
    }

    @After
    fun tearDown() {
        bookConn.close()
        userConn.close()
    }

    private fun tableNames(exec: JdbcSqlExecutor): Set<String> =
        exec.query("SELECT name FROM sqlite_master WHERE type = 'table'")
            .map { it["name"] as String }
            .toSet()

    @Test
    fun bookContentSchemaCreatesAllTables() {
        TestDb.schemaStatements("book_content_v1.sql").forEach { bookExec.execute(it) }
        val tables = tableNames(bookExec)
        assertTrue(
            "missing tables: $tables",
            tables.containsAll(
                setOf(
                    "books", "chapters", "sentences", "comic_panels",
                    "book_chunks", "chunks_fts", "entity_facts", "director_cues_cache"
                )
            )
        )
    }

    @Test
    fun userStateSchemaCreatesAllTables() {
        TestDb.schemaStatements("user_state_v1.sql").forEach { userExec.execute(it) }
        val tables = tableNames(userExec)
        assertTrue(
            "missing tables: $tables",
            tables.containsAll(
                setOf("reading_progress", "user_bookmarks", "user_notes", "book_cast_overrides", "audio_preferences", "trial_state")
            )
        )
    }

    @Test
    fun strictTablesRejectWrongTypes() {
        TestDb.schemaStatements("book_content_v1.sql").forEach { bookExec.execute(it) }
        try {
            bookExec.execute(
                "INSERT INTO books (book_id, title, author, format, total_sentences, source_uri, imported_at_epoch_ms) " +
                    "VALUES ('x', 't', 'a', 'TXT', 'not-a-number', 'u', 0)"
            )
            fail("STRICT table must reject TEXT in INTEGER column")
        } catch (expected: SQLException) {
            // expected: datatype mismatch under STRICT
        }
    }

    @Test
    fun schemasAreIdempotentOnReapply() {
        val bookStatements = TestDb.schemaStatements("book_content_v1.sql")
        bookStatements.forEach { bookExec.execute(it) }
        // Second pass must not throw (CREATE ... IF NOT EXISTS throughout).
        bookStatements.forEach { bookExec.execute(it) }
    }

    @Test
    fun assetSchemasMatchRepoSchemas() {
        assertEquals(
            RepoPaths.repoFile("schema/book_content_v1.sql").readText(),
            RepoPaths.assetFile("schema/book_content_v1.sql").readText()
        )
        assertEquals(
            RepoPaths.repoFile("schema/user_state_v1.sql").readText(),
            RepoPaths.assetFile("schema/user_state_v1.sql").readText()
        )
    }

    @Test
    fun updateTriggerKeepsFtsInSync() {
        // m-06: an UPDATE of book_chunks.text must re-index chunks_fts, or
        // the spoiler gate would search stale text.
        TestDb.schemaStatements("book_content_v1.sql").forEach { bookExec.execute(it) }
        bookExec.execute(
            "INSERT INTO books (book_id, title, author, format, total_sentences, source_uri, imported_at_epoch_ms) " +
                "VALUES ('b1', 't', 'a', 'TXT', 2, 'u', 0)"
        )
        bookExec.execute(
            "INSERT INTO book_chunks (chunk_id, book_id, chapter_idx, start_order, end_order, text) " +
                "VALUES ('c1', 'b1', 0, 0, 1, 'oldtoken text')"
        )
        bookExec.execute("UPDATE book_chunks SET text = 'newtoken text' WHERE chunk_id = 'c1'")
        val newHits = bookExec.query(
            "SELECT COUNT(*) AS n FROM chunks_fts WHERE chunks_fts MATCH 'newtoken'"
        ).single()["n"].let { (it as Number).toInt() }
        assertEquals(1, newHits)
        val oldHits = bookExec.query(
            "SELECT COUNT(*) AS n FROM chunks_fts WHERE chunks_fts MATCH 'oldtoken'"
        ).single()["n"].let { (it as Number).toInt() }
        assertEquals(0, oldHits)
    }
}

/** Splitter must keep BEGIN...END trigger bodies as single statements. */
class SqlScriptSplitterTest {
    @Test
    fun triggerBodiesStayIntact() {
        val statements = TestDb.schemaStatements("book_content_v1.sql")
        val triggers = statements.filter { it.contains("CREATE TRIGGER") }
        // m-06: INSERT + DELETE + AFTER UPDATE (was 2).
        assertEquals(3, triggers.size)
        assertTrue(triggers.any { it.contains("VALUES('delete'") && it.contains("END;") })
        assertTrue(triggers.any { it.contains("INSERT INTO chunks_fts(rowid, text, speaker_tags)") })
        assertTrue(triggers.any { it.contains("trg_book_chunks_au AFTER UPDATE") })
        assertTrue("expected many statements, got ${statements.size}", statements.size >= 12)
        assertTrue(statements.none { it.trimStart().startsWith("--") })
    }

    @Test
    fun semicolonsInsideStringsDoNotSplit() {
        val statements = SqlScriptSplitter.split("INSERT INTO t VALUES ('a;b');\nINSERT INTO t VALUES ('c');")
        assertEquals(2, statements.size)
        assertTrue(statements[0].contains("'a;b'"))
    }
}
