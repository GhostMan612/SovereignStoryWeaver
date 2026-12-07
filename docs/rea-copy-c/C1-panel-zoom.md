# C1 — Panel detection + hold-to-zoom + Bubble Zoom ordered zoom

- **Source:** REA pass 1 report `~/workspace/storyweaver/rea-pass-1-2026-12-07.md`
  §2 (KOReader `koptinterface.lua` L797–812 + `readerhighlight.lua` L1683,
  AGPL-3.0) and §8 A1 (Google Play Books Bubble Zoom, proprietary),
  ranked #3 in §9.
- **Reuse verdict:** IDEAS-ONLY, clean-room. No KOReader Lua/C was ported
  (the detector itself lives in the separate `koreader-base` repo and was
  never read); no Play Books code exists publicly to port. What was taken
  is the *contract*: page-bitmap-in → panel-rect-out, long-press zooms the
  detected panel, and an ordered rect list `{x,y,w,h, readingOrder}` with
  bubble width ≈ 85–95% of the viewport capped ~4×, full page visible
  underneath, past-last-bubble → next page.
- **StoryWeaver files:**
  - `app/src/main/kotlin/com/sovereign/storyweaver/data/PanelDetector.kt`
    — `NormalizedRect`, `PanelDetector` (v1 enclosed-white-region heuristic
    on a downsampled luminance grid; LTR/RTL reading order), `SharedModelStore`
    (`Documents/.Sovereign_GGUFs` lookup, graceful degrade).
  - `app/src/main/kotlin/com/sovereign/storyweaver/data/BubbleIndex.kt`
    — `BubbleRect`, `BubbleZoomSession` (scale/translation math + advance
    state machine), `BubbleOcrText` (reached-bubble gate),
    `ComicLayoutStore` (panels into existing `comic_panels`; bubbles into
    new `comic_bubbles`).
  - `app/src/main/kotlin/com/sovereign/storyweaver/ui/ComicViewport.kt`
    — long-press enters the bubble sequence; tap advances; past the last
    bubble turns the page. Zoom is a `graphicsLayer` transform of the
    whole-page bitmap (never a crop), so the full page stays underneath.
  - `schema/book_content_v1.sql` (+ byte-identical assets copy) — new
    `comic_bubbles` table. Additive `IF NOT EXISTS`; existing tests use
    `containsAll`, so no regression.
  - `app/src/test/kotlin/com/sovereign/storyweaver/CopyCPanelZoomTest.kt`
    — 14 tests (synthetic grids, zoom math/cap, advance, OCR gate,
    store round-trip + SQL gate, GGUF-store degrade).
- **Differentiator in one line:** bubble-by-bubble zoom in reading order
  is the input stage for panel OCR and bubble-by-bubble GGUF narration —
  no reference app couples zoom order to narration.

## What was adapted and why

- KOReader's detector is C behind a Lua call; StoryWeaver's v1 is a pure
  Kotlin heuristic (border flood-fill → enclosed white components →
  bounding boxes, nested boxes dropped, rows ordered for reading). It
  needs no model, runs once at import on a ≤800px luminance grid, and
  its output is a per-book sidecar so a better detector replaces it
  without re-reading the book.
- Play Books' Bubble Zoom internals are unverified (only "machine
  learning" is public). The zoom *behaviour* is specified exactly:
  90% width target, 4× cap, height guard at 95%, centre-on-bubble
  translation, full-page bitmap underneath.
- Bubble OCR text carries its page/bubble position and is gated twice:
  SQL in `ComicLayoutStore.bubbleTextsUpTo` and in-code in
  `BubbleOcrText.visibleUpTo`. OCR text is never copied into `chunks_fts`.

## v2 spec (NOT built here)

On-device GGUF/vision bubble+panel detector: model file resolved only
via `SharedModelStore.findModel(documentsDir, name)` from
`Documents/.Sovereign_GGUFs`; run once at import per page on the same
downsampled grid; results written to the same sidecar tables with
`source = 'gguf-vision'`; when no model file is present the v1 heuristic
runs and nothing blocks reading. Model choice, quantisation, and the
import-time cost budget are Glenn's call — no model is bundled, and no
network fetch is involved.

## Deliberately NOT copied / NOT built

- KOReader's C detector and Lua modules (AGPL-3.0) — contract only.
- Play Books detection internals (proprietary, unverified) — behaviour
  spec only; no server-side detection (offline posture).
- Whole-selection OCR (KOReader's `getOCRText` is itself an unimplemented
  stub) — OCR is per-bubble, position-gated, and not in this PR.
- The v2 GGUF detector (spec'd above, not built).
- Manga/complex-layout ordering beyond the v1 row heuristic — the sidecar
  stores reading order per page so manual/v2 correction is possible.

## Verification (this VM)

- JVM: `~/workspace/storyweaver/copy-c-panel-xray/jvmtest/run-jvm-tests.sh`
  (kotlinc 2.2.0 + JUnit 4.13.2 + sqlite-jdbc, curated pure subset;
  see the script header for what is CI-only and why). Result: **OK (51
  tests)** — 14 new C1 tests + all pre-existing tests in the harness
  (SchemaInit, SpoilerGate, SeedImport, GodotRoomBridge, Wo003, Wo004).
  First run caught a real bug: inline `--` comments in the new SQL broke
  `SqlScriptSplitter` (it strips only full-line comments) — fixed by
  removing inline comments; the splitter lesson is recorded in the schema
  comment. Wo006QaTest is CI-only here (its types live in Android-dependent
  `ProxyClient.kt`).
- Compose rendering / full Gradle Android build / device legs are
  laptop/CI-only — never claimed here. `ComicViewport` changes keep the
  existing call site compiling unchanged (new params have defaults).
