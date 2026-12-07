# C3 — Format-plugin seam + weighted provider registry + word-cursor position

- **Source:** REA pass 1 report `~/workspace/storyweaver/rea-pass-1-2026-12-07.md`
  §2 (KOReader `documentregistry.lua`, AGPL-3.0), §5 (FBReader
  `FormatPlugin.java` / `PluginCollection.java` / `ZLTextView.java` /
  `Bookmark.java`, GPL-2.0-or-later), ranked #9 in §9.
- **Reuse verdict:** IDEAS-ONLY, clean-room. No KOReader/FBReader code was
  ported. Taken is the *shape* — a `FormatPlugin`-shaped interface, a
  weighted registry with a per-file override, and a paragraph/word/char
  cursor with a progress numerator/denominator.
- **StoryWeaver files:**
  - `app/src/main/kotlin/com/sovereign/storyweaver/data/BookFormat.kt`
    — `BookFormatDescriptor` (extensions / MIME types / default weight /
    text-capable) for the existing `domain.BookFormat` enum.
  - `app/src/main/kotlin/com/sovereign/storyweaver/data/DocumentRegistry.kt`
    — `BookSource` (zip / text), `BookMetainfo`, `BookModel`
    (Text/Comic), `FormatPlugin` (supportedType/readMetainfo/
    detectLanguageAndEncoding/readModel), `DocumentRegistry` (weighted
    registration + per-file override + extension sniffing), built-ins:
    EPUB/CBZ/TXT available, CBR/PDF registered but unavailable.
  - `app/src/main/kotlin/com/sovereign/storyweaver/data/ReaderPlugin.kt`
    — internal narration/OCR seam: `ReaderPlugin` (position-in/out +
    text-span-out via `PluginSpan`) + `ReaderPluginRegistry`. No concrete
    narration/OCR plugin ships here.
  - `app/src/main/kotlin/com/sovereign/storyweaver/data/EpubParser.kt`
    — `WordCursor` (paragraph/word/char) + `ReadingPosition` (cursor +
    progress numerator/denominator + global_order anchor) + conversions
    to/from `ReadingProgress`.
  - `app/src/main/kotlin/com/sovereign/storyweaver/domain/Models.kt`
    — `ReadingProgress` gains the cursor + progress fields as primitives
    (domain never imports data).
  - `app/src/main/kotlin/com/sovereign/storyweaver/data/UserStateDatabase.kt`
    — `reading_progress` reads/writes the cursor columns + an additive
    migration (`pragma_table_info` + ALTER TABLE ADD COLUMN) for
    pre-existing device DBs.
  - `schema/user_state_v1.sql` (+ assets copy) — the five new
    `reading_progress` columns (defaults 0).
  - `app/src/test/kotlin/com/sovereign/storyweaver/CopyCDocumentRegistryTest.kt`
    — 17 tests.
  - `app/src/test/kotlin/com/sovereign/storyweaver/JdbcSqlExecutor.kt`
    — test-harness fix only: `execute()` now uses
    `PreparedStatement.execute()` instead of `executeUpdate()`, which
    sqlite-jdbc rejects for ALTER TABLE ADD COLUMN ("Query returns
    results"). No caller or test asserts on the returned count; the
    Android executor already steps and returns 0.
- **Differentiator in one line:** one coordinate system (paragraph/word/
  char + progress) that narration, scrub and Q&A share, behind a registry
  where CBR and PDF are registrations, not rewrites.

## What was adapted and why

- KOReader's weights (CBR/CBZ/PDF 100, EPUB 50 for one engine) are
  re-ranked by the engine StoryWeaver actually has: EPUB/CBZ/CBR 100,
  PDF/TXT 50. A weight is only a default — a later registration can
  outbid it, and a per-file override beats any weight, as in KOReader.
- FBReader's `FormatPlugin` gains an `isAvailable` flag: CBR and PDF
  register without an engine and refuse loudly at `readModel` time
  instead of misreading a file. CBR's engine is a dependency decision
  (libarchive license check pending, REA §1); PDF's engine is out
  (MuPDF/PDFium are AGPL). No native code, no new dependency.
- FBReader's `detectLanguageAndEncoding` is present with a null default;
  no provider overrides it in v1 (EPUB `dc:language` extraction is a
  follow-up). `readMetainfo` for EPUB runs the full parse and projects
  it — `EpubParser` has no metadata-only path yet; import parses anyway.
- The word cursor lives in `EpubParser.kt` (where text positions are
  produced) as `WordCursor` + `ReadingPosition`; `ReadingProgress`
  carries the same fields as primitives. Comics carry no word cursor:
  their `ReadingPosition` sets `pageIdx` and leaves the cursor null.
  `(0, 0, 0)` doubles as "no cursor" — both mean "start of sentence",
  and legacy rows read as 0s.
- The narration/OCR seam takes only a `ReadingPosition` and returns only
  a span at or before it: plugins never see the book, the FTS5 index, or
  text past the position. Concrete GGUF narration (WO-005 split) and
  panel OCR (WO-007) plugins implement it later.
- `SafBookImporter`'s dispatch is NOT rewired here: it is
  Android-dependent and its content sniffing stays the importer of
  record. `DocumentRegistry.resolve` is the seam the follow-up wiring
  will call.

## Deliberately NOT copied / NOT built

- KOReader's Lua/C registry code, FBReader's Java plugin code and AIDL
  service (GPL/AGPL — shapes only).
- Any RAR/PDF engine (CBR/PDF providers are unavailable stubs).
- MuPDF/PDFium/Foliate adoption.
- ReaderScreen/Importer wiring (follow-up once this registry lands).

## Verification (this VM)

- JVM: `~/workspace/storyweaver/copy-c3-registry/jvmtest/run-c3-gate.sh`
  (kotlinc 2.2.0 + JUnit 4.13.2 + sqlite-jdbc, curated pure subset).
  Result: kotlinc exit 0, JUnit **OK (55 tests)**, including all 17
  `CopyCDocumentRegistryTest` tests. Log:
  `~/workspace/storyweaver/copy-c3-registry/jvmtest/run-c3.log`.
- First gate run: 55 tests, 1 failure — the migration test exposed that
  sqlite-jdbc's `executeUpdate()` rejects ALTER TABLE ADD COLUMN
  ("Query returns results"); fixed in the test harness
  (`JdbcSqlExecutor` now uses `execute()`), verified by a standalone
  probe before the rerun. Not waived.
- Compose rendering / full Gradle Android build / device legs are
  laptop/CI-only — never claimed here.
- Sibling note: this branch is based on main `7a04ddd` WITHOUT the C2
  X-Ray branch; the `user_state_v1.sql` change (cursor columns) and C2's
  (`xray_preferences` table) touch the same file on different branches
  and will conflict at merge time — the coordinator sequences the
  merges; each branch's schema change applies cleanly on its own base.
