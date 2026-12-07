package com.sovereign.storyweaver.data

import java.util.UUID

/**
 * Copy-C C4: span-anchored versioned bookmarks (clean-room from FBReader
 * `fbreader/book/Bookmark.java` + `SQLiteBooksDatabase.java` (Bookmarks,
 * DeletedBookmarkIds tombstones), GPL-2.0-or-later — IDEAS-ONLY).
 *
 * What was taken is the *shape* — a bookmark as a text span (not a page
 * number) with a stable Uid, a versionUid regenerated on every
 * modification, original vs current text, and an IsVisible flag — not
 * FBReader's Java code or its pagination engine.
 *
 * A span is paragraph/word/char start → end, the same coordinate shape
 * as C3's [WordCursor] (this branch is based on main without C3, so the
 * span carries the six fields as primitives; when C3 lands, the merge
 * unifies them onto [WordCursor] — the fields are identical by design).
 * Spans survive reflow: a reflowed book keeps the same paragraphs and
 * words, while a page number would not. [startOrder]/[endOrder] are the
 * sentence `global_order` bounds, denormalized so the spoiler gate can
 * filter bookmarks in SQL without joining the sentences table.
 *
 * Version-UUIDs are the invalidation key for spoiler-gated Q&A: a cached
 * answer is keyed by (bookId, versionUid) — see [BookmarkStore.answerKey]
 * — so editing a bookmark's text, label, span or visibility invalidates
 * any answer that cited it. The Q&A layer compares the key it cached
 * with the store's current versionUid; the store itself holds no answers.
 * Pure Kotlin except for the SQL store (blocking, Dispatchers.IO by
 * callers, like [UserStateDatabase]).
 */

/** A text span: paragraph/word/char start → end (inclusive start, exclusive end). */
data class BookmarkSpan(
    val startParagraph: Int,
    val startWord: Int,
    val startChar: Int,
    val endParagraph: Int,
    val endWord: Int,
    val endChar: Int
) {
    init {
        require(startParagraph >= 0 && startWord >= 0 && startChar >= 0) {
            "span start must be >= 0"
        }
        require(endParagraph >= 0 && endWord >= 0 && endChar >= 0) {
            "span end must be >= 0"
        }
        require(compareStartToEnd() <= 0) { "span start must not be after span end" }
    }

    /** Lexicographic (paragraph, word, char) comparison of start vs end. */
    fun compareStartToEnd(): Int {
        if (startParagraph != endParagraph) return startParagraph.compareTo(endParagraph)
        if (startWord != endWord) return startWord.compareTo(endWord)
        return startChar.compareTo(endChar)
    }

    companion object {
        /** A point span: one word at one position (a reader's tap, not a selection). */
        fun point(paragraphIdx: Int, wordIdx: Int, charIdx: Int): BookmarkSpan =
            BookmarkSpan(paragraphIdx, wordIdx, charIdx, paragraphIdx, wordIdx, charIdx)

        /** A whole-sentence span: paragraph p, words 0..wordCount (char 0). */
        fun sentence(paragraphIdx: Int, wordCount: Int): BookmarkSpan =
            BookmarkSpan(paragraphIdx, 0, 0, paragraphIdx, wordCount, 0)
    }
}

/** One bookmark. [uid] never changes; [versionUid] changes on every modification. */
data class Bookmark(
    val uid: String,
    val versionUid: String,
    val bookId: String,
    val span: BookmarkSpan,
    val startOrder: Int,
    val endOrder: Int,
    val originalText: String,
    val currentText: String,
    val label: String,
    val isVisible: Boolean,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

/** SQL store for span-anchored bookmarks (user_state.db — user state, not book content). */
class BookmarkStore(private val sql: SqlExecutor) {

    fun create(
        bookId: String,
        span: BookmarkSpan,
        startOrder: Int,
        endOrder: Int,
        originalText: String,
        label: String = ""
    ): Bookmark {
        require(startOrder <= endOrder) { "startOrder must not exceed endOrder" }
        val now = System.currentTimeMillis()
        val bookmark = Bookmark(
            uid = UUID.randomUUID().toString(),
            versionUid = UUID.randomUUID().toString(),
            bookId = bookId,
            span = span,
            startOrder = startOrder,
            endOrder = endOrder,
            originalText = originalText,
            currentText = originalText,
            label = label,
            isVisible = true,
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )
        insert(bookmark)
        return bookmark
    }

    fun bookmark(uid: String): Bookmark? {
        val rows = sql.query("SELECT * FROM user_bookmarks WHERE uid = ?", listOf(uid))
        return rows.firstOrNull()?.let { fromRow(it) }
    }

    /** All bookmarks for a book, newest first; hidden ones excluded unless asked for. */
    fun bookmarksForBook(bookId: String, includeHidden: Boolean = false): List<Bookmark> {
        val where = if (includeHidden) "" else " AND is_visible = 1"
        val rows = sql.query(
            "SELECT * FROM user_bookmarks WHERE book_id = ?$where ORDER BY created_at_epoch_ms DESC, uid ASC",
            listOf(bookId)
        )
        return rows.map { fromRow(it) }
    }

    /**
     * Bookmarks visible at [cursorOrder] (spoiler gate in SQL): only
     * bookmarks whose span *starts* at or before the reader's position,
     * and only visible ones. A bookmark anchored ahead is hidden entirely.
     */
    fun visibleBookmarks(bookId: String, cursorOrder: Int): List<Bookmark> {
        val rows = sql.query(
            """
            SELECT * FROM user_bookmarks
            WHERE book_id = ? AND is_visible = 1 AND start_order <= ?
            ORDER BY start_order ASC, uid ASC
            """.trimIndent(),
            listOf(bookId, cursorOrder)
        )
        return rows.map { fromRow(it) }
    }

    /** Current versionUid for a bookmark (the Q&A invalidation key), or null when unknown. */
    fun versionUidFor(uid: String): String? {
        val rows = sql.query("SELECT version_uid AS v FROM user_bookmarks WHERE uid = ?", listOf(uid))
        return rows.firstOrNull()?.stringOrNull("v")
    }

    /**
     * Cache key for a spoiler-gated Q&A answer that cited this bookmark:
     * book + version. Any edit regenerates the versionUid, so a cached
     * answer keyed by the old value is stale by construction.
     */
    fun answerKey(bookId: String, bookmarkUid: String): String? =
        versionUidFor(bookmarkUid)?.let { "$bookId:$it" }

    /** True when [cachedVersionUid] no longer matches the bookmark's current version. */
    fun isAnswerStale(bookmarkUid: String, cachedVersionUid: String): Boolean =
        versionUidFor(bookmarkUid) != cachedVersionUid

    /** Edits the bookmark text (e.g. reflow re-extracted it); regenerates versionUid. */
    fun updateText(uid: String, newText: String): Bookmark? =
        mutate(uid) { it.copy(currentText = newText) }

    /** Edits the label; regenerates versionUid. */
    fun updateLabel(uid: String, newLabel: String): Bookmark? =
        mutate(uid) { it.copy(label = newLabel) }

    /** Moves the span (reflow / re-import re-anchored it); regenerates versionUid. */
    fun moveSpan(uid: String, newSpan: BookmarkSpan, newStartOrder: Int, newEndOrder: Int): Bookmark? {
        require(newStartOrder <= newEndOrder) { "startOrder must not exceed endOrder" }
        return mutate(uid) { it.copy(span = newSpan, startOrder = newStartOrder, endOrder = newEndOrder) }
    }

    /** Hides the bookmark (FBReader IsVisible=false). Regenerates versionUid. */
    fun hide(uid: String): Bookmark? = mutate(uid) { it.copy(isVisible = false) }

    /** Restores a hidden bookmark. Regenerates versionUid. */
    fun show(uid: String): Bookmark? = mutate(uid) { it.copy(isVisible = true) }

    /**
     * Deletes the bookmark and records a tombstone (FBReader
     * DeletedBookmarkIds shape) so a later sync/import can tell "deleted
     * on purpose" from "never existed". Returns false when unknown.
     */
    fun delete(uid: String): Boolean {
        val existing = bookmark(uid) ?: return false
        sql.inTransaction {
            sql.execute("DELETE FROM user_bookmarks WHERE uid = ?", listOf(uid))
            sql.execute(
                """
                INSERT INTO deleted_bookmark_ids (uid, book_id, deleted_at_epoch_ms)
                VALUES (?, ?, ?)
                ON CONFLICT(uid) DO UPDATE SET deleted_at_epoch_ms = excluded.deleted_at_epoch_ms
                """.trimIndent(),
                listOf(uid, existing.bookId, System.currentTimeMillis())
            )
        }
        return true
    }

    fun isDeleted(uid: String): Boolean =
        sql.query("SELECT 1 AS one FROM deleted_bookmark_ids WHERE uid = ? LIMIT 1", listOf(uid)).isNotEmpty()

    fun deletedBookmarkIds(bookId: String? = null): Set<String> {
        val rows = if (bookId == null) {
            sql.query("SELECT uid FROM deleted_bookmark_ids")
        } else {
            sql.query("SELECT uid FROM deleted_bookmark_ids WHERE book_id = ?", listOf(bookId))
        }
        return rows.mapNotNull { it.stringOrNull("uid") }.toSet()
    }

    private fun mutate(uid: String, change: (Bookmark) -> Bookmark): Bookmark? {
        val existing = bookmark(uid) ?: return null
        val updated = change(existing).copy(
            versionUid = UUID.randomUUID().toString(),
            updatedAtEpochMs = System.currentTimeMillis()
        )
        sql.execute(
            """
            UPDATE user_bookmarks SET
                version_uid = ?, span_start_paragraph = ?, span_start_word = ?, span_start_char = ?,
                span_end_paragraph = ?, span_end_word = ?, span_end_char = ?,
                start_order = ?, end_order = ?, original_text = ?, current_text = ?,
                label = ?, is_visible = ?, updated_at_epoch_ms = ?
            WHERE uid = ?
            """.trimIndent(),
            listOf(
                updated.versionUid,
                updated.span.startParagraph, updated.span.startWord, updated.span.startChar,
                updated.span.endParagraph, updated.span.endWord, updated.span.endChar,
                updated.startOrder, updated.endOrder, updated.originalText, updated.currentText,
                updated.label, if (updated.isVisible) 1 else 0, updated.updatedAtEpochMs,
                uid
            )
        )
        return updated
    }

    private fun insert(bookmark: Bookmark) {
        sql.execute(
            """
            INSERT INTO user_bookmarks
                (uid, version_uid, book_id,
                 span_start_paragraph, span_start_word, span_start_char,
                 span_end_paragraph, span_end_word, span_end_char,
                 start_order, end_order, original_text, current_text, label,
                 is_visible, created_at_epoch_ms, updated_at_epoch_ms)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            listOf(
                bookmark.uid, bookmark.versionUid, bookmark.bookId,
                bookmark.span.startParagraph, bookmark.span.startWord, bookmark.span.startChar,
                bookmark.span.endParagraph, bookmark.span.endWord, bookmark.span.endChar,
                bookmark.startOrder, bookmark.endOrder, bookmark.originalText, bookmark.currentText,
                bookmark.label, if (bookmark.isVisible) 1 else 0,
                bookmark.createdAtEpochMs, bookmark.updatedAtEpochMs
            )
        )
    }

    private fun fromRow(row: Map<String, Any?>): Bookmark = Bookmark(
        uid = row.stringAt("uid"),
        versionUid = row.stringAt("version_uid"),
        bookId = row.stringAt("book_id"),
        span = BookmarkSpan(
            startParagraph = row.intAt("span_start_paragraph"),
            startWord = row.intAt("span_start_word"),
            startChar = row.intAt("span_start_char"),
            endParagraph = row.intAt("span_end_paragraph"),
            endWord = row.intAt("span_end_word"),
            endChar = row.intAt("span_end_char")
        ),
        startOrder = row.intAt("start_order"),
        endOrder = row.intAt("end_order"),
        originalText = row.stringAt("original_text"),
        currentText = row.stringAt("current_text"),
        label = row.stringAt("label"),
        isVisible = row.intAt("is_visible") != 0,
        createdAtEpochMs = row.longAt("created_at_epoch_ms"),
        updatedAtEpochMs = row.longAt("updated_at_epoch_ms")
    )
}
