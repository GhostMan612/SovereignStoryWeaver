# WO-008: Phase 5 — Hostile Read-Only Audit, Remediation & v1.0.0 Release Gate

**Repo:** `C:\SovereignStoryWeaver` (`GhostMan612/SovereignStoryWeaver`)  
**Build JDK:** `JAVA_HOME=C:\Users\612co\.jdks\jbr-21.0.11`  
**Goal:** Treat the entire repository like a skeptical external reviewer, reconcile every documentation claim against actual code, verify security/reliability invariants, remediate all findings in one clean batch, and sign off on v1.0.0.

## 1. Hostile Audit Checklist (Read-Only Pass First -> Single Remediation Batch)
1. **Doc-to-Code Truth Reconciliation:**
   - Reconcile `README.md`, `docs/ARCHITECTURE_BLUEPRINT.md`, and `docs/work_orders/` against actual code: exact table counts, test counts, supported formats, Godot version (`4.7.2.stable`), SQLite driver (`androidx.sqlite:sqlite-bundled:2.5.0`), and trial/free-tier behavior. Remove any stale claims or unimplemented promises.
2. **Security & Privacy Audit:**
   - Verify **zero** hardcoded secrets/API keys anywhere in repo or APK (`grep` + APK strings check).
   - Verify `android:allowBackup="false"`, TLS-only external URLs (cleartext disabled in release manifest/network security config), parameterized SQLite queries everywhere (zero string-interpolated SQL), Zip-Slip & zip-bomb guards on EPUB/CBZ, and atomic `.tmp -> rename` writes on all cached files.
   - Verify proxy logs contain zero book prose, titles, or Q&A transcripts.
3. **Reliability, Packaging & Play Store Compliance:**
   - Verify every `.so` in the release/debug APK passes `readelf -l` **16 KB (`0x4000`) ELF alignment**.
   - Verify `assets/sovereign_room.pck` is `STORED` (`noCompress`), zero dead assets exist, and all download/release URLs are live or cleanly removed.
   - Verify `PRAGMA journal_mode=WAL`, `busy_timeout=5000`, `SimpleBasePlayer` main-thread compliance, explicit `startForeground`, and Activity-root single-mount `GodotFragment` invariant.
4. **CI Enforcement (`.github/workflows/ci.yml`):**
   - Ensure CI runs on every push and PR: secret scan, schema/manifest validation, `pytest proxy/tests/`, `./gradlew testDebugUnitTest`, `./gradlew assembleDebug`, and automated 16 KB ELF alignment check on the built APK.

## 2. Explicit Edge Cases
- **Clean Release Build:** Run `./gradlew assembleRelease` (or signed debug/release verification) confirming R8/ProGuard keep rules preserve `StoryWeaverGodotPlugin` `@UsedByGodot` methods, `androidx.sqlite` JNI bindings, and `MediaSessionService`.
- **Clean Reinstall & Upgrade Path:** Verify upgrading over an existing `user_state.db` preserves bookmarks and reading progress with zero `SQLiteException`.

## 3. Objective Exit Criteria
Run from `C:\SovereignStoryWeaver` with `JAVA_HOME=C:\Users\612co\.jdks\jbr-21.0.11`:
1. Commit `docs/audit/HOSTILE_AUDIT_REPORT.md` documenting every finding (Critical / High / Medium / Low) and its verified fix commit.
2. `pytest proxy/tests/` + `./gradlew testDebugUnitTest` + `./gradlew assembleDebug` — 100% green locally and on GitHub Actions CI.
3. Automated `16 KB` (`0x4000`) ELF alignment check passes on all `.so` libs in APK; secret scan passes with 0 hits.
4. Final cold-launch + EPUB/CBZ + Godot room + 3-bus narration + spoiler-safe Q&A smoke passes cleanly on **Moto G 2025 (`ZT4222BMWN`)** and **B160V (`7040016025040287`)** with evidence committed to `docs/evidence/WO-008/`.
