# SovereignStoryWeaver — REPO_STATE

- **Date:** 7 Dec 2026, ~16:07 CST
- **Main:** `11284ef161e63a5a3311a4ed46a7b22df38fa59a` — "docs(handbooks): place Android Background Work, Foreground Services, Sensors & Thermal (v1.1) (#50)"
- **Open PRs:** 0 · **Open issues:** 0
- **CI:** single `gates` check only — secret-scan + schema/JSON validation. No Gradle job: CI green never covers the Android build or the JVM test suite (see G-05 in the local spec).

## Work orders (all landed on main)

| WO | Commit | What |
|---|---|---|
| WO-001 seed slice | `88304a1` | Two-DB SQLite, FTS5 spoiler gate, minimal reader, 13/13 JVM |
| WO-002 Godot room | `04daf9f` | Godot 4.7.2 room bridge, 20/20 JVM |
| WO-003 SAF EPUB/CBZ | `cc125a8` | SAF import, Library, zero-OOM ComicViewport, 28/28 JVM |
| WO-004 mixer + MediaSession | `63f74cf` | 3-bus mixer, MediaSessionService, local TTS narration, 38/38 JVM; Moto G mounts Godot room (closes WO-002 device leg) |
| WO-005 GGUF store | `c601ef2` (PR #7, rebased) | Shared GGUF store + GGUF-directed narration, 41/41 JVM on VM |
| WO-006 metered proxy | `8eab380` | FastAPI proxy, 10-day trial entitlement, spoiler-safe voice Q&A, pytest 12/12, JVM 46/46 |

## Handbooks: 20/20 placed + merged
Sets 1–20 per `~/workspace/storyweaver/brain-gap-audit-2026-12-06.md` (Ebook Reader, Soundscapes, Neural TTS, Spoiler-Safe RAG, Metered Proxy, On-Device AI, Compose, Godot 4, SQL, Gradle/NDK, Billing, Android Audio, QA v1.2, Security, Python/API, Git CI-CD, Knowledge Graphs, Asset Forge, Godot Profiling v1.2, Background/FGS v1.1). PDFs under `docs/handbooks/` + README index. Gap audit verdict: zero brain gaps — placement only.

## REA copies: 18/18 merged
Mihon Apache-2.0 copies A1–A4 (strip decoding, archive reading, ComicInfo, viewer flags) and D1–D6 (tap zones, fit modes, library filters, SAF onboarding, theme profiles, dimming overlay); clean-room B1–B3 (TTS-to-file, read-along sync, Lectern narration) and C1–C4 (panel/Bubble Zoom, X-Ray entity index, format-plugin seam, versioned bookmarks). GPL/AGPL/proprietary sources were ideas-only, never copied. Full report: `~/workspace/storyweaver/rea-pass-1-2026-12-07.md`.

## Adversarial audit (7 Dec 2026): 1 BLOCKER, 9 MAJOR, 15 MINOR
Report: `~/workspace/storyweaver/adversarial-audit-2026-12-07.md`. Fixed + merged: B-01 (non-ZIP reject), M-01 (RECORD_AUDIO), M-04 (offline PREMIUM expiry), M-06 (QA cursor gate), M-07 (entity_facts writer), M-09 (trial_state table), m-02, m-04, m-05, m-06, m-07–m-10, m-12–m-14, README CI claim (M-08 doc half). No live spoiler leak found on main. Two regressions found and repaired during the merge run: #26's rebase dropped D1 tap zones (restored by #47); #34's hook placement (fixed pre-commit).

## Canonical decisions (Glenn)
- **GGUF store:** `/storage/emulated/0/Documents/.Sovereign_GGUFs` (keep Documents — root decided 21:14, reversed 22:13, 6 Dec). No root path in code.
- **Narration boundary:** a GGUF LLM generates text, not speech — it directs, Android TTS speaks.
- **Merge rule:** squash-merge only on CI green + MERGEABLE/CLEAN; mark drafts ready first; prune only after confirming the merge; red stays open.
- **Commit-message caveat (history, not rewritten):** WO-003's message overstates the mixer (interface-only at the time); the WO-003 doc is honest about it.

## Known flags / open work (see the local spec for gates)
- **Local spec:** `~/workspace/storyweaver/reconciliation-local-spec-2026-12-07.md` — laptop/device/decision-gated remainder (Gradle build, CMake/llama.cpp, 16 KB ELF, Moto G fd-load + grant-loss legs, D5 theme unwiring, TTS unification, m-11 windowed loadBook, Qwen pin, proxy auth, durable entitlement store, real TTS upstream + domain, CI workflow fix, m-03, m-15, voice-pack store).
- **D5 theme unwired** at the MainActivity level (picker is a no-op; reader uses Day defaults).
- **TTS unification** open (WO-004 local TTS vs WO-005 GGUF-directed; route GGUF PCM through Bus 1).
- **JVM harness stale** (`run-jvm-tests.sh` MAIN_SRC predates main; lacks `AmbientBed.kt`, #41 files; `internal` members invisible to the split compile).
- **Qwen3.5-0.8B** has no pinned download URL/hash — Glenn's call, never guessed.
- **Proxy is not a billing boundary yet:** zero auth (M-02), in-memory entitlement store (M-03), dead `.invalid` release URL + stub cloud TTS adapter (M-05). Do not deploy as production.
- **WO-003 commit message** overstates the mixer (see above).
