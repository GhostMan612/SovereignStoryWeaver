# GGUF global shared path — hardened status quo build (StoryWeaver)

Date: 7 Dec 2026. Base: main `699b29d` (reconciliation done, 0 open PRs).
Design: `~/workspace/shared-gguf-store/GLOBAL-SHARED-PATH-DESIGN.md` §3 (items 1–4 + 6),
SPEC.md D9–D14 (D13 DECIDED 7 Dec 2026 ~16:13 CST — lease/refcount, 30-day stale;
D14 + D6 free-space gate added 7 Dec 2026 ~16:50 CST — Glenn's call).

## Root-path sweep (done before building, live via GitHub code search)
- `"/storage/emulated/0/.Sovereign_GGUFs"` (root, no Documents): **0 hits**.
- `emulated/0` hits (7): all Documents-canonical (`/storage/emulated/0/Documents/.Sovereign_GGUFs`,
  `SHARED_GGUF_PARENT_PATH = "/storage/emulated/0/Documents"`).
- `ROOT_PATH` / `ROOT_FOLDER` / `rootFallback` / `getExternalStorageDirectory`: **0 hits**.
- Verdict: **no surviving root-path reference. Nothing to fix on that front.**

## Pre-existing finding (NOT fixed here — follow-up, flagged in PR)
- `GgufModelManager` is never constructed and `ModelsScreen` is never hosted in
  `MainActivity`; the onboarding GGUF pick stores `ggufFolderUri` in storage prefs
  but nothing bridges it into `SharedGgufStore`'s grant file. The WO-005 store
  is reachable only via `SharedGgufStore` directly (device tests). Hosting the
  manager + bridging the onboarding pick is a separate, laptop-verified change.

## Implementation plan (single PR, branch `gguf-global-hardened-status-quo`)
1. D9 hint: `MainActivity` — both `ggufFolderLauncher.launch(null)` call sites
   launch with the canonical folder URI (`DocumentsContract.buildDocumentUri`
   + `primary:Documents/.Sovereign_GGUFs`). `OpenDocumentTree` passes its input
   as `EXTRA_INITIAL_URI`.
2. D10 rename-resilient resolution: `SharedGgufGrantStore` stores a 2-line
   record (tree URI + folder document ID, backward-compatible with 1-line
   files); `SharedGgufStore.storeFolder()` resolves (a) stored tree URI,
   (b) tree URI rebuilt from the stored document ID, (c) name lookup under
   any persisted ancestor grant (Documents), else null. New `GrantState.MISSING`
   + ModelsScreen copy: rename/move/delete is detected, never a silent second
   folder. HONEST LIMIT (documented in code + PR): external-storage document
   IDs are path-based, so a rename breaks the stored ID too; without a parent
   grant the renamed folder cannot be found — the user renames it back in
   Files and re-picks. T7 proves the no-second-folder behaviour.
3. D11 grant recovery: `SharedGgufStore.recoverGrant()` on startup (called from
   `GgufModelManager.refresh()`): exact canonical document-ID match among
   persisted grants first, then a root-name match (`.Sovereign_GGUFs`).
4. D12 index hardening: `SharedGgufStore.publishIndexUpdate()` merges on read
   before writing (loader verify write-back + downloader entry write + lease
   refresh all use it); `rebuildIndex()` rescans the folder and rebuilds the
   index (pure `SharedGgufIndex.rebuildFromScan`), exact write; wired to
   `GgufModelManager.refresh(rebuildIndex = true)` / `rescanAndRebuildIndex()`.
5. D13 deletion guard (DECIDED): `SharedModelLease` + `leases` on
   `SharedModelsIndex` (additive, round-tripped by `SharedGgufIndex`;
   missing/corrupt leases array → no guard, never a load failure); pure
   `SharedGgufLeases` (30-day stale, live-lease block, only-copy rule);
   lease refreshed on model open via a loader seam (`onModelOpened`);
   `SharedGgufStore.deleteModel()` enforces the guard and removes stale
   leases + the index entry on delete; `GgufModelManager.deleteModel()`
   surfaces outcomes. No delete button in ModelsScreen yet (follow-up).
6. Onboarding copy: ModelsScreen NONE/LOST copy names `Documents/.Sovereign_GGUFs`
   explicitly; new MISSING copy; SafOnboardingStep already names the display
   path — no change needed beyond the ModelsScreen copy.
7. D14 missing-model scan: pure `SharedGgufStoreLogic.missingModels` diffs the
   catalog against the scan + index (absent, or present with wrong size/hash —
   unrecognized header, index-recorded size mismatch, or pinned-hash mismatch;
   unknown hash is not a mismatch; catalog `approxBytes` is display-only, never
   a correctness check, because Qwen's is approximate). `SharedModelSuggester.fitsModel`
   (extracted from `suggest()`, same rule) supplies per-model fit; the manager
   enriches with expected RAM + `recommended` flag; ModelsScreen shows a
   "Missing models" section with a download button per model (disabled with a
   reason when the entry is not pinnable or does not fit). Never auto-downloads.
8. D6 free-space gate (spec value 2×, do not change): pure
   `SharedGgufDownloaderLogic.freeSpaceGate` (free ≥ 2× model size, transient
   holds temp + copy); enforced in `SharedGgufDownloader.download()` before
   the temp file is created, throwing a message naming needed + available
   space. `HardwareTierAdvisor.hasHeadroom` already encoded the 2× rule for
   the load path; the gate is the download-path enforcement. `GgufModelManager`
   passes its `freeDataBytes` lambda to the downloader.

## Verification
- JVM tests on this VM (kotlinc 2.2.0 + Temurin JDK 17): new
  `GgufGlobalHardeningTest` + all existing `Wo005SharedGgufTest` tests.
  Harness: `run-gguf-jvm-tests.sh` (single kotlinc invocation — one module,
  so `internal` members are visible to tests — own stubs for
  DocumentsContract/Intent/DocumentFile/ContentResolver; Compose/Android
  compile is laptop-only). NOTE: a full run takes ~15 min on this loaded VM;
  run with nohup in the background and poll the log.
- Laptop/Moto G only (specced in PR): T1 EXTRA_INITIAL_URI exact URI +
  not-yet-created-folder case; T2 grant survival after data-clear; T7 rename
  resilience; Android/Compose compile; Moto G narration load.
