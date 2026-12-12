# SovereignStoryWeaver state snapshot — round-3 refresh, 2026-12-08

**What this is:** a STATE SNAPSHOT refresh. Everything the VM knew about
this repo on 8 Dec 2026 (round 3), placed in the repo so the laptop
agents can `git pull` and know where everything stands from this end.
This is the knowledge the loop works from — it is **not** a claim the
repo is now self-healing, self-improving, or self-teaching. Nothing in
this snapshot merges, builds, or rebases anything.

**Base:** main `231588a` ("Copy-C C1 round 3: v1 per-book bubble-index
sidecar — producer, hit-test, versioning (#71)", 8 Dec 2026 ~14:05 CST).

**How this snapshot was built:** GitHub API data-route only, from the VM's
local knowledge (audit re-check, REA addendum + copy specs, refreshed
local spec, refreshed REPO_STATE, laptop handoff, 4-file foundation
updates, handbooks README one-line fix). No git commands, no worktrees,
no clones. Every placed file was verified byte-identical (SHA-256) to
its VM source before the tree was built — full hashes in "Verification"
below. This refresh ADDS to the 7 Dec snapshot placed by #53; files
from #53 that are not listed below are unchanged and still on main.

## Where the repo stands (round 3)

### Merged — work orders WO-001–WO-009 all landed on main (WO-009 splash later REVERTED by PR #73)
| WO | Commit | What |
|---|---|---|
| WO-001 seed slice | `88304a1` | Two-DB SQLite, FTS5 spoiler gate, minimal reader, 13/13 JVM |
| WO-002 Godot room | `04daf9f` | Godot 4.7.2 room bridge, 20/20 JVM |
| WO-003 SAF EPUB/CBZ | `cc125a8` | SAF import, Library, zero-OOM ComicViewport, 28/28 JVM |
| WO-004 mixer + MediaSession | `63f74cf` | 3-bus mixer, MediaSessionService, local TTS narration, 38/38 JVM |
| WO-005 GGUF store | `c601ef2` (PR #7, rebased) | Shared GGUF store + on-device narration, 41/41 JVM on VM |
| WO-006 metered proxy | `8eab380` | FastAPI proxy, 10-day trial entitlement, spoiler-safe voice Q&A, pytest 12/12, JVM 46/46 |
| WO-007 panel segmentation | `3a0c7af` | Comic panel segmentation, speech-bubble OCR, guided panel view |
| WO-008 hostile audit remediation | `518f536` | R8 keeps, import hardening, CI gates |
| WO-009 splash screen | `d93db6a` (PR #54) | Custom startup splash screen (HuntingDog P6 template) — **REVERTED** by PR #73 (`a2cb9b7`) |

Round-3 merges: #68 REPO_STATE refresh (`966feb9`); #69 Komikku
vertical chapter navigator (`03e647f`); #70 LAME 3.100 registration
(`803b86c`); #71 C1 bubble-index sidecar v1 (`231588a`). The round-2
flag block on PR-3/PR-4 is closed by #69/#70. No blocked REA PRs remain.

### Open PRs — 0 · Open issues — 0 (verified live 8 Dec 2026 ~14:05 CST)

### Handbooks — 23 PDFs on main
Codex Brain round-3 verdict **CURRENT** — Drive live 66 sets + 1 zip.
Two new sets assessed and NOT belonging: Three.js/WebGL/WebGPU (no
WebView/Three.js; Godot room covers 3D) and ML Kit Barcode/QR (app uses
ML Kit text-recognition only; no camera/barcode/QR feature). Recorded
in `docs/REPO_STATE.md` so round 4 does not re-litigate them.

### REA copies — 18 pass-1 + 5 pass-2-era merged
Pass-1 (18/18): Mihon Apache-2.0 A1–A4 + D1–D6; clean-room B1–B3 +
C1–C4. Pass-2-era: jsoup (#60), Komikku auto-webtoon (#62), Komikku
navigator (#69), LAME registration (#70), C1 bubble-index sidecar v1
(#71). C1 remainder is laptop-only (L-08: Compose gesture +
`bubblesByPage` feed).

### Tests — 433 JVM `@Test` across 44 files (counted live at `231588a`)
383 at `d93db6a` + 50 in 8 new test files. Proxy pytest 12/12.

### Adversarial audit re-check (round 3) — 18 closed / 7 still open / 0 regressed / 0 new
Still open: M-02 proxy auth, M-03 in-memory entitlement store, M-05
`.invalid` proxy URL + stub cloud TTS, m-03 cast voices (mechanical
half done in #65), m-11 whole-book `loadBook` (DB half done in #66),
m-15 trial resets on factory reset, D-01 Qwen pin. No finding moved
between round 2 and round 3. Full report in `audits/`.

### CI — single `gates` job, now runs Gradle + ELF gate
Secret scan + schema/JSON validation + proxy pytest + `testDebugUnitTest
assembleDebug` + 16 KB ELF / Godot pack gate + zero-dead-assets. CI
green covers the Gradle build and Compose compilation. Residual (M-08):
the secret scan still covers only `app/` + `godot_room/`, not `proxy/`
— a workflow-file change, and this token cannot touch
`.github/workflows/*`; Glenn's browser/laptop step (G-05).

### Decisions still Glenn's — do not settle these in a PR body
All specced with options + a recommendation in
`specs/reconciliation-local-spec-2026-12-07.md` §3; Glenn decides.
- **G-01** — Qwen3.5-0.8B download URL + SHA-256 (unpinned; no publisher build chosen).
- **G-02** — Proxy auth (M-02; RTDN webhook unsigned).
- **G-03** — Durable entitlement store (M-03).
- **G-04** — Real TTS upstream + release domain (M-05).
- **G-05** — CI workflow fix (M-08 residual; token lacks workflow scope — Glenn's browser/laptop route).
- **G-06** — m-03 WO-005 precondition (speaker/style extraction + cast resolution).
- **G-07** — m-15 account / Play-licensing identity.
- **G-08** — Voice packs store (Lectern L2, from REA).

### Laptop / device-gated (VM does not do these)
Full Gradle build, CMake/llama.cpp native compile + 16 KB ELF, C1
Compose gesture + `bubblesByPage` feed (L-01/L-02/L-08); WO-005
fd-load + grant-loss device legs, read-along UI + lock-screen progress,
full device regression (D-L01–D-L03); GGUF legs T1/T2/T7; Moto G +
B160V cold-start incl. WO-009 splash; logo design
(`docs/splash/LOGO_DESIGN_SPEC.md` — spec only, no logo asset yet).
All in `laptop-handoff-2026-12-08.md` (top-down work list) and the
local spec §1–§2, each with its gate. Devices: Moto G 2025
(`ZT4222BMWN`), B160V.

### Standing rules that apply to everything above
- Shared GGUF folder for ALL Sovereign Android apps is
  `Documents/.Sovereign_GGUFs` (`/storage/emulated/0/Documents/.Sovereign_GGUFs`),
  via SAF — never storage root. A GGUF LLM generates **text, not speech**
  — it directs, Android TTS speaks.
- Merge rule: merge only after CI is verified green on the PR head AND the
  PR is MERGEABLE/CLEAN; mark drafts ready first; squash-merge; prune the
  branch only after confirming the merge, as a separate step, never chained;
  red stays open.
- Two-database SQLite (`book_content` / `user_state`, WAL, never merged),
  FTS5 spoiler gate, AndroidX bundled SQLite 2.5.0, zero-key APK, SAF-only
  storage, 16 KB ELF alignment, Godot pinned 4.7.2.stable.

## What's new / changed in this refresh (since the #53 snapshot)

### `REPO_STATE.md` (this directory) + `docs/REPO_STATE.md`
The round-3 refresh (main `231588a`, 0 open PRs/issues, 23 PDFs).
Round-3 merges #68–#71, Codex CURRENT + the two new-set assessments,
audit round-3 tally, C1 outcome, 433 JVM tests, G-01–G-08 still
undecided, WO-007/WO-009 added to the WO table (they were missing
from the round-2 version).

### `laptop-handoff-2026-12-08.md` (new)
The top-down laptop-crew work list for round-3 closeout: L-01/L-02/
L-08, device legs D-L01–D-L03, GGUF legs T1/T2/T7, cold-start +
splash + logo, device proof for #63–#66/#71, m-03/m-11 remainders,
G-01–G-08, M-08 residual workflow step.

### `audits/adversarial-audit-recheck-2026-12-08.md` (new)
The round-3 adversarial-audit re-check (8 Dec ~13:47–14:05 CST,
base `803b86c`): 18 closed / 7 still open / 0 regressed / 0 new,
with regression checks on #59–#70 and the G-01–G-08 decision table.
(The file also carries the round-2 re-check above it.)

### `specs/reconciliation-local-spec-2026-12-07.md` (refreshed)
Round-3 closeout version: base `231588a`, round-3 merges marked done
with SHAs, L-08 (C1 Compose remainder) added, PR-3/PR-4 flag block
closed (#69/#70), laptop-crew handoff list updated.

### `rea/rea-pass-2-jadx-addendum-2026-12-08.md` (new)
The jadx decomp retry (8 Dec): 4 of 5 candidates completed (readera,
perfect-viewer, moon-reader, play-books); Kindle ~85% (OOM-killed).
Findings: Play Books Bubble Zoom mechanism (server-side panelization
+ client rect hit-test — validates the C1 v1 sidecar plan, now landed
as #71), ReadEra position identity (URI/path + aliases, not
content-hash), Moon+ 26 tap actions (corrects pass 2's 19), Perfect
Viewer 13 filters (confirms pass 2), Kindle spoiler gate
(furthest-page-read + per-book opt-in). Behavioral specs only — no
decompiled source is reproduced here.

### `rea/rea-pass-2-copy-specs-2026-12-08.md` (new, partly stale — see below)
Specs for pass-2 candidates NOT copied (Tesseract, Mihon WebGPU
factory, Komikku cover theme, LAME, foliate-js, Lectern/Moon+), each
with its exact blocker. Licenses verified live 8 Dec 2026.
**Partly stale as placed:** §4 says the LAME PR was "prepared, not
pushed" — it has since merged as #70 (`803b86c`); §5 says the jadx
retry chain was "still running" — it completed (see the addendum
above). Read those two sections as historical record; the rest stands.

## What was deliberately NOT placed (and why)
- **Decompiled / proprietary content:** `~/workspace/rea-cleanrooms/storyweaver/`
  and any clean-room output never enter the repo, never get pasted
  into a file or PR body. Only behavioral specs (already in the REA
  reports above) cross. The jadx addendum states this explicitly.
- **`storyweaver/c1-work/` (JVM scratch + fetched sources), `storyweaver/recheck/`
  (audit scratch fetches), `storyweaver/fix/` (work dir),
  `storyweaver/placements/` (staging for already-placed handbooks),
  `storyweaver/src/` (upstream excerpts):** working material, not state records.
- **Handbook PDFs:** already placed on main; not re-placed.
- **VM-side bookkeeping:** triage notes and push scripts stay on the VM.
- **The 4-file foundation files** (`soul.md`, `intent.md`, `memory.md`,
  `brain.md`) are placed at the repo root in the same PR as this
  refresh, not under `docs/state/` — they are the live cognitive root,
  not a snapshot copy.

## Verification — SHA-256 of every file placed by this refresh (computed at placement time)
| Repo path | SHA-256 | Bytes |
|-----------|---------|------:|
| `docs/REPO_STATE.md` | `2ddce18cbd328d3121bd71869d64d1ea6c985dc061cf15ade313cf0e1e4c9400` | 9009 |
| `docs/state/README.md` | — (this file; hash recorded in the placement report) | — |
| `docs/state/REPO_STATE.md` | `2ddce18cbd328d3121bd71869d64d1ea6c985dc061cf15ade313cf0e1e4c9400` | 9009 |
| `docs/state/laptop-handoff-2026-12-08.md` | `05592e766c5e1cf8f62e186aa053a41d71847b18d980e252e0b866b730948188` | 8865 |
| `docs/state/audits/adversarial-audit-recheck-2026-12-08.md` | `142702a7fa6dc1cc2fb4a12aff061b975129be7f71da0a1d4df5051362cfa771` | 26148 |
| `docs/state/specs/reconciliation-local-spec-2026-12-07.md` | `7e81b1b06c9a4a44f1b5b826cb5a3b661a58279aff0b6655cca1c5433a8acfa4` | 20030 |
| `docs/state/rea/rea-pass-2-jadx-addendum-2026-12-08.md` | `c91fc83be7e0788c443644f43674a3d4f76692b98d5130f04abc9f3afce674e9` | 21998 |
| `docs/state/rea/rea-pass-2-copy-specs-2026-12-08.md` | `d63984bdcbc50be4bd29bbab699149767f606779b784190144194345b2107c74` | 8670 |
| `soul.md` | `168656af8a05aed8dedd303bacb268b3776db723e2ab03729b338688842d574f` | 6596 |
| `intent.md` | `84c3d6cd54d38312605c6b8c5842d7a6e7111b8c34bfae4cdba87c6820451ba5` | 7695 |
| `memory.md` | `24eeaafe94d4cb39be3d6fe99cd7807f5e37c64f4ae2e878702261a82d7006f7` | 8664 |
| `brain.md` | `ff17ea3304ac8942ef510e189e5a60a4e70ce808cfdd92739eb27e72f70239dc` | 9762 |
| `docs/handbooks/README.md` | `48a788f4ff7bf00b47cbc192c827383cbe0645df53f8f0b2dcb6a9d7678139a2` | 76048 |
