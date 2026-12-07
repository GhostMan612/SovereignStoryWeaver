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
        migrateReadingProgressColumns()
    }

    /**
     * Copy-C C3: additive migration for pre-existing user_state.db files.
     * ensureSchema's CREATE TABLE IF NOT EXISTS is a no-op for an existing
     * table, so the word-cursor columns are added here when missing
     * (defaults 0 = sentence start / unknown progress). Fresh installs get
     * the columns from schema/user_state_v1.sql directly. Uses the
     * table-valued pragma form (a plain SELECT) so it works on both the
     * JVM sqlite-jdbc executor and the AndroidX bundled driver.
     */
    private fun migrateReadingProgressColumns() {
        val existing = sql.query("SELECT name FROM pragma_table_info('reading_progress')")
            .mapNotNull { it["name"] as? String }.toSet()
        val missing = listOf(
            "paragraph_idx" to "INTEGER NOT NULL DEFAULT 0",
            "word_idx" to "INTEGER NOT NULL DEFAULT 0",
            "char_idx" to "INTEGER NOT NULL DEFAULT 0",
            "progress_numerator" to "INTEGER NOT NULL DEFAULT 0",
            "progress_denominator" to "INTEGER NOT NULL DEFAULT 0"
        ).filter { (name, _) -> name !in existing }
        missing.forEach { (name, ddl) ->
            sql.execute("ALTER TABLE reading_progress ADD COLUMN $name $ddl")
        }
    }

    /** Per-book reader settings (copy-A A4): Mihon viewerFlags/chapterFlags in user_state.db. */
    val readerSettingsStore: ReaderSettingsStore by lazy { SqlReaderSettingsStore(sql) }

    fun readingProgress(bookId: String): ReadingProgress? {
        val rows = sql.query(
            """
            SELECT current_global_order, current_sentence_id, playback_offset_ms,
                   paragraph_idx, word_idx, char_idx, progress_numerator, progress_denominator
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
            playbackOffsetMs = row.longAt("playback_offset_ms"),
            paragraphIdx = row.intAt("paragraph_idx"),
            wordIdx = row.intAt("word_idx"),
            charIdx = row.intAt("char_idx"),
            progressNumerator = row.intAt("progress_numerator"),
            progressDenominator = row.intAt("progress_denominator")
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
            SELECT book_id, current_global_order, current_sentence_id, playback_offset_ms,
                   paragraph_idx, word_idx, char_idx, progress_numerator, progress_denominator
            FROM reading_progress
            """.trimIndent()
        ).map { row ->
            ReadingProgress(
                bookId = row.stringAt("book_id"),
                currentGlobalOrder = row.intAt("current_global_order"),
                currentSentenceId = row.stringAt("current_sentence_id"),
                playbackOffsetMs = row.longAt("playback_offset_ms"),
                paragraphIdx = row.intAt("paragraph_idx"),
                wordIdx = row.intAt("word_idx"),
                charIdx = row.intAt("char_idx"),
                progressNumerator = row.intAt("progress_numerator"),
                progressDenominator = row.intAt("progress_denominator")
            )
        }

    fun saveProgress(progress: ReadingProgress) {
        sql.execute(
            """
            INSERT INTO reading_progress
                (book_id, current_global_order, current_sentence_id, playback_offset_ms,
                 paragraph_idx, word_idx, char_idx, progress_numerator, progress_denominator,
                 updated_at_epoch_ms)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(book_id) DO UPDATE SET
                current_global_order = excluded.current_global_order,
                current_sentence_id = excluded.current_sentence_id,
                playback_offset_ms = excluded.playback_offset_ms,
                paragraph_idx = excluded.paragraph_idx,
                word_idx = excluded.word_idx,
                char_idx = excluded.char_idx,
                progress_numerator = excluded.progress_numerator,
                progress_denominator = excluded.progress_denominator,
                updated_at_epoch_ms = excluded.updated_at_epoch_ms
            """.trimIndent(),
            listOf(
                progress.bookId,
                progress.currentGlobalOrder,
                progress.currentSentenceId,
                progress.playbackOffsetMs,
                progress.paragraphIdx,
                progress.wordIdx,
                progress.charIdx,
                progress.progressNumerator,
                progress.progressDenominator,
                System.currentTimeMillis()
            )
        )
    }
}
