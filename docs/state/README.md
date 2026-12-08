# SovereignStoryWeaver state snapshot — 2026-12-07

**What this is:** a STATE SNAPSHOT. Everything the VM knew about this repo on
7 Dec 2026, placed in the repo so the laptop agents can `git pull` and know
where everything stands from this end. This is the knowledge the loop works
from — it is **not** a claim the repo is now self-healing, self-improving, or
self-teaching. Nothing in this snapshot merges, builds, or rebases anything.

**Base:** main `518f536` ("WO-008: hostile audit remediation (R8 keeps,
import hardening, CI gates)", 7 Dec 2026 ~18:17 CST).

**How this snapshot was built:** GitHub API data-route only, from the VM's
local knowledge (audit reports, findings, specs, REA reports, verification
JSON). No git commands, no worktrees, no clones. Every placed file was
verified byte-identical (SHA-256) to its VM source before the tree was built
— full hashes in "Verification" below. Note: the 4-repo inventory's hash
list was not found in the workspace at placement time, so the hashes below
are the fresh values computed when the files were placed; compare them
against the inventory before treating the snapshot as verified.

## Where the repo stands

### Merged — work orders WO-001–WO-008 all landed on main
| WO | Commit | What |
|---|---|---|
| WO-001 seed slice | `88304a1` | Two-DB SQLite, FTS5 spoiler gate, minimal reader, 13/13 JVM |
| WO-002 Godot room | `04daf9f` | Godot 4.7.2 room bridge, 20/20 JVM |
| WO-003 SAF EPUB/CBZ | `cc125a8` | SAF import, Library, zero-OOM ComicViewport, 28/28 JVM |
| WO-004 mixer + MediaSession | `63f74cf` | 3-bus mixer, MediaSessionService, local TTS narration, 38/38 JVM |
| WO-005 GGUF store | `c601ef2` (PR #7, rebased) | Shared GGUF store + GGUF-directed narration, 41/41 JVM on VM |
| WO-006 metered proxy | `8eab380` | FastAPI proxy, 10-day trial entitlement, spoiler-safe voice Q&A, pytest 12/12, JVM 46/46 |
| WO-007 panel segmentation | `3a0c7af` | Comic panel segmentation, speech-bubble OCR, guided panel view |
| WO-008 hostile audit remediation | `518f536` | R8 keeps, import hardening, CI gates |

Also merged: GGUF global shared path, hardened status quo (SPEC D9–D14 +
D6 free-space gate), PR #52 (`d5399cb`).

### Open PRs — 0 · Open issues — 0 (verified live 7 Dec 2026 ~18:29 CST)

### Handbooks — 20/20 placed + merged
Sets 1–20 per `audits/brain-gap-audit-2026-12-06.md`. PDFs under
`docs/handbooks/` + README index. Gap audit verdict: zero brain gaps —
placement only.

### REA copies — 18/18 merged
Mihon Apache-2.0 copies A1–A4 and D1–D6; clean-room B1–B3 (Librera/Lectern
patterns) and C1–C4 (panel/Bubble Zoom, X-Ray entity index, format-plugin
seam, versioned bookmarks). GPL/AGPL/proprietary sources were ideas-only,
never copied. Full reports in `rea/`.

### CI — single `gates` check only
Secret-scan + schema/JSON validation. No Gradle job: CI green never covers
the Android build or the JVM test suite (see G-05 in the local spec).

### ⚠️ `docs/REPO_STATE.md` on main is stale — and so is the copy here
`docs/REPO_STATE.md` is stamped 7 Dec 2026 ~16:07 CST, main `11284ef`.
The copy placed in this snapshot (`REPO_STATE.md`) is byte-identical to it
(same SHA-256 — see "Verification"). Both predate the GGUF merge #52
(`d5399cb`), WO-007 (`3a0c7af`), and WO-008 (`518f536`). This snapshot
does **not** pretend to be a refresh: a new REPO_STATE covering WO-007 /
WO-008 is still owed.

### Decisions still Glenn's — do not settle these in a PR body
All specced with options + a recommendation in
`specs/reconciliation-local-spec-2026-12-07.md` §3; Glenn decides.
- **G-01** — Qwen3.5-0.8B download URL + SHA-256 (unpinned; no publisher build chosen).
- **G-02** — Proxy auth (M-02; RTDN webhook unsigned).
- **G-03** — Durable entitlement store (M-03).
- **G-04** — Real TTS upstream + release proxy domain (M-05).
- **G-05** — CI workflow fix (M-08, workflow half; token lacks workflow scope — Glenn's browser/laptop route).
- **G-06** — m-03 WO-005 precondition (speaker/style extraction + cast resolution).
- **G-07** — m-15 account / Play-licensing identity.
- **G-08** — Voice packs store (Lectern L2, from REA).

### Laptop / device-gated (VM does not do these)
Full Gradle build, CMake/llama.cpp native compile + 16 KB ELF, Compose
compilation of merged UI wiring, JVM harness staleness, D5 theme wiring,
TTS unification follow-up, windowed `loadBook` (L-01–L-07); WO-005 fd-load
+ grant-loss device legs, read-along UI + lock-screen progress, full device
regression (D-L01–D-L03). All in `specs/reconciliation-local-spec-2026-12-07.md`
§1–§2, each with its gate. Devices: Moto G 2025 (`ZT4222BMWN`), B160V.

### Standing rules that apply to everything above
- Shared GGUF folder for ALL Sovereign Android apps is
  `Documents/.Sovereign_GGUFs` (`/storage/emulated/0/Documents/.Sovereign_GGUFs`),
  via SAF — never storage root. A GGUF LLM generates **text, not speech** —
  it directs, Android TTS speaks.
- Merge rule: merge only after CI is verified green on the PR head AND the
  PR is MERGEABLE/CLEAN; mark drafts ready first; squash-merge; prune the
  branch only after confirming the merge, as a separate step, never chained;
  red stays open.
- Two-database SQLite (`book_content` / `user_state`, WAL, never merged),
  FTS5 spoiler gate, AndroidX bundled SQLite 2.5.0, zero-key APK, SAF-only
  storage, 16 KB ELF alignment, Godot pinned 4.7.2.stable.

## What's in this directory

### `REPO_STATE.md` (this directory)
The 16:07 CST snapshot (main `11284ef`, 0 open PRs/issues, 20/20
handbooks). **Stale** — see the warning above. Placed as the record of
that snapshot, not as current state.

### `audits/` — the audit program (verdicts NOT RECONCILED as a program; fixes landed separately)
| File | What it is | Date | Covers | Current vs stale |
|------|-----------|------|--------|------------------|
| `adversarial-audit-2026-12-07.md` | Read-only adversarial audit, handbook lens | 7 Dec 2026 ~09:00 CST | Base `8eab380` (WO-006). **1 BLOCKER, 9 MAJOR, 15 MINOR.** | Record of the audit. Most findings fixed + merged after it (B-01, M-01, M-04, M-06, M-07, M-09, minors); M-02/M-03/M-05/M-08 partly open — see local spec §3. No live spoiler leak found on main. |
| `brain-gap-audit-2026-12-06.md` | Masterbook gap audit vs Drive `coding cheat sheets` (49 sets) | 6 Dec 2026 ~21:54 CST | Base `cc125a8`. Verdict: **zero brain gaps**, placement only. | Closed out — 20/20 handbooks now on main. |
| `audit-tree-2026-12-07.txt` | Recursive tree listing the audit read from | 7 Dec 2026 | Repo tree at audit time. | Historical record. |

### `specs/` — build instructions for the laptop agent
| File | What it is | Date | Covers | Current vs stale |
|------|-----------|------|--------|------------------|
| `reconciliation-local-spec-2026-12-07.md` | Local-model spec: laptop / device / decision-gated remainder | 7 Dec 2026 ~16:07 CST | Base `11284ef`. L-01–L-07, D-L01–D-L03, G-01–G-08, REA follow-ups. | The remainder list itself is current, but its "what is DONE" preamble predates the GGUF #52, WO-007, and WO-008 merges. Read §1–§3 as the open list; the preamble is stale. |
| `shared-gguf-draft-WO.md` | Shared GGUF store draft WO (WO-004 numbering) | 6 Dec 2026 21:20 CST | Written against root path, before Glenn's 22:13 CST reversal to Documents. | **Superseded / stale.** WO-005 landed as `c601ef2` with Documents canonical. Kept for reference only. |

### `rea/` — reverse-engineering analysis (research only; permissive copies already merged, the rest ideas-only)
| File | What it is | Date | Covers | Current vs stale |
|------|-----------|------|--------|------------------|
| `rea-pass-1-2026-12-07.md` | Top 10 similar apps ranked; first pass on top 3 (Mihon, KOReader, Librera), read-only, no decompiling | 7 Dec 2026 08:20–08:38 CST | Base `8eab380`. Headline: GGUF-directed narration, Godot room, spoiler-safe Q&A are novel; reference apps fill the substrate. | Closed out as a report — its copy phase ran separately and 18/18 copies are merged. |
| `rea-pass-2-2026-12-07.md` | Decomp-REA, top 12; closes most pass-1 license items; corrects pass-1 claims from the binaries | 7 Dec 2026 ~12:50–14:42 CST | Base `54e7e867`. **jadx completed for zero candidates** (VM memory exhaustion); every jadx-dependent claim stays unverified; decomp chain still running at report time. | **Partly open** — decomp chain status is as of 14:42 CST; check `~/workspace/rea-cleanrooms/storyweaver/run-decomp.log` before re-running anything. No decompiled source appears in this report — behavioral specs only. |
| `pass2-worker-a.md` | Worker A report: open-source deep pass + top-12 extension | 7 Dec 2026 ~12:50–14:00 CST | Base `54e7e867`. Licenses verified live; pass-1 claims re-checked. No decompiling by this worker. | Companion to pass 2. |
| `pass2-worker-b.md` | Worker B report: proprietary decomp in clean rooms (Lectern, Moon+, Perfect Viewer, ReadEra, Play Books, Kindle) | 7 Dec 2026 ~12:50–14:40 CST | apktool resources complete for most; jadx killed/queued throughout. | Companion to pass 2. **No decompiled source is pasted anywhere in this report** — behavioral specs only. |

### `work-orders/` — WO-003 history (superseded, kept for the record)
| File | What it is | Date | Covers | Current vs stale |
|------|-----------|------|--------|------------------|
| `WO-003-draft.md` | WO-003 draft (EPUB/CBZ import + 3-bus mixer shell) | 6 Dec 2026 | Written against main `04daf9f`. | **Superseded** — WO-003 landed on main as `cc125a8`; mixer half is WO-004's scope; GGUF footer stale (WO-005, Documents). |
| `WO-003-push-blocked-2026-12-06.md` | Why the WO-003 push was NOT done (already landed) | 6 Dec 2026 22:24 CST | Live check at 22:24 CST: main `cc125a8`, WO-003 landed 21:38 CST. | Closed historical record. |

### `gguf/` — the shared GGUF store
| File | What it is | Date | Covers | Current vs stale |
|------|-----------|------|--------|------------------|
| `gguf-global-DESIGN.md` | GGUF global shared path: hardened status quo build (SPEC D9–D14 + D6 gate) | 7 Dec 2026 | Base main `699b29d`. Root-path sweep: 0 root hits, all Documents-canonical. Deletion guard: lease/refcount, 30-day stale (D13 decided 16:13 CST). | **Landed** — merged as PR #52 (`d5399cb`). Current as the design record. |
| `gguf-global-pr-body.md` | PR body for #52 | 7 Dec 2026 | Same design, same base. | **Landed** with #52. Historical record. |
| `wo005-push-pr-body.md` | PR body for WO-005 (PR #7) | 6 Dec 2026 | Shared store + on-device narration; Documents canonical; root reversal recorded. | **Landed** — PR #7 merged as `c601ef2`. Historical record. |
| `gguf-ai-dir.json` | Live `app/.../ai/` directory listing from main `11284ef` | 7 Dec 2026 | The WO-005 `ai/` package as placed. | Snapshot at `11284ef`; predates WO-007/WO-008 (which did not touch `ai/`). |

### `verification/` — machine-readable live checks (JSON)
| File | What it is | Date | Covers | Current vs stale |
|------|-----------|------|--------|------------------|
| `verify-recon.json` | `list_commits` / `list_pull_requests` / `list_issues` output for the reconciliation run | 7 Dec 2026 | Commits `699b29d`, `11284ef`, `a203172`, `af424c4`; 0 open PRs/issues at that check. | **Stale** — snapshot at the `11284ef` era; main has since moved to `518f536`. |
| `verify-p2.json` | Live verification output for REA pass 2 | 7 Dec 2026 | Commits around base `54e7e867` (incl. #42 M-07 spoiler fix). | **Stale** — snapshot at the `54e7e867` era. |
| `drive-inventory.json` | Google Drive inventory behind the handbook placements | 6 Dec 2026 | `coding cheat sheets` folder contents. | Record of the source inventory; placements are complete (20/20). |

### `sweeps/` — full-repo sweep
| File | What it is | Date | Covers | Current vs stale |
|------|-----------|------|--------|------------------|
| `SovereignStoryWeaver.md` | Read-only full-repo audit (sweep), findings G-1..G-13 style | 7 Dec 2026 ~09:37–10:00 CST | Main `898330c` audited (brief's `8eab380` baseline already stale at the time). | **Stale as a state read** — main has moved through the merge run since; the findings are the record of that sweep, several since addressed by the reconciliation fixes. |

### `audit-src/README.md` (this directory's `audit-src/`)
The README of the `audit-src/` source mirror the adversarial audit read
from (full source fetched via API for grep; the local clone was NOT
touched). The mirror itself is **not** placed — this file is the record of
how the audit was done and what the product is.

## What was deliberately NOT placed (and why)
- **Decompiled / proprietary content:** `~/workspace/rea-cleanrooms/storyweaver/`
  (1.3 GB) and any clean-room output never enter the repo, never get pasted
  into a file or PR body. Only behavioral specs (already in the REA reports
  above) cross. The pass-2 reports state this explicitly, and jadx
  completed for zero candidates in any case.
- **`storyweaver/fix/` (131 MB work dir), `storyweaver/placements/` (29 MB
  staging for already-placed handbooks), `storyweaver/wo004-work/`
  (worktree copy), `storyweaver/src/` (upstream excerpts):** working
  material, not state records.
- **Per-repo overlay root files (soul/intent/memory/brain):** a separate
  decision, not part of this handoff.
- **Handbook PDFs:** already placed on main / in open PRs; not re-placed.
- **VM-side bookkeeping:** triage notes and push scripts stay on the VM.

## Verification — SHA-256 of every placed file (computed at placement time)
| Repo path | SHA-256 | Bytes |
|-----------|---------|------:|
| `docs/state/README.md` | — (this file; hash recorded in the placement report) | — |
| `docs/state/REPO_STATE.md` | `c2a804e8ded47ad2c14f594655837bc1921caaf4be4ff53bcadff76c7a0dc1a9` | 4474 |
| `docs/state/audits/adversarial-audit-2026-12-07.md` | `951ea4f61fdd715d0cf80de305c75a32ff6acde68640f29a9b648d76eb5a701e` | 39095 |
| `docs/state/audits/brain-gap-audit-2026-12-06.md` | `dd5da5b20bdd8ca2b48352c0a06c9f6ea273038c7e61660d59c3eaeb47fbfce3` | 15782 |
| `docs/state/audits/audit-tree-2026-12-07.txt` | `cd273d7dca013acc09d3f1db6374feaf9d79036c6a029aca60ab82fd00e7f411` | 8340 |
| `docs/state/specs/reconciliation-local-spec-2026-12-07.md` | `f2bc3f49c539e767d7fcecbb8cffa428f13f13bf7faee210499546b31324b503` | 13167 |
| `docs/state/specs/shared-gguf-draft-WO.md` | `1c612ee33e40b202e0882df2a1199b95d7badaa508562970de6dc53a1854d682` | 7377 |
| `docs/state/rea/rea-pass-1-2026-12-07.md` | `b30191ad671a5d0f5fed352a467b8dbf1d5d97268f17c6aad58a97599a6eba2a` | 54409 |
| `docs/state/rea/rea-pass-2-2026-12-07.md` | `8794f00123b489193e9f5ceccbf9e7b4f5761d5747ce84df973a6d1d1153fdbc` | 33141 |
| `docs/state/rea/pass2-worker-a.md` | `38398fcbb87562385c4ce9b2f900a25193cd9b571625e20d492bfcb7f3165d0e` | 50553 |
| `docs/state/rea/pass2-worker-b.md` | `b0824f4c55deec61c3baef7cf5b5985a05dcefbc5493fd7a4ddf5d5c1a91687b` | 35438 |
| `docs/state/work-orders/WO-003-draft.md` | `2625f11a7e3280c602fe9a3bdc42e9c39a305228317c71d4f8f65d97231c93f9` | 20315 |
| `docs/state/work-orders/WO-003-push-blocked-2026-12-06.md` | `c4f033e87b061a901e5da55c80e3e76ba71180436ef84ee8eaaf39f72f783abd` | 1888 |
| `docs/state/gguf/gguf-global-DESIGN.md` | `e0ee76cc28fc9cca5f7fbf6ec8e963ac0c448529a553aa928182ae7f50dcd301` | 5772 |
| `docs/state/gguf/gguf-global-pr-body.md` | `acec22f2c79b2073e151051740c5fa237fd1c03399565319e85ad0d1f7b5825b` | 6321 |
| `docs/state/gguf/wo005-push-pr-body.md` | `33ec5d76aba241d72193bdd0e850c21b23c1af19ba2c756850f8555958951e82` | 7306 |
| `docs/state/gguf/gguf-ai-dir.json` | `3a9245fb747638cafef97f6eb36f0ad58c1a9206d3fed91b6790cf15dc1a8567` | 15614 |
| `docs/state/verification/verify-recon.json` | `9473eda61e906c0ccd64be0586c703b2d4e13a10a6d45fd79ae166999ea77658` | 4584 |
| `docs/state/verification/verify-p2.json` | `acb5b0c57bdf709b311f2070d4c975f55244936ecc83775b5a2fcb620d022e51` | 32956 |
| `docs/state/verification/drive-inventory.json` | `ecc16db2d2b4141a47c512a4ad42e3d69c9f7a824850ea895e38527ec4772154` | 17906 |
| `docs/state/sweeps/SovereignStoryWeaver.md` | `740cb7f080aefd78b859695545ec04feda940feaec3b84dd20ffe47b72c590be` | 26635 |
| `docs/state/audit-src/README.md` | `43e0bd0fae7bc1fcd97ff3bdb3bd409dc60ea7ba7fc36ef4ed2a0053b87a54af` | 11574 |
