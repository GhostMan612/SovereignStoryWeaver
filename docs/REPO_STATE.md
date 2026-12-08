# SovereignStoryWeaver — REPO_STATE

- **Date:** 8 Dec 2026, ~05:00 CST
- **Main:** `a100d36da0d80d82b23bb14c048d1351ae5d1537` — "L-04 test harness: fix, don't retire (derive, don't list) (#67)"
- **Open PRs:** 0 · **Open issues:** 0
- **CI:** `gates` now runs `testDebugUnitTest assembleDebug` + 16 KB ELF alignment gate (`scripts/check_elf_alignment.py`, WO-008) + zero-dead-asset gate + schema/JSON validation + proxy pytest + secret scan. CI green now covers the Gradle build. Residual (M-08): the secret scan still covers only `app/` + `godot_room/`, not `proxy/` — a workflow-file change, and this token cannot touch `.github/workflows/*`; Glenn's browser/laptop step.

## Round-2 merges (8 Dec 2026, in order)

| PR | Merge SHA | What |
|---|---|---|
| #53 docs/state snapshot | `9197f33` | 7 Dec 2026 state snapshot under `docs/state/` |
| #59 4-file foundation | `bfd592d` | soul / intent / memory / brain repo-root files |
| #60 jsoup | `b657e2b` | REA pass-2: jsoup 1.24.1 (MIT) for EPUB OPF parsing |
| #61 Godot 4 v1.1 re-place | `6a8e6ad` | Godot 4 masterbook v1.1 re-placed (PDF md5 `ba00ee11…`, SHA-256 `a4f7d915…`, 1,750,089 bytes — hash-verified live) |
| #62 Komikku auto-webtoon | `2d3a3d2` | REA pass-2: Komikku auto-webtoon detection (Apache-2.0) |
| #63 GGUF hosting/bridging | `e3c50b38` | Construct manager, host Models screen, bridge pref to grant store |
| #64 D5 theme wiring | `156817cc` | L-05: persist and apply reader theme profiles |
| #65 TTS unification + m-03 mechanical half | `a97925f9` | L-06: single local narration path; m-03 voice-resolution point (mechanical half only — G-06 decision still open) |
| #66 m-11 windowed loadBook DB half | `2c2593b4` | L-07: pure-DB half of windowed `loadBook` (service/prefetch/director/seek remainder still specced) |
| #67 L-04 harness fix | `a100d36` | Test harness: fix, don't retire (derive, don't list) |

## Work orders (all landed on main)

| WO | Commit | What |
|---|---|---|
| WO-001 seed slice | `88304a1` | Two-DB SQLite, FTS5 spoiler gate, minimal reader, 13/13 JVM |
| WO-002 Godot room | `04daf9f` | Godot 4.7.2 room bridge, 20/20 JVM |
| WO-003 SAF EPUB/CBZ | `cc125a8` | SAF import, Library, zero-OOM ComicViewport, 28/28 JVM |
| WO-004 mixer + MediaSession | `63f74cf` | 3-bus mixer, MediaSessionService, local TTS narration, 38/38 JVM; Moto G mounts Godot room (closes WO-002 device leg) |
| WO-005 GGUF store | `c601ef2` (PR #7, rebased) | Shared GGUF store + GGUF-directed narration, 41/41 JVM on VM |
| WO-006 metered proxy | `8eab380` | FastAPI proxy, 10-day trial entitlement, spoiler-safe voice Q&A, pytest 12/12, JVM 46/46 |
| WO-008 CI build gates | `518f536` | CI runs `testDebugUnitTest assembleDebug` + 16 KB ELF/pack gates; closes M-08 (workflow half) |

## Handbooks: 23 PDFs on main
Codex Brain check-in 8 Dec ~02:13 CST: verdict **CURRENT** — Drive live 64 sets + 1 zip, no new sets; 23 PDFs on main, 0 open handbook PRs. Godot 4 v1.1 re-placed by #61 (see round-2 table). PDFs under `docs/handbooks/` + README index.

## REA copies: 18 pass-1 + 2 pass-2 merged
Pass-1 (18/18): Mihon Apache-2.0 copies A1–A4 (strip decoding, archive reading, ComicInfo, viewer flags) and D1–D6 (tap zones, fit modes, library filters, SAF onboarding, theme profiles, dimming overlay); clean-room B1–B3 (TTS-to-file, read-along sync, Lectern narration) and C1–C4 (panel/Bubble Zoom, X-Ray entity index, format-plugin seam, versioned bookmarks). GPL/AGPL/proprietary sources were ideas-only, never copied. Full report: `~/workspace/storyweaver/rea-pass-1-2026-12-07.md`.
Pass-2 copied: jsoup (#60), Komikku auto-webtoon detection (#62). Spec-only: Tesseract, Mihon WebGPU factory (MPL-2.0 transitive-dep blocker), Komikku cover theme (no cover surface). NOT copied: foliate-js (needs Glenn's WebView-path call), Lectern/Moon+ (need Glenn's calls).

## Adversarial audit re-check (8 Dec 2026 ~02:35): 18 closed / 7 still open / 0 regressed / 0 new
Report: `~/workspace/storyweaver/adversarial-audit-recheck-2026-12-08.md` (base `9197f33`, i.e. after #53; #65/#66 landed after the re-check base). Still open at re-check: **M-02** (proxy zero auth / unsigned RTDN), **M-03** (in-memory entitlement store), **M-05** (`.invalid` proxy URL + stub cloud TTS), **m-03** (cast voices), **m-11** (`loadBook` whole-book), **m-15** (trial resets on factory reset), **D-01** (Qwen3.5-0.8B no pinned URL/hash). Update since the re-check: #65 landed the m-03 mechanical half (voice-resolution point; G-06 speaker/style + cast-resolution decision still open) and #66 landed the m-11 pure-DB half (service/prefetch/director/seek sliding-window + long-book device leg still specced). M-08 is closed except the proxy secret-scan residual above.

## BLOCKED — do not push without Glenn's plain-words go-ahead
- **REA pass-2 PR-3** (Komikku vertical chapter navigator) and **PR-4** (LAME separate-component registration) are fully prepared in `~/workspace/storyweaver/rea2-work/pr3-navigator` and `pr4-lame` but **UNPUSHED**: an execution-risk flag tripped during the PR #62 push, and the hard-stop rule bars resuming them without Glenn's explicit go-ahead. Do not push them as part of any later round.

## Canonical decisions (Glenn)
- **GGUF store:** `/storage/emulated/0/Documents/.Sovereign_GGUFs` (capital **D** — Documents; root decided 21:14, reversed 22:13, 6 Dec). Glenn pasted a lowercase "documents" variant in the round-2 order (8 Dec ~02:13 CST) — **NOT adopted**; the canonical path keeps capital-D `Documents`. No root path in code.
- **Narration boundary:** a GGUF LLM generates text, not speech — it directs, Android TTS speaks.
- **Merge rule:** squash-merge only on CI green + MERGEABLE/CLEAN; mark drafts ready first; prune only after confirming the merge; red stays open.
- **Commit-message caveat (history, not rewritten):** WO-003's message overstates the mixer (interface-only at the time); the WO-003 doc is honest about it.

## Known flags / open work (see the local spec for gates)
- **Local spec:** `~/workspace/storyweaver/reconciliation-local-spec-2026-12-07.md` — laptop/device/decision-gated remainder, updated 8 Dec ~05:00 CST with the round-2 completions and the laptop-crew handoff list (L-01/L-02, device legs D-L01–D-L03, GGUF legs T1/T2/T7, Moto G + B160V cold-start incl. WO-009 splash, logo design, G-01–G-08 decisions, Lectern/Moon+/foliate-js calls, Tesseract traineddata store decision, m-11 remainder, D5/TTS/GGUF device proof, PR-3/PR-4 flag block).
- **Qwen3.5-0.8B** has no pinned download URL/hash — Glenn's call, never guessed (D-01).
- **Proxy is not a billing boundary yet:** zero auth (M-02), in-memory entitlement store (M-03), dead `.invalid` release URL + stub cloud TTS adapter (M-05). Do not deploy as production.
- **WO-003 commit message** overstates the mixer (see above).
