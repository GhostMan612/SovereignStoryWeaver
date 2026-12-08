# SovereignStoryWeaver — REA Pass 2, Worker A (open-source deep pass + top-12 extension)

- **Date:** 7 Dec 2026, ~12:50–14:00 CST
- **Authorization:** Glenn, 7 Dec 2026 ~12:48 CST ("Retry rerun"); scope per `~/workspace/your_files/rea-decomp-scope-2026-12-07.md` (Glenn's (B) override 12:26–12:27 CST — decompile-proprietary belongs to **worker B, not this worker**).
- **Role:** Worker A — open-source deep pass + top-12 extension. Research + report ONLY. No builds, commits, pushes, PRs, or merges. No copy PRs opened. **No decompiling done in this pass** (no decomp ledger entries; proprietary candidates below are ideas-only from public sources, as in pass 1).
- **Method:** GitHub connector read tools ONLY (API-only — no local git clones, fetch, or checkout). Every LICENSE file read live; every pass-1 headline claim re-checked against the cited file at the current head before repeating it. Direct reads are distinguished from search-index results throughout.
- **Target repo (for license compatibility):** `GhostMan612/SovereignStoryWeaver`, **Apache-2.0** (LICENSE read live; Copyright 2026 GhostMan612). Main head at time of writing: **`54e7e867f53bb8e233e5c4a415f9229c7f996b09`** (7 Dec 2026 18:52Z, PR #42 merged). Pass-1 base was `8eab380` — main has moved substantially since (17 copy PRs, see §6).
- **Working evidence:** fetched source files kept under `~/workspace/storyweaver/src/` (per-repo subdirs) + `~/workspace/storyweaver/librera-licenses.html` (Librera `licenses.html` as received).

## 0. Count reconciliation — pass 1 lists 11 apps, not 10

Pass 1's title says "all 10 apps" and §9 ranks 10 patterns, but §0's table actually lists **11 apps**: 5 open-source (Mihon, KOReader, Librera, YACReader, FBReader) + 6 proprietary (Lectern, Moon+ Reader, ReadEra, Google Play Books, Perfect Viewer, Kindle). The "top 10" is a miscount in pass 1, not a missing app — all 11 fed the report, and §9's "top 10" is a ranking of 10 *patterns*, not 10 apps.

**Pass-1 top 10 (defined exactly, for pass 2):** the 10 apps that contribute a ranked §9 pattern or an §6 amplifier: Mihon, KOReader, Librera, YACReader, FBReader, Lectern, Moon+ Reader, ReadEra, Google Play Books, Kindle.

**Excluded from the ranked 10 (pass-1 app #11): Perfect Viewer.** All five of its patterns are parity-level except B2 (remappable gesture map, marked amplifier) — but B2's core (remappable tap zones + hardware keys) is already covered by Mihon's `ViewerNavigation` (copyable; copy PR #11 merged) and FBReader's `TapZoneMap`; its residue (binding `nextBubble`/`toggleNarration` actions) is StoryWeaver-original wiring of already-ranked patterns, not a PV-specific pattern. Its other distinctive item, the balloon magnifier, is explicitly unverified beyond its name in pass 1 §13, and its performance claims (B1) are listing-level only ("cache next and previous page"). Perfect Viewer stays covered in pass 1 and in the appendix below (§8), but is not in the pass-2 ranked 12.

**Pass-2 top 12 = pass-1 top 10 + 2 additions: Readest (#3) and Komikku (#7).** Both are open-source; both were evaluated as sources in this pass.

## 1. Ranked top 12 (with license verdict beside each)

| # | App | Repo / identity | License (read live) | Reuse verdict |
|---|---|---|---|---|
| 1 | **Mihon** | `mihonapp/mihon`, main `db0da613` (7 Dec 2026) | **Apache-2.0** (`LICENSE`, blob SHA `d9a10c0d…`) | **COPYABLE** with attribution |
| 2 | **Librera Reader** | `foobnix/LibreraReader`, master `e4431a7f` (4 Dec 2026) | **GPLv3** (`LICENSE.txt`) | IDEAS-ONLY |
| 3 | **Readest** ★ NEW | `readest/readest`, main `873c057c` (7 Dec 2026) | **AGPL-3.0** (`LICENSE`, blob SHA `dba13ed2…` — identical blob to KOReader's `COPYING`) | IDEAS-ONLY (app glue); **MIT foliate-js + Apache-2.0 PDF.js + BSD-3-Clause zip.js inside are separable permissive components** — see §4 |
| 4 | **KOReader** | `koreader/koreader`, master `37c3f538` (6 Dec 2026) | **AGPL-3.0** (`COPYING`, blob SHA `dba13ed2…`) | IDEAS-ONLY |
| 5 | **Lectern** (Hofstack) | proprietary, `nl.hofstack.lectern`, v1.48.0 | Proprietary | IDEAS-ONLY |
| 6 | **Kindle** | proprietary | Proprietary | IDEAS-ONLY |
| 7 | **Komikku** ★ NEW | `komikku-app/komikku`, master `a4e8a628` (7 Dec 2026) | **Apache-2.0** (`LICENSE`, blob SHA `d9a10c0d…` — identical blob to Mihon's `LICENSE`) | **COPYABLE** with attribution |
| 8 | **YACReader** | `YACReader/yacreader`, develop `33621e78` (5 Dec 2026) | **GPL-3.0** (`COPYING.txt`) | IDEAS-ONLY |
| 9 | **FBReader** | `geometer/FBReaderJ`, master `e83aec9f` (11 Jun **2017** — frozen) | **GPL-2.0-or-later** (per-file headers; no root LICENSE file) | IDEAS-ONLY |
| 10 | **Google Play Books** | proprietary | Proprietary | IDEAS-ONLY |
| 11 | **ReadEra** | `org.readera`, proprietary | Proprietary | IDEAS-ONLY |
| 12 | **Moon+ Reader** | `com.flyersoft.moonreader`, proprietary, v10.7 | Proprietary | IDEAS-ONLY |

Unranked appendix (pass-1 app #11): **Perfect Viewer** (proprietary, IDEAS-ONLY) — see §0 and §8. Proprietary candidates **Voice Dream Reader, Panels, @Voice Aloud Reader, Audible** were **not** evaluated by this worker — they are worker B's scope (proprietary deep pass / clean rooms).

### The 2 additions — why these two

- **Readest (#3).** The strongest single addition on StoryWeaver surface fit. It is the only candidate that ships, in one codebase, a production EPUB engine (foliate-js), CFI-anchored annotations/highlights/notes with import, a full multi-provider TTS stack (Web Speech, Edge, native) with **word-level** read-along highlighting, EPUB3 Media Overlays / paired-audiobook read-along, and KOReader progress sync — i.e. it answers the read-along-sync question more completely than Librera (sentence-level, Android-only) and KOReader (primitives only). Its AGPL-3.0 app license keeps its own glue ideas-only, but its engine core (foliate-js, MIT) is separable and permissive. It also carries two posture conflicts to fence off (cloud Edge TTS; paywalled premium voice tiers) — see §4.
- **Komikku (#7).** The only open-source manga reader that is a strict Mihon superset *and* diverges in reader-relevant ways: automatic webtoon detection, vertical chapter navigator, cover-based auto theme colour, 2-way tracker sync, grouped update entries, entry merging/migration. It is Apache-2.0, so its deltas are copyable — but it ranks below Mihon because (a) its image decoder is **behind** Mihon's (no strip decoding — verified, §5), so the highest-value comic pattern still comes from upstream Mihon, and (b) most of its unique value is network/tracker/sync features that conflict with StoryWeaver's offline/local-ownership posture. Its copyable residue is small but real: auto-webtoon detection, vertical chapter navigator, cover auto-theme.

## 2. License verification table (all direct reads, 7 Dec 2026)

| Repo | File read | Result | Blob / head note |
|---|---|---|---|
| `mihonapp/mihon` | `LICENSE` | Apache-2.0, full text read | blob SHA `d9a10c0d8e868ebf8da0b3dc95bb0be634c34bfe`; head moved since pass 1: `3ba8b8d8` → **`db0da613`** (7 Dec 2026, committer 18:49Z, "Use state-based text fields… Closes #525") |
| `koreader/koreader` | `COPYING` | AGPL-3.0, full text read | blob SHA `dba13ed2ddf783ee8118c6a581dbf75305f816a3`; head unchanged `37c3f538` |
| `foobnix/LibreraReader` | `LICENSE.txt` | GPLv3 (or later), header read verbatim | blob SHA `9aa03b39…`; head unchanged `e4431a7f` |
| `foobnix/LibreraReader` | `app/src/main/java/org/librera/LICENSE` | JSON.org license ("Good, not Evil") — covers bundled JSON code only | Trap file confirmed, as in pass 1 |
| `YACReader/yacreader` | `COPYING.txt` | GPL-3.0, full text read | blob SHA `94a9ed02…`; head unchanged `33621e78` |
| `geometer/FBReaderJ` | (no root LICENSE/COPYING) | **No root license file** — `get_file_contents` for `LICENSE` resolved only to `third-party/android-filechooser/LICENSE`. GPL-2.0-or-later rests on per-file headers (verified: `ZLTextView.java` header, Copyright 2007–2015 FBReader.ORG, "either version 2 … or (at your option) any later version") | head unchanged `e83aec9f` (2017, frozen) |
| `readest/readest` | `LICENSE` | **AGPL-3.0**, full text read | blob SHA `dba13ed2…` — byte-identical blob to KOReader's `COPYING`; head `873c057c` (7 Dec 2026 17:27Z, "fix(ai): drop a book's AI indexes and chats when its data is purged (#8449)") |
| `readest/foliate-js` (submodule of readest) | `LICENSE` | **MIT**, Copyright (c) 2022 John Factotum | Same text as Librera's vendored copy (below) |
| `komikku-app/komikku` | `LICENSE` | Apache-2.0, full text read | blob SHA `d9a10c0d…` — byte-identical blob to Mihon's `LICENSE`; head `a4e8a628` (7 Dec 2026 13:52Z) |
| `koreader/koreader-base` | `COPYING` | **AGPL-3.0**, full text read (34,520 chars) | head `0ec53521` (resolved ref for the read); root COPYING now verified — closes pass-1 open item "koreader-base licenses not verified" for the repo's own code |
| `tesseract-ocr/tesseract` (upstream of koreader-base's OCR dep) | `LICENSE` | **Apache-2.0** | Direct read of upstream repo; koreader-base vendors only build patches for tesseract, not its source (see §3) |
| `jhy/jsoup` | `LICENSE` | **MIT**, Copyright (c) 2009–2026 Jonathan Hedley | Dep used by Mihon's `EpubReader` (1.24.1 in `gradle/libs.versions.toml`) |
| `mihon/unifile` | `LICENSE` | **Apache-2.0** | Mihon's SAF file-abstraction fork (commit `08f224c8f9` in Mihon's version catalog) |
| `tachiyomiorg/image-decoder` (upstream of `ca.mpreg:imagedecoder`) | `LICENSE` | **MPL-2.0** | Direct read; the `ca.mpreg` fork artifact's own license was NOT directly read — see conditional below |
| `geometer/FBReaderJ-plugin-tts` | `SpeakActivity.java` header | GPL-2.0-or-later, Copyright (C) 2009–2011 Geometer Plus | Head `cdc06d8a` (9 Jun 2015) |

**Conditional / unverified (do not upgrade without a fresh direct check):**
- **`me.zhanghai.android.libarchive` (Mihon's libarchive binding): UNVERIFIED.** The source repo is not reachable as `zhanghai/AndroidLibarchive` (GitHub API 404 via the connector). Web search for its license returned nothing establishing the *binding's* license (only the upstream C library's BSD terms). The C library itself is BSD-2-Clause — verified via Librera's `licenses.html` (libarchive 3.8.10, BSD-2-Clause) — but the JNI binding is a different artifact. Copy PR A2 (#13, merged) copied Mihon's *glue*, not the dep; the dep-check stays open exactly as pass 1 left it.
- **`ca.mpreg:imagedecoder` / `ca.mpreg:webgpuviewer`: CONDITIONAL.** Upstream `tachiyomiorg/image-decoder` is MPL-2.0 (direct read above). The `ca.mpreg` fork/republish artifact's own license/notice was not directly read (repo not found via connector search; web search only confirms the tachiyomiorg original is MPL-2.0, search-index only). Do not adopt the `ca.mpreg` artifact without a direct license read of the published artifact. MPL-2.0 is file-level weak copyleft; as a separate library it would not infect the Apache-2.0 target, but that assessment is conditional on the direct read.
- **No HTTP 429 encountered anywhere in this pass.** No verdict was marked conditional for rate-limit reasons.

## 3. Deep pass — per-candidate notes (open-source only)

### 3.1 Mihon — main `db0da613` (moved since pass 1)

Spot-checks re-run at the new head — **all pass-1 headline claims confirmed**:
- **Strip decoding:** `app/src/main/java/eu/kanade/tachiyomi/data/coil/ImageDecoder.kt` — `STRIP_BYTES = 4 * 1024 * 1024` (L192), `MAX_PAGE_BYTES = 128 * 1024 * 1024` (L194), `MAX_STRIP_WIDTH = 4096` (L196), `stripDecodes = Semaphore(1)` (L199), power-of-two sample size preserved per strip (L102–104). Verbatim constants match pass 1.
- **Reading-mode factory:** `…/ui/reader/setting/ReadingMode.kt` — flags L2R `0x01` / R2L `0x02` / VERTICAL `0x03` / WEBTOON `0x04` / CONTINUOUS_VERTICAL `0x05`, `MASK = 0x07`. **Quirk confirmed at the new head:** `CONTINUOUS_VERTICAL -> WebtoonViewer(activity, isContinuous = false)`. **New since pass 1:** the factory now branches on `highQualityRenderer` — when on, modes map to `WebGpuViewer` / `WebGpuViewerContinuous(useGap = …)` instead of the pager/webtoon viewers. The WebGPU path is therefore no longer just a dep note; it is wired into the mode factory. Copying the factory shape must preserve that branch or deliberately drop it (16 KB + `ca.mpreg:webgpuviewer` dep-check still open).
- **Archive reading:** `core/archive/src/main/kotlin/mihon/core/archive/ArchiveReader.kt` — `Os.mmap(0, size, PROT_READ, MAP_PRIVATE, …)` + `Os.munmap` on close; lazy `ArchiveInputStream` over the mapping. mmap claim confirmed.
- **EPUB spine:** `core/archive/…/EpubReader.kt` — `META-INF/container.xml` → `rootfile full-path` → OPF document via Jsoup XML parser; fallback `OEBPS/content.opf`. Spine-order claim confirmed.
- **Tap zones:** `…/ui/reader/viewer/ViewerNavigation.kt` — invertible regions (horizontal/vertical inversion), RTL flip (`isReversed`: right side goes back), debug colours per region (`MENU 0xCC95818D`, `PREV 0xCCFF7733`, `NEXT 0xCC84E296`, `LEFT 0xCC7D1128`, `RIGHT 0xCCA6CFD5`). Confirmed.
- **Dep versions (from `gradle/libs.versions.toml` at head):** `me.zhanghai.android.libarchive:library`, `ca.mpreg:imagedecoder`, `org.jsoup:jsoup:1.24.1`, `com.github.mihon:unifile:08f224c8f9`, `ca.mpreg:webgpuviewer:60`, Coil 3.6.3. Licenses: jsoup MIT ✓, unifile Apache-2.0 ✓, libarchive binding unverified, imagedecoder/webgpuviewer conditional (see §2).
- **Not re-read this pass (carried forward as pass-1-verified):** `LibraryPreferences.kt`, `StorageStep.kt`, `ReaderContentOverlay.kt`, `ChapterRecognition.kt`, `LocalSource.kt`, `SetMangaViewerFlags.kt`, `ArchivePageLoader.kt`, `EpubPageLoader.kt`, `Archive.kt`, `PagerViewer.kt`. Their substance is already landed in merged copy PRs A1–A4 / D1–D4 / D6 (§6); no reason to doubt, but a future pass should re-verify them at the moved head before any *new* Mihon copy.

### 3.2 KOReader — master `37c3f538` (unchanged) + koreader-base

- **Panel detection:** `frontend/document/koptinterface.lua` L797 `getPanelFromPage`, L808 `kc:getPanelFromPage(ges)` — confirmed. `frontend/apps/reader/modules/readerhighlight.lua` L1683 `getPanelFromPage(hold_pos.page, hold_pos)` + L1685 `drawPagePart(hold_pos.page, rect, 0)` — long-press → panel rect → rendered part, confirmed exactly at the pass-1 line.
- **OCR fallback chain:** `koptinterface.lua` L880 `getOCRWord`, L930 `getNativeOCRWord`, L915/L949 `kc.getTOCRWord`, L867 `kc:findPageBlocks`; `getOCRText` stub "Not implemented yet" at **L971** (pass 1 said L967–972 — same stub, line drifted by a few lines). `readerhighlight.lua` L2019–2026: `getOCRText` → fall back per-word via `getOCRWord`, with the comment "getOCRText is not implemented in some document backends, but getOCRWord is implemented everywhere" — confirmed verbatim.
- **XPointer/CFI anchor:** `frontend/document/credocument.lua` — `getTextFromXPointer` L987, `getTextFromXPointers` L993, `extendXPointersToSentenceSegment` L998, `setFontFace` L1054 with the `CalcMatch` comment (L1062, referencing `crengine/src/lvfntman.cpp LVFontDef::CalcMatch()`). Confirmed in substance (pass-1 line range L879–924 covers the call sites around L796–805, definitions at L987+).
- **Provider registry weights:** `frontend/document/pdfdocument.lua` L372–376 CBR/CBT/CBZ weight 100, L380–381 EPUB 50, L386 PDF 100, L392 XPS 100; `credocument.lua` L1614–1616 EPUB 100, L1607–1613 azw/chm/doc/docx 90, L1648 zip 10. **All pass-1 weight claims confirmed exactly.** Registry mechanism (`documentregistry.lua` L31 `addProvider`, default weight 100, highest-weight-first ordering) confirmed.
- **Reading statistics:** `plugins/statistics.koplugin/main.lua` — `MAX_PAGETURNS_BEFORE_FLUSH = 50` (L28), `DEFAULT_MAX_READ_SEC = 120` (L30), "flush to db every 50 page turns" (L2626). Confirmed.
- **koreader-base licenses (pass-1 open item — now closed for the repo's own code):** root `COPYING` is AGPL-3.0 verbatim. `.gitmodules` lists a single submodule: `thirdparty/kpvcrlib/crengine` (`https://github.com/koreader/crengine.git`). `thirdparty/` holds ~60 engine dirs (mupdf, tesseract, djvulibre, libk2pdfopt, leptonica, freetype2, harfbuzz, libarchive, …) — but `thirdparty/tesseract/` and `thirdparty/mupdf/` contain **only CMakeLists + patches**; engine sources are fetched at build time, so per-engine licenses cannot be read from koreader-base itself. Verified instead: **Tesseract upstream is Apache-2.0** (direct LICENSE read, `tesseract-ocr/tesseract`); **MuPDF 1.28.5 is AGPL-3.0** (direct read of Librera's vendored `licenses.html`, §3.3). Do not adopt any other koreader-base engine without a direct upstream license read each.
- **Not re-read this pass (pass-1-verified, carried forward):** `readertypeset.lua`, `readerview.lua` tap zones, `readerdictionary.lua`, `credocument.lua` font-fallback/hyphenation/CSS layers beyond the greps above.

### 3.3 Librera Reader — master `e4431a7f` (unchanged)

- **TTS-to-file:** `app/src/main/java/com/foobnix/tts/TTSRecorder.java` (525 lines) — `PART_TIMEOUT_MS` 5 min (L58), `recordPage` (L229), sentence-boundary `split(text, max(500, getMaxSpeechInputLength() - 100))` (L231), atomic `.tmp` + `renameTo` publish with double-retry (L233, L263–266), `synthesize` via `synthesizeToFile` (L317), `toMp3` (L413), `toWav` (L460) + hand-rolled `wavHeader` (L493). **All pass-1 claims confirmed line-for-line.**
- **Read-along sync:** `TTSService.java` (1,530 lines) — `speakPage` L1255, `ReadingHighlight.prepare` L1331, `onStart` → `ReadingHighlight.show(...)` L1337–1345, `onDone` L1360. `ReadingHighlight.java` — `PREFIX = 24` (L29), backward `lastIndexOf(prefix, …)` search over laid-out words (L64). **Confirmed.** `onRangeStart` repo-wide: **0 hits, re-verified by code search** (pass-1 claim holds).
- **Engine integration:** `TTSEngine.java` (925 lines) — `FINISHED_SIGNAL = "Finished"` (L62), `STOP_SIGNAL = "Stoped"` [sic] (L63), `UTTERANCE_ID_DONE = "LirbiReader"` (L64), `generation` counter (L76, L191, L241–267), `resolveUsableEngine` (L297), `speekLocked` (L396) with `playSilence` separators (L438–474). **Confirmed exactly.**
- **`licenses.html` — pass-1 open items RESOLVED (direct read, full table saved to `~/workspace/storyweaver/librera-licenses.html`):**
  - MuPDF **1.28.5, AGPL-3.0**; DjVuLibre 3.5.28, GPL-2.0-or-later; libmobi 0.12, LGPL-3.0-or-later; hqx 1.2, LGPL-2.1-or-later; **LAME 3.100, LGPL-2.0-or-later** (pass-1 "LAME COPYING unverified" → now verified as LGPL-2.0-or-later; still ideas-only as app code, usable only as a separate LGPL component — see §7); libwebp 1.3.2, BSD-3-Clause; **libarchive (ZIP, RAR, RAR5) 3.8.10, BSD-2-Clause**; EBookDroid GPL-3.0; wmf2svg Apache-2.0; PBKDF2 LGPL-2.1-or-later; opendocument.java "not declared"; DragLinearLayout / HSV picker / android-lame JNI Apache-2.0.
  - Dependencies: **jsoup 1.22.2, MIT**; juniversalchardet MPL-1.1/GPL-3.0/LGPL-3.0; glide BSD-2-Clause + Apache-2.0; commonmark BSD-2-Clause; okhttp/okio/guava/greenDAO/eventbus Apache-2.0.
  - **foliate: 0 mentions in `licenses.html`.** The foliate license is resolved separately: Librera vendors foliate-js under `app/src/main/assets/foliate/foliate/` with its own `LICENSE.txt` — **MIT, Copyright (c) 2022 John Factotum** (direct read). Files vendored: `view.js`, `epub.js`, `epubcfi.js`, `fixed-layout.js`, `overlayer.js`, `paginator.js`, `progress.js`, `search.js`, `text-walker.js`, `vendor/`, plus Librera's own `librera-bridge.js` / `librera.html`. So: **foliate-js itself is MIT and separable; Librera's Java glue around it (`FoliateContext.java` etc.) is GPLv3 ideas-only.** Pass-1's "foliate-js license unverified — check before depending on it" is now closed: MIT, verified twice (Librera vendored copy + Readest fork, §3.4).
- **Not re-read this pass (pass-1-verified, carried forward):** `BookType.java`, `EpubExtractor.java`, `FileMeta.java`, `AppState.java`, `BookCSS.java`, `PdfContext.java`, `FoliateContext.java` internals, `TTSRecordDialog.java`.

### 3.4 Readest — main `873c057c` ★ NEW

- **Identity:** `readest/readest`, TypeScript + Rust (Tauri + Next.js), 27.1k stars, 1,998 forks, updated 7 Dec 2026. Apps: `apps/readest-app` (reader), `packages/foliate-js` (submodule → `github.com/readest/foliate-js`, its own fork of John Factotum's foliate-js), `packages/js-mdict`, `packages/qcms` (Mozilla pdf.js qcms), `packages/tauri`, `packages/simplecc-wasm`, `packages/swift-rs`. Desktop + mobile + web.
- **License split (the key finding):** app repo is **AGPL-3.0** (LICENSE read), but the engine is MIT foliate-js (LICENSE read in the fork: MIT, © 2022 John Factotum — byte-identical text to Librera's vendored copy). README's own credits list: foliate-js MIT, zip.js BSD-3-Clause, fflate MIT, PDF.js Apache-2.0, Tauri MIT, Next.js MIT. So the *engine* is permissive and separable; Readest's own TypeScript glue (annotation providers, TTS controller, sync, AI) is AGPL ideas-only.
- **EPUB engine:** `apps/readest-app/src/app/reader/components/FoliateViewer.tsx` on the foliate-js submodule (753 code-search hits for "foliate" repo-wide). Multi-format per README: EPUB, PDF, MOBI, KF8 (AZW3), FB2, CBZ, TXT, HTML, MD.
- **Annotations (the pass-1 gap it closes):** `apps/readest-app/src/services/annotation/providers/foliate.ts` — imports Foliate's per-book JSON data file (`com.github.johnfactotum.Foliate/<identifier>.json`) into Readest `BookNote`s: CFI-anchored (`value` = CFI), colour mapping (yellow/orange/red/magenta→violet/aqua→blue/lime→green/underline/squiggly/strikethrough), stable md5 IDs (`foliate:<hash>:<type>:<cfi>`, 7 chars) so re-imports deduplicate, ISO-8601 created/modified parsing. README: highlights, bookmarks, notes + instant mode. **This is the only candidate with a shipped CFI-anchored annotation model plus a cross-app import path** — the direct analogue for StoryWeaver's span-anchored bookmarks (C4, open draft #43), and a source for annotation import/export shape.
- **TTS stack (the deepest in any candidate):** `apps/readest-app/src/services/tts/` — `TTSController.ts`, `TTSSessionManager.ts`, `TTSClient.ts`, `BufferedTTSClient.ts`, `EdgeTTSClient.ts`, `NativeTTSClient.ts`, `WebSpeechClient.ts`, `TTSDownloader.ts`, `ttsDownloadManager.ts`, `SectionTimeline.ts`, `wordHighlight.ts`, `wordPronouncer.ts`, `voiceLibrary.ts`, `voiceGroups.ts`, `voicePreview.ts`, `timeStretch.ts` (+ worker), `mediaOverlay/`, `pairedAudiobook.ts`, `downloadChapters.ts`, `ttsDuration.ts`. `types.ts` (read): `TTSGranularity = 'sentence' | 'word'`, `TTSHighlightGranularity = 'word' | 'sentence'`, `TTSMediaMetadataMode = 'sentence' | 'paragraph' | 'chapter'`, `TTSVoice` with `tier?: 'plus' | 'pro'` (paywalled premium voices), `variant?: 'multilingual' | 'expressive'`, `gender`, `MULTILINGUAL_LANG = 'mul'`, `TTSMark {offset, name, text, language}`. README: "smooth, multilingual narration — even within a single book"; **read-along narration via EPUB3 Media Overlays with timed highlighting, or paired reflowable EPUB + DRM-free MP3/M4A/M4B**; Storyteller option for generating phrase-aligned EPUBs. **This is the only candidate with shipped word-level read-along + paired-audiobook + media-overlay support.** Its provider-registry shape (Web Speech / Edge / native clients behind one controller) is the clean-room model for StoryWeaver's `AndroidTtsSpeaker` + GGUF narration split.
- **Sync:** KOReader sync implemented (`apps/readest-app/src/pages/api/kosync.ts`, 207 code-search hits for "kosync") — progress, notes, bookmarks with KOReader devices; plus own cross-platform sync (book files, progress, notes, bookmarks). Both are account/cloud sync — posture conflict, ideas-only for the *protocol shape*, not adoptable as a service.
- **Other README features relevant to StoryWeaver:** full-text search (in-book + across shelf), dictionary/Wikipedia lookup with Yomitan ZIP/RDICT import, parallel read (split-screen two books), translate (DeepL/Yandex — keyed, not adoptable), code syntax highlighting, OPDS/Calibre, web-page clipping / web-novel import, library management, accessibility (keyboard nav, VoiceOver/TalkBack/NVDA/Orca), focus aids (reading ruler, paragraph-by-paragraph mode, speed reading).
- **Posture conflicts (do not adopt as-is):** Edge TTS is a Microsoft cloud service (online, account/key-shaped); premium voice tiers (`plus`/`pro`) are a paywall (conflicts with WO-006 trial model); DeepL/Yandex translate and cloud sync need accounts/keys. The TTS *architecture* (provider registry, sentence/word granularity, SectionTimeline, wordHighlight) transfers; the cloud providers do not.
- **Not read in depth (unverified):** `wordHighlight.ts` mechanism (word-boundary source — utterance events vs precomputed timings — not established); the AI features behind head commit #8449 ("drop a book's AI indexes and chats when its data is purged" — AI indexes/chats exist, behaviour not read); per-book `BookConfig` scope semantics (config exists; global-vs-per-book fallback not traced); `FoliateViewer.tsx` internals. These are flagged untested, not asserted.

### 3.5 Komikku — master `a4e8a628` ★ NEW

- **Identity:** `komikku-app/komikku`, Kotlin, 5.1k stars, 351 forks. "Free and open source manga reader … based off TachiyomiSY & Mihon/Tachiyomi … regularly take features/updates from Mihon or other forks like SY, J2K and Neko." Same module layout as Mihon (`app`, `core`, `data`, `domain`, `source-local`, `source-api`, `core-metadata`, `presentation-core`, …).
- **Divergence that matters — the decoder is BEHIND Mihon:** Komikku has no `ImageDecoder.kt` with strips. Its decoder is `app/src/main/java/eu/kanade/tachiyomi/data/coil/TachiyomiImageDecoder.kt` (read in full): single-shot `ImageDecoder.newInstance(…).decode(sampleSize)` via the `ca.mpreg` imagedecoder dep, with AVIF/JXL/HEIF applicability + a CbzCrypto cover-stream path (`// SY -->` markers). **Code search for `STRIP_BYTES` in Komikku: 0 hits.** So Komikku never picked up Mihon's strip decoding (copy A1, PR #10 merged) — StoryWeaver already has the better version. Do NOT copy Komikku's decoder.
- **Shared with Mihon (verified present):** `core/archive/…/ArchiveReader.kt` exists at the same Mihon path (filename search hit) — the mmap+libarchive glue shape is shared, so A2's value is not duplicated here.
- **Unique features (README, "Komikku's unique features" — read in full):** Suggestions (source-site recommendations for all sources); hidden categories; **auto theme colour from each entry's cover** (entry view + reader); app custom theme with colour palettes; bulk-favourite; **Feed for all sources (20 items)** + Feed backup/restore/sync/re-order; fast browsing for large libraries; grouped entries in Update tab (J2K-inspired); update notification with manga cover; **auto 2-way sync progress with trackers**; saved-search chips; panorama cover; merge multiple library entries; range-selection for migration; repo enable/disable; update-error screen + migrate-away; to-be-updated screen; source search + NSFW filter; long-click add/remove anywhere; docking Read/Resume button left/right; in-app progress banner (library syncing / backup restoring / updating); auto-install app update; configurable refresh interval from downloaded storage. From SY: **automatic webtoon detection** (reader switches to webtoon mode automatically), manga recommendations (MAL/AniList/Neko Similar), lewd filter, tracking filter, search tracking status, manga info edit, cover view + share/save, source migration, batch extension import, E-Hentai/ExHentai features. From Mihon: local reading, configurable reader with multiple viewers/directions, trackers (MAL/AniList/Kitsu/MangaUpdates/Shikimori/Bangumi), OPDS, backups.
- **CHANGELOG (read, head section):** Unreleased entries are mostly Mihon upstream cherry-picks (Hikka + MangaBaka trackers, resumable image downloads, vertical chapter navigator height setting + which readers use it — Mihon PR #3528, Komga tracker fixes, non-system SAF provider fix #3530). v0.20.0 dated 2026-06-27. The changelog confirms Komikku tracks Mihon closely — its deltas are incremental, not architectural.
- **Copyable residue (Apache-2.0):** auto-webtoon detection; vertical chapter navigator; cover-based auto theme colour. Tracker/sync/feed features are network-shaped and conflict with offline posture — deliberately not copied. **Caveat: the source files for the three copyable patterns were NOT located in this pass** (README/CHANGELOG-level identification only) — a locating read must precede any copy PR; no file paths are asserted for them here.
- **Not verified:** whether Komikku's `ReadingMode`/viewer factory matches Mihon's current head (including the WebGPU branch); Komikku's library DB shape vs Mihon's `manga.sq`.

### 3.6 YACReader — develop `33621e78` (unchanged)

- **Metadata (37 fields — counted, confirmed):** `common/descriptive_comic_metadata.h` — title, number, isBis, count, volume, storyArc, arcNumber, arcCount, genere [sic], writer, penciller, inker, colorist, letterer, coverArtist, date (dd/mm/yyyy, parts can be empty), publisher, format, color (bool), ageRating, synopsis, characters, notes, comicVineID, editor, imprint, teams, locations, series, alternateSeries, alternateNumber, alternateCount, languageISO, seriesGroup, mainCharacterOrTeam, review, tags = **37**. Plus getters for writers/pencillers/inkers/colorists/letterers/coverArtists/editors/imprint/characters/teams/locations/tags/storyArc/alternateSeries. Confirmed.
- **Magnifier:** `YACReader/magnifying_glass.h` (read in full) — circular mode (diameter = wider logical dimension, square display widget, logical size untouched), bezel ring to hide the aliased circular-mask edge, persisted logical size (`MAG_GLASS_SIZE` — the only persisted value), wheel/scroll **accumulation** (sums signed angle delta, steps only past a threshold — trackpad-friendly; a real mouse wheel still steps once per 120-unit notch), grow/shrink width/height, zoom in/out, size up/down, `sizeChanged`/`zoomChanged` signals. Pass-1 claims confirmed with richer detail than pass 1 recorded.
- **Double-page layout:** `YACReader/double_page_layout.h` — "pure function of what is known about the pages, it does not keep any navigation history"; runs paired in order from the start; the run before the user anchor is "paired backwards from it, so the lone page of an odd run is placed far from the user"; `keepView` / `keepDisplayedView` pin the seen view so newly learned page sizes never reflow it; an anchor on a page that already starts a view changes nothing. Confirmed.
- **EPUB index-first scan:** `common/epub_page_index.h` — `PageIndex { pages[], fixedLayout, coverPath, error }`, `ScanInfo { pageCount, coverArchiveIndex, error }`, `readPageIndex` / `readScanInfo` taking a `FileReader` + `ImageFilter`. Confirmed exactly.
- **Not re-read this pass (pass-1-verified, carried forward):** `smart_list.h`, `query_lexer.h`/`query_parser.h`, `viewer.h` pinch anchor, `comic_db.h`/`comic_record.h`, `xml_info_parser`, themes, `configuration.h`.

### 3.7 FBReader — master `e83aec9f` (frozen 2017) + TTS plugin

- **RESOLVED — pass-1's open item on TTS-plugin highlighting:** `geometer/FBReaderJ-plugin-tts`, head `cdc06d8a` (9 Jun 2015), `src/org/geometerplus/fbreader/plugin/tts/SpeakActivity.java` (read in full) **DOES highlight the spoken paragraph.** `highlightParagraph()` (L317–324) calls `myApi.highlightArea(new TextPosition(myParagraphIndex, 0, 0), new TextPosition(myParagraphIndex, Integer.MAX_VALUE, 0))`, invoked from `gotoPreviousParagraph()` (L390) and the next-paragraph path; `onUtteranceCompleted` (L305–309) chains paragraphs with `UTTERANCE_ID = "FBReaderTTSPlugin"` (L41); speech rate is an exponential slider mapping `pow(2.0, (progress - 100.0) / 75)` (L154); prev/next paragraph buttons skip empty paragraphs. So the FBReader read-along spine is: paragraph cursor + utterance-completed chaining + API paragraph highlight — a third, simpler sync shape beside Librera's (sentence rects) and Readest's (word timings). GPL-2.0-or-later header confirmed in the file (Copyright 2009–2011 Geometer Plus). Clean-room only.
- **Word cursor:** `fbreader/app/src/main/java/org/geometerplus/zlibrary/text/view/ZLTextView.java` (59,339 chars) — GPL-2.0-or-later header (Copyright 2007–2015 FBReader.ORG); `preparePaintInfo` called on the current page from multiple paths (L98–137), consistent with the triple-page buffering shape pass 1 recorded. (Line-level `turnPage`/`computeTextPageNumber` cites from pass 1 not re-grepped; carried forward.)
- **Not re-read this pass (pass-1-verified, carried forward):** `Bookmark.java`, `FormatPlugin.java`, `PluginCollection.java`, `TapZoneMap.java`, `ColorProfile.java`, `ZLTextBaseStyle.java`, `SQLiteBooksDatabase.java`, `FBView.java`, library trees, sync.

## 4. New patterns worth ranking (from the 2 additions)

| # | Pattern | Source | Touches | Reuse | Gap closed |
|---|---|---|---|---|---|
| R1 | Word-level read-along + paired-audiobook + Media Overlays — TTS provider registry (Web Speech / Edge / native) behind one controller, `SectionTimeline`, sentence/word granularity types, `TTSMark` offsets | Readest `services/tts/` + `types.ts` | `ai/LocalNarrationEngine.kt`, `ai/AndroidTtsSpeaker.kt`, reader UI | IDEAS-ONLY (AGPL-3.0) — clean-room; Edge provider + premium tiers excluded (cloud/paywall) | Narration read-along sync at word granularity (beyond Librera's sentence rects) |
| R2 | CFI-anchored annotations + cross-app import — Foliate JSON → `BookNote`, md5 stable IDs for dedup, colour→style mapping | Readest `services/annotation/providers/foliate.ts` | `data/Bookmarks.kt`, new annotation import | IDEAS-ONLY (AGPL-3.0) — clean-room | Annotation import/export; complements C4 span bookmarks |
| R3 | foliate-js EPUB engine as a separable MIT library (view/paginator/epubcfi/search/text-walker) | Readest fork `readest/foliate-js` + Librera vendored `app/src/main/assets/foliate/foliate/` | `data/EpubParser.kt`, reader UI (WebView path) | **COPYABLE as a vendored JS library** (MIT, © 2022 John Factotum, attribution) | EPUB text path with CFI + search — but needs a WebView reader decision (Glenn's call) |
| R4 | KOReader progress sync protocol (kosync) — progress/notes/bookmarks with KOReader devices | Readest `pages/api/kosync.ts` | Sync design only | IDEAS-ONLY (AGPL-3.0) — protocol shape only; cloud service not adoptable | Cross-device position (local-first design still owed) |
| R5 | Automatic webtoon detection — reader switches to webtoon mode when the chapter is a webtoon | Komikku (via SY) | `ui/ComicViewport.kt`, `ui/ReaderScreen.kt` | **COPYABLE** (Apache-2.0) | Reader mode that adapts to content instead of a per-book setting |
| R6 | Vertical chapter navigator (configurable height; per-reader enablement) | Komikku CHANGELOG (Mihon PR #3528) | `ui/ReaderScreen.kt`, `ui/ComicViewport.kt` | **COPYABLE** (Apache-2.0) | Chapter scrubbing inside the reader |
| R7 | Cover-based auto theme colour (entry view + reader) | Komikku README unique features | `ui/ReaderScreen.kt`, `ui/LibraryScreen.kt` | **COPYABLE** (Apache-2.0) | Theme that matches the book (Godot-room mood adjacent) |
| R8 | Tesseract as the OCR engine (Apache-2.0 upstream) + MuPDF AGPL fence | koreader-base thirdparty (sources fetched at build) + Librera `licenses.html` | New `data/ComicOcr.kt`, import path | Tesseract: **component candidate** (Apache-2.0, separate native lib, 16 KB check owed); MuPDF: **do not adopt** (AGPL-3.0) | Panel OCR engine choice — KOReader gives the contract, Tesseract gives the engine |

## 5. Pass-1 spot-check results (summary)

| Claim (pass 1) | Re-check | Result |
|---|---|---|
| Mihon strip constants (4 MB / 128 MB / 4096 / Semaphore(1)) | `ImageDecoder.kt` at head `db0da613` | **Confirmed verbatim** |
| Mihon ReadingMode flags + `CONTINUOUS_VERTICAL → WebtoonViewer(isContinuous=false)` | `ReadingMode.kt` at head | **Confirmed**; plus new `highQualityRenderer` → WebGpuViewer branch (not in pass 1) |
| Mihon mmap archive + EPUB container→OPF spine | `ArchiveReader.kt`, `EpubReader.kt` | **Confirmed** |
| Mihon invertible tap zones + RTL flip + debug colours | `ViewerNavigation.kt` | **Confirmed** |
| KOReader `getPanelFromPage` L797–812 + `drawPagePart` long-press L1683 | `koptinterface.lua`, `readerhighlight.lua` | **Confirmed exactly** |
| KOReader OCR chain + `getOCRText` stub | `koptinterface.lua`, `readerhighlight.lua` L2019–2026 | **Confirmed** (stub now L971; pass 1 said L967–972) |
| KOReader XPointer/CFI + `setFontFace` CalcMatch | `credocument.lua` | **Confirmed** |
| KOReader registry weights (CBR/CBZ/PDF/XPS 100, EPUB 50/100) | `pdfdocument.lua`, `credocument.lua` | **Confirmed exactly** |
| KOReader stats (120 s cap, flush every 50 turns) | `statistics.koplugin/main.lua` | **Confirmed** (`MAX_PAGETURNS_BEFORE_FLUSH = 50`, `DEFAULT_MAX_READ_SEC = 120`) |
| Librera TTSRecorder (5-min timeout, `.tmp`+rename, RIFF join) | `TTSRecorder.java` | **Confirmed line-for-line** |
| Librera read-along (`speakPage` L1255, `onStart` → highlight) | `TTSService.java`, `ReadingHighlight.java` | **Confirmed** (L1255, L1331, L1337–1345) |
| Librera `onRangeStart` 0 hits repo-wide | Code search | **Confirmed (0 hits)** |
| Librera TTSEngine utterance-ID state machine | `TTSEngine.java` | **Confirmed** (`Finished`/`Stoped`/`LirbiReader`, generation counter, `speekLocked` L396) |
| Librera LAME / foliate-js licenses unverified | `licenses.html` + vendored `LICENSE.txt` | **RESOLVED: LAME 3.100 LGPL-2.0-or-later; foliate-js MIT © 2022 John Factotum** |
| YACReader 37-field metadata | `descriptive_comic_metadata.h` | **Confirmed (counted 37)** |
| YACReader loupe + double-page pure function | `magnifying_glass.h`, `double_page_layout.h` | **Confirmed** (richer detail: trackpad accumulation, bezel ring) |
| YACReader EPUB index-first scan | `epub_page_index.h` | **Confirmed exactly** |
| FBReader TTS plugin highlight behaviour | `SpeakActivity.java` at plugin head `cdc06d8a` | **RESOLVED: YES, it highlights the spoken paragraph** (`highlightParagraph` L317–324 via `highlightArea`) |
| FBReader GPL-2.0-or-later headers | `ZLTextView.java` | **Confirmed** |
| koreader-base licenses unverified | `COPYING` + `thirdparty/` listing | **RESOLVED for repo code: AGPL-3.0**; per-engine licenses need upstream reads (Tesseract Apache-2.0 ✓, MuPDF AGPL-3.0 ✓ via Librera) |

**No pass-1 headline claim was contradicted.** Two line-number drifts (KOReader stub L971 vs L967–972; credocument call-site vs definition lines) and one head move (Mihon) are the only corrections.

## 6. Copy-ledger input (live PR state checked 7 Dec 2026, ~13:30 CST)

StoryWeaver main head: `54e7e867` (PR #42 merged). All 17 pass-1 copy PRs checked live via the GitHub connector:

| Pass-1 copy | PR | State (live) | Note |
|---|---|---|---|
| A1 strip decoding (Mihon) | #10 | **Merged** | — |
| A2 mmap + libarchive lazy streams (Mihon) | #13 | **Merged** | Dep-check on the `me.zhanghai` binding still open (§2) |
| A3 ComicInfo.xml + chapter recognition (Mihon) | #22 | **Merged** | — |
| A4 per-title flags + ReadingMode factory (Mihon) | #27 | **Merged** | Head has since added the WebGPU branch (§3.1) — not in the copy |
| B1 TTS-to-file (Librera, clean-room) | #35 | **Merged** | — |
| B2 sentence read-along sync (Librera, clean-room) | #36 | **Merged** | — |
| B3 Lectern narration features (clean-room) | #37 | **Merged** | — |
| C1 panel detection + hold-to-zoom + Bubble Zoom (clean-room) | #23 | **Merged** | — |
| C2 X-Ray entity index (Kindle, clean-room) | #34 | **Merged** | — |
| C3 format-plugin seam + registry + word cursor (clean-room) | #41 | **Merged** | — |
| C4 span-anchored versioned bookmarks (FBReader, clean-room) | **#43** | **OPEN draft, head `b102495b`, NOT merged** | Branch `copy-c/c4-bookmarks`, base main `f64781d`. Combined status: **pending, 0 statuses, 0 check runs reported** — no CI on the head as read. `mergeable_state` was **not returned** by the connector — do NOT treat as clean/dirty; coordinator to verify before any merge decision. Files include `app/src/main/assets/schema/user_state_v1.sql` (span columns, `deleted_bookmark_ids` tombstones) + new `app/src/main/kotlin/com/sovereign/storyweaver/data/Bookmarks.kt` (290 lines). This is the last unmerged pass-1 copy PR; the in-order C2→C3→C4 sequence is otherwise complete. |
| D1 tap-zone map (Mihon) | #11 | **Merged** | — |
| D2 fit modes + dual-page (Mihon) | #12 | **Merged** | — |
| D3 TriState library filters + badges (Mihon) | #14 | **Merged** | — |
| D4 SAF onboarding step (Mihon) | #21 | **Merged** | — |
| D5 theme profiles (FBReader + Lectern, clean-room) | #26 | **Merged** | — |
| D6 brightness-as-dimming-overlay (Mihon) | #29 | **Merged** | — |

Other open StoryWeaver PRs at check time (not copy PRs, listed so the ledger isn't mistaken for the whole queue): #49, #48, #46, #45, #44 (fixes), #31 (Godot 4 Profiling handbook, draft). PR #47 (tap-zone wiring fix) and #42 (entity_facts at import) merged since pass 1.

### New ledger entries (pass-2 candidates — "copyable under StoryWeaver auto-copy, not yet copied")

| Pattern | Source file + license | StoryWeaver file it would touch | Status |
|---|---|---|---|
| WebGPU viewer branch in the mode factory (`highQualityRenderer` → `WebGpuViewer`/`WebGpuViewerContinuous`) | Mihon `…/ui/reader/setting/ReadingMode.kt`, Apache-2.0 | `ui/ReaderScreen.kt`, `ui/ComicViewport.kt` | Copyable, **not yet copied**; dep-check `ca.mpreg:webgpuviewer` + 16 KB gate first |
| Auto-webtoon detection | Komikku (SY feature), Apache-2.0 — **source file not yet located** (README-level only) | `ui/ComicViewport.kt`, `ui/ReaderScreen.kt` | Copyable, **not yet copied**; locating read owed before any copy PR |
| Vertical chapter navigator | Komikku CHANGELOG (Mihon PR #3528), Apache-2.0 — **source file not yet located** | `ui/ReaderScreen.kt`, `ui/ComicViewport.kt` | Copyable, **not yet copied**; locating read owed |
| Cover-based auto theme colour | Komikku README unique features, Apache-2.0 — **source file not yet located** | `ui/ReaderScreen.kt`, `ui/LibraryScreen.kt` | Copyable, **not yet copied**; locating read owed |
| foliate-js EPUB engine as a vendored JS library (view/paginator/epubcfi/search/text-walker) | `readest/foliate-js` + Librera `app/src/main/assets/foliate/foliate/`, **MIT © 2022 John Factotum**, attribution kept | `data/EpubParser.kt`, reader UI (WebView path) | Copyable as a library, **not yet copied**; needs Glenn's call on a WebView reader path (StoryWeaver is Kotlin/Compose; this is a JS engine, not a Kotlin copy) |
| jsoup as a dependency (EPUB/OPF parsing) | `jhy/jsoup`, **MIT** © 2009–2026 Jonathan Hedley; used by Mihon `EpubReader` 1.24.1 | `data/EpubParser.kt` / `data/CbzParser.kt` (EPUB path) | Permissive dep, **not yet recorded as adopted**; copy phase to confirm whether StoryWeaver already declares it |
| Tesseract OCR engine (native component, not a code copy) | Upstream `tesseract-ocr/tesseract`, **Apache-2.0** | New `data/ComicOcr.kt`, import path | Component candidate, **not adopted**; 16 KB check + traineddata store decision owed (traineddata is not GGUF — separate store is Glenn's call) |
| LAME MP3 encode (native component, not a code copy) | LAME 3.100, **LGPL-2.0-or-later** (Librera `licenses.html`) | `ai/LocalNarrationEngine.kt` (export path) | Separate-component candidate only, **not adopted**; WAV/`MediaCodec` preferred per pass 1 |

### Deliberately NOT copied (pass-2 additions)

- Komikku's `TachiyomiImageDecoder.kt` — behind Mihon's strip decoder (A1 already merged the better version); copying it would regress viewport perf.
- Komikku 2-way tracker sync, Feed sync, Suggestions/recommendations, source migration — network/account-shaped; conflict with offline/local-ownership posture.
- Readest Edge TTS provider, premium voice tiers (`plus`/`pro`), DeepL/Yandex translate, cloud sync — cloud/account/paywall; architecture transfers, providers do not.
- Readest's own TS glue (annotation providers, TTS controller, kosync, AI indexes/chats) — AGPL-3.0, ideas-only.
- MuPDF (AGPL-3.0) — do not adopt, as in pass 1. Foliate/WebView remains the compatible engine shape.
- YACReader ComicVine, FBReader sync, Librera WebDAV/Drive sync — keyed/cloud; unchanged from pass 1.

## 7. Verified / assumed / untested

**Verified (direct reads, commit/head recorded):** everything in §2–§3 and §5's "Confirmed" rows; the 17 copy-PR states in §6; StoryWeaver main head `54e7e867` and target license Apache-2.0; Komikku's missing strip decoding (0 hits for `STRIP_BYTES`); Librera `onRangeStart` 0 hits; Readest's TTS/annotation/kosync file layout and `types.ts`; foliate-js MIT in two independent copies; Tesseract Apache-2.0; jsoup MIT; unifile Apache-2.0; tachiyomiorg/image-decoder MPL-2.0.

**Assumed (stated as assumption, not verified):** Komikku's three copyable patterns exist as cleanly separable code (README/CHANGELOG-level only — file paths not located); Readest's per-book `BookConfig` has a global-default + per-book-override fallback (config merging code seen by name only — `mergeBookConfigs` — semantics not traced); the `ca.mpreg` artifacts derive from tachiyomiorg/image-decoder (plausible from the Maven coordinates + search index, but the fork's own license was not read).

**Untested / not read:** Mihon `LibraryPreferences`/`StorageStep`/`ReaderContentOverlay`/`ChapterRecognition`/`LocalSource` at the moved head `db0da613` (pass-1-verified at `3ba8b8d8`, carried forward); KOReader `readertypeset`/`readerview`/`readerdictionary` beyond greps; YACReader smart lists/query parser/viewer pinch internals; FBReader `Bookmark`/`FormatPlugin`/`TapZoneMap` internals; Librera `BookType`/`EpubExtractor`/`AppState`/`FoliateContext` internals; Readest `wordHighlight.ts` mechanism, `FoliateViewer.tsx` internals, AI index/chat behaviour, TTS `SectionTimeline` mechanics; Komikku viewer-factory parity with Mihon head; 16 KB ELF alignment of every native `.so` named here; PR #43's mergeable state and CI (connector returned no statuses and no mergeable_state — coordinator to verify live before any merge call).

## 8. Appendix — Perfect Viewer (pass-1 app #11, unranked in pass 2)

Proprietary (`com.rookiestudio.perfectviewer`), IDEAS-ONLY. Pass-1 patterns B1–B5 carried forward unchanged: huge-CBZ prefetch policy (listing-level only), remappable gesture map (amplifier-adjacent; core covered by Mihon/FBReader copies), colour profiles for B&W pages, manga RTL + auto single/dual + viewer modes, balloon magnifier (mechanics unverified beyond the name). Nothing new verified this pass; no source read (proprietary — worker B's scope if Glenn wants it deepened).

## 9. Gaps no candidate answers

- **GGUF-directed narration, Godot room, spoiler-safe Q&A** — still no candidate ships any of the three. Unchanged from pass 1.
- **Panel OCR end-to-end on-device** — no candidate ships it. KOReader gives the detection/OCR contract, Tesseract (Apache-2.0) gives the engine, Readest gives the annotation/CFI substrate; the pipeline itself is still StoryWeaver-new.
- **Read-along UI + lock-screen progress** — still StoryWeaver-new as a *GGUF-narration* UI. Readest narrows the gap (word-level read-along + TTS mini-player exist there) but has no GGUF narration, no spoiler gate, no Godot room.
- **Per-book vs global settings scope** — still not verified as a named behaviour for Moon+; Readest has per-book configs but the fallback semantics were not traced. The two-scope model remains a general pattern, not an attributed one.
- **16 KB alignment** of any native `.so` (libarchive binding, imagedecoder, webgpuviewer, sherpa-onnx, Tesseract, LAME) — unverified across the board.
- **Voice-pack redistribution terms** (Piper/Kokoro, Lectern L2) — still unverified; unchanged from pass 1.
- **Bubble Zoom detection internals** (server vs on-device, model, thresholds) — still unverified; unchanged.
- **Readest AI indexes/chats behaviour** — observed only via a commit message; not read. If Glenn wants Readest's AI layer assessed, that is a follow-up read, not a claim made here.
- **Komikku copyable-pattern source files** (auto-webtoon, vertical navigator, cover theme) — not located; a locating read is owed before any copy PR.
- **PR #43 merge readiness** — open draft with no CI statuses returned and no mergeable_state from the connector; needs a live check by the reconciliation coordinator before any merge call under the standing rule.

## 10. Decomp ledger

**None.** Worker A did no decompiling (out of scope by design — proprietary deep pass belongs to worker B under Glenn's (B) override, with separate clean rooms under `~/workspace/rea-cleanrooms/`). No binary was decompiled, no clean room was created by this worker, no decompiled source appears anywhere in this report.

## 11. Needs Glenn's call / blocked

1. **WebView reader path for foliate-js (MIT):** the engine is copyable, but it is JavaScript — adopting it means a WebView-based EPUB reader path (Librera's `FoliateContext` shape) or a port, not a Kotlin copy. Needs Glenn's call before any copy PR.
2. **PR #43 (C4 bookmarks):** last unmerged pass-1 copy PR; open draft, no CI statuses returned, mergeable_state unknown from this read. Needs the coordinator's live merge-readiness check under the standing merge rule (CI green on head + MERGEABLE/CLEAN, draft marked ready first).
3. **`ca.mpreg:imagedecoder` / `webgpuviewer` + `me.zhanghai` libarchive binding licenses:** still unverified at the artifact level. A direct LICENSE read of the published artifacts (or a decision to avoid the deps) is owed before adopting them; the Mihon glue copies that depend on them (A2, and any future WebGPU copy) carry this as a standing dep-check.
4. **Voice-pack / Tesseract traineddata stores:** model data that is not GGUF — separate sibling store vs `Documents/.Sovereign_GGUFs` is Glenn's call (unchanged from pass 1).
5. **Nothing else blocked.** No rate limits hit; no execution-risk flags tripped (API-only reads throughout); no proprietary evaluation was attempted by this worker.
