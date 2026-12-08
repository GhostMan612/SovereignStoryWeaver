# REA pass-2 copy — specs for candidates NOT copied (8 Dec 2026)

Companion to the pass-2 copy PRs (#60 jsoup, #62 Komikku auto-webtoon;
#3 navigator and #4 LAME registration prepared, push blocked — see
§5). Every license below was verified live on 8 Dec 2026 by direct
GitHub read. Nothing here is copied code — these are integration specs
for a future step, each with its exact blocker.

## 1. Tesseract OCR engine — SPEC ONLY (not adopted)

- **Upstream:** `tesseract-ocr/tesseract`, main. **LICENSE: Apache-2.0**
  (verified live, `LICENSE` file). Repo size ~56 MB (C++ engine +
  tests + docs).
- **Pass-2 record:** R8 — "Tesseract as OCR engine (Apache-2.0
  upstream) + MuPDF AGPL fence", touch `data/ComicOcr.kt`, import path.
- **Why not vendored/copied:** vendoring a ~56 MB native C++ tree
  through the API data route is not a copy — it is a native-library
  adoption that needs a CMake external-project build, JNI glue, and a
  16 KB ELF alignment check on every shipped `.so` (WO-008 gate),
  none of which exists. The traineddata language-data store is a
  separate Glenn decision (pass-2 §8.5: model data that is not GGUF —
  separate sibling store vs `Documents/.Sovereign_GGUFs` — Glenn's
  call, still open).
- **Why not needed now:** on-device OCR already ships via ML Kit
  (WO-007, `comic/ComicOcrPipeline.kt`, `com.google.mlkit:
  text-recognition:16.0.1` — bundled models, no native libs of its
  own). Tesseract would be a second OCR engine, not a missing
  capability.
- **If a future step adopts it:** (a) get Glenn's traineddata-store
  call first; (b) add Tesseract as a separate CMake native target
  (same separate-component discipline as LAME — never merged into app
  sources); (c) JNI bridge behind the existing `ComicOcrPipeline`
  engine seam so ML Kit stays the default and Tesseract is an
  alternative engine; (d) verify 16 KB ELF alignment of
  `libtesseract.so` + `libleptonica.so` in the APK on CI; (e) record
  attribution + Apache-2.0 notice in NOTICE. Do NOT adopt MuPDF
  (AGPL-3.0, verified via Librera `licenses.html` in pass 2).

## 2. Mihon WebGPU viewer factory branch — SPEC ONLY (not copied)

- **Upstream:** `mihonapp/mihon`, main `db0da613` (7 Dec 2026).
  **LICENSE: Apache-2.0** (verified live). The factory branch itself
  is Apache-2.0 code.
- **What was verified (8 Dec 2026):** `ReadingMode.kt` at `db0da613`
  — `toViewer()` branches on `highQualityRenderer` first:
  `LEFT_TO_RIGHT / RIGHT_TO_LEFT / VERTICAL → WebGpuViewer(...)`,
  `WEBTOON / CONTINUOUS_VERTICAL → WebGpuViewerContinuous(...)`,
  else the legacy pagers / `WebtoonViewer`. The viewer
  implementation is `WebGpuViewer.kt` (86 KB) plus
  `WebGpuViewerContinuous.kt`, `WebGpuSettings.kt`,
  `WebGpuShaders.kt`, `WebGpuLongStripSettings.kt`,
  `WebGpuPagedSettings.kt`, `WebGpuViewerSettings.kt`,
  `ReaderChromePages.kt` in
  `app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/webgpu/`.
- **Why not copied — three independent blockers:**
  1. **No StoryWeaver viewer to point the branch at.** Mihon's
     WebGPU viewer is an Android-View-based viewer (86 KB,
     ReaderActivity-coupled); StoryWeaver's viewport is Compose
     (`ui/ComicViewport.kt`). There is no direct port — the branch
     would map to a viewer that does not exist. Copy-A A4 already
     recorded this: "Mihon's Viewer objects … were NOT copied — the
     factory returns a StoryWeaver ViewerKind instead."
  2. **Transitive dependency is MPL-2.0, outside the permissive-only
     list.** `ca.mpreg:webgpuviewer` v60 (the version Mihon pins) —
     its own repo (`mpreg-ca/webgpuviewer`) reads MIT, but its library
     sources reference `ca.mpreg:imagedecoder` (`ImageUtil.kt`,
     `Hdr.kt`, `Image.kt`), which derives from
     `tachiyomiorg/image-decoder`, **MPL-2.0** (verified live). The
     REA guardrails allow Apache-2.0 / MIT / BSD only; MPL-2.0 is
     not on that list, and pass 2 left the `ca.mpreg` artifact
     licenses conditional for exactly this reason.
  3. **Native legs unverified:** the webgpuviewer native `.so`
     16 KB ELF alignment is unverified, and the artifact targets
     compileSdk 37 while StoryWeaver pins 35 (AGP 8.7.3 max).
- **If a future step adopts it:** (a) a StoryWeaver-native WebGPU
  viewer must exist first (Compose port or a new viewer kind —
  a design decision, not a copy); (b) resolve the MPL-2.0 transitive
  dep — either replace the imagedecoder frame path with the
  already-copied strip decoder (A1, BitmapRegionDecoder) or get a
  license call on MPL-2.0 as a dependency; (c) verify 16 KB ELF
  alignment of the native lib in the APK; (d) only then add the
  `highQualityRenderer` branch to `data/ReadingMode.kt`
  (`toViewerKind`), with the WebGPU kinds recorded in `ViewerKind`.
  The factory-branch shape is recorded here so that step does not
  have to re-locate it.

## 3. Komikku cover-based auto theme colour — SPEC ONLY (not copied)

- **Upstream:** `komikku-app/komikku`, master. **LICENSE: Apache-2.0**
  (verified live). README: "Auto theme color based on each entry's
  cover for entry View & Reader."
- **What was located (8 Dec 2026):**
  - `app/src/main/java/eu/kanade/tachiyomi/data/coil/
    MangaCoverMetadata.kt` — `setRatioAndColors()`: decodes the cover
    bitmap (subsampled) and runs `androidx.palette.graphics.Palette`
    over it; stores the dominant swatch (`dominantCoverColors`) for
    favorites and the best vibrant colour (`vibrantCoverColor`) for
    all entries. Called from `MangaCoverFetcher.fetch` every time a
    cover is displayed.
  - `app/src/main/java/eu/kanade/tachiyomi/data/coil/Utils.kt` —
    `Palette.getBestColor()` (KMK-marked, Jays2Kings): picks dominant
    vs vibrant vs muted swatch by saturation / luminance / population
    thresholds.
  - `app/src/main/java/eu/kanade/tachiyomi/ui/manga/
    MangaScreenModel.kt` — `setPaletteColor()` regenerates the
    palette on cover change; the vibrant colour becomes the screen's
    `seedColor` (line ~2022); `themeCoverBased` preference gates the
    feature (line ~242).
- **Why not copied:** StoryWeaver has no cover-image surface and no
  per-book seed-colour theme plumbing to wire the extractor into.
  `ui/LibraryScreen.kt` is text rows only (title / author / ComicInfo
  genre line / progress / badges — no cover bitmap is loaded
  anywhere), and the D5 theme profiles (`ui/ReadingTheme*`) are fixed
  per-profile colours with no per-book seed input. Copying the
  extractor + `getBestColor()` with no consumer would be dead code.
- **If a future step adopts it:** (a) add a cover-image surface
  first (library rows and/or reader chrome loading the first-page
  cover — A3 already stores a cover from the first page); (b) add
  `androidx.palette:palette-ktx` and port `setRatioAndColors()` +
  `getBestColor()` as `CoverTheme.kt` (extraction on the cover bitmap
  file, pure selection logic JVM-testable via `Palette.Swatch`
  construction); (c) add a per-book seed colour to the theme-profile
  resolution in `ReaderScreen` / `LibraryScreen` behind a
  `themeCoverBased`-style setting, default off; (d) attribution +
  Apache-2.0 notice in NOTICE. The pure selection logic is the
  copyable core; the theme application is StoryWeaver-new wiring.

## 4. LAME — registered, not integrated (PR prepared, not pushed)

- See `~/workspace/storyweaver/rea2-work/pr4-lame/` (workdir) and
  the registration PR body there. The component is recorded under
  `third_party/lame/` (README + verbatim LGPL-2.0 `COPYING`) with a
  NOTICE entry marked "registered, not linked". No LAME code is in
  the repo; the native integration (separate CMake target + JNI +
  MP3-export UI + 16 KB gate) is specced in that README. License
  verified live 8 Dec 2026: `COPYING` is LGPL-2.0 (June 1991);
  LAME 3.100 is LGPL-2.0-or-later per the project licensing
  statement and Librera `licenses.html` (pass 2, direct read).

## 5. Not copied — needs Glenn's call / other work (unchanged)

- **foliate-js (MIT)** — separable EPUB engine, but adopting it means
  a WebView-based EPUB reader path or a port, not a Kotlin copy.
  Needs Glenn's WebView-path call (pass-2 §8.4). Do NOT copy without
  it.
- **Lectern / Moon+ Reader items** — need Glenn's calls (Lectern
  binary: buy on Play + pull from his device, or accept
  vendor-confirmed only; Moon+ 10.8 binary likewise). No action taken.
- **Jadx decomp retry chain** — still running under its coordinator
  (`~/workspace/rea-cleanrooms/storyweaver/run-decomp.sh`); not
  duplicated here. No decompiled content appears in any copy PR or
  in this spec — behavioral specs only, per the REA program.
