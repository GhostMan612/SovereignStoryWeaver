# SovereignStoryWeaver — REPO_STATE

- **Date:** 8 Dec 2026, ~14:05 CST (round-3 refresh; supersedes the 8 Dec ~05:00 version)
- **Main:** `231588a` — "Copy-C C1 round 3: v1 per-book bubble-index sidecar — producer, hit-test, versioning (#71)"
- **Open PRs:** 0 · **Open issues:** 0
- **CI:** `gates` runs `testDebugUnitTest assembleDebug` + 16 KB ELF alignment gate (`scripts/check_elf_alignment.py`, WO-008) + zero-dead-asset gate + schema/JSON validation + proxy pytest + secret scan. CI green now covers the Gradle build. CI on head `231588a` was still in progress when this refresh was written — re-verify before citing it green. Residual (M-08): the secret scan still covers only `app/` + `godot_room/`, not `proxy/` — a workflow-file change, and this token cannot touch `.github/workflows/*`; Glenn's browser/laptop step.

## Round-3 merges (8 Dec 2026, in order)

| PR | Merge SHA | What |
|---|---|---|
| #68 docs REPO_STATE refresh (round 2) | `966feb9` | REPO_STATE after round-2 merges (#53, #59–#67) |
| #69 Komikku vertical chapter navigator | `03e647f` | REA pass-2: Komikku navigator (Apache-2.0); closes the round-2 flag-blocked PR-3 |
| #70 LAME 3.100 registration | `803b86c` | REA pass-2: LAME separate-component registration (LGPL), docs only; closes the round-2 flag-blocked PR-4 |
| #71 Copy-C C1 bubble-index sidecar v1 | `231588a` | Per-book bubble-index sidecar — producer (`BubbleOcrIndexer`), hit-test, versioning; `BubbleSidecarTest` 10/10; Compose gesture + `bubblesByPage` feed remain laptop-only (L-08) |

Round-2 merges (for the record): #53 docs/state snapshot (`9197f33`); #59 4-file foundation (`bfd592d`); #60 jsoup (`b657e2b`); #61 Godot 4 v1.1 re-place (`6a8e6ad`); #62 Komikku auto-webtoon (`2d3a3d2`); #63 GGUF hosting/bridging (`e3c50b38`); #64 D5 theme wiring (`156817cc`); #65 TTS unification + m-03 mechanical half (`a97925f9`); #66 m-11 windowed loadBook DB half (`2c2593b4`); #67 L-04 harness fix (`a100d36`).

## Work orders (all landed on main)

| WO | Commit | What |
|---|---|---|
| WO-001 seed slice | `88304a1` | Two-DB SQLite, FTS5 spoiler gate, minimal reader, 13/13 JVM |
| WO-002 Godot room | `04daf9f` | Godot 4.7.2 room bridge, 20/20 JVM |
| WO-003 SAF EPUB/CBZ | `cc125a8` | SAF import, Library, zero-OOM ComicViewport, 28/28 JVM |
| WO-004 mixer + MediaSession | `63f74cf` | 3-bus mixer, MediaSessionService, local TTS narration, 38/38 JVM; Moto G mounts Godot room (closes WO-002 device leg) |
| WO-005 GGUF store | `c601ef2` (PR #7, rebased) | Shared GGUF store + GGUF-directed narration, 41/41 JVM on VM |
| WO-006 metered proxy | `8eab380` | FastAPI proxy, 10-day trial entitlement, spoiler-safe voice Q&A, pytest 12/12, JVM 46/46 |
| WO-007 panel segmentation | `3a0c7af` | Comic panel segmentation, speech-bubble OCR, guided panel view |
| WO-008 CI build gates | `518f536` | CI runs `testDebugUnitTest assembleDebug` + 16 KB ELF/pack gates; closes M-08 (workflow half) |
| WO-009 splash screen | `d93db6a` (PR #54) | Custom startup splash screen (HuntingDog P6 template) - **REVERTED** by PR #73 (`a2cb9b7`) |

## Handbooks: 23 PDFs on main
Codex Brain round-3 check-in 8 Dec ~13:45 CST: verdict **CURRENT** — Drive live 66 sets + 1 zip, no new sets belonging to this repo; 23 PDFs on main, 0 open handbook PRs. Two new sets assessed and NOT placed (recorded here so round 4 does not re-litigate them):
- **Three.js / WebGL / WebGPU** — NOT belonging: the app has no WebView/Three.js surface; the Godot room covers 3D.
- **ML Kit Barcode / QR** — NOT belonging: the app uses ML Kit text-recognition only (WO-007 panel OCR); there is no camera/barcode/QR feature.
PDFs under `docs/handbooks/` + README index. One-line fix in this refresh: `docs/handbooks/README.md` said WO-005 was "in flight, not landed" — WO-005 landed as PR #7, squash `c601ef2`.

## REA copies: 18 pass-1 + 5 pass-2-era merged
Pass-1 (18/18): Mihon Apache-2.0 copies A1–A4 (strip decoding, archive reading, ComicInfo, viewer flags) and D1–D6 (tap zones, fit modes, library filters, SAF onboarding, theme profiles, dimming overlay); clean-room B1–B3 (TTS-to-file, read-along sync, Lectern narration) and C1–C4 (panel/Bubble Zoom, X-Ray entity index, format-plugin seam, versioned bookmarks). GPL/AGPL/proprietary sources were ideas-only, never copied. Full report: `~/workspace/storyweaver/rea-pass-1-2026-12-07.md` (on main at `docs/state/rea/`).
Pass-2 copied: jsoup (#60), Komikku auto-webtoon detection (#62), Komikku vertical chapter navigator (#69), LAME 3.100 registration (#70), C1 bubble-index sidecar v1 (#71). Spec-only: Tesseract, Mihon WebGPU factory (MPL-2.0 transitive-dep blocker), Komikku cover theme (no cover surface). NOT copied: foliate-js (needs Glenn's WebView-path call), Lectern/Moon+ (need Glenn's calls). C1 remainder is laptop-only (L-08: Compose gesture + `bubblesByPage` feed). No blocked REA PRs remain — the round-2 PR-3/PR-4 flag block closed with #69/#70.

## Adversarial audit re-check (round 3, 8 Dec 2026 ~13:47–14:05 CST): 18 closed / 7 still open / 0 regressed / 0 new
Report: `docs/state/audits/adversarial-audit-recheck-2026-12-08.md` (base `803b86c`, re-confirmed against `231588a` merges). Still open: **M-02** (proxy zero auth / unsigned RTDN), **M-03** (in-memory entitlement store), **M-05** (`.invalid` proxy URL + stub cloud TTS), **m-03** (cast voices — mechanical half done in #65: `speaker_key`/`style_hint` extracted and stored, single resolution point; `book_cast_overrides` still has zero readers; G-06 precondition still open), **m-11** (`loadBook` whole-book — pure-DB half done in #66: `sentencesWindowed` exists; service never calls it; sliding-window restructure still owed), **m-15** (trial resets on factory reset), **D-01** (Qwen3.5-0.8B no pinned URL/hash). M-08 is closed except the proxy secret-scan residual above. No finding moved in either direction between round 2 and round 3.

## Tests (verified live on main `231588a`)
- JVM unit tests: **433** `@Test` across 44 files (383 at `d93db6a` + 50 in 8 new files: `BookContentWindowTest` 8, `BubbleSidecarTest` 10, `ChapterNavigatorTest` 3, `JsoupEpubParserTest` 2, `ThemePrefsTest` 8, `WebtoonGenreTest` 6, `GgufPrefBridgeTest` 4, `UnifiedLocalNarrationEngineTest` 9).
- Proxy pytest: **12/12** (7 Dec snapshot; CI runs `pytest proxy/tests/ -q` on every push).
- Android instrumented: 1 file on main — `app/src/androidTest/.../ai/Wo005DeviceTest.kt` (device-only; CI never runs it).

## Decisions (G-01–G-08) - closed 12 Dec 2026; see `docs/state/specs/decisions-2026-12-12.md`
- **G-01** Qwen3.5-0.8B URL + SHA-256 pin (D-01) — never guessed.
- **G-02** Proxy auth (M-02) — signed RTDN verification recommended.
- **G-03** Durable entitlement store (M-03) — SQLite on the proxy host recommended.
- **G-04** Real TTS upstream + release proxy domain (M-05) — vendor is Glenn's call.
- **G-05** CI workflow (M-08 residual) — secret scan still excludes `proxy/`; Glenn's browser/laptop step.
- **G-06** m-03 dialogue-voice precondition (speaker/style + cast resolution, introduced-characters-only gate).
- **G-07** m-15 account / Play-licensing identity.
- **G-08** Voice-pack store sibling (`Documents/.Sovereign_Voices` recommended).
Options + recommendations in the local spec §3 — never settled in a PR body.

## Canonical decisions (Glenn)
- **GGUF store:** `/storage/emulated/0/Documents/.Sovereign_GGUFs` (capital **D** — Documents; root decided 21:14, reversed 22:13, 6 Dec). Glenn pasted a lowercase "documents" variant in the round-2 order (8 Dec ~02:13 CST) — **NOT adopted**; the canonical path keeps capital-D `Documents`. No root path in code.
- **Narration boundary:** a GGUF LLM generates text, not speech — it directs, Android TTS speaks.
- **Merge rule:** squash-merge only on CI green + MERGEABLE/CLEAN; mark drafts ready first; prune only after confirming the merge; red stays open.
- **Commit-message caveat (history, not rewritten):** WO-003's message overstates the mixer (interface-only at the time); the WO-003 doc is honest about it.

## Known flags / open work (see the local spec for gates)
- **Local spec:** `docs/state/specs/reconciliation-local-spec-2026-12-07.md` (on main, refreshed in the round-3 refresh) — laptop/device/decision-gated remainder, with the laptop-crew handoff list (L-01/L-02/L-08, device legs D-L01–D-L03, GGUF legs T1/T2/T7, Moto G + B160V cold-start incl. WO-009 splash, logo design, G-01–G-08 decisions, Lectern/Moon+/foliate-js calls, Tesseract traineddata store decision, m-03/m-11 remainders, D5/TTS/GGUF/C1 device proof).
- **Laptop handoff:** `docs/state/laptop-handoff-2026-12-08.md` (on main via the round-3 refresh) — the top-down work list for the laptop crew.
- **Qwen3.5-0.8B** has no pinned download URL/hash — Glenn's call, never guessed (D-01).
- **Proxy is not a billing boundary yet:** zero auth (M-02), in-memory entitlement store (M-03), dead `.invalid` release URL + stub cloud TTS adapter (M-05). Do not deploy as production.
- **WO-003 commit message** overstates the mixer (see above).
