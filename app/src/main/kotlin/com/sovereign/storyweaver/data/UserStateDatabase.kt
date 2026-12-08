package com.sovereign.storyweaver.data

import com.sovereign.storyweaver.domain.ReadingProgress
import java.util.UUID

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
        // Copy-C C4 ordering: the migration MUST run before the schema
        // statements. The new idx_bookmarks_book index references the new
        // start_order column, so on a pre-C4 device DB the CREATE INDEX in
        // the schema file would fail ("no such column") if the statements
        // ran first. The migration adds the columns (and the index) itself.
        migrateBookmarkSpans()
        schemaStatements.forEach { sql.execute(it) }
        migrateReadingProgressColumns()
    }

    /**
     * Copy-C C4: migration for pre-existing user_state.db files.
     * ensureSchema's CREATE TABLE IF NOT EXISTS is a no-op for an existing
     * table, so a pre-C4 `user_bookmarks` (old shape: bookmark_id,
     * book_id, global_order, label, created_at) is rebuilt here into the
     * new span shape: new columns are added, pre-C4 rows are backfilled
     * (fresh stable + version UUIDs; span start/end anchored at the row's
     * old global_order as a point span with paragraph/word/char 0 — the
     * old shape kept no span; empty text), then the table is rebuilt
     * without the old global_order column. The rebuild is required: a
     * plain ADD COLUMN cannot remove a column, and leaving global_order
     * NOT NULL with no default would break every later INSERT from
     * [BookmarkStore]. The rebuild runs in one transaction and preserves
     * bookmark_id, book_id, label and created_at. Fresh installs skip
     * this entirely (no table yet) and get the new shape from
     * schema/user_state_v1.sql directly. Runs before the schema
     * statements so the new index (on start_order) is created after its
     * column exists.
     */
    private fun migrateBookmarkSpans() {
        val tableExists = sql.query(
            "SELECT 1 AS one FROM sqlite_master WHERE type = 'table' AND name = 'user_bookmarks' LIMIT 1"
        ).isNotEmpty()
        if (!tableExists) return
        val existing = sql.query("SELECT name FROM pragma_table_info('user_bookmarks')")
            .mapNotNull { it["name"] as? String }.toSet()
        if ("global_order" in existing) {
            val missing = listOf(
                "uid" to "TEXT NOT NULL DEFAULT ''",
                "version_uid" to "TEXT NOT NULL DEFAULT ''",
                "span_start_paragraph" to "INTEGER NOT NULL DEFAULT 0",
                "span_start_word" to "INTEGER NOT NULL DEFAULT 0",
                "span_start_char" to "INTEGER NOT NULL DEFAULT 0",
                "span_end_paragraph" to "INTEGER NOT NULL DEFAULT 0",
                "span_end_word" to "INTEGER NOT NULL DEFAULT 0",
                "span_end_char" to "INTEGER NOT NULL DEFAULT 0",
                "start_order" to "INTEGER NOT NULL DEFAULT 0",
                "end_order" to "INTEGER NOT NULL DEFAULT 0",
                "original_text" to "TEXT NOT NULL DEFAULT ''",
                "current_text" to "TEXT NOT NULL DEFAULT ''",
                "is_visible" to "INTEGER NOT NULL DEFAULT 1",
                "updated_at_epoch_ms" to "INTEGER NOT NULL DEFAULT 0"
            ).filter { (name, _) -> name !in existing }
            missing.forEach { (name, ddl) ->
                sql.execute("ALTER TABLE user_bookmarks ADD COLUMN $name $ddl")
            }
            val legacyRows = sql.query("SELECT bookmark_id, global_order FROM user_bookmarks WHERE uid = ''")
            legacyRows.forEach { row ->
                val id = row.longAt("bookmark_id")
                val order = row.intAt("global_order")
                sql.execute(
                    """
                    UPDATE user_bookmarks SET
                        uid = ?, version_uid = ?, start_order = ?, end_order = ?,
                        updated_at_epoch_ms = ?
                    WHERE bookmark_id = ?
                    """.trimIndent(),
                    listOf(
                        UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                        order, order, System.currentTimeMillis(), id
                    )
                )
            }
            sql.inTransaction {
                sql.execute(
                    """
                    CREATE TABLE user_bookmarks_new (
                        bookmark_id INTEGER PRIMARY KEY AUTOINCREMENT,
                        uid TEXT NOT NULL DEFAULT '',
                        version_uid TEXT NOT NULL DEFAULT '',
                        book_id TEXT NOT NULL,
                        span_start_paragraph INTEGER NOT NULL DEFAULT 0,
                        span_start_word INTEGER NOT NULL DEFAULT 0,
                        span_start_char INTEGER NOT NULL DEFAULT 0,
                        span_end_paragraph INTEGER NOT NULL DEFAULT 0,
                        span_end_word INTEGER NOT NULL DEFAULT 0,
                        span_end_char INTEGER NOT NULL DEFAULT 0,
                        start_order INTEGER NOT NULL DEFAULT 0,
                        end_order INTEGER NOT NULL DEFAULT 0,
                        original_text TEXT NOT NULL DEFAULT '',
                        current_text TEXT NOT NULL DEFAULT '',
                        label TEXT NOT NULL DEFAULT '',
                        is_visible INTEGER NOT NULL DEFAULT 1,
                        created_at_epoch_ms INTEGER NOT NULL,
                        updated_at_epoch_ms INTEGER NOT NULL DEFAULT 0,
                        UNIQUE(uid)
                    ) STRICT
                    """.trimIndent()
                )
                sql.execute(
                    """
                    INSERT INTO user_bookmarks_new
                        (bookmark_id, uid, version_uid, book_id,
                         span_start_paragraph, span_start_word, span_start_char,
                         span_end_paragraph, span_end_word, span_end_char,
                         start_order, end_order, original_text, current_text, label,
                         is_visible, created_at_epoch_ms, updated_at_epoch_ms)
                    SELECT bookmark_id, uid, version_uid, book_id,
                        span_start_paragraph, span_start_word, span_start_char,
                        span_end_paragraph, span_end_word, span_end_char,
                        start_order, end_order, original_text, current_text, label,
                        is_visible, created_at_epoch_ms, updated_at_epoch_ms
                    FROM user_bookmarks
                    """.trimIndent()
                )
                sql.execute("DROP TABLE user_bookmarks")
                sql.execute("ALTER TABLE user_bookmarks_new RENAME TO user_bookmarks")
            }
        }
        // The new index references start_order, so it can only be created
        // after the column exists. Fresh installs get it from the schema
        // statements that run right after this migration.
        sql.execute("CREATE INDEX IF NOT EXISTS idx_bookmarks_book ON user_bookmarks(book_id, start_order)")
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
    /**
     * M-09: dedicated trial/entitlement state (singleton row, trial_id = 1).
     * Null fields mean "never set". [trialState] runs the one-time migration
     * from the legacy KV rows on first read; after that the table is the
     * only source of trial truth and the provider never touches the KV keys.
     */
    fun trialState(): TrialState? {
        val rows = sql.query(
            """
            SELECT trial_started_at_ms, tier, premium_until_ms, grace_until_ms,
                   server_snapshot_at_ms, server_trial_days_remaining
            FROM trial_state WHERE trial_id = 1
            """.trimIndent(),
            emptyList()
        )
        if (rows.isNotEmpty()) {
            val row = rows.first()
            return TrialState(
                trialStartedAtMs = (row["trial_started_at_ms"] as? Number)?.toLong(),
                tier = row.stringOrNull("tier"),
                premiumUntilMs = (row["premium_until_ms"] as? Number)?.toLong(),
                graceUntilMs = (row["grace_until_ms"] as? Number)?.toLong(),
                serverSnapshotAtMs = (row["server_snapshot_at_ms"] as? Number)?.toLong(),
                serverTrialDaysRemaining = (row["server_trial_days_remaining"] as? Number)?.toInt()
            )
        }
        return migrateLegacyTrialState()
    }

    fun saveTrialState(state: TrialState) {
        sql.execute(
            """
            INSERT INTO trial_state
                (trial_id, trial_started_at_ms, tier, premium_until_ms, grace_until_ms,
                 server_snapshot_at_ms, server_trial_days_remaining)
            VALUES (1, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(trial_id) DO UPDATE SET
                trial_started_at_ms = excluded.trial_started_at_ms,
                tier = excluded.tier,
                premium_until_ms = excluded.premium_until_ms,
                grace_until_ms = excluded.grace_until_ms,
                server_snapshot_at_ms = excluded.server_snapshot_at_ms,
                server_trial_days_remaining = excluded.server_trial_days_remaining
            """.trimIndent(),
            listOf(
                state.trialStartedAtMs, state.tier, state.premiumUntilMs, state.graceUntilMs,
                state.serverSnapshotAtMs, state.serverTrialDaysRemaining
            )
        )
    }

    /**
     * M-09 one-time migration: pre-M-09 builds stored trial state as KV rows
     * in audio_preferences. If any are present, copy them into trial_state
     * and delete the KV rows. Runs at most once per install (the row then
     * exists). Key names must match [com.sovereign.storyweaver.network.ProxyEntitlementProvider]
     * KEY_* constants, which tests use to seed legacy rows.
     */
    private fun migrateLegacyTrialState(): TrialState? {
        val tier = preference(LEGACY_KEY_TIER)
        val started = preference(LEGACY_KEY_TRIAL_STARTED_AT)?.toLongOrNull()
        val premiumUntil = preference(LEGACY_KEY_PREMIUM_UNTIL_MS)?.toLongOrNull()
        val graceUntil = preference(LEGACY_KEY_GRACE_UNTIL_MS)?.toLongOrNull()
        if (tier == null && started == null && premiumUntil == null && graceUntil == null) return null
        val state = TrialState(started, tier, premiumUntil, graceUntil, null, null)
        saveTrialState(state)
        listOf(
            LEGACY_KEY_TIER, LEGACY_KEY_TRIAL_STARTED_AT,
            LEGACY_KEY_PREMIUM_UNTIL_MS, LEGACY_KEY_GRACE_UNTIL_MS
        ).forEach { key ->
            sql.execute("DELETE FROM audio_preferences WHERE pref_key = ?", listOf(key))
        }
        return state
    }

    companion object {
        /** Pre-M-09 KV keys (see [migrateLegacyTrialState]). */
        private const val LEGACY_KEY_TIER = "entitlement_tier"
        private const val LEGACY_KEY_TRIAL_STARTED_AT = "trial_started_at_ms"
        private const val LEGACY_KEY_PREMIUM_UNTIL_MS = "premium_until_ms"
        private const val LEGACY_KEY_GRACE_UNTIL_MS = "grace_until_ms"
    }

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

    /**
     * m-03: user-configured per-character voice overrides for [bookId]
     * (character_key -> voice_profile_id). Empty when the user set none;
     * resolution falls back to the narrator (see `CastVoices`).
     */
    fun castOverrides(bookId: String): Map<String, String> =
        sql.query(
            "SELECT character_key, voice_profile_id FROM book_cast_overrides WHERE book_id = ?",
            listOf(bookId)
        ).associate { row -> row.stringAt("character_key") to row.stringAt("voice_profile_id") }

    fun setCastOverride(bookId: String, characterKey: String, voiceProfileId: String) {
        sql.execute(
            """
            INSERT INTO book_cast_overrides (book_id, character_key, voice_profile_id)
            VALUES (?, ?, ?)
            ON CONFLICT(book_id, character_key) DO UPDATE SET voice_profile_id = excluded.voice_profile_id
            """.trimIndent(),
            listOf(bookId, characterKey, voiceProfileId)
        )
    }

    fun clearCastOverride(bookId: String, characterKey: String) {
        sql.execute(
            "DELETE FROM book_cast_overrides WHERE book_id = ? AND character_key = ?",
            listOf(bookId, characterKey)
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

/**
 * M-09: one row of the trial_state table (singleton, trial_id = 1).
 * Null fields mean "never set" — e.g. a legacy install that never fetched
 * an entitlement, or a tier with no offline deadline.
 */
data class TrialState(
    val trialStartedAtMs: Long?,
    val tier: String?,
    val premiumUntilMs: Long?,
    val graceUntilMs: Long?,
    val serverSnapshotAtMs: Long?,
    val serverTrialDaysRemaining: Int?
)
