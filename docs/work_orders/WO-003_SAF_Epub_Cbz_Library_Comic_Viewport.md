# WO-003: SAF EPUB/CBZ Import, Library Switching & Zero-OOM Comic Viewport

**Repo:** `C:\SovereignStoryWeaver` (`GhostMan612/SovereignStoryWeaver`)

**Build JDK:** `JAVA_HOME=C:\Users\612co\.jdks\jbr-21.0.11`

**Predecessors:** WO-001 (seed slice, two-DB SQLite, spoiler gate), WO-002 (Godot room).
WO-003 is deliberately scoped to import + library + comic viewport only;
the 3-bus audio mixer and `MediaSessionService` playback get their own WO-004.

## 1. Concrete Files, Interfaces & Invariants

1. **SAF Import (`data/SafBookImporters.kt`, behind existing `BookImporter`):**
   - `SafBookImporter` dispatched by content sniffing the picked file
     (temp-file copy while SHA-256 hashing → `book_id`, exactly as WO-001 seed):
     `META-INF/container.xml` ⇒ EPUB, image entries ⇒ CBZ, otherwise TXT.
   - `EpubBookImporter` / `EpubParser` (pure): container.xml → OPF (title/creator,
     spine order) → per-document HTML text extraction → paragraphs →
     `SentenceSplitter` → `ParsedBook`; reuses the WO-001 insertion path so
     `global_order`, the SQL spoiler barrier, and re-import idempotency are unchanged.
   - `CbzBookImporter` + pure `CbzParser`: natural-sort image entries
     (`page2` < `page10`), copy pages to `filesDir/books/<bookId>/`, insert
     `books` (format CBZ/CBR, `total_pages`) + `comic_panels` rows (full-page rects
     in Phase 1; panel/OCR detection is a later work order).
   - **Invariant:** no network, no zero-key violation, no book bytes held whole in
     memory on the import path (temp file + streaming ZIP reads).

2. **Library Switching (`BookContentDatabase.libraryBooks`, `ui/LibraryScreen.kt`):**
   - List every imported book (title/author/format/sentence-or-page counts +
     per-book reading progress from `user_state.db`); tap opens it.
   - Text books open the WO-001 `ReaderScreen`; comics open the viewport below.
     Seed book from WO-001 appears in the library and auto-opens on first launch
     exactly as before. Progress remains keyed by SHA-256 `book_id`.

3. **Zero-OOM Comic Viewport (`ui/ComicViewport.kt`, pure `ImageDownsampling`):**
   - Virtualized `LazyColumn` of pages behind the same translucent chrome and
     room backdrop; each page decoded **downsampled to target width**
     (`inSampleSize` power-of-two from bounds-only first pass) on `Dispatchers.IO`,
     held in a bounded `LruCache` — full-resolution page bitmaps are never decoded.
   - Tap page sets cursor (persisted as page index in `reading_progress`).

4. **Preserve WO-001/WO-002 invariants:** bundled SQLite 2.5.0, two-database split,
   SQL spoiler barrier, zero keys, Godot 4.7.2.stable `0x4000` libs, STORED `.pck`
   + `--main-pack`, single-mount-per-process `GodotFragment` (backdrop container now
   hoisted to the `MainActivity` root so Reader/Comic/Library switching never
   detaches the fragment view), 3 GiB low-RAM fallback rule.

## 2. Explicit Edge Cases

- **Re-import:** same SHA-256 `book_id` picked twice ⇒ no duplicate rows/pages,
  reading progress preserved (WO-001 rule, now for EPUB/CBZ too).
- **Malformed imports:** EPUB without container/OPF falls back to sorted XHTML
  documents; CBZ with zero image entries is rejected with a user-visible message,
  never a crash and never a half-imported book row (single transaction).
- **Natural page order:** `p1, p2, p10` — never lexicographic `p1, p10, p2`;
  junk entries (`__MACOSX`, `Thumbs.db`, `.DS_Store`) ignored.
- **OOM guard:** huge page (e.g. 8000×12000) decodes only at sampled size;
  cache evicts least-recently-used pages; failures show a placeholder, not a crash.
- **Threading:** all import/decode/SQL work on `Dispatchers.IO`.

## 3. Objective Exit Criteria

Run from `C:\SovereignStoryWeaver` with `JAVA_HOME=C:\Users\612co\.jdks\jbr-21.0.11`:

1. **JVM Unit Tests:** `./gradlew testDebugUnitTest` — 100% pass (20 prior +
   new: sentence splitter, EPUB parse (OPF/spine/order/entities), CBZ natural
   sort + comic DB import, library listing with progress, RSS/downsizing math).
2. **Debug APK:** `./gradlew assembleDebug` exits 0; every `.so` still 16 KB aligned.
3. **Physical Device Smoke (`7040016025040287` B160V):**
   - Import a test EPUB and a test CBZ through the SAF picker; both appear in
     Library with correct metadata; seed book still opens and its cursor persists.
   - EPUB: chapters render in the reader; spoiler-safe Ask still gated by cursor.
   - CBZ: pages render in order in the viewport (incl. a doubled-digit page),
     tap page persists cursor across relaunch; no OOM/OutOfMemory in logcat.
   - Commit screenshots (library, EPUB reader, comic viewport) + clean `logcat`
     excerpt (zero `FATAL EXCEPTION`/`OutOfMemoryError`/`SQLiteException`)
     to `docs/evidence/WO-003/`.

Once WO-003 is green, WO-004 wires the 3-bus audio mixer shell and
`MediaSessionService` foreground playback behind the existing contracts.
