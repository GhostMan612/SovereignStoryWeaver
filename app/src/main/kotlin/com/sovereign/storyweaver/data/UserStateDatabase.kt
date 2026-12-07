package com.sovereign.storyweaver.data

import com.sovereign.storyweaver.domain.ReadingProgress

/**
 * Mutable user store (user_state.db) per WO-001 §1. Keyed by SHA-256 book_id
 * so re-importing a book never wipes progress (separate DB, allowBackup=false
 * at the application level in AndroidManifest.xml).
 *
 * All functions are blocking; callers must dispatch on Dispatchers.IO.
 */
class UserStateDatabase(
    private val sql: SqlExecutor,
    private val schemaStatements: List<String>
) {
    fun ensureSchema() {
        schemaStatements.forEach { sql.execute(it) }
    }

    /** Per-book reader settings (copy-A A4): Mihon viewerFlags/chapterFlags in user_state.db. */
    val readerSettingsStore: ReaderSettingsStore by lazy { SqlReaderSettingsStore(sql) }

    fun readingProgress(bookId: String): ReadingProgress? {
        val rows = sql.query(
            """
            SELECT current_global_order, current_sentence_id, playback_offset_ms
            FROM reading_progress WHERE book_id = ?
            """.trimIndent(),
            listOf(bookId)
        )
        if (rows.isEmpty()) return null
        val row = rows.first()
        return ReadingProgress(
            bookId = bookId,
            currentGlobalOrder = row.intAt("current_global_order"),
            currentSentenceId = row.stringAt("current_sentence_id"),
            playbackOffsetMs = row.longAt("playback_offset_ms")
        )
    }

    /** WO-002 §1.4: key/value prefs (room preset, Minimal Mode) in audio_preferences. */
    fun preference(key: String): String? {
        val rows = sql.query(
            "SELECT pref_value AS v FROM audio_preferences WHERE pref_key = ?",
            listOf(key)
        )
        return rows.firstOrNull()?.stringOrNull("v")
    }

    fun setPreference(key: String, value: String) {
        sql.execute(
            """
            INSERT INTO audio_preferences (pref_key, pref_value) VALUES (?, ?)
            ON CONFLICT(pref_key) DO UPDATE SET pref_value = excluded.pref_value
            """.trimIndent(),
            listOf(key, value)
        )
    }

    /** WO-003 library: progress for every book (merged into LibraryBook rows by callers). */
    fun allProgress(): List<ReadingProgress> =
        sql.query(
            """
            SELECT book_id, current_global_order, current_sentence_id, playback_offset_ms
            FROM reading_progress
            """.trimIndent()
        ).map { row ->
            ReadingProgress(
                bookId = row.stringAt("book_id"),
                currentGlobalOrder = row.intAt("current_global_order"),
                currentSentenceId = row.stringAt("current_sentence_id"),
                playbackOffsetMs = row.longAt("playback_offset_ms")
            )
        }

    fun saveProgress(progress: ReadingProgress) {
        sql.execute(
            """
            INSERT INTO reading_progress
                (book_id, current_global_order, current_sentence_id, playback_offset_ms, updated_at_epoch_ms)
            VALUES (?, ?, ?, ?, ?)
            ON CONFLICT(book_id) DO UPDATE SET
                current_global_order = excluded.current_global_order,
                current_sentence_id = excluded.current_sentence_id,
                playback_offset_ms = excluded.playback_offset_ms,
                updated_at_epoch_ms = excluded.updated_at_epoch_ms
            """.trimIndent(),
            listOf(
                progress.bookId,
                progress.currentGlobalOrder,
                progress.currentSentenceId,
                progress.playbackOffsetMs,
                System.currentTimeMillis()
            )
        )
    }
}
