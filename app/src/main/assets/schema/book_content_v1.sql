-- SovereignStoryWeaver: Immutable Book & Comic Content Database (book_content.db)
-- Keyed by SHA-256 book_id. Safe to drop and re-parse without risking user_state.db.

PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS books (
    book_id TEXT PRIMARY KEY,           -- SHA-256 hex of source file
    title TEXT NOT NULL,
    author TEXT NOT NULL DEFAULT 'Unknown',
    format TEXT NOT NULL CHECK (format IN ('EPUB','PDF_TEXT','PDF_COMIC','CBZ','CBR','TXT')),
    reading_direction TEXT NOT NULL DEFAULT 'LTR' CHECK (reading_direction IN ('LTR','RTL')),
    language_tag TEXT NOT NULL DEFAULT 'en',
    total_sentences INTEGER NOT NULL DEFAULT 0,
    total_pages INTEGER NOT NULL DEFAULT 0,
    source_uri TEXT NOT NULL,
    imported_at_epoch_ms INTEGER NOT NULL
) STRICT;

CREATE TABLE IF NOT EXISTS chapters (
    book_id TEXT NOT NULL,
    chapter_idx INTEGER NOT NULL,
    title TEXT NOT NULL,
    start_order INTEGER NOT NULL,
    end_order INTEGER NOT NULL,
    PRIMARY KEY (book_id, chapter_idx),
    FOREIGN KEY (book_id) REFERENCES books(book_id) ON DELETE CASCADE
) STRICT;

CREATE TABLE IF NOT EXISTS sentences (
    book_id TEXT NOT NULL,
    global_order INTEGER NOT NULL,      -- strictly monotonic 0..N per book (spoiler-gate anchor)
    chapter_idx INTEGER NOT NULL,
    paragraph_idx INTEGER NOT NULL,
    sentence_id TEXT NOT NULL,          -- e.g. "ch02:014:003"
    text TEXT NOT NULL,
    style_hint TEXT NOT NULL DEFAULT 'CALM',
    speaker_key TEXT NOT NULL DEFAULT 'narrator',
    page_idx INTEGER,                   -- populated for PDF/CBZ/CBR
    bbox_norm_json TEXT,                -- JSON [x,y,w,h] for comic/manga speech bubbles
    PRIMARY KEY (book_id, global_order),
    FOREIGN KEY (book_id) REFERENCES books(book_id) ON DELETE CASCADE
) STRICT;

CREATE INDEX IF NOT EXISTS idx_sentences_chapter ON sentences(book_id, chapter_idx, global_order);

CREATE TABLE IF NOT EXISTS comic_metadata (
    book_id TEXT PRIMARY KEY,           -- SHA-256 hex of source file
    series TEXT,                        -- ComicInfo Series (canonical title)
    number TEXT,                        -- ComicInfo Number, or recognized chapter number
    summary TEXT,                       -- ComicInfo Summary: SPOILER-BEARING, stored never rendered (see ComicInfo.kt)
    writer TEXT,                        -- ComicInfo Writer (-> books.author)
    artist TEXT,                        -- penciller/inker/colorist/letterer/coverArtist, joined
    genre TEXT,                         -- ComicInfo Genre + Tags, joined
    year INTEGER,
    month INTEGER,
    day INTEGER,
    publishing_status TEXT,             -- ComicInfo PublishingStatus(Tachiyomi)
    has_comic_info INTEGER NOT NULL DEFAULT 0,  -- 1 when a ComicInfo.xml was read, 0 when number-only
    FOREIGN KEY (book_id) REFERENCES books(book_id) ON DELETE CASCADE
) STRICT;

CREATE TABLE IF NOT EXISTS comic_panels (
    book_id TEXT NOT NULL,
    page_idx INTEGER NOT NULL,
    panel_order INTEGER NOT NULL,
    rect_norm_json TEXT NOT NULL,       -- JSON [x,y,w,h]
    has_dialogue INTEGER NOT NULL DEFAULT 1,
    scene_caption TEXT,
    PRIMARY KEY (book_id, page_idx, panel_order),
    FOREIGN KEY (book_id) REFERENCES books(book_id) ON DELETE CASCADE
) STRICT;

CREATE TABLE IF NOT EXISTS book_chunks (
    chunk_rowid INTEGER PRIMARY KEY AUTOINCREMENT,
    chunk_id TEXT NOT NULL UNIQUE,
    book_id TEXT NOT NULL,
    chapter_idx INTEGER NOT NULL,
    start_order INTEGER NOT NULL,
    end_order INTEGER NOT NULL,         -- HARD SPOILER BARRIER: query with end_order <= :cursor
    speaker_tags TEXT NOT NULL DEFAULT '',
    text TEXT NOT NULL,
    FOREIGN KEY (book_id) REFERENCES books(book_id) ON DELETE CASCADE
) STRICT;

CREATE INDEX IF NOT EXISTS idx_chunks_spoiler_gate ON book_chunks(book_id, end_order);

-- FTS5 external-content table synchronized with book_chunks
CREATE VIRTUAL TABLE IF NOT EXISTS chunks_fts USING fts5(
    text,
    speaker_tags,
    content='book_chunks',
    content_rowid='chunk_rowid',
    tokenize='unicode61 remove_diacritics 2'
);

CREATE TRIGGER IF NOT EXISTS trg_book_chunks_ai AFTER INSERT ON book_chunks BEGIN
    INSERT INTO chunks_fts(rowid, text, speaker_tags) VALUES (new.chunk_rowid, new.text, new.speaker_tags);
END;

CREATE TRIGGER IF NOT EXISTS trg_book_chunks_ad AFTER DELETE ON book_chunks BEGIN
    INSERT INTO chunks_fts(chunks_fts, rowid, text, speaker_tags) VALUES('delete', old.chunk_rowid, old.text, old.speaker_tags);
END;

-- m-06: AFTER UPDATE trigger (was INSERT/DELETE only). No UPDATE path exists
-- today, but any future code that UPDATEs book_chunks.text would otherwise
-- silently desync chunks_fts and the spoiler gate would search stale text.
CREATE TRIGGER IF NOT EXISTS trg_book_chunks_au AFTER UPDATE ON book_chunks BEGIN
    INSERT INTO chunks_fts(chunks_fts, rowid, text, speaker_tags) VALUES('delete', old.chunk_rowid, old.text, old.speaker_tags);
    INSERT INTO chunks_fts(rowid, text, speaker_tags) VALUES (new.chunk_rowid, new.text, new.speaker_tags);
END;

CREATE TABLE IF NOT EXISTS entity_facts (
    fact_id INTEGER PRIMARY KEY AUTOINCREMENT,
    book_id TEXT NOT NULL,
    entity_key TEXT NOT NULL,
    display_name TEXT NOT NULL,
    fact_text TEXT NOT NULL,
    source_order INTEGER NOT NULL,      -- HARD SPOILER BARRIER: source_order <= :cursor
    FOREIGN KEY (book_id) REFERENCES books(book_id) ON DELETE CASCADE
) STRICT;

CREATE INDEX IF NOT EXISTS idx_entity_facts_gate ON entity_facts(book_id, entity_key, source_order);

CREATE TABLE IF NOT EXISTS director_cues_cache (
    book_id TEXT NOT NULL,
    start_order INTEGER NOT NULL,
    end_order INTEGER NOT NULL,
    cue_json TEXT NOT NULL,
    created_at_epoch_ms INTEGER NOT NULL,
    PRIMARY KEY (book_id, start_order, end_order),
    FOREIGN KEY (book_id) REFERENCES books(book_id) ON DELETE CASCADE
) STRICT;

-- Copy-C C2: X-Ray entity index (structured metadata tables, NOT FTS5).
-- The mention index lives here, never as an unfiltered concordance in
-- chunks_fts. Every query carries the position predicate
-- (first_order or mention_order at or before the reader cursor).
-- NOTE: SqlScriptSplitter strips only full-line comments, so this block
-- uses no trailing inline comments and no quotes in comment text.
CREATE TABLE IF NOT EXISTS xray_entities (
    book_id TEXT NOT NULL,
    entity_key TEXT NOT NULL,
    display_name TEXT NOT NULL,
    kind TEXT NOT NULL,
    first_chapter INTEGER NOT NULL,
    first_order INTEGER NOT NULL,
    mention_count INTEGER NOT NULL DEFAULT 0,
    aliases_json TEXT NOT NULL DEFAULT '',
    PRIMARY KEY (book_id, entity_key),
    FOREIGN KEY (book_id) REFERENCES books(book_id) ON DELETE CASCADE
) STRICT;

CREATE TABLE IF NOT EXISTS xray_mentions (
    book_id TEXT NOT NULL,
    entity_key TEXT NOT NULL,
    chapter_idx INTEGER NOT NULL,
    mention_order INTEGER NOT NULL,
    excerpt TEXT NOT NULL,
    PRIMARY KEY (book_id, entity_key, mention_order),
    FOREIGN KEY (book_id) REFERENCES books(book_id) ON DELETE CASCADE
) STRICT;

CREATE INDEX IF NOT EXISTS idx_xray_mentions_gate ON xray_mentions(book_id, entity_key, mention_order);
-- Copy-C C1: detected speech bubbles per comic page (per-book sidecar).
-- Panels reuse comic_panels. Bubbles are their own table so OCR text stays
-- position-anchored (page_idx plus bubble_order) and is only ever surfaced
-- through the reached-bubble gate in ComicLayoutStore.bubbleTextsUpTo.
-- ocr_text is NULL until panel OCR runs. It is NEVER copied into chunks_fts.
-- NOTE: SqlScriptSplitter strips only full-line comments, so this block
-- uses no trailing inline comments and no quotes in comment text.
CREATE TABLE IF NOT EXISTS comic_bubbles (
    bubble_id INTEGER PRIMARY KEY AUTOINCREMENT,
    book_id TEXT NOT NULL,
    page_idx INTEGER NOT NULL,
    bubble_order INTEGER NOT NULL,
    rect_norm_json TEXT NOT NULL,
    ocr_text TEXT,
    source TEXT NOT NULL DEFAULT 'heuristic',
    UNIQUE (book_id, page_idx, bubble_order),
    FOREIGN KEY (book_id) REFERENCES books(book_id) ON DELETE CASCADE
) STRICT;

CREATE INDEX IF NOT EXISTS idx_comic_bubbles_page ON comic_bubbles(book_id, page_idx, bubble_order);

-- Copy-C C1 round 3: per-page bubble-index version stamp.
-- Play Books versions panelization per volume so a content or detector
-- change invalidates stale regions. StoryWeaver stamps per page because
-- indexing runs lazily per page. The pipeline re-indexes a page whose
-- stored version differs from the current builder version. A page with
-- no bubbles still gets a stamp, so indexed with none found is
-- distinguishable from never indexed.
-- NOTE: SqlScriptSplitter strips only full-line comments, so this block
-- uses no trailing inline comments and no quotes in comment text.
CREATE TABLE IF NOT EXISTS bubble_index_versions (
    book_id TEXT NOT NULL,
    page_idx INTEGER NOT NULL,
    detector_version TEXT NOT NULL,
    indexed_at_epoch_ms INTEGER NOT NULL,
    PRIMARY KEY (book_id, page_idx),
    FOREIGN KEY (book_id) REFERENCES books(book_id) ON DELETE CASCADE
) STRICT;
