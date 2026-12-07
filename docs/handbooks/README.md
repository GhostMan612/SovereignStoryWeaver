# SovereignStoryWeaver Handbooks

Masterbook placements from Glenn's Google Drive folder `coding cheat sheets`.
Each set is placed as one complete masterbook PDF plus an index section below,
verified against live code at the base named in the section. Nothing here is
authored — the books are the reference source; the Fit / Corrections /
Decisions notes are repo-specific and verified in code.

Placement order follows the StoryWeaver gap audit of 6 Dec 2026 (base
`cc125a8`): the five blueprint sets first, then the packs the live code
already depends on. One draft PR per set, sequential merges — every placement
touches this index.

Note on CI: the live `.github/workflows/ci.yml` runs only a secret-scan grep
and schema/manifest validation — no unit-test job, no APK build. Placement
PRs are verified against that workflow only.

## Ebook Reader Engines & Comic-Manga Panel-OCR Pipelines (10-Pack)

- **File:** `docs/handbooks/ebook_reader_engines_comic_manga_panel_ocr_complete_masterbook.pdf` — 401,702 bytes, 11 pages, SHA-256 `78b4f91b671466e4…` (full: `78b4f91b671466e493faa9897484ce040127cdacda26f611e36d1c0314ea37d7`)
- **Source:** Google Drive folder `coding cheat sheets`, file id `1rZnLLclxkOFkPML4NF-lfCx_h3ij8Bw2` (downloaded 6 Dec 2026, byte count verified exact)
- **Rank:** #1 in the StoryWeaver gap audit — the core reader surface; WO-003 was built from this book before any copy was placed.

### Pack map

- Pack 1: Canonical Book & Comic Ingestion Pipeline — the WO-003 import path.
- Pack 2: EPUB 2/3 OCF Container, OPF & Spine Parsing — the EPUB parser.
- Pack 3: Deterministic Sentence Segmentation & CFI Anchors — sentence_id / global_order anchors.
- Pack 4: Minimal Distraction-Free Compose Reader UI — the reader surface.
- Pack 5: CBZ, CBR & PDF Comic Streaming & Bitmap Pool — the comic viewport cache.
- Pack 6: Comic Panel Segmentation & Guided Panel View — next import work, not shipped.
- Pack 7: Speech Bubble Detection, OCR & Bubble Ordering — next import work, not shipped.
- Pack 8: Vision Scene Tagging for Silent Comic Panels — next import work, not shipped.
- Pack 9: Two-Database Split: Immutable Book vs User State — the shipped schema split.
- Pack 10: Parser, Panel-OCR & Golden Fixture QA Suite — next import work, not shipped.

### Fit (verified against live main `cc125a8`)

- Pack 1: `BookImporter.importFromUri` returns a SHA-256 bookId — `app/src/main/kotlin/com/sovereign/storyweaver/domain/Contracts.kt:31–33`; SAF import streams to a temp file and comic pages land in `filesDir/books/<bookId>/pNNNN.<ext>` — `data/SafBookImporters.kt:14–21`.
- Pack 2: pure EPUB2/3 parser, container.xml → OPF spine → XHTML, no Android deps — `data/EpubParser.kt:7–14`.
- Pack 5: CBZ pages in natural reading order — `data/CbzParser.kt:12–18`; bounded 24 MB sampled-bitmap LRU — `ui/ComicViewport.kt:46`; power-of-two `inSampleSize` from a bounds-only first pass — `data/ImageDownsampling.kt:9–10`, used at `ui/ComicViewport.kt:189`.
- Pack 9: two-database split is shipped — `schema/book_content_v1.sql` (immutable books/chapters/sentences) vs `schema/user_state_v1.sql` (progress/bookmarks/notes/cast); format set `EPUB/PDF_TEXT/PDF_COMIC/CBZ/CBR/TXT` — `schema/book_content_v1.sql:10`.
- Packs 6–8 hook: `sentences` already carries `speaker_key`, `page_idx`, and `bbox_norm_json` for comic speech bubbles — `schema/book_content_v1.sql:29–39`; `CanonicalSentence.bboxNormJson` — `domain/Models.kt:23`.

### Corrections

- The book's architecture invariant ("Every imported EPUB, PDF, CBZ, or CBR compiles once into an immutable `book_content.db`") presumes PDF and CBR import. That is not built: code search for `PdfParser` / `CbrParser` / `PdfBox` returns 0 hits on main. Only the schema format CHECK (`schema/book_content_v1.sql:10`) and `BookFormat` (`domain/Models.kt:3`) accept PDF/CBR. WO-003 covers EPUB/CBZ/TXT only. Packs 6–8 and 10 are next import work, not a description of shipped code.

### Decisions for Glenn

- None for placement. (PDF/CBR import and panel OCR scope is a future work-order call, not a placement decision.)

---

