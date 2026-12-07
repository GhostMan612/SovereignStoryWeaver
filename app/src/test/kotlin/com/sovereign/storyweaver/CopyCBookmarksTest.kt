package com.sovereign.storyweaver

import com.sovereign.storyweaver.data.BookmarkSpan
import com.sovereign.storyweaver.data.BookmarkStore
import com.sovereign.storyweaver.data.UserStateDatabase
import java.sql.Connection
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/** Copy-C C4: span-anchored versioned bookmarks + Q&A invalidation + migration. */
class CopyCBookmarksTest {

    private lateinit var userConn: Connection
    private lateinit var userExec: JdbcSqlExecutor
    private lateinit var userDb: UserStateDatabase
    private lateinit var store: BookmarkStore

    @Before
    fun setUpDb() {
        val (uc, ue) = TestDb.openInMemory()
        userConn = uc; userExec = ue
        userDb = UserStateDatabase(userExec, TestDb.schemaStatements("user_state_v1.sql"))
        userDb.ensureSchema()
        store = BookmarkStore(userExec)
    }

    @After
    fun tearDownDb() {
        userConn.close()
    }

    private fun span() = BookmarkSpan(1, 2, 3, 1, 5, 0)

    @Test
    fun createAssignsStableUidAndReadableSpan() {
        val bookmark = store.create("b1", span(), 10, 12, "Eddard rode south.", "Riding south")
        assertTrue(bookmark.uid.isNotBlank())
        assertTrue(bookmark.versionUid.isNotBlank())
        assertNotEquals(bookmark.uid, bookmark.versionUid)
        assertEquals(span(), bookmark.span)
        assertEquals("Eddard rode south.", bookmark.currentText)
        assertTrue(bookmark.isVisible)
        val loaded = store.bookmark(bookmark.uid)!!
        assertEquals(bookmark, loaded)
    }

    @Test
    fun editsKeepUidAndRegenerateVersionUid() {
        val bookmark = store.create("b1", span(), 10, 12, "First text.")
        val v0 = bookmark.versionUid
        val edited = store.updateText(bookmark.uid, "Edited text.")!!
        assertEquals(bookmark.uid, edited.uid)
        assertNotEquals(v0, edited.versionUid)
        assertEquals("Edited text.", edited.currentText)
        assertEquals("First text.", edited.originalText)
        val relabeled = store.updateLabel(bookmark.uid, "New label")!!
        assertEquals(bookmark.uid, relabeled.uid)
        assertNotEquals(edited.versionUid, relabeled.versionUid)
        assertEquals("New label", relabeled.label)
        val moved = store.moveSpan(bookmark.uid, BookmarkSpan.point(2, 0, 0), 20, 20)!!
        assertEquals(bookmark.uid, moved.uid)
        assertNotEquals(relabeled.versionUid, moved.versionUid)
        assertEquals(20, moved.startOrder)
        assertEquals(BookmarkSpan.point(2, 0, 0), moved.span)
    }

    @Test
    fun hideAndShowToggleVisibilityAndRegenerateVersion() {
        val bookmark = store.create("b1", span(), 10, 12, "Text.")
        val hidden = store.hide(bookmark.uid)!!
        assertFalse(hidden.isVisible)
        assertNotEquals(bookmark.versionUid, hidden.versionUid)
        assertTrue(store.bookmarksForBook("b1").isEmpty())
        assertEquals(1, store.bookmarksForBook("b1", includeHidden = true).size)
        val shown = store.show(bookmark.uid)!!
        assertTrue(shown.isVisible)
        assertEquals(1, store.bookmarksForBook("b1").size)
    }

    @Test
    fun visibleBookmarksGateOnStartOrder() {
        store.create("b1", span(), 10, 12, "Early.")
        store.create("b1", span(), 30, 32, "Later.")
        assertEquals(1, store.visibleBookmarks("b1", 15).size)
        assertEquals(2, store.visibleBookmarks("b1", 30).size)
        assertTrue(store.visibleBookmarks("b1", 5).isEmpty())
    }

    @Test
    fun deleteLeavesTombstone() {
        val bookmark = store.create("b1", span(), 10, 12, "Text.")
        assertTrue(store.delete(bookmark.uid))
        assertNull(store.bookmark(bookmark.uid))
        assertTrue(store.isDeleted(bookmark.uid))
        assertEquals(setOf(bookmark.uid), store.deletedBookmarkIds("b1"))
        assertFalse(store.delete(bookmark.uid))
        assertFalse(store.delete("no-such-uid"))
    }

    @Test
    fun answerKeyChangesOnEditAndStalenessDetectsIt() {
        val bookmark = store.create("b1", span(), 10, 12, "Text.")
        val key = store.answerKey("b1", bookmark.uid)!!
        assertEquals("b1:${bookmark.versionUid}", key)
        assertFalse(store.isAnswerStale(bookmark.uid, bookmark.versionUid))
        val edited = store.updateText(bookmark.uid, "Changed.")
        assertTrue(store.isAnswerStale(bookmark.uid, bookmark.versionUid))
        assertFalse(store.isAnswerStale(bookmark.uid, edited!!.versionUid))
        assertEquals("b1:${edited.versionUid}", store.answerKey("b1", bookmark.uid))
        assertNull(store.answerKey("b1", "no-such-uid"))
    }

    @Test
    fun spanValidationRejectsReversedAndNegativeSpans() {
        try {
            BookmarkSpan(1, 5, 0, 1, 2, 0)
            fail("reversed span must throw")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
        try {
            BookmarkSpan(0, -1, 0, 0, 0, 0)
            fail("negative word must throw")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
        assertEquals(BookmarkSpan(2, 0, 0, 2, 0, 0), BookmarkSpan.point(2, 0, 0))
        assertEquals(BookmarkSpan(3, 0, 0, 3, 4, 0), BookmarkSpan.sentence(3, 4))
    }

    @Test
    fun createRejectsReversedOrders() {
        try {
            store.create("b1", span(), 12, 10, "Text.")
            fail("reversed orders must throw")
        } catch (expected: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun migrationBackfillsPreC4Rows() {
        // Simulate a pre-C4 device DB: old-shape table, one row, no span columns.
        val (conn2, exec2) = TestDb.openInMemory()
        try {
            exec2.execute(
                """
                CREATE TABLE user_bookmarks (
                    bookmark_id INTEGER PRIMARY KEY AUTOINCREMENT,
                    book_id TEXT NOT NULL,
                    global_order INTEGER NOT NULL,
                    label TEXT NOT NULL DEFAULT '',
                    created_at_epoch_ms INTEGER NOT NULL
                ) STRICT
                """.trimIndent()
            )
            exec2.execute(
                "INSERT INTO user_bookmarks (book_id, global_order, label, created_at_epoch_ms) " +
                    "VALUES ('old-book', 42, 'Old mark', 0)"
            )
            val migrated = UserStateDatabase(exec2, TestDb.schemaStatements("user_state_v1.sql"))
            migrated.ensureSchema()
            val columns = exec2.query("SELECT name FROM pragma_table_info('user_bookmarks')")
                .map { it["name"] as String }.toSet()
            assertTrue(
                columns.containsAll(
                    setOf(
                        "uid", "version_uid", "span_start_paragraph", "span_start_word",
                        "span_start_char", "span_end_paragraph", "span_end_word", "span_end_char",
                        "start_order", "end_order", "original_text", "current_text",
                        "is_visible", "updated_at_epoch_ms"
                    )
                )
            )
            val migratedStore = BookmarkStore(exec2)
            val bookmarks = migratedStore.bookmarksForBook("old-book")
            assertEquals(1, bookmarks.size)
            val bookmark = bookmarks.single()
            assertTrue(bookmark.uid.isNotBlank())
            assertTrue(bookmark.versionUid.isNotBlank())
            assertEquals(42, bookmark.startOrder)
            assertEquals(42, bookmark.endOrder)
            assertEquals("Old mark", bookmark.label)
            assertTrue(bookmark.isVisible)
            assertEquals(BookmarkSpan(0, 0, 0, 0, 0, 0), bookmark.span)
            // ensureSchema is idempotent — a second run keeps the same uid.
            migrated.ensureSchema()
            assertEquals(bookmark.uid, migratedStore.bookmarksForBook("old-book").single().uid)
            // And new bookmarks work on the migrated table.
            val fresh = migratedStore.create("old-book", BookmarkSpan.point(0, 1, 0), 5, 5, "New.")
            assertNotNull(migratedStore.bookmark(fresh.uid))
        } finally {
            conn2.close()
        }
    }

    @Test
    fun newTablesExistInSchema() {
        val tables = userExec.query("SELECT name FROM sqlite_master WHERE type = 'table'")
            .map { it["name"] as String }.toSet()
        assertTrue(tables.contains("deleted_bookmark_ids"))
        val columns = userExec.query("SELECT name FROM pragma_table_info('user_bookmarks')")
            .map { it["name"] as String }.toSet()
        assertTrue(columns.containsAll(setOf("uid", "version_uid", "span_start_paragraph", "start_order", "is_visible")))
    }
}
