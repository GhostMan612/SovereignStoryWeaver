-- SovereignStoryWeaver: Mutable User State Database (user_state.db)
-- Isolated from book_content.db so schema upgrades or re-parsing never risk user data.

PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS reading_progress (
    book_id TEXT PRIMARY KEY,
    current_global_order INTEGER NOT NULL DEFAULT 0,
    current_sentence_id TEXT NOT NULL DEFAULT 'ch00:000:000',
    playback_offset_ms INTEGER NOT NULL DEFAULT 0,
    reading_direction_override TEXT CHECK (reading_direction_override IN ('LTR','RTL')),
    paragraph_idx INTEGER NOT NULL DEFAULT 0,
    word_idx INTEGER NOT NULL DEFAULT 0,
    char_idx INTEGER NOT NULL DEFAULT 0,
    progress_numerator INTEGER NOT NULL DEFAULT 0,
    progress_denominator INTEGER NOT NULL DEFAULT 0,
    updated_at_epoch_ms INTEGER NOT NULL
) STRICT;

CREATE TABLE IF NOT EXISTS reader_settings (
    book_id TEXT PRIMARY KEY,           -- SHA-256 hex of source file
    viewer_flags INTEGER NOT NULL DEFAULT 0,   -- Mihon viewerFlags: reading mode (bits 0-2) + orientation (bits 3-5)
    chapter_flags INTEGER NOT NULL DEFAULT 0   -- Mihon chapterFlags: sort/filter/display masks
) STRICT;

-- Copy-C C4: span-anchored versioned bookmarks (FBReader Bookmark shape).
-- A bookmark is a paragraph/word/char span, not a page number, with a
-- stable uid, a version_uid regenerated on every modification, and an
-- is_visible flag. start_order/end_order are the sentence global_order
-- bounds, denormalized for the spoiler gate. The old global_order column
-- is gone for fresh installs (start_order replaces it); pre-C4 rows keep
-- it as dead weight and are backfilled by UserStateDatabase.
-- NOTE: SqlScriptSplitter strips only full-line comments, so this block
-- uses no trailing inline comments and no quotes in comment text.
CREATE TABLE IF NOT EXISTS user_bookmarks (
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
) STRICT;

CREATE INDEX IF NOT EXISTS idx_bookmarks_book ON user_bookmarks(book_id, start_order);

CREATE TABLE IF NOT EXISTS deleted_bookmark_ids (
    uid TEXT PRIMARY KEY,
    book_id TEXT NOT NULL,
    deleted_at_epoch_ms INTEGER NOT NULL
) STRICT;

CREATE TABLE IF NOT EXISTS user_notes (
    note_id INTEGER PRIMARY KEY AUTOINCREMENT,
    book_id TEXT NOT NULL,
    global_order INTEGER NOT NULL,
    body TEXT NOT NULL,
    updated_at_epoch_ms INTEGER NOT NULL
) STRICT;

CREATE TABLE IF NOT EXISTS book_cast_overrides (
    book_id TEXT NOT NULL,
    character_key TEXT NOT NULL,
    voice_profile_id TEXT NOT NULL,
    PRIMARY KEY (book_id, character_key)
) STRICT;

CREATE TABLE IF NOT EXISTS audio_preferences (
    pref_key TEXT PRIMARY KEY,
    pref_value TEXT NOT NULL
) STRICT;
-- Copy-C C2: per-book X-Ray spoiler preference (user state, not book content).
-- hide_unread defaults to 1. Turning it off requires the explicit per-book
-- confirm dialog, recorded as confirmed_opt_out equal to 1.
-- NOTE: SqlScriptSplitter strips only full-line comments, so this block
-- uses no trailing inline comments and no quotes in comment text.
CREATE TABLE IF NOT EXISTS xray_preferences (
    book_id TEXT PRIMARY KEY,
    hide_unread INTEGER NOT NULL DEFAULT 1,
    confirmed_opt_out INTEGER NOT NULL DEFAULT 0,
    updated_at_epoch_ms INTEGER NOT NULL
) STRICT;

-- M-09: dedicated trial/entitlement state (was two KV rows in
-- audio_preferences, and the trial clock never started offline).
-- Singleton row (trial_id = 1): one trial per install. The provider reads
-- and writes this table; legacy KV rows are migrated once on first read
-- (see UserStateDatabase.trialState) and deleted.
CREATE TABLE IF NOT EXISTS trial_state (
    trial_id INTEGER PRIMARY KEY CHECK (trial_id = 1),
    trial_started_at_ms INTEGER,
    tier TEXT,
    premium_until_ms INTEGER,
    grace_until_ms INTEGER,
    server_snapshot_at_ms INTEGER,
    server_trial_days_remaining INTEGER
) STRICT;
