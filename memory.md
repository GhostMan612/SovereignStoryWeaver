<!-- Genesis: new file, 8 Dec 2026 — SovereignStoryWeaver repo-root cognitive file, 4-file protocol (Glenn round-2 order ~02:13 CST). Structure mirrors the Vision-Engine pilot (PR #47); content is StoryWeaver's own, verified against live main 9197f33. -->
# memory.md — SovereignStoryWeaver

**What this file is.** SovereignStoryWeaver's repo-root cognitive file
under the 4-file Cognitive Root Protocol. A compact snapshot of
verified state: main SHA, test counts, open audit items, hardware
quirks, post-mortems. Updated post-merge or on a milestone — not on
every PR. Distinct from the Codex Brain skill and from the
Drive/SQLite Codex store. If this file disagrees with
`docs/ARCHITECTURE_BLUEPRINT.md`, the blueprint wins on architecture.

**Snapshot date:** 8 Dec 2026. Main verified live ~14:05 CST (round-3 refresh; supersedes the ~02:20 CST snapshot).

**For changing state, read `docs/state/README.md`** (on main via
#53) and `docs/REPO_STATE.md`. Open-PR states, CI results, and the
decision list go stale within hours; they live there, not here.
This file carries only the slow-moving facts.

## Verified main

- Main: `231588a` — "Copy-C C1 round 3: v1 per-book bubble-index
  sidecar — producer, hit-test, versioning (#71)", squash-merged
  8 Dec 2026 ~14:05 CST under Glenn's auto-merge order. Prior head
  `803b86c` (#70, LAME registration).
- WO-001–WO-009 all on main. Latest merges: #68 REPO_STATE refresh,
  #69 Komikku navigator, #70 LAME registration, #71 C1 bubble-index
  sidecar v1 (round 3); #59–#67 round 2 (foundation, jsoup, Godot
  4 v1.1, Komikku auto-webtoon, GGUF hosting, D5, TTS unification,
  m-11 DB half, harness fix).
- Zero open PRs, zero open issues (verified live 8 Dec ~14:05 CST).
- 23 handbook PDFs on main (`docs/handbooks/` + README index).
- CI: single `gates` job (`.github/workflows/ci.yml`) — secret
  scan + proxy pytest + JVM tests + debug APK + 16 KB ELF / Godot
  pack gate + zero-dead-assets + schema/manifest validation.
  CI green on `231588a` was still in progress at refresh time;
  CI green on `803b86c` was `success` — re-verify the `231588a`
  run before citing it.

## Test counts (verified)

- JVM unit tests: **433** `@Test` across 44 files (counted live at
  main `231588a`: 383 at `d93db6a` + 50 in 8 new files —
  `BookContentWindowTest` 8, `BubbleSidecarTest` 10,
  `ChapterNavigatorTest` 3, `JsoupEpubParserTest` 2,
  `ThemePrefsTest` 8, `WebtoonGenreTest` 6, `GgufPrefBridgeTest` 4,
  `UnifiedLocalNarrationEngineTest` 9). Per-WO counts from the
  7 Dec snapshot: WO-001 13/13, WO-002 20/20, WO-003 28/28,
  WO-004 38/38, WO-005 41/41, WO-006 46/46. WO-007/008/009 counts
  were not broken out in the snapshot — re-verify before citing
  per-WO numbers past WO-006.
- Proxy pytest: **12/12** (7 Dec snapshot; CI runs
  `pytest proxy/tests/ -q` on every push).
- Android instrumented: 1 file on main —
  `app/src/androidTest/.../ai/Wo005DeviceTest.kt` (device-only;
  CI never runs it).
- CI is JVM + APK + static gates. It never runs device tests. A
  green CI run on a device-behavior claim proves the JVM half
  only — the laptop/device ADB gates are the acceptance authority
  for that code.

## Open audit items (7 Dec 2026 adversarial audit; 1 blocker / 9 major / 15 minor)

Detail in `docs/audit/HOSTILE_AUDIT_REPORT.md` (on main). Fixed +
merged: B-01 (non-ZIP reject), M-01 (RECORD_AUDIO), M-04 (offline
PREMIUM expiry), M-06 (QA cursor gate), M-07 (entity_facts writer),
M-09 (trial_state table), m-02, m-04, m-05, m-06, m-07–m-10,
m-12–m-14, M-08 doc half + the CI workflow fix (WO-008). **No live
spoiler leak found on main.**
- Still open (decision or build — round-3 re-check, 8 Dec 2026:
  18 closed / 7 still open / 0 regressed / 0 new): M-02 proxy
  auth, M-03 durable entitlement store, M-04/M-05 real TTS
  upstream + release domain, m-03 dialogue-voice precondition
  (mechanical half done in #65; cast resolution + G-06 still
  open), m-11 windowed `loadBook` (pure-DB half done in #66;
  service sliding-window still open), m-15 account /
  Play-licensing identity, Qwen3.5-0.8B pin (no URL/hash —
  Glenn's call). Code done, device proof owed: D5 theme wiring
  (#64), TTS unification (#65), C1 bubble-index sidecar (#71,
  Compose gesture + `bubblesByPage` feed owed).
- Two regressions found and repaired during the 7 Dec merge run:
  #26's rebase dropped D1 tap zones (restored by #47); #34's hook
  placement (fixed pre-commit).
- Sound areas — do not re-litigate without new evidence: two-DB
  split, FTS5 spoiler gate (hard gate proven: Ch.3 twist tokens
  `Clementine` / `emberglass` return 0 hits at end-of-Ch.1/Ch.2
  cursors), SAF-only import, bundled SQLite, Godot 4.7.2 pin,
  16 KB ELF alignment, zero-key APK, REA license gating
  (permissive + attribution; GPL/AGPL/proprietary ideas-only).

## Hardware quirks

- **BLU B160V (BLU View 5), serial `7040016025040287`, Android 14 /
  API 34** — USB-connected to Glenn's laptop. Most device evidence
  so far is B160V (WO-001/002/003/004/006/007/008 gates). Its
  framework SQLite has **no FTS5** (`no such module: fts5`) — the
  reason for bundled SQLite 2.5.0.
- **Moto G 5G (2025, Android 16), serial `ZT4222BMWN`** — the
  WO-001 requirement device. WO-001's gate ran on B160V, not the
  Moto G; WO-004 closed the Moto G Godot-room leg. Moto G + B160V
  cold-start checks are still owed, as are GGUF legs T1/T2/T7
  (fd-load + grant-loss).
- **Device gates run manually.** CI covers JVM + APK + static
  gates only. Do not claim device coverage from a green CI run.
- `/tmp` on this VM is wiped mid-task and nearly full — keep
  working files under `~/workspace/`, never `/tmp`.

## Post-mortems (durable lessons, earned the hard way)

1. **Never chain a branch delete after a merge.** 4 Dec 2026 (fleet
   lesson): a failed draft-PR merge was followed by the chained
   delete, which removed the PR's head branch and auto-closed the
   PR. Prune only after confirming the merge succeeded, as a
   separate step.
2. **Never merge on a fabricated padded SHA.** Merges were attempted
   with invented `--match-head-commit` SHAs; GitHub rejected both,
   nothing merged. Copy SHAs verbatim from tool output only.
3. **Handbook PRs collide on `docs/handbooks/README.md`.** Only the
   first merges cleanly; the rest need rebase + cumulative README
   handling. That is the known pattern, not a new problem.
   (Sequential placements #55–#58 landed cleanly one at a time.)
4. **A rebase can silently drop a feature.** #26's rebase dropped
   D1 tap zones; the next chain audit caught it, #47 restored it.
   Diff the result against both parents on every hand-merge.
5. **Draft PRs cannot merge via the API.** Mark ready first
   (`gh pr ready N`), then squash-merge (`gh pr merge --squash`).
   The REST merge/ready endpoints 404 on this token.
6. **A commit message can overstate the code.** WO-003's message
   overstates the mixer (interface-only at the time); the WO-003
   doc is honest about it. History is not rewritten — read the
   doc, not the message.
7. **CI green is not device green.** The pre-WO-008 CI ran secret
   scan + schema validation only; it never covered the Android
   build or the JVM suite. WO-008 closed that gap for JVM/APK.
   Device gates are still manual.

## Decisions still Glenn's (do not settle in a PR body)

- **G-01–G-08** — Qwen3.5-0.8B pin, proxy auth M-02, durable
  entitlement store M-03, real TTS upstream + release domain
  M-04/M-05, m-03 dialogue-voice precondition, m-15 account /
  Play-licensing identity, voice-pack store sibling
  `Documents/.Sovereign_Voices`. (M-08 CI workflow is fixed by
  WO-008 — closed, not owed; residual: secret scan still excludes
  `proxy/`, Glenn's browser/laptop step.)
- **GGUF D9–D14 + D13 lease/refcount deletion guard; D6 2×
  free-space gate; D14 missing-model scan.**
- **Logo design** — spec at `docs/splash/LOGO_DESIGN_SPEC.md`;
  no logo asset exists yet. Glenn's call.
- Full list with options: `docs/state/specs/
  reconciliation-local-spec-2026-12-07.md` (on main, refreshed in
  the round-3 refresh). Laptop handoff: `docs/state/
  laptop-handoff-2026-12-08.md`.

## Standing rules (pointers, not copies)

- Shared GGUF store: `Documents/.Sovereign_GGUFs` (capital `D`)
  via SAF, never storage root. Lowercase `documents` not adopted.
- Merge rule: green CI on the head + MERGEABLE/CLEAN, drafts ready
  first, squash-merge, prune after confirming, red stays open.
- Two-DB split, FTS5 spoiler gate at the SQL layer, SAF-only,
  zero-key APK, bundled SQLite 2.5.0, Godot 4.7.2.stable, 16 KB ELF.
- Narration boundary: GGUF directs, Android TTS speaks.
