package com.sovereign.storyweaver

import com.sovereign.storyweaver.data.BookContentDatabase
import com.sovereign.storyweaver.data.EntityIndex
import com.sovereign.storyweaver.data.EntityIndexStore
import com.sovereign.storyweaver.data.EntityKind
import com.sovereign.storyweaver.data.ParsedBook
import com.sovereign.storyweaver.data.ParsedChapter
import com.sovereign.storyweaver.data.XRayPreferencesStore
import com.sovereign.storyweaver.data.longAt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.sql.Connection

/** Copy-C C2: X-Ray extraction, spoiler gate, descriptions, preferences, store. */
class CopyCXRayTest {

    private fun sentences(vararg rows: Triple<Int, Int, String>): List<Triple<Int, Int, String>> =
        rows.toList()

    @Test
    fun repeatedMultiWordSpanBecomesEntityWithAliasMerge() {
        val (entities, mentions) = EntityIndex.extract(
            sentences(
                Triple(0, 0, "Eddard Stark rode to Winterfell Castle."),
                Triple(0, 1, "Lord Eddard Stark spoke with the king."),
                Triple(1, 2, "Eddard Stark returned home.")
            )
        )
        assertEquals(1, entities.size)
        val entity = entities[0]
        assertEquals("lord eddard stark", entity.entityKey)
        assertEquals("Lord Eddard Stark", entity.displayName)
        assertEquals(3, entity.mentionCount)
        assertEquals(0, entity.firstOrder)
        assertTrue(entity.aliases.contains("Eddard Stark"))
        assertEquals(3, mentions.size)
    }

    @Test
    fun singleOccurrenceAndSingleWordSpansAreNotEntities() {
        val (entities, _) = EntityIndex.extract(
            sentences(
                Triple(0, 0, "Eddard Stark rode south."),
                Triple(0, 1, "Winterfell stood silent."),
                Triple(0, 2, "Jon walked alone.")
            )
        )
        assertTrue("no span occurs twice", entities.isEmpty())
    }

    @Test
    fun placeAndEventKindHints() {
        assertEquals(EntityKind.PLACE, EntityIndex.classify("Winterfell Castle"))
        assertEquals(EntityKind.EVENT, EntityIndex.classify("Red War"))
        assertEquals(EntityKind.PERSON, EntityIndex.classify("Eddard Stark"))
    }

    @Test
    fun visibleEntitiesHideFutureFirstMentionsEntirely() {
        val (entities, mentions) = EntityIndex.extract(
            sentences(
                Triple(0, 0, "Eddard Stark rode south."),
                Triple(0, 1, "Eddard Stark met Jon Snow there."),
                Triple(1, 5, "Jon Snow took the black."),
                Triple(1, 6, "Jon Snow kept his vow.")
            )
        )
        // Cursor at order 1: Jon Snow (first mention 1) is visible; nothing ahead leaks.
        val atOne = EntityIndex.visibleEntities(entities, mentions, cursorOrder = 1, hideUnread = true)
        assertEquals(listOf("eddard stark", "jon snow").sorted(), atOne.map { it.first.entityKey }.sorted())
        // Cursor at order 0: only Eddard Stark; Jon Snow hidden entirely.
        val atZero = EntityIndex.visibleEntities(entities, mentions, cursorOrder = 0, hideUnread = true)
        assertEquals(listOf("eddard stark"), atZero.map { it.first.entityKey })
        // Opt-out shows everything (explicit per-book confirm lives in the store).
        val optedOut = EntityIndex.visibleEntities(entities, mentions, cursorOrder = 0, hideUnread = false)
        assertEquals(2, optedOut.size)
    }

    @Test
    fun descriptionIsFirstMentionExcerptWithinBudget() {
        val (entities, _) = EntityIndex.extract(
            sentences(
                Triple(0, 3, "Eddard Stark rode south with a heavy heart and a long road ahead of him."),
                Triple(0, 4, "Eddard Stark said nothing at all.")
            )
        )
        val entity = entities.single()
        val description = EntityIndex.excerptDescription(entity, "Eddard Stark rode south with a heavy heart.")
        assertTrue(description.text.length <= EntityIndex.MAX_DESCRIPTION_CHARS)
        assertEquals(0, description.describedUpToChapter)
        assertEquals(3, description.describedUpToOrder)
        assertEquals("first-mention-excerpt", description.source)
    }

    @Test
    fun popupDescriptionNeverExceedsBudget() {
        val (entities, _) = EntityIndex.extract(
            sentences(
                Triple(0, 0, "Eddard Stark rode south."),
                Triple(0, 1, "Eddard Stark rode north.")
            )
        )
        val popup = EntityIndex.popupFor(
            entities[0],
            EntityIndex.excerptDescription(entities[0], "x".repeat(500)),
            visibleMentionCount = 2
        )
        assertEquals(EntityIndex.MAX_DESCRIPTION_CHARS, popup.shortDescription.length)
        assertEquals(2, popup.visibleMentionCount)
    }

    // --- Store (real SQLite via sqlite-jdbc, same SQL as on device). ---

    private lateinit var bookConn: Connection
    private lateinit var bookExec: JdbcSqlExecutor
    private lateinit var userConn: Connection
    private lateinit var userExec: JdbcSqlExecutor
    private lateinit var store: EntityIndexStore
    private lateinit var prefs: XRayPreferencesStore

    @Before
    fun setUpDb() {
        val (bc, be) = TestDb.openInMemory()
        bookConn = bc; bookExec = be
        val (uc, ue) = TestDb.openInMemory()
        userConn = uc; userExec = ue
        TestDb.schemaStatements("book_content_v1.sql").forEach { bookExec.execute(it) }
        TestDb.schemaStatements("user_state_v1.sql").forEach { userExec.execute(it) }
        bookExec.execute(
            "INSERT INTO books (book_id, title, author, format, total_sentences, total_pages, source_uri, imported_at_epoch_ms) " +
                "VALUES ('book1', 'T', 'A', 'TXT', 0, 0, 'u', 0)"
        )
        store = EntityIndexStore(bookExec)
        prefs = XRayPreferencesStore(userExec)
    }

    @After
    fun tearDownDb() {
        bookConn.close()
        userConn.close()
    }

    private fun insertSentences(vararg rows: Triple<Int, Int, String>) {
        rows.forEach { (chapter, order, text) ->
            bookExec.execute(
                "INSERT INTO sentences (book_id, global_order, chapter_idx, paragraph_idx, sentence_id, text, style_hint, speaker_key) " +
                    "VALUES ('book1', ?, ?, 0, ?, ?, 'CALM', 'narrator')",
                listOf(order, chapter, "ch$chapter:$order", text)
            )
        }
    }

    @Test
    fun storeBuildsIndexAndGatesMentionsInSql() {
        insertSentences(
            Triple(0, 0, "Eddard Stark rode south."),
            Triple(0, 1, "Eddard Stark met Jon Snow there."),
            Triple(1, 5, "Jon Snow took the black."),
            Triple(1, 6, "Jon Snow kept his vow.")
        )
        store.buildForBook("book1")
        // Cursor 1: both entities visible, Jon Snow has 1 visible mention.
        assertEquals(2, store.visibleEntities("book1", 1).size)
        assertEquals(1, store.visibleMentions("book1", "jon snow", 1).size)
        // Cursor 0: Jon Snow hidden entirely; his later mentions unreachable.
        assertEquals(listOf("eddard stark"), store.visibleEntities("book1", 0).map { it.entityKey })
        assertTrue(store.visibleMentions("book1", "jon snow", 0).isEmpty())
        // Opt-out (store-level) reveals all mentions: Jon Snow has 3
        // (orders 1, 5, 6), including the one already passed.
        assertEquals(3, store.visibleMentions("book1", "jon snow", 0, hideUnread = false).size)
    }

    @Test
    fun descriptionComesOnlyFromUnlockedText() {
        insertSentences(
            Triple(0, 0, "Eddard Stark rode south."),
            Triple(0, 1, "Eddard Stark rode north.")
        )
        store.buildForBook("book1")
        val description = store.descriptionFor("book1", "eddard stark", cursorOrder = 0)
        assertEquals("Eddard Stark rode south.", description?.text)
        assertEquals(0, description?.describedUpToOrder)
        assertEquals("first-mention-excerpt", description?.source)
        // Entity ahead of the cursor has no description at all.
        insertSentences(Triple(1, 9, "Jon Snow took the black."), Triple(1, 10, "Jon Snow kept his vow."))
        store.buildForBook("book1")
        assertNull(store.descriptionFor("book1", "jon snow", cursorOrder = 0))
        // A local GGUF model (injected lambda) rewords the same excerpt.
        val modelled = store.descriptionFor("book1", "eddard stark", cursorOrder = 0) { excerpt ->
            "MODEL: $excerpt"
        }
        assertEquals("local-gguf", modelled?.source)
        assertTrue(modelled?.text?.startsWith("MODEL:") == true)
    }

    @Test
    fun buildWritesNoFtsRows() {
        insertSentences(
            Triple(0, 0, "Eddard Stark rode south."),
            Triple(0, 1, "Eddard Stark rode north.")
        )
        val ftsBefore = bookExec.query("SELECT COUNT(*) AS n FROM chunks_fts").first().longAt("n")
        store.buildForBook("book1")
        val ftsAfter = bookExec.query("SELECT COUNT(*) AS n FROM chunks_fts").first().longAt("n")
        assertEquals(ftsBefore, ftsAfter)
        assertEquals(0, ftsAfter)
    }

    @Test
    fun mentionCapIsEnforced() {
        val rows = (0 until 600).map { Triple(0, it, "Eddard Stark spoke ${it} words here.") }
        insertSentences(*rows.toTypedArray())
        store.buildForBook("book1")
        val total = bookExec.query(
            "SELECT COUNT(*) AS n FROM xray_mentions WHERE book_id = 'book1'"
        ).first().longAt("n")
        assertTrue(total <= EntityIndex.MAX_MENTIONS_PER_BOOK)
    }

    @Test
    fun importBuildsTheIndex() {
        val bookDb = BookContentDatabase(bookExec, emptyList())
        val parsed = ParsedBook(
            title = "T", author = "A", format = "TXT",
            chapters = listOf(
                ParsedChapter("Ch 1", listOf(listOf("Eddard Stark rode south.", "Eddard Stark rode north.")))
            )
        )
        bookDb.importParsedBook(parsed, "book2", "u")
        val entities = store.visibleEntities("book2", cursorOrder = 10)
        assertEquals(listOf("eddard stark"), entities.map { it.entityKey })
    }

    @Test
    fun hideUnreadDefaultsTrueAndOptOutNeedsConfirmation() {
        assertTrue(prefs.hideUnread("book1"))
        try {
            prefs.setHideUnread("book1", hideUnread = false, confirmedOptOut = false)
            fail("unconfirmed opt-out must be refused")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
        assertTrue(prefs.hideUnread("book1"))
        prefs.setHideUnread("book1", hideUnread = false, confirmedOptOut = true)
        assertFalse(prefs.hideUnread("book1"))
    }

    @Test
    fun newTablesExistInBothSchemas() {
        val bookTables = bookExec.query("SELECT name FROM sqlite_master WHERE type = 'table'")
            .map { it["name"] as String }.toSet()
        assertTrue(bookTables.containsAll(setOf("xray_entities", "xray_mentions")))
        val userTables = userExec.query("SELECT name FROM sqlite_master WHERE type = 'table'")
            .map { it["name"] as String }.toSet()
        assertTrue(userTables.contains("xray_preferences"))
    }
}
