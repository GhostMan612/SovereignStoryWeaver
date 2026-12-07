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

CREATE TABLE IF NOT EXISTS user_bookmarks (
    bookmark_id INTEGER PRIMARY KEY AUTOINCREMENT,
    book_id TEXT NOT NULL,
    global_order INTEGER NOT NULL,
    label TEXT NOT NULL DEFAULT '',
    created_at_epoch_ms INTEGER NOT NULL
) STRICT;

CREATE INDEX IF NOT EXISTS idx_bookmarks_book ON user_bookmarks(book_id, global_order);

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
