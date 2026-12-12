# SovereignStoryWeaver — Local Spec (laptop / device / decision-gated remainder)

- **Date:** 8 Dec 2026, ~14:05 CST (round-3 closeout; supersedes the 8 Dec ~05:00 version)
- **Base:** remote main `231588a` — "Copy-C C1 round 3: v1 per-book bubble-index sidecar — producer, hit-test, versioning (#71)" — verified live. 0 open PRs, 0 open issues, 23 handbook PDFs on main.
- **What is DONE (on main, verified live):** WO-001–WO-009 landed (WO-009 splash later REVERTED by PR #73); WO-005 GGUF store (Documents/.Sovereign_GGUFs) merged as `c601ef2` (PR #7); 18 REA copy PRs merged (Mihon A1–A4, D1–D6; clean-room B1–B3, C1–C4); audit fixes B-01, M-01, M-04, M-06, M-07, M-09, m-02, m-04, m-05, m-06, m-07–m-10, m-12–m-14 merged; 23 handbook PDFs on main (20/20 placements + Godot 4 v1.1 re-place #61 + #55–#57).
- **Round-2 DONE (8 Dec 2026, all merged under the standing green+clean rule):** #53 docs/state snapshot (`9197f33`); #59 4-file foundation soul/intent/memory/brain (`bfd592d`); #60 jsoup REA pass-2 (`b657e2b`); #61 Godot 4 v1.1 re-place (`6a8e6ad`, PDF md5 `ba00ee11…`, SHA-256 `a4f7d915…`, 1,750,089 bytes, hash-verified live); #62 Komikku auto-webtoon REA pass-2 (`2d3a3d2`); #63 GGUF hosting/bridging (`e3c50b38`); #64 D5 theme wiring / L-05 (`156817cc`); #65 TTS unification / L-06 + m-03 mechanical half (`a97925f9`); #66 m-11 windowed loadBook pure-DB half / L-07 (`2c2593b4`); #67 L-04 harness fix (`a100d36`); #68 REPO_STATE refresh (`966feb93`, head `f1a1378`, merged 8 Dec ~05:22 CST, branch pruned — main now `966feb93`, 0 open PRs/issues).
- **Round-3 DONE (8 Dec 2026, all merged under the standing green+clean rule):** #69 Komikku vertical chapter navigator, REA pass-2 (`03e647f`) — this is the round-2 flag-blocked PR-3, merged in round 3; the PR-3 block is closed. #70 LAME 3.100 separate-component registration, REA pass-2 (`803b86c`, docs only: `NOTICE` + `third_party/lame/COPYING` + `third_party/lame/README.md`) — this is the round-2 flag-blocked PR-4, merged in round 3; the PR-4 block is closed. #71 Copy-C C1 round 3: v1 per-book bubble-index sidecar — producer, hit-test, versioning (`231588a`); 10 new `@Test` in `BubbleSidecarTest.kt`; JVM total now 433 `@Test` (383 at `d93db6a` + 50 in 8 new test files, counted live). Codex Brain round-3 verdict **CURRENT** — Drive live 66 sets + 1 zip; two new sets assessed and NOT belonging (Three.js/WebGL/WebGPU: no WebView/Three.js, Godot room covers 3D; ML Kit Barcode/QR: app uses ML Kit text-recognition only, no camera/barcode/QR feature) — no placements; recorded in `docs/REPO_STATE.md` so round 4 does not re-litigate them. Adversarial-audit round-3 re-check: 18 closed / 7 still open / 0 regressed / 0 new (report `~/workspace/storyweaver/adversarial-audit-recheck-2026-12-08.md`, also on main at `docs/state/audits/`). Handbooks README WO-005 line fixed in the round-3 refresh (was "in flight, not landed"; WO-005 landed as PR #7, squash `c601ef2`).
- **Scope rule:** everything below needs the laptop (full Gradle/Android build), a physical device (Moto G 2025 `ZT4222BMWN` / B160V), or Glenn's decision. Nothing here was guessed. Each item names its gate — the exact command/check that proves it done.

## 1. Laptop-only build gates (no Android SDK on the VM; repo CI has no Gradle job)

### L-01 — Full Gradle build: `./gradlew testDebugUnitTest` + `./gradlew assembleDebug`
- **Files:** whole `app/` module, `app/build.gradle.kts`, `cpp/CMakeLists.txt`.
- **Status (8 Dec, round-3 closeout):** COMPILE HALF DONE via CI — WO-008 (`518f536`) added the Gradle jobs to `ci.yml`: `gates` now runs `testDebugUnitTest assembleDebug` + the 16 KB ELF gate, so CI green now covers the Gradle build and Compose compilation (L-03, below). What is still owed is the **device proof**: a real-device run of the shipped build (see D-L03) plus the APK `.so` alignment listing from a device-built APK.
- **Acceptance (remaining):** from the laptop checkout, `./gradlew testDebugUnitTest` exits 0 with 0 failures; `./gradlew assembleDebug` exits 0; every `.so` in the APK is 16 KB aligned (`0x4000`).
- **Gate:** paste the full test-task summary + the APK `.so` alignment listing into `docs/evidence/` before any release claim.

### L-02 — CMake / llama.cpp native compile + 16 KB ELF for `libstoryweaver_llama.so`
- **Files:** `cpp/CMakeLists.txt`, `cpp/storyweaver_llama_jni.cpp`, `ai/NativeLlamaRuntime.kt`, `ai/LlamaRuntimeBridge.kt`.
- **Acceptance:** native lib builds for arm64-v8a; `libstoryweaver_llama.so` loads on device; ELF alignment verified `0x4000` (same check as L-01); no new `.so` may regress the 16 KB invariant.
- **Gate:** build log + alignment listing in `docs/evidence/WO-005/`.

### L-03 — Compose compilation of all merged UI wiring
- **Status (8 Dec, round-2 closeout):** DONE via CI — WO-008's `assembleDebug` job covers Compose compilation on every push/PR to main. If a future CI run fails on a Compose file, fix there and note the PR.
- **Files:** `ui/ReaderScreen.kt`, `ui/ComicViewport.kt`, `ui/LibraryScreen.kt`, `ui/ModelsScreen.kt`, `ui/SettingsSheet.kt`, `MainActivity.kt`.
- **Why it was open:** the REA copy PRs (tap zones, fit modes, theme profiles, dimming overlay, read-along UI hooks) and the WO-005 wiring were hand-reviewed only on the VM (no Compose jars here). A wrong Composable signature fails only at Gradle compile time.

### L-04 — JVM test harness staleness (`run-jvm-tests.sh`)
- **Status (8 Dec, round-2 closeout):** DONE — merged as PR #67 (`a100d36`): "fix, don't retire (derive, don't list)".
- **Files:** `~/workspace/storyweaver/fix/run-jvm-tests.sh` (workdir copy; the repo has no checked-in JVM harness).
- **Problem (found by sweep 2 while verifying):** the harness `MAIN_SRC` list predates current main — it lacks `audio/AmbientBed.kt` (needed by `AmbienceGenerators.kt`) and #41's `BookFormat.kt` / `DocumentRegistry.kt` / `ReaderPlugin.kt`; `CopyCXRayTest` accesses `internal` main members the two-invocation harness cannot see; the full test dir no longer compiles against it (`TtsFileRecorderTest` references unlisted main files).
- **Acceptance:** a single-module compile (main + tests together, as Gradle does via friend modules) that compiles the whole current test dir clean; or the harness is retired in favour of `./gradlew testDebugUnitTest` (L-01) as the only supported JVM path. Do not keep maintaining a stale list.
- **Gate (closed):** harness verified against main `a100d36` (PR #67 merged).

### L-05 — D5 theme wiring at the MainActivity level (pre-existing gap)
- **Status (8 Dec, round-3 closeout):** CODE DONE — merged as PR #64 (`156817cc`): theme profiles persisted and applied. Device proof still owed: Moto G visual check (screenshots Day vs Night in `docs/evidence/`).
- **Files:** `ui/SettingsSheet.kt`, `MainActivity.kt`, `ui/ReaderScreen.kt`, theme-store files from Copy-D D5.
- **Problem (found by sweep 1):** D5 theme profiles are unwired at the MainActivity level — no theme state, no theme callbacks to SettingsSheet, no theme params to ReaderScreen — so the theme picker is a no-op and the reader uses Day defaults.
- **Acceptance:** picking a theme in Settings changes the reader (Day/Night/Sepia/AMOLED + line-spacing), persists across relaunch, and the choice is visible in `user_state.db` (or the documented store).
- **Gate:** Gradle build (L-01) + Moto G visual check (screenshots Day vs Night in `docs/evidence/`).

### L-06 — TTS unification follow-up (two narration paths)
- **Status (8 Dec, round-3 closeout):** CODE DONE — merged as PR #65 (`a97925f9`): single local narration path + m-03 voice-resolution point. Device proof still owed: Moto G narration leg (orb tap with and without a model loaded, logcat clean).
- **Files:** `ai/LocalNarrationEngine.kt` (WO-005 GGUF-directed), `ai/AndroidLocalTtsNarrationEngine.kt` (WO-004), `audio/StoryPlaybackService.kt`, `MainActivity.kt` (`speakCursorSentence()` helper).
- **Problem:** WO-005 left an open follow-up (recorded in its WO doc + PR #7 body): unify the two TTS paths / route GGUF-directed PCM through Bus 1 via the service. Today the orb tap branches: GGUF-directed engine when a model is loaded, otherwise WO-004's pulse.
- **Acceptance:** one narration path — GGUF-directed PCM flows through Bus 1 via `StoryPlaybackService` (the single owner of audio); no-model-loaded degrades to exactly WO-004 behaviour; no duplicated utterance state.
- **Gate:** L-01 + Moto G narration leg (orb tap with and without a model loaded, logcat clean).

### L-07 — m-11 windowed `loadBook` (memory)
- **Status (8 Dec, round-3 closeout):** DB HALF DONE — merged as PR #66 (`2c2593b4`): pure-DB half (windowed query). REMAINDER (laptop/device): service/prefetch/director/seek sliding-window + long-book device leg with memory observations.
- **Files:** reader loading path (`data/` book loading; `loadBook` call sites).
- **Problem (audit m-11, SPEC):** `loadBook` is Android-only (no VM compile); paging it needs restructuring of cues/durations/prefetch/director/seek interplay, needing Gradle + device verification. B2 (#36) and B3 (#37) both merged into the same playback path mid-run. The pure-DB half (windowed query) alone does not fix the memory issue.
- **Acceptance:** bounded memory on a large book (no whole-book load); seek/prefetch/director behaviour unchanged per existing tests.
- **Gate:** L-01 + Moto G large-book leg with memory observations.

### L-08 — C1 bubble-index Compose remainder (round 3)
- **Status (8 Dec, round-3 closeout):** VM HALF DONE — merged as PR #71 (`231588a`): v1 per-book bubble-index sidecar (producer `BubbleOcrIndexer`, hit-test, versioning, `BubbleSidecarTest` 10/10). REMAINDER (laptop-only): Compose gesture + `bubblesByPage` feed — the gesture wiring and the per-page bubble feed into `ComicViewport` need Gradle + device verification.
- **Files:** `ui/ComicViewport.kt`, `data/BubbleIndex.kt`, `data/BubbleOcrIndexer.kt`, `comic/ComicOcrPipeline.kt`, `docs/rea-copy-c/C1-panel-zoom.md`.
- **Workdir:** `~/workspace/storyweaver/c1-work/`; findings addendum `~/workspace/storyweaver/rea-pass-2-jadx-addendum-2026-12-08.md` (on main at `docs/state/rea/`).
- **Gate:** L-01 + Moto G comic leg (double-tap a bubble → zoom lands on the right bubble; edge tap advances bubbles; past the last bubble turns the page).

## 2. Device-only legs (Moto G 2025 `ZT4222BMWN` + B160V)

### D-L01 — WO-005 fd-load + grant-loss device legs
- **Files:** `ai/SharedGgufLoader.kt`, `ai/SharedGgufGrantStore.kt`, `Wo005DeviceTest.kt` (`@Ignore`d tests).
- **Acceptance:** on the Moto G, a GGUF model loads via fd (`/proc/self/fd/<n>`), survives a grant-loss + re-prompt cycle, and the Models screen shows verified state; no fallback to an app-private download ever occurs.
- **Gate:** run the `@Ignore`d device tests on-device; logcat + screenshots in `docs/evidence/WO-005/`.

### D-L02 — Read-along UI (U7) + lock-screen progress (U8)
- **Files:** `ui/ReaderScreen.kt`, `StoryPlaybackService` / MediaSession wiring.
- **Problem:** no reference app has these — they are StoryWeaver-new differentiators from the REA report §10 (U7 narration bar with chapter + sentence scrubbing, voice picker, sleep timer; U8 chapter + sentence position on the MediaSession card). Neither is built yet.
- **Acceptance:** sentence highlight advances in sync with speech (utterance-start driven); scrubbing moves narration; lock-screen card shows chapter + sentence position.
- **Gate:** L-01 + Moto G leg (video or screenshots in `docs/evidence/`).

### D-L03 — Full device regression after the merge run
- **Why:** 40+ merges landed in one day (WO-005/006, 18 REA copies, 12 audit fixes, 20 handbooks) plus round-2/round-3 merges (#59–#71). The VM verified JVM subsets only.
- **Acceptance:** on the Moto G with the shipped build — seed book renders, EPUB + CBZ import via SAF, comic viewport pages in order with tap-persist, narration plays (proxy + local TTS), Godot room mounts, lock-screen media card works, clean logcat (0 `FATAL EXCEPTION` / `OutOfMemoryError` / `SQLiteException`).
- **Gate:** a `docs/evidence/reconciliation-2026-12-07/` checklist with per-item pass/fail on device.

## 3. Glenn's decisions (options + recommendation — never guessed)

### G-01 — Qwen3.5-0.8B download URL + SHA-256 (D-01)
- **Status:** unpinned — zero code hits; not downloadable until Glenn picks a publisher build.
- **Options:** (a) Qwen official Hugging Face repo build (recommend — publisher-direct, verifiable hash); (b) a community GGUF quant build (state the publisher); (c) drop Qwen3.5-0.8B from the suggester and ship LFM3-1.7B only (its hash/URL are already copied from HuntingDog's catalog entry).
- **Recommendation:** (a). **Gate:** URL + SHA-256 recorded in `SharedModelSuggester` / catalog + a verified download on device.

### G-02 — Proxy auth (M-02)
- **Problem (audit BLOCKER-adjacent MAJOR):** the proxy has zero auth; an unsigned RTDN `SUBSCRIBED` mints PREMIUM for any uid (`proxy/app/main.py`).
- **Options:** (a) signed RTDN verification against the Play Developer API with a server-side key (recommend — the only option that makes the proxy a billing boundary); (b) shared-secret webhook token; (c) leave the proxy mock-only and do not deploy it.
- **Gate:** a forged unsigned RTDN must NOT mint PREMIUM (negative test in `proxy/tests/`).

### G-03 — Durable entitlement store (M-03)
- **Problem:** the "authoritative" entitlement store is in-memory only; restart resets trials, quotas, RTDN dedupe (`proxy/app/entitlements.py:70`).
- **Options:** (a) SQLite file on the proxy host (recommend — matches the codebase's SQLite posture, smallest step); (b) Postgres; (c) accept restarts resetting trials (not recommended — trials would silently renew).
- **Gate:** restart the proxy mid-trial and show trial/quota/RTDN state survives.

### G-04 — Real TTS upstream + release proxy domain (M-05)
- **Problem:** the release proxy URL is a dead `.invalid` AND the cloud TTS adapter is an unimplemented stub — premium narration can only ever return mock sine (`app/build.gradle.kts:36`, `proxy/app/main.py:123-133`).
- **Options:** (a) Glenn picks a TTS vendor + a real domain and the adapter is implemented against it (recommend — vendor is Glenn's call); (b) ship local-only narration and remove the premium cloud path from the product (then WO-006's proxy is dev-only).
- **Gate:** a premium narration request against the deployed proxy returns real vendor audio (not mock sine), end to end on device.

### G-05 — CI workflow fix (M-08, workflow half)
- **Status (8 Dec, round-3 closeout):** GRADLE HALF DONE — WO-008 (`518f536`) added the Gradle test + assemble jobs + 16 KB ELF gate to `ci.yml`, closing M-08. **Residual still open:** the secret scan still covers only `app/` + `godot_room/`, not `proxy/` — a workflow-file change the token here cannot make.
- **Options:** (a) Glenn adds the proxy secret-scan scope via his browser/laptop (recommend); (b) leave CI as-is.
- **Gate:** a CI run on main whose secret scan covers `proxy/` too, green.

### G-06 — m-03 WO-005 precondition (speaker/style extraction + cast resolution)
- **Problem (audit m-03, SPEC):** GGUF-directed narration needs speaker/style extraction and cast resolution before dialogue voices are safe (a voice for a character not yet introduced leaks their existence — gate on unlocked-text introduction).
- **Options:** (a) build the precondition into WO-005's follow-up (speaker attribution from unlocked text only); (b) defer dialogue voices entirely and ship narrator-voice only.
- **Gate:** a dialogue-voice line for an unintroduced character must never play (negative test).

### G-07 — m-15 account / Play-licensing identity
- **Problem (audit m-15, SPEC):** needs Glenn's call on account/Play-licensing identity for the trial/entitlement model.
- **Options:** as specced in the audit report (§ m-15) — Glenn to decide the identity model before any store submission.
- **Gate:** the chosen identity model written into the blueprint + README before billing code is built.

### G-08 — Voice packs store (Lectern L2, from REA)
- **Problem:** downloadable neural voice packs (Piper/Supertonic/Kokoro, ONNX) are not GGUF — they must not go in `Documents/.Sovereign_GGUFs`.
- **Options:** (a) a sibling shared store (e.g. `Documents/.Sovereign_Voices`) (recommend — same SAF pattern, separate namespace); (b) app-private storage; (c) do not ship downloadable voices.
- **Gate:** Glenn's call, then the store + SAF onboarding mirrors the GGUF pattern.

## 4. REA follow-ups still open
- **U7/U8** (read-along UI, lock-screen progress) — see D-L02.
- **D5 theme wiring** — code done (#64); device proof owed — see L-05.
- **TTS unification** — code done (#65); device proof owed — see L-06.
- **Voice packs** — see G-08.
- **REA pass-2 (8 Dec, round-3 closeout):** copied jsoup (#60), Komikku auto-webtoon (#62), Komikku vertical chapter navigator (#69), LAME 3.100 registration (#70), C1 bubble-index sidecar v1 (#71). Spec-only: Tesseract, Mihon WebGPU factory (MPL-2.0 transitive-dep blocker), Komikku cover theme (no cover surface). NOT copied: foliate-js (needs Glenn's WebView-path call), Lectern/Moon+ (need Glenn's calls). **CLOSED in round 3:** the round-2 flag block on PR-3 (navigator) + PR-4 (LAME) — both merged as #69/#70; no blocked REA PRs remain. C1 remainder is L-08 (Compose gesture + `bubblesByPage` feed, laptop-only).
- REA coordinator status at spec time: its copy queue is fully merged (A1–A4, B1–B3, C1–C4, D1–D6 — 18 PRs); whether the coordinator itself has formally completed is unverified (status check failed with a DB timeout at spec time) — confirm with the parent before treating the REA program as closed.

## 5. Laptop-crew handoff list (round-3 closeout, 8 Dec ~14:05 CST)
Everything the VM cannot finish, in one place. Work top-down; each item points at its gate above. Full handoff: `docs/state/laptop-handoff-2026-12-08.md` (on main via the round-3 refresh).
- **Laptop build:** L-01 device proof (Gradle test + assembleDebug on laptop + APK `.so` alignment listing); L-02 CMake/llama.cpp native + 16 KB ELF for `libstoryweaver_llama.so`; L-08 C1 Compose gesture + `bubblesByPage` feed.
- **Device legs:** D-L01 (WO-005 fd-load + grant-loss, `@Ignore`d device tests), D-L02 (read-along UI U7 + lock-screen progress U8), D-L03 (full device regression after the merge run).
- **GGUF legs:** T1/T2/T7 (device GGUF legs — model load via fd, grant-loss + re-prompt, Models screen verified state).
- **Cold-start:** Moto G + B160V cold-start checks (WO-009 splash was REVERTED by PR #73 and its logo spec removed; a new logo is Glenn's call).
- **Device proof for round-2/round-3 code:** D5 theme visual check (L-05), TTS narration leg with/without model loaded (L-06), GGUF hosting/bridging leg (#63), m-11 long-book memory leg (L-07 remainder), C1 bubble-zoom comic leg (L-08).
- **m-11 remainder:** service/prefetch/director/seek sliding-window + long-book device leg.
- **m-03 remainder:** cast resolution from `book_cast_overrides` + cast UI, gated on G-06 (dialogue voices only for introduced characters).
- **Glenn's decisions:** G-01–G-08 (Qwen pin, proxy auth, durable entitlement store, real TTS upstream + domain, CI workflow fix, m-03 G-06 precondition, m-15 identity, voice-pack store) — plus Lectern/Moon+/foliate-js calls and the Tesseract traineddata store decision.
- **Workflow half:** M-08 residual — extend the CI secret scan to `proxy/` (`.github/workflows/ci.yml`, token cannot touch it; Glenn's browser/laptop step).

## 6. What "done" looks like
All of §1–§2 gated green on the laptop/device with evidence in `docs/evidence/`, all of §3 decided by Glenn with the decisions recorded in the blueprint/README, and a fresh adversarial audit run against the resulting main showing zero BLOCKERs. Until then, this file is the remainder list — do not delete items from it without the gate evidence or Glenn's decision on record.
