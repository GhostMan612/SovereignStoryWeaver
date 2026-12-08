## GGUF global shared path: hardened status quo (SPEC D9–D14 + D6 gate)

Implements the adopted hardened status quo for the shared GGUF store
(Glenn, 7 Dec 2026 ~16:06 CST; deletion guard decided 7 Dec 2026 ~16:13 CST,
lease/refcount, 30-day stale; D14 + free-space gate added 7 Dec 2026 ~16:50 CST).
Design:
`~/workspace/shared-gguf-store/GLOBAL-SHARED-PATH-DESIGN.md` §3 (items 1–4 + 6),
SPEC.md D9–D14. Base: main `699b29d`. No spec edits in this PR — the rules
already live in SPEC.md.

### Root-path sweep (done before building)
- `"/storage/emulated/0/.Sovereign_GGUFs"` (root, no Documents): **0 hits**.
- `emulated/0` hits (7): all Documents-canonical.
- `ROOT_PATH` / `ROOT_FOLDER` / `rootFallback` / `getExternalStorageDirectory`: **0 hits**.
- **No surviving root-path reference. Nothing to fix on that front.**

### What changes
1. **D9 convergence hint** — `MainActivity`: both GGUF picker launches now
   pass the canonical folder URI (`DocumentsContract.buildDocumentUri`,
   `primary:Documents/.Sovereign_GGUFs`), so `OpenDocumentTree` puts it in
   `EXTRA_INITIAL_URI`. Display hint only; grants nothing, forces nothing.
2. **D10 rename-resilient resolution** — the grant file now stores the
   folder's document ID alongside the tree URI (two-line record,
   backward-compatible with one-line files). `storeFolder()` resolves: stored
   tree URI → tree URI rebuilt from the stored document ID → name lookup
   under a persisted ancestor grant. New `GrantState.MISSING` + Models screen
   copy: a renamed/moved/deleted folder is detected, never silently replaced
   with a second empty folder. **Honest limit, stated in code:** document IDs
   are path-based, so a rename breaks the stored ID too, and this app holds
   no parent grant to search by — the user renames the folder back in Files
   and re-picks.
3. **D11 grant recovery** — `refresh()` first calls `recoverGrant()`: if no
   grant is stored but the OS still lists a persisted grant for the folder
   (exact canonical document-ID match, then root-name match), it is re-stored
   instead of re-prompting.
4. **D12 index hardening** — `publishIndexUpdate()` merges on read before
   writing (loader verify write-back, downloader entry write, lease refresh);
   `rebuildIndex()` rescans the folder and rebuilds `models.json` from disk
   (pure `rebuildFromScan`), wired to `rescanAndRebuildIndex()`.
5. **D13 deletion guard (DECIDED)** — `leases` array in `models.json`
   (`{package, file, last_open}`), one lease per (package, file), refreshed
   on model open only via the loader seam. A live lease (opened within 30
   days) blocks deletion with a prompt naming the file and the leasing
   package; a stale lease does not block and is removed on delete; deleting
   the only copy of a catalog entry needs explicit confirmation naming the
   file. Missing/corrupt `leases` degrades to the only-copy confirmation,
   never a load failure. `SharedGgufStore.deleteModel()` +
   `GgufModelManager.deleteModel()` are the entry points; no delete button in
   the Models screen yet (follow-up).
6. **Onboarding copy** — Models screen NONE/LOST copy now names
   `Documents/.Sovereign_GGUFs` explicitly; new MISSING copy added.
7. **D14 missing-model scan** — the scanner diffs the catalog against the
   folder inventory (scan + `models.json`): absent, or present with a wrong
   size/hash (unrecognized header, index-recorded size mismatch, pinned-hash
   mismatch) counts as missing. The Models screen shows each missing model
   with expected RAM, size, fits-this-device, and a download button (disabled
   with a reason when the entry has no pinned download or does not fit);
   the suggester's recommendation is highlighted when it is missing.
   Catalog `approxBytes` is display-only, never a correctness check (Qwen's
   is approximate). Downloads use the existing D6 flow, never auto-download.
8. **D6 free-space gate (spec value 2×)** — the downloader blocks a download
   before creating the temp file when free space is below 2× the model size
   (the transient holds both the temp and the copy), with a message naming
   the space needed and the space available. `HardwareTierAdvisor.hasHeadroom`
   already encoded the 2× rule for the load path; this is the download-path
   enforcement.

Also: WO-005 work-order doc gains a "Hardened status quo" addendum (D9–D14 + D6 gate).

### Pre-existing gap — NOT fixed here (follow-up)
`GgufModelManager` is never constructed and the Models screen is never hosted
in `MainActivity`; the onboarding GGUF pick stores `ggufFolderUri` in storage
prefs but nothing bridges it into the store's grant file. Hosting the manager
+ bridging the onboarding pick is a separate, laptop-verified change.

### Verified on this VM (JVM)
- New `GgufGlobalHardeningTest` (20 tests) + all existing
  `Wo005SharedGgufTest` tests (41 tests) — **61/61 pass** via
  `run-gguf-jvm-tests.sh` (kotlinc 2.2.0 + Temurin JDK 17, single-module
  compile, minimal android.* stubs). Covers: hint URI string, tree-URI
  parsing, ancestor rules, grant record round-trip + legacy one-line files,
  rescan-rebuild, lease merge, lease round-trip + corrupt-leases degradation,
  30-day liveness boundaries, deletion decisions (live lease blocks, stale
  does not, only-copy confirms, second copy allows), lease refresh on
  successful load only (never on refusal), missing-model diff (absent,
  wrong hash/size, unrecognized, unknown-hash not flagged), per-model fit,
  and the 2× free-space gate boundary.

### NOT verified — laptop / Moto G only
- Android/Compose compile (no SDK on this VM).
- **T1** — `EXTRA_INITIAL_URI`: picker opens at the folder when it exists;
  behaviour when the folder does not exist yet; exact URI confirmation.
- **T2** — grant survival after data-clear (`getPersistedUriPermissions()`
  still lists the grant; recovery without re-pick).
- **T7** — rename resilience: rename `.Sovereign_GGUFs` in Files → no second
  empty folder is created, MISSING copy shows, rename-back + re-pick restores
  without re-download.
- Moto G fd-load + narration leg.

### Invariants
Two-database split, FTS5 spoiler barrier, zero-key APK, 16 KB ELF, SAF-only
storage, `Documents/.Sovereign_GGUFs` — all untouched. No new permissions,
network, keys, or native code.
