# WO-008 Hostile Audit Report — SovereignStoryWeaver

Read-only audit pass performed against `main` @ `8eab380` (+ WO-007 working
tree) before remediation. Every finding below was reproduced or directly
verified in code/APK; fixes land in the WO-008 remediation batch and are
re-verified there. Severity: Critical > High > Medium > Low.

> Status: **REMEDIATION APPLIED + RE-VERIFIED** (see Fix column). Original
> findings preserved verbatim for traceability.

## Critical

_None found._

## High

| # | Finding | Evidence | Fix (WO-008 batch) |
|---|---|---|---|
| H1 | **R8 strips `@UsedByGodot requestVoiceTurn()`** — release dex contains no `requestVoiceTurn` / class name; Godot orb taps would silently fail in release builds. | `assembleRelease` APK dex string scan: `StoryWeaverBridge` + `on_mood_changed` present, `requestVoiceTurn` absent. `app/proguard-rules.pro` was a placeholder comment. | Explicit keeps for `StoryWeaverGodotPlugin` (all members), `StoryWeaverGodotFragment` constructors, and Godot plugin base; verified by re-scanning release dex. |

## Medium

| # | Finding | Evidence | Fix |
|---|---|---|---|
| M1 | **Zip-Slip via CBZ entry extension** — `storePage` builds `p%04d.<ext>` from unsanitized `entry.name.substringAfterLast('.')`; crafted names can escape the book directory (sandbox-contained). | `SafBookImporters.kt:49`, `FileComicPageStore.storePage`. | Extension whitelist (`CbzParser.IMAGE_EXTENSIONS`), reject others; regression test. |
| M2 | **Unbounded decompression** — EPUB entries read via unbounded `readBytes()`; SAF temp copy and CBZ extraction have no size/count caps (zip-bomb OOM/disk fill). | `EpubParser.readEntryText`, `SafBookImporter.copyUriToTemp`. | EPUB per-entry (≤ 8 MB) + TXT whole-file (≤ 8 MB) caps landed upstream (m-05). WO-008 adds the rest: SAF temp copy ≤ 512 MB, CBZ ≤ 2000 pages / ≤ 64 MB per page / ≤ 1 GB extracted; guarded reads throughout. |
| M3 | **CI lacks JVM + ELF gates** — workflow ran secret scan, schema check, pytest, dead-assets only; a 16 KB regression or JVM failure would merge green. | `.github/workflows/ci.yml`. | Add JDK 21 setup + `testDebugUnitTest` + `assembleDebug` + committed `scripts/check_elf_alignment.py` over the built APK. |
| M4 | **Stale documentation claims** — blueprint lists unimplemented production items as current (Oboe mixer, sqlite-vec hybrid, LiteRT panel/OCR, PDF/CBR import, `SeedFixtureImporter`/`Media3StubMixer` names); README quickstart still points at Google Drive cheat sheets (7 masterbook PDFs now live in `docs/handbooks/`). | `docs/ARCHITECTURE_BLUEPRINT.md` §2 table; `README.md:35`. | Reconcile blueprint table + README to shipped reality; mark future items as roadmap. |

## Low

| # | Finding | Evidence | Fix |
|---|---|---|---|
| L1 | Single `network_security_config.xml` permits cleartext loopback in **release** too (loopback only, but WO-008 §1.2 wants cleartext disabled in release). | `app/src/main/res/xml/network_security_config.xml`. | Split debug/release configs: release = no cleartext anywhere; debug keeps loopback. |
| L2 | Comic page writes are not atomic (direct stream to final filename; crash mid-copy leaves a corrupt page file). | `FileComicPageStore.storePage`. | Write to `*.tmp` then atomic rename. |
| L3 | Proxy entitlement store is in-memory only — restarts reset trial windows and RTDN dedupe state (documented skeleton limit). | `proxy/app/entitlements.py` module docstring. | Accepted for 1.0 skeleton; documented as the seam for a durable store. |
| L4 | Uvicorn access log prints `?uid=…` query strings. Mitigated client-side: the uid sent is already a truncated SHA-256 of ANDROID_ID (see `InstallUid`). | `proxy` uvicorn access log at gate. | Accepted (hashed id only); noted for the production deployment to disable query-string access logging. |

## Verified-clean (no findings)

- **Zero secrets:** repo grep + release-APK dex/native string scan: 0 hits for
  `sk-…`, `xi-api-key`, `AIza…` patterns.
- **16 KB ELF:** every `.so` in debug *and* release APKs measures LOAD
  `align 0x4000` (gradle-path, graphics-path, godot, mlkit-ocr, sqlite3) —
  including the ML Kit native lib pulled in by WO-007.
- **Godot pack:** `assets/sovereign_room.pck` STORED (compress_type 0) in both
  APKs, launched via `--main-pack res://sovereign_room.pck`.
- **SQL safety:** no string-interpolated SQL found in `app/src/main`; all
  queries parameterized. Two-DB split intact; spoiler barrier is SQL-level
  (`end_order <= cursor` / `source_order > cursor` for future-entity trap).
- **Privacy:** `allowBackup="false"`; proxy logs allow-listed fields only
  (pytest redaction test); no prose/titles/transcripts in any log line found.
- **Runtime invariants:** WAL + `busy_timeout=5000` pragmas at open;
  `SimpleBasePlayer` main-thread posting; explicit `startForeground` on
  load/play; single-mount hoisted `GodotFragment` with container-existence gate.
- **Dead assets:** every file under `app/src/main/assets/` and `godot_room/`
  is registered in `manifests/assets_manifest.json` (JVM test + CI check).

## Remediation verification

WO-008 batch re-verified on the merged tree (WO-007 + remote WO-005 line):

- **Tests:** pytest 19/19; JVM 378/378 (incl. 3 new `Wo008RemediationTest`
  negatives: traversal/non-image extension rejection, atomic publish +
  byte-cap, 2000-page cap). See `docs/evidence/WO-008/`.
- **H1:** `assembleRelease` dex re-scan — `requestVoiceTurn`,
  `StoryWeaverGodotPlugin`, `StoryWeaverBridge`, `StoryPlaybackService`
  all present (previously stripped).
- **ELF/pck:** `scripts/check_elf_alignment.py` over debug *and* release
  APKs — all 12 `.so` LOAD aligns ≥ 0x4000 (incl. llama/ggml after the
  `max-page-size=16384` linker fix), `sovereign_room.pck` STORED.
- **L1:** release `network_security_config` = base-config
  `cleartextTrafficPermitted=false` only (verified via `aapt2 dump
  xmltree` on the release APK); debug APK keeps loopback domains.
- **Secrets:** source scan (`app/`, `godot_room/`) + debug/release dex
  string scan — clean.
- **CI (M3):** `.github/workflows/ci.yml` now runs JDK 21 +
  `testDebugUnitTest` + `assembleDebug` + the ELF/pck script.
- **Device:** B160V (`7040016025040287`) debug + signed-release smoke —
  launch, reader, Library, guided comic render, Room sheet, zero
  `FATAL EXCEPTION`/`UnsatisfiedLinkError`. Moto G (`ZT4222BMWN`) was not
  attached for this leg (flagged missing; prior WO gates cover it).
