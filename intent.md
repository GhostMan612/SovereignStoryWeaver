<!-- Genesis: new file, 8 Dec 2026 — SovereignStoryWeaver repo-root cognitive file, 4-file protocol (Glenn round-2 order ~02:13 CST). Structure mirrors the Vision-Engine pilot (PR #47); content is StoryWeaver's own, verified against live main 9197f33. -->
# intent.md — SovereignStoryWeaver

**What this file is.** SovereignStoryWeaver's repo-root cognitive file
under the 4-file Cognitive Root Protocol. The north star, the locked
decisions, the active milestone and its Work Orders, and the explicit
non-goals. Updated per milestone or ADR lock; finished phases move to
history, not to the bin. Distinct from the Codex Brain skill and from
the Drive/SQLite Codex store. If this file disagrees with
`docs/ARCHITECTURE_BLUEPRINT.md`, the blueprint wins on architecture.

## North star

Finish the spoiler-safe reader. A book/comic reader an agent can
verify end to end: import is safe (SAF, zero-OOM), the cursor is
truth (persisted, monotonic), narration and Q&A can never reach past
what was read, and the room reacts to the story without ever leaking
it. Nothing ships on a claim the gates did not prove.

## Where the product stands (verified live 8 Dec 2026 ~14:05 CST, round-3 refresh)

- Main: `231588a` ("Copy-C C1 round 3: v1 per-book bubble-index
  sidecar — producer, hit-test, versioning (#71)", merged 8 Dec
  ~14:05 CST). Prior head `803b86c` (#70, LAME registration).
  Zero open PRs, zero open issues (verified live 8 Dec ~14:05 CST).
- **WO-001–WO-009 all landed on main:** WO-001 seed slice, WO-002
  Godot room bridge, WO-003 SAF EPUB/CBZ library + comic viewport,
  WO-004 3-bus mixer + MediaSession, WO-005 shared GGUF store +
  on-device narration, WO-006 thin proxy + trial + voice Q&A,
  WO-007 comic panel OCR + UX restraint, WO-008 hostile audit +
  release gate (incl. the CI workflow fix, M-08), WO-009 custom
  startup splash screen (merged as #54).
- **Handbooks: 23 PDFs on main** (`docs/handbooks/` + README index).
  The 7 Dec snapshot counted 20/20 placed; #55–#58 added OSS
  Licensing v1.2, Offline Backup/Restore, Android Graphics
  4-Pack, and the README refresh.
- **REA copies: 18 pass-1 + 5 pass-2-era merged** (round-3
  closeout): Mihon Apache-2.0 A1–A4 + D1–D6, clean-room B1–B3 +
  C1–C4, plus jsoup (#60), Komikku auto-webtoon (#62), Komikku
  vertical chapter navigator (#69), LAME 3.100 registration (#70),
  and C1 bubble-index sidecar v1 (#71). GPL/AGPL/proprietary
  sources were ideas-only, never copied.
- **CI is real now.** WO-008 fixed M-08: the single `gates` job in
  `.github/workflows/ci.yml` runs the zero-key secret scan, the
  proxy pytest suite, `gradlew testDebugUnitTest assembleDebug`
  (JDK 21, SDK platform 35, NDK 27.2.12479018), the 16 KB ELF +
  Godot pack gate, a zero-dead-assets check, and SQLite-schema +
  JSON-manifest validation. Device (ADB) gates still run manually.
- **Tests (verified):** 433 JVM tests (counted live at main
  `231588a`: 383 `@Test` at `d93db6a` + 50 in 8 new test files).
  Proxy pytest 12/12 (7 Dec snapshot).

## Locked decisions

- **GGUF store — `Documents/.Sovereign_GGUFs` via SAF, never storage
  root.** Canonical for ALL Sovereign Android apps (Glenn, 6 Dec
  2026, decided ~21:14, reversed ~22:13; re-confirmed 7 Dec). No
  root path in code. Lowercase `documents` is not adopted.
- **Narration boundary — GGUF directs, Android TTS speaks.**
  (Glenn, 6 Dec 2026.)
- **Two-database split — `book_content` / `user_state`, WAL, never
  merged.** (WO-001.) **FTS5 spoiler gate at the SQL layer.**
- **SAF-only storage. Zero-key APK. Bundled SQLite 2.5.0.**
  (WO-001 / WO-003 / WO-005.)
- **Godot D11 — pinned `4.7.2.stable`, 16 KB ELF alignment gated.**
  (WO-002; 4.3.x/4.4.x measured 4 KB, fail the invariant.)
- **QA D15 — one JSON file per QA run** at
  `docs/qa/runs/<date>_<sha>.json`; status `pass | fail | flaky |
  quarantined`. Settled by Glenn, 6 Dec 2026.
- **Auto-merge order (Glenn, 7 Dec 2026 ~17:17 CST):** merge only
  after CI is verified green on the PR head AND the PR is
  MERGEABLE/CLEAN; mark drafts ready first; squash-merge; prune the
  branch only after confirming the merge, as a separate step, never
  chained; red stays open. Applies to handbook and knowledge-base
  draft PRs too.
- **Laptop work merges only as PRs from rebased branches** — green
  CI + MERGEABLE/CLEAN, squash-merge, prune after confirming. No
  direct pushes to `main`. (Glenn, 7 Dec 2026 ~17:41 CST.)

## Active milestone — decision-gated remainder

All nine Work Orders are built. What remains is the laptop/device/
decision-gated remainder (local spec
`docs/state/specs/reconciliation-local-spec-2026-12-07.md`, on main,
refreshed in the round-3 refresh; laptop handoff
`docs/state/laptop-handoff-2026-12-08.md`). Nothing here is
authorization — each item needs its gate or Glenn's call.

- **Decisions owed (G-01–G-08):** Qwen3.5-0.8B pin (no URL/hash —
  never guessed); proxy auth M-02; durable entitlement store M-03;
  real TTS upstream + release domain M-04/M-05; CI workflow M-08 —
  **fixed by WO-008** (JVM + APK gates now in CI), residual:
  secret scan still excludes `proxy/` (Glenn's browser/laptop
  step); m-03
  dialogue-voice precondition; m-15 account / Play-licensing
  identity; voice-pack store sibling
  `Documents/.Sovereign_Voices`.
- **GGUF D9–D14 + D13 lease/refcount deletion guard; D6 2×
  free-space gate; D14 missing-model scan.** Shared-store spec:
  `~/workspace/shared-gguf-store/SPEC.md` (fleet-wide).
- **Code done, device proof owed:** D5 theme wiring at the
  MainActivity level (#64 — picker now wired; Moto G visual check
  owed); TTS unification (#65 — single local narration path; Moto
  G narration leg owed); m-11 windowed `loadBook` DB half (#66 —
  `sentencesWindowed` exists; service/prefetch/director/seek
  sliding-window + long-book device leg owed); JVM harness
  staleness (#67 — fixed, don't retire); C1 bubble-index sidecar
  v1 (#71 — producer + hit-test + versioning on main; Compose
  gesture + `bubblesByPage` feed owed, L-08).
- **Laptop/device-only legs:** L-01/L-02, device legs D-L01–D-L03,
  GGUF legs T1/T2/T7 (incl. Moto G fd-load + grant-loss), Moto G +
  B160V cold-start checks, logo design
  (`docs/splash/LOGO_DESIGN_SPEC.md` — spec only, no logo asset
  yet).

## Work Orders (build instructions, not authorization)

- **WO-001–WO-009** — specs in `docs/work_orders/` (all landed).
  The spec is build instructions, not authorization; Glenn is the
  only merge authority, under the auto-merge order above.
- **Reconciliation local spec** — `docs/state/specs/
  reconciliation-local-spec-2026-12-07.md` (on main, refreshed in
  the round-3 refresh).
  The laptop/device/decision-gated remainder with gates.
- **Adversarial audit** — `docs/audit/HOSTILE_AUDIT_REPORT.md`
  (7 Dec 2026: 1 blocker / 9 major / 15 minor; most fixed + merged
  — see memory.md). No live spoiler leak found on main.

## Explicit non-goals

- No PDF import shipped. PDF is roadmap, not in the app.
- No billing boundary yet. The proxy has zero auth (M-02) and an
  in-memory entitlement store (M-03); a dead `.invalid` release URL
  and a stub cloud TTS adapter (M-05). Do not deploy as production.
- No cloud sync by default. Local-first; backup/restore is the
  handbook-covered path, not a live service.
- No VLM / vision scope beyond panel OCR (WO-007). No local LLM
  beyond GGUF-directed narration. No Ollama, no embeddings.
- No re-freeze or re-argument of locked decisions (two-DB split,
  FTS5 gate, SAF-only, Godot pin, GGUF Documents path) without new
  evidence.
- No decompiled or proprietary code, ever. No decision-grade choice
  settled inside a PR body.
