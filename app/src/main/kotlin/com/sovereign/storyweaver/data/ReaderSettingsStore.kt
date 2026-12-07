/*
 * Copyright 2026 GhostMan612 (SovereignStoryWeaver)
 *
 * Per-book reader settings store (copy-A A4). The flag shape is Mihon's
 * (viewerFlags / chapterFlags Long bitmasks — see ReaderFlags.kt;
 * SetMangaViewerFlags.kt in Mihon is the write side); the store itself is
 * StoryWeaver-new: per-book rows in user_state.db (user state, never the
 * content DB), with an in-memory implementation for tests and for
 * callers that don't need persistence. All functions are blocking;
 * callers must dispatch on Dispatchers.IO, like the other databases.
 */

package com.sovereign.storyweaver.data

/** Per-book viewer + chapter flags, keyed by SHA-256 book_id. */
interface ReaderSettingsStore {
    fun getViewerFlags(bookId: String): Long
    fun setViewerFlags(bookId: String, flags: Long)
    fun getChapterFlags(bookId: String): Long
    fun setChapterFlags(bookId: String, flags: Long)

    fun getReadingMode(bookId: String): ReadingMode =
        ReaderFlags.readingModeOf(getViewerFlags(bookId))

    fun setReadingMode(bookId: String, mode: ReadingMode) {
        setViewerFlags(bookId, ReaderFlags.withReadingMode(getViewerFlags(bookId), mode))
    }

    fun getOrientation(bookId: String): ReaderOrientation =
        ReaderFlags.orientationOf(getViewerFlags(bookId))

    fun setOrientation(bookId: String, orientation: ReaderOrientation) {
        setViewerFlags(bookId, ReaderFlags.withOrientation(getViewerFlags(bookId), orientation))
    }

    fun clear(bookId: String)
}

/** Non-persistent store (tests, previews). */
class InMemoryReaderSettingsStore : ReaderSettingsStore {
    private val viewerFlags = mutableMapOf<String, Long>()
    private val chapterFlags = mutableMapOf<String, Long>()

    override fun getViewerFlags(bookId: String): Long = viewerFlags[bookId] ?: 0L
    override fun setViewerFlags(bookId: String, flags: Long) {
        viewerFlags[bookId] = flags
    }

    override fun getChapterFlags(bookId: String): Long = chapterFlags[bookId] ?: 0L
    override fun setChapterFlags(bookId: String, flags: Long) {
        chapterFlags[bookId] = flags
    }

    override fun clear(bookId: String) {
        viewerFlags.remove(bookId)
        chapterFlags.remove(bookId)
    }
}

/** user_state.db-backed store (table reader_settings). */
class SqlReaderSettingsStore(private val sql: SqlExecutor) : ReaderSettingsStore {
    override fun getViewerFlags(bookId: String): Long =
        flagColumn(bookId, "viewer_flags")

    override fun setViewerFlags(bookId: String, flags: Long) =
        upsert(bookId, viewerFlags = flags, chapterFlags = null)

    override fun getChapterFlags(bookId: String): Long =
        flagColumn(bookId, "chapter_flags")

    override fun setChapterFlags(bookId: String, flags: Long) =
        upsert(bookId, viewerFlags = null, chapterFlags = flags)

    override fun clear(bookId: String) {
        sql.execute("DELETE FROM reader_settings WHERE book_id = ?", listOf(bookId))
    }

    private fun flagColumn(bookId: String, column: String): Long {
        val rows = sql.query(
            "SELECT $column AS v FROM reader_settings WHERE book_id = ?",
            listOf(bookId),
        )
        return rows.firstOrNull()?.longAt("v") ?: 0L
    }

    private fun upsert(bookId: String, viewerFlags: Long?, chapterFlags: Long?) {
        val currentViewer = getViewerFlags(bookId)
        val currentChapter = getChapterFlags(bookId)
        sql.execute(
            """
            INSERT INTO reader_settings (book_id, viewer_flags, chapter_flags)
            VALUES (?, ?, ?)
            ON CONFLICT(book_id) DO UPDATE SET
                viewer_flags = excluded.viewer_flags,
                chapter_flags = excluded.chapter_flags
            """.trimIndent(),
            listOf(bookId, viewerFlags ?: currentViewer, chapterFlags ?: currentChapter),
        )
    }
}
