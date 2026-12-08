# REA pass-2 jadx addendum — 8 Dec 2026

Retry of the jadx decompilation chain that died during REA pass 2
(Glenn's "Retry rerun", 8 Dec ~01:10 CST), plus extraction of the findings.
Research only: no repo changes, no PRs. Decompiled output stays in the
cleanroom (`~/workspace/rea-cleanrooms/storyweaver/`); this file holds
behavioral specs only — no decompiled source is reproduced here.

- Tool: jadx 1.5.7, `-j 2 --no-debug-info`, `JAVA_HOME` =
  `~/workspace/tools/rea-decomp/jdk-21.0.13.1+2-jre`, `JAVA_OPTS=-Xmx2048m`.
- Runs sequential, one candidate at a time, script order
  (readera, perfect-viewer, moon-reader, play-books, kindle), same flags as
  `run-decomp.sh`. No apktool re-runs (already done in pass 2).
- Run log: `~/workspace/rea-cleanrooms/storyweaver/run-decomp-2026-12-08.log`
  (the old `run-decomp.log` still shows only the 7 Dec entries — ReadEra
  exit 137, Perfect Viewer header 20:13 — and must not be cited for retry
  status; the retry ran jadx directly).
- Lectern: NOT attempted — paid Play-only, no direct APK, cracked mirrors
  stay unused (same as pass 2).
- Exit code 3 on the completed runs means jadx "finished with errors":
  N classes failed to decompile; the bulk output is usable. Error counts
  are from each run's jadx.log tail.

## Starting state (verified 8 Dec ~07:10 CST)

| Candidate | jadx dir before | .java files | Log tail |
|---|---:|---:|---|
| readera | yes | 0 / 1,946 total | killed 137 at 1,744/5,053 (34%) |
| perfect-viewer | no | — | "loading ..." only, never finished |
| moon-reader | no | — | "loading ..." only, never reached |
| play-books | no | — | no jadx.log, never reached |
| kindle | no | — | no jadx.log, never reached |

VM at start: rebooted ~00:01 CST, load ~6.4, ~2 GB free of 8 GB.

## Outcomes (re-verified by counts + log tails, 8 Dec ~02:52–03:05 CST)

| Candidate | Outcome | jadx exit | .java files | Notes |
|---|---:|---:|---:|---|
| readera 26.05.20 | COMPLETED | 3 (14 errors) | 5,922 / 7,868 total | ~3 min, 01:12–01:14 CST |
| perfect-viewer 5.0.4.5 | COMPLETED | 3 (81 errors) | 4,359 / 6,936 total | ~3 min, 01:15–01:17 CST |
| moon-reader 9.4 | COMPLETED | 3 (101 errors) | 17,709 / 20,327 total | ~5 min, 01:18–01:22 CST |
| play-books 2026.11.13.0 | COMPLETED | 3 (367 errors) | 40,583 / 44,027 total | ~11 min, 01:22–01:33 CST |
| kindle 14.122.100 | KILLED, partial | 137 (OOM) on retry | 22,445 / 31,339 total | see below |

Kindle, in detail: the first attempt in this run reached 85%
(22,905/26,885) and was SIGTERM-killed when the tool service restarted
(VM rebooted; uptime reset). One retry was run after memory recovered to
~2.6 Gi available. It re-processed from scratch (jadx does not resume),
reached 84% (22,822/26,885), then slowed to ~40 classes/2 min as VM load
rose to ~20–27 (avail ~1.0–1.4 Gi) and was OOM-killed (exit 137) at
08:38:59. No further retry per the stop rules. The partial output
(22,445 .java files) is retained and was usable for the spoiler-gate
check below; the missing ~16% is the tail of the class list. The log ends
mid-progress at 84% with no "finished" line — confirmed by a fresh read.

Spot-checks (extraction phase): core packages present in all five trees —
Play Books `com/google/android/apps/play/books/` reader area; ReadEra
`org.readera/` (activities, `jni/`, `read/`, `library/`) plus the
obfuscated single-letter packages; Moon+ `com/flyersoft/moonreader/`;
Perfect Viewer `com/rookiestudio/`; Kindle `com/amazon/kindle/`.

## Finding 1 — Play Books Bubble Zoom: server-side panelization, no on-device detection (PROVEN)

Pass 2 left detection internals UNVERIFIED ("no model/threshold/
server-vs-device evidence in resources"). The jadx output resolves it.
Short version: **there is no on-device detection at read time. Bubble
regions are precomputed server-side, shipped with the book as versioned
data, cached on disk per content segment, and the client only hit-tests
the double-tap point against the stored regions with a
rectangle-containment test.**

### 1.1 Where the regions come from (server-side panelization)

- No ML model ships in the APK: zero `.tflite` files; the ebook
  renderer JS (`assets/compiled.js`) contains zero "bubble" mentions.
- The volume metadata carries the bubble data declaration
  (`ApiaryVolume.PanelizationSummary`): booleans `containsEpubBubbles` /
  `containsImageBubbles` plus version strings `epubBubbleVersion` /
  `imageBubbleVersion`. The flags live on `VolumeInfo.panelizationSummary`.
  The Room `volumes` table carries the same versioning per volume:
  `volume_info_ebook_info_epub_panelization_version` and
  `volume_info_ebook_info_image_panelization_version`. Panelization is a
  versioned, per-book artifact, not a live computation.
- The client downloads bubble data as files into its ebook content store:
  `EbookStore` (`contentstore/ebook/store/EbookStore`) has
  `deleteEpubBubble` / `deleteImageBubble` cleanup paths ("Failed cleaning
  up epub bubble files" / "…image bubble files") that run when a book is
  removed. Per-book content on disk is split into two directories,
  `segments/` (decrypted content segments) and `page_regions/` (region
  data), managed by the segment store (`zvg`). Reading a segment loads
  `<root>/page_regions/<segmentId>` when present, parses it as a protobuf
  (two repeated region lists), converts each entry to a client region
  object, and returns it together with the decrypted segment text as
  `SegmentDecryptedContent(panelizationInfo, segmentText)` — regions
  arrive attached to the content, not computed from the rendered page.
  If no `page_regions` file exists for a segment, the panelization info
  is null and Bubble Zoom simply has no regions for that segment. Writing
  a segment stores the bytes under `segments/` and, when the incoming
  segment carries a panelization proto, serializes it to `page_regions/`
  (the converter round-trips both ways, proto ↔ client model).
- The data model is `EbookPanelizationInfo(bubbleRegion: List,
  panelRegion: List)` (`znc`, `Serializable`). Each region entry is a
  geometric shape in normalized coordinates, one of five variants: a
  single point, a two-point rect, a three-point polygon, an empty marker,
  plus an anchor point and an integer flag per entry. The proto↔client
  converter (`znd`) maps all five variants in both directions.

### 1.2 Who owns the gesture (client hit-test, no model)

- Owner: the reader's gesture listener (`abts`, a
  `GestureDetector.SimpleOnGestureListener` +
  `ScaleGestureDetector.OnScaleGestureListener` attached to `BookView`).
  `onDoubleTap` is gated by a boolean flag `h` and calls the hit-test
  method `j(x, y)`.
- `j(x, y)` in order:
  1. **Edge rejection first.** A tap on the horizontal edge is dropped
     (logged "Dropping double-tap because it's on the horizontal edge").
     Edge taps belong to bubble advance / page turn, not zoom.
  2. **Already zoomed into a bubble** (a separate mode flag): delegates
     to the `z(x, y)` path (see §1.3).
  3. **Currently zoomed (scale ≠ 1.0):** resets zoom to 1.0.
  4. **At scale 1.0:** asks the Bubble Zoom controller (`abtr`,
     implemented by `abqy`, which delegates to the reader activity)
     whether the feature is enabled, and asks the current spread
     (`abeh.r(x, y)`, which maps screen coordinates to page coordinates,
     splitting two-page spreads at the center) whether the tap lands on a
     region. If a region is hit, it iterates the spread's items, maps the
     tap to page coordinates, and applies a **rectangle-containment
     test** against the region rects; on a hit it selects that bubble
     (records the item index), focuses it, and logs the event — then
     zooms. If no region contains the tap, it falls back to a plain zoom.
  5. **Zoom target:** 2.5× by default; for two-page spreads a scale
     computed to fit the tapped half-page to the screen width.
- EPUB spread path: the spread is a WebView (`SpreadWebView`). Its JS
  bridge exposes `onDoubleTap(x, y)`; the JS side reports the tap,
  native scales the coordinates and forwards them to the spread
  controller's tap handler.
- Generic double-tap zoom is separate: the shared `ZoomableImageView`
  library and the PhotoView library each implement their own double-tap
  zoom for images. Bubble Zoom is not that — it is the panelization
  hit-test above, layered on the reader's own gesture listener.
- A false lead, ruled out: `jjr.setBubbleMetadata(null)` is Android's
  `Notification.BubbleMetadata` (notification bubbles), not comic speech
  bubbles.
- Gating/UX around it: a Phenotype flag
  (`HappinessFeature__bubblezoom_survey_id`) and a 4-page education flow
  (tap / swipe-between-bubbles / volume keys / landscape, Lottie
  tutorials).

### 1.3 In-bubble tap behavior (advance, not re-zoom)

When already zoomed into a bubble, taps go through `z(x, y)`: the tap is
resolved to a target descriptor (`adyl`, with a type code); type 4 is the
bubble/panel target with a boolean flag. The controller's `b(adyl)` routes
type 4 to the bubble action; any other outcome takes the advance/exit path
(advance to the next bubble / leave bubble mode). This matches the
resource-verified behavior (edge tap advances bubbles, past the last bubble
turns the page; volume keys move between bubbles under the three-way
setting).

### 1.4 What this means for StoryWeaver

- No ML model, no confidence threshold, no pixel analysis, no
  server round-trip at tap time. Detection = geometric containment against
  precomputed regions.
- This validates the pass-2 plan for the C1 copy: v1 as a per-book bubble
  index sidecar (precomputed regions + hit-test), v2 on-device model only
  if ever wanted. Play Books itself does not do v2 on-device.
- The panelization versioning (per-volume epub/image versions) is the part
  worth copying as a concept: region data is versioned with the content so
  a content update invalidates stale regions.

### 1.5 Still unproven (narrowed)

The exact client-side call site that reads `panelizationSummary` to enable
the reader mode. A full sweep finds the field referenced only by its own
model class; the check may sit in one of the 367 jadx-error classes or
behind the content-store download path. What is proven is the mechanism
(server-side panelization + downloaded bubble files + client rect
hit-test, no on-device detection) and the gesture ownership chain above —
not the enablement call site.

## Finding 2 — ReadEra position identity: XPath selection anchor + URI-based book identity (PROVEN)

### 2.1 The position value: `i8/j` ("Position"), serialized to JSON

The reading position object is `i8/j`, serialized to JSON. Its keys were
recovered by replicating the app's string decryption (`w7.a.a(long)` →
`w7.b.b` over the `w7/a.java` table, with `w7/c.java` mix/rotate; decoder
script: `~/workspace/storyweaver/decode-readera-strings.py`):

- JSON keys: `ratio` (double, 0..1 progress; percent = int(ratio*100)),
  `configHash` (int), `page` (int), `pagesCount` (int), `offsetX` /
  `offsetY` (floats), `zoom` (float, default 1.0, clamped ≥ 1.0),
  `originPage` (int, default −1), `xPath` (string), `selStart` (string),
  `xPathEnd` (string), `selEnd` (string), `pageEnd` (int, default −1),
  `version` (int, default 2). A transient `lock` key is removed on read.
- Identity: the composite `g()` = `xPath` + ":" + `xPathEnd`, each
  truncated at "@" (the "@" separates an anchor suffix). Companion checks
  tie the selection strings to page ints (`selStart` must start with
  `page + ":"`, `selEnd` with `pageEnd + ":"`), and `f()` parses "x,y"
  float pairs out of such strings. `h()` parses a page number out of a
  "/page[…]" string.
- So a ReadEra position is identified by a text-selection anchor
  (XPath into the document + selection offsets), with page numbers as
  display/caching fields — not by page number alone and not by a CFI.
  The object is consumed by `ReadSurface` (`getPositionsToUpdate()`,
  `jumpToPosition`, `setPositionReady`) and by the TTS path
  (`DocUttersRepository`, `SpeechService`); the speech path carries the
  serialized position in the intent extra
  `readera.intent.speech.position`.
- Staleness: the `docs` table has a `doc_outdated_position` column
  (TEXT, nullable), added by migration — a position recorded under an
  older layout/format is flagged outdated rather than silently reused.

The field structure above was independently corroborated in the
extraction phase from the code shape alone (field types, defaults,
`g()`/`f()`/`h()`/`o()` behavior) without running the decoder.

### 2.2 The book identity: URI/path-based, NOT content-hash

Pass 2 framed the open question as content-hash vs metadata fingerprint
and guessed the answer sat "in the native/object layer". Both framings
are corrected: the position logic is Java/SQLite-side, not native — the
native JNI layer (`org.readera.jni.JniDoc`, `JniUtils`, `JniBitmap`) is
the document engine (open/metadata/render/pages/bitmaps) and has no
position methods except `bookmarkRectJni`.

- The library database is SQLite with versioned migrations (`d9/*.java`).
  The `docs` table is keyed by `doc_id`; an `aliases` table maps
  `doc_uri` (UNIQUE) → `doc_id`, so one document can be found under
  multiple URIs (a book moved or re-found under a new path stays the same
  document).
- A migration adds `doc_md5` and `doc_sha1` columns to `docs` and an index
  on `docs(doc_file_size)` for scan matching. The column names suggest
  content hashing, but both observed writers put the **URI's
  scheme-specific part (i.e. the file path)** into `doc_sha1`, not a hash
  of the content: the migration backfills every existing row from
  `Uri.parse(doc_uri).getSchemeSpecificPart()`, and the backup-format
  migration (`BackupMigration97`, `t8/e.java`) fills `doc_sha1` the same
  way when migrating backup payloads. No code anywhere in the decompiled
  tree computes an MD5/SHA1 over file bytes for identity.
- Answer: **identity is the document URI (file path), with the aliases
  table absorbing URI changes and file size as a scan-matching aid.** A
  renamed/moved file that the scanner finds under a new URI resolves to
  the same `doc_id` through `aliases`; a file whose path changes without
  an alias entry is treated as a new document. Content-hash identity is
  NOT used.
- Caveat: the base `CREATE TABLE` statements for the original schema are
  string-obfuscated (`w7.a.a(long)` encrypted literals in `d9/a.java`), so
  the full original `docs` column list is not readable from the decompiled
  source. Columns named in readable migrations: `doc_id`, `doc_uri`,
  `doc_file_size`, `doc_md5`, `doc_sha1`, `doc_outdated_position`,
  `user_langs`. The exact column holding the current position JSON is not
  recoverable from readable SQL.

### 2.3 What this means for StoryWeaver

- ReadEra's answer to "how do you know this is the same book" is the
  document URI, with an alias table for URI changes. That is weaker than
  a content hash (a re-downloaded copy at a new path with no alias is a
  new document; an edited file at the same path keeps its old position)
  and it is exactly the failure mode the `doc_outdated_position` flag
  exists to paper over.
- StoryWeaver's `book_content` model (SHA-256 `book_id` from import) is
  already the stronger design: content-hash identity survives moves,
  renames, and re-imports. No change needed; ReadEra is the cautionary
  example, not the model.
- The position object shape (fractional progress + page/index + XPath
  anchor strings + offsets, JSON-serializable, with an explicit outdated
  flag) is a usable pattern for a versioned, reflow-safe position —
  StoryWeaver's `user_state` position could adopt the same "outdated
  position" marker when the sentence segmentation changes under a stored
  position.

### 2.4 Still unproven

- How `configHash` is computed (what document/config it hashes) was not
  traced.

## Finding 3 — Moon+ Reader tap actions: 26, not 19 (CORRECTS pass 2)

Pass 2 said 19 assignable actions (resources-grounded: the `controls`
string array has 19 items). The jadx code shows the runtime list is
longer: `PrefControl.getActionItems()` returns the 19-item `controls`
array PLUS 7 appended in code (Speak/TTS, Brightness, Visual Options,
Control Options, Miscellaneous, Page move up, Page move down), and
`setSpinnerList()` builds every tap-zone spinner from that 26-item list.
`ActivityTxt.doEvent(int)` dispatches cases 0–25:

- 0 Page Up, 1 Page Down (both RTL-aware), 2 Prior File, 3 Next File,
  4 Search, 5 Bookmark, 6 Book Information, 7 Change Theme,
  8 Options Menu, 9 Navigate Menu, 10 Font Size Bar, 11 Show Chapters,
  12 Prior Chapter, 13 Next Chapter, 14 Back To Book Shelf, 15 None
  (no-op), 16 Close Moon+ Reader, 17 Text Selection, 18 Auto Scroll,
  19 Speak (Text-to-speech), 20 Brightness, 21 Visual Options,
  22 Control Options, 23 Miscellaneous, 24 Page move up, 25 Page move
  down. "Page Up" (case 0, page turn) and "Page move up" (case 24,
  `do_move_up`, scroll step) are distinct handlers.
- Index 19 (Speak) is the Pro-gated action: non-Pro users selecting it
  fall back to the previous value (position 15 = None maps to 15 in code).

Spot-verified in the extraction phase: `PrefControl.getActionItems`
(`com/flyersoft/moonreader/PrefControl.java:116`) builds the array
exactly as described, and the Pro-gate on index 19 is present in
`getAction`.

## Finding 4 — Perfect Viewer filters: exactly 13 (CONFIRMS pass 2)

`FilterHandler.FilterType` (switch map in `FilterHandler.java`):
ColorAdjust, ColorBalance, ColorHSL, Invert, Sharpen, Blur, GrayScale,
SepiaTone, BorderDetect, ManualCrop, AutoContrast, AutoColor, Deblock.
No "Colorize4", no "Muted" — pass 2 stands.

Spot-verified in the extraction phase: the switch map in
`FilterHandler.java` lists exactly these 13 values.

## Finding 5 — Kindle spoiler gate: furthest-page-read + per-book opt-in (CONFIRMED, from partial output)

From the partial Kindle jadx output (`com.amazon.xray`):

- `TimelineSeekBar.fpr` ("furthest page read", default `MAX_VALUE` =
  unset), set via `setFpr(int)`; `setSpoilerIndex(int)` sets the guard
  index; `setEvents(int[])` sets the X-Ray event positions.
- Lookup `p(int)`: a requested position beyond `fpr` resolves to
  `spoilerIndex` instead of the real event. Needle position is clamped
  with `Math.min(fpr, …)` everywhere. Rendering: ticks beyond `fpr` are
  not drawn, the bar is clipped at `fpr`, and spoiler cap/divider/tile
  drawables render over the guarded region.
- Opt-in: `xray.preference.showingspoilers` SharedPreferences, keyed by
  book id; the entry is removed when the book leaves the device. This is
  the tap-to-reveal consent flag.
- Pass 2's "keys to furthest page read with tap-to-reveal" is confirmed
  and now grounded in these classes. Caveat: this comes from the partial
  (84%) output; the remaining ~16% of classes was not decompiled.

Spot-verified in the extraction phase: `TimelineSeekBar.fpr` /
`setFpr` / `setSpoilerIndex` / `Math.min(fpr, …)` clamping are present in
`com/amazon/xray/ui/widget/TimelineSeekBar.java`, and the
`xray.preference.showingspoilers` removal is present in
`com/amazon/xray/plugin/XrayPlugin.java`.

## Pass-2 report corrections (against `rea-pass-2-2026-12-07.md`)

1. §4 Play Books A1, "Detection internals still UNVERIFIED" — **now
   RESOLVED** (Finding 1). No model/threshold/server-vs-device question
   remains at the client level: regions are server-side panelization
   protos, versioned per volume, cached per segment; the client does a
   rect-containment hit-test on double-tap.
2. §4/§8 worker B, "no class is named for Bubble Zoom — the feature is
   identified by resources and strings, not by class names" — **corrected
   in part.** No class carries "BubbleZoom" in its name, but the feature
   is implemented across identifiable code: the `abtr` controller
   interface (impl `abqy`), the `ReaderGestureListener` (`abts`), the
   spread class (`abeh`), the segment store (`zvg`), and the data model
   (`EbookPanelizationInfo`, `Panelization`, `PanelizationEntity`,
   `SegmentDecryptedContent`). The feature is owned by the reader's
   gesture + panelization layers, not by a single named class.
3. §5 ReadEra R2, "position-identity algorithm is in the native/object
   layer" — **corrected.** The position logic is Java/SQLite-side
   (Finding 2); the native layer is rendering/metadata only.
4. §7, "ReadEra position-identity key algorithm — still unverified
   (native layer; jadx died before reaching it)" — **now VERIFIED** as
   URI/path identity with alias resolution (Finding 2.2), and the
   position value shape is established (Finding 2.1).
5. §7, "Bubble Zoom detection internals — still unverified after decomp"
   — **now VERIFIED** (Finding 1). The pass-1 plan (v1 manual/heuristic
   bubble index sidecar, v2 on-device model only) stands and is now
   validated against Play Books' actual architecture.
6. Worker B §9, "jadx (all five obtained APKs): no jadx run completed" —
   **superseded.** Four of five completed in the 8 Dec retry (readera,
   perfect-viewer, moon-reader, play-books); Kindle is ~85% (see
   Outcomes). The 7 Dec `run-decomp.log` is stale and must not be cited
   for retry status.

## Still unproven

- Play Books: the exact client call site that enables Bubble Zoom from
  `panelizationSummary` (see Finding 1.5).
- Kindle: the ~16% of classes never decompiled (tail of the class list);
  nothing in the spoiler-gate path depends on them as far as observed,
  but completeness is not claimed.
- ReadEra: the position object is proven; how `configHash` is computed
  (what document/config it hashes) was not traced.
- Moon+ 10.8 deltas, Kindle X-Ray data layer for sideloaded books, Play
  Books sync merge rules, Komikku copyable-pattern source files: not
  examined in this phase (out of scope for the two assigned questions).
