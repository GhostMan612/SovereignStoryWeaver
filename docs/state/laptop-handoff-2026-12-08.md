# SovereignStoryWeaver — Laptop Handoff (round-3 closeout)

- **Date:** 8 Dec 2026, ~14:05 CST
- **Base:** remote main `231588a` — "Copy-C C1 round 3: v1 per-book bubble-index sidecar — producer, hit-test, versioning (#71)" — verified live. 0 open PRs, 0 open issues, 23 handbook PDFs on main.
- **What this is:** the top-down work list for the laptop crew, in one place. Everything here needs the laptop (full Gradle/Android build), a physical device (Moto G 2025 `ZT4222BMWN` / B160V), or Glenn's decision. Nothing here was guessed. Each item points at its gate in the local spec (`docs/state/specs/reconciliation-local-spec-2026-12-07.md`). Work top-down. Evidence for every gate lands in `docs/evidence/`.
- **VM status:** the VM's round-3 work is done — Codex CURRENT, audit re-check 18/7/0/0, C1 sidecar merged (#71), state docs + this handoff placed on main via the round-3 refresh. No VM-doable work remains open in this round.

## 1. Laptop build gates

### L-01 — Full Gradle build: `./gradlew testDebugUnitTest` + `./gradlew assembleDebug`
- **Gate:** from the laptop checkout, `testDebugUnitTest` exits 0 with 0 failures; `assembleDebug` exits 0; every `.so` in the APK is 16 KB aligned (`0x4000`). Paste the full test-task summary + the APK `.so` alignment listing into `docs/evidence/` before any release claim.
- **Note:** CI already runs both jobs on every push (WO-008), so CI green covers the compile half. What is owed is the device proof: a real-device run of the shipped build (D-L03) plus the alignment listing from a device-built APK.

### L-02 — CMake / llama.cpp native compile + 16 KB ELF for `libstoryweaver_llama.so`
- **Files:** `cpp/CMakeLists.txt`, `cpp/storyweaver_llama_jni.cpp`, `ai/NativeLlamaRuntime.kt`, `ai/LlamaRuntimeBridge.kt`.
- **Gate:** native lib builds for arm64-v8a; `libstoryweaver_llama.so` loads on device; ELF alignment verified `0x4000`; no new `.so` may regress the 16 KB invariant. Build log + alignment listing in `docs/evidence/WO-005/`.

### L-08 — C1 bubble-index Compose remainder (round 3)
- **Status:** VM half merged as #71 (`231588a`): v1 per-book bubble-index sidecar (producer `BubbleOcrIndexer`, hit-test, versioning, `BubbleSidecarTest` 10/10).
- **Remainder (laptop-only):** Compose gesture + `bubblesByPage` feed — the gesture wiring and the per-page bubble feed into `ComicViewport`.
- **Files:** `ui/ComicViewport.kt`, `data/BubbleIndex.kt`, `data/BubbleOcrIndexer.kt`, `comic/ComicOcrPipeline.kt`, `docs/rea-copy-c/C1-panel-zoom.md`.
- **Workdir:** `~/workspace/storyweaver/c1-work/`; findings addendum on main at `docs/state/rea/rea-pass-2-jadx-addendum-2026-12-08.md`.
- **Gate:** L-01 + Moto G comic leg — double-tap a bubble → zoom lands on the right bubble; edge tap advances bubbles; past the last bubble turns the page.

## 2. Device legs (Moto G 2025 `ZT4222BMWN` + B160V)

### D-L01 — WO-005 fd-load + grant-loss device legs
- **Files:** `ai/SharedGgufLoader.kt`, `ai/SharedGgufGrantStore.kt`, `Wo005DeviceTest.kt` (`@Ignore`d tests).
- **Gate:** run the `@Ignore`d device tests on-device; a GGUF model loads via fd (`/proc/self/fd/<n>`), survives a grant-loss + re-prompt cycle, and the Models screen shows verified state; no fallback to an app-private download ever occurs. Logcat + screenshots in `docs/evidence/WO-005/`.

### D-L02 — Read-along UI (U7) + lock-screen progress (U8)
- **Files:** `ui/ReaderScreen.kt`, `StoryPlaybackService` / MediaSession wiring.
- **Note:** no reference app has these — they are StoryWeaver-new differentiators from the REA report §10 (U7 narration bar with chapter + sentence scrubbing, voice picker, sleep timer; U8 chapter + sentence position on the MediaSession card). Neither is built yet.
- **Gate:** L-01 + Moto G leg — sentence highlight advances in sync with speech (utterance-start driven); scrubbing moves narration; lock-screen card shows chapter + sentence position. Video or screenshots in `docs/evidence/`.

### D-L03 — Full device regression after the merge run
- **Why:** 40+ merges landed in one day (WO-005/006, 18 REA copies, 12 audit fixes, 20 handbooks) plus round-2/round-3 merges (#59–#71). The VM verified JVM subsets only.
- **Gate:** on the Moto G with the shipped build — seed book renders, EPUB + CBZ import via SAF, comic viewport pages in order with tap-persist, narration plays (proxy + local TTS), Godot room mounts, lock-screen media card works, clean logcat (0 `FATAL EXCEPTION` / `OutOfMemoryError` / `SQLiteException`). A `docs/evidence/reconciliation-2026-12-07/` checklist with per-item pass/fail on device.

## 3. GGUF legs
- **T1/T2/T7** — device GGUF legs: model load via fd, grant-loss + re-prompt, Models screen verified state (same evidence as D-L01, `docs/evidence/WO-005/`).

## 4. Cold-start + splash + logo
- **Cold-start checks:** Moto G + B160V cold-start checks. WO-009 splash (#54, `d93db6a`) was later **REVERTED** by PR #73 (`a2cb9b7`), so there is no splash to check.
- **Logo design:** the WO-009 logo spec was removed by the revert; the launcher icon bundle remains. A future splash/logo is Glenn's call.

## 5. Device proof for merged code (code done on main, proof owed)
| Item | Code | Proof owed |
|---|---|---|
| D5 theme wiring (L-05) | #64 `156817cc` | Moto G visual check — screenshots Day vs Night in `docs/evidence/` |
| TTS unification (L-06) | #65 `a97925f9` | Moto G narration leg — orb tap with and without a model loaded, logcat clean |
| GGUF hosting/bridging | #63 `e3c50b38` | Models screen + grant-store leg on device |
| m-11 long-book memory (L-07 remainder) | #66 `2c2593b4` (DB half) | Long-book device leg with memory observations |
| C1 bubble zoom (L-08) | #71 `231588a` (sidecar half) | Comic leg — see L-08 above |

## 6. m-03 / m-11 remainders (build-queue worker scope — audio + data/`loadBook`)
- **m-03 remainder:** resolve `voiceProfileId` per sentence from `book_cast_overrides` (table exists, zero readers on main) with narrator default; cast UI. Gated on G-06: dialogue voices only for characters already introduced in unlocked text — a voice for an unintroduced character leaks their existence. Files: `BookContentDatabase.kt`, `StoryPlaybackService.kt`, `UserStateDatabase.kt`, `ui/SettingsSheet.kt`.
- **m-11 remainder:** page sentences in windows around the playback index via the existing `sentencesWindowed` query (added by #66, `BookContentDatabase.kt:458-469`), or build cues/durations lazily per window. Files: `StoryPlaybackService.kt` (`loadBook`), `BookContentDatabase.kt`. Needs Gradle + device verification.

## 7. Glenn's decisions (G-01–G-08, all undecided — do not settle in a PR body)
| Decision | What | Recommendation |
|---|---|---|
| G-01 | Qwen3.5-0.8B download URL + SHA-256 (D-01) | Qwen official Hugging Face repo build; never invent a hash |
| G-02 | Proxy auth (M-02) | Signed RTDN verification against the Play Developer API |
| G-03 | Durable entitlement store (M-03) | SQLite file on the proxy host |
| G-04 | Real TTS upstream + release proxy domain (M-05) | Vendor is Glenn's call |
| G-05 | CI workflow (M-08 residual) | Glenn adds the proxy secret-scan scope via browser/laptop |
| G-06 | m-03 dialogue-voice precondition | Speaker attribution from unlocked text only |
| G-07 | m-15 account / Play-licensing identity | Glenn decides the identity model before any store submission |
| G-08 | Voice-pack store | Sibling shared store `Documents/.Sovereign_Voices` |

Plus: Lectern/Moon+/foliate-js calls and the Tesseract traineddata store decision (see local spec §4).

## 8. M-08 residual — workflow step (Glenn's browser/laptop; token cannot touch it)
- Extend the CI secret scan in `.github/workflows/ci.yml` (`ci.yml:15-21`) to cover `proxy/` as well as `app/` + `godot_room/`. The token here 404s on workflow files. Gate: a CI run on main whose secret scan covers `proxy/` too, green.

## 9. Closed in round 3 (do not re-open)
- **REA pass-2 PR-3/PR-4 flag block:** CLOSED — the round-2 execution-risk flag that blocked the Komikku navigator (PR-3) and LAME registration (PR-4) pushes is resolved by their round-3 merges as #69 (`03e647f`) and #70 (`803b86c`). No blocked REA PRs remain.
- **Handbooks README WO-005 line:** fixed in the round-3 refresh — WO-005 landed as PR #7, squash `c601ef2`.
- **Codex round-3 verdict CURRENT** (Drive 66 sets + 1 zip) — two new sets assessed and NOT belonging (Three.js/WebGL/WebGPU; ML Kit Barcode/QR); recorded in `docs/REPO_STATE.md` so round 4 does not re-litigate them.

## 10. What "done" looks like
All of §1–§2 gated green on the laptop/device with evidence in `docs/evidence/`, all of §7 decided by Glenn with the decisions recorded in the blueprint/README, and a fresh adversarial audit run against the resulting main showing zero BLOCKERs. Until then, this file is the remainder list — do not delete items from it without the gate evidence or Glenn's decision on record.
