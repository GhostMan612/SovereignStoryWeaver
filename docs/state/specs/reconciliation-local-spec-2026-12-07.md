# SovereignStoryWeaver — Local Spec (laptop / device / decision-gated remainder)

- **Date:** 7 Dec 2026, ~16:07 CST (after the full recursive reconciliation run)
- **Base:** remote main `11284ef161e63a5a3311a4ed46a7b22df38fa59a` — verified live. 0 open PRs, 0 open issues, 20/20 handbooks placed.
- **What is DONE (on main, verified live):** WO-001–WO-006 landed; WO-005 GGUF store (Documents/.Sovereign_GGUFs) merged as `c601ef2`; 18 REA copy PRs merged (Mihon A1–A4, D1–D6; clean-room B1–B3, C1–C4); audit fixes B-01, M-01, M-04, M-06, M-07, M-09, m-02, m-04, m-05, m-06, m-07–m-10, m-12–m-14 merged; 20/20 handbook placements merged.
- **Scope rule:** everything below needs the laptop (full Gradle/Android build), a physical device (Moto G 2025 `ZT4222BMWN` / B160V), or Glenn's decision. Nothing here was guessed. Each item names its gate — the exact command/check that proves it done.

## 1. Laptop-only build gates (no Android SDK on the VM; repo CI has no Gradle job)

### L-01 — Full Gradle build: `./gradlew testDebugUnitTest` + `./gradlew assembleDebug`
- **Files:** whole `app/` module, `app/build.gradle.kts`, `cpp/CMakeLists.txt`.
- **Why it is still open:** every JVM result in this run was kotlinc/JUnit on pure-Kotlin subsets; Compose compilation, the Android build, and the full unit-test suite have never run on this VM. CI (`ci.yml`) runs secret-scan + schema/JSON validation only — it never covers the build.
- **Acceptance:** from `C:\SovereignStoryWeaver` (or the laptop checkout), `./gradlew testDebugUnitTest` exits 0 with 0 failures; `./gradlew assembleDebug` exits 0; every `.so` in the APK is 16 KB aligned (`0x4000`).
- **Gate:** paste the full test-task summary + the APK `.so` alignment listing into `docs/evidence/` before any release claim.

### L-02 — CMake / llama.cpp native compile + 16 KB ELF for `libstoryweaver_llama.so`
- **Files:** `cpp/CMakeLists.txt`, `cpp/storyweaver_llama_jni.cpp`, `ai/NativeLlamaRuntime.kt`, `ai/LlamaRuntimeBridge.kt`.
- **Acceptance:** native lib builds for arm64-v8a; `libstoryweaver_llama.so` loads on device; ELF alignment verified `0x4000` (same check as L-01); no new `.so` may regress the 16 KB invariant.
- **Gate:** build log + alignment listing in `docs/evidence/WO-005/`.

### L-03 — Compose compilation of all merged UI wiring
- **Files:** `ui/ReaderScreen.kt`, `ui/ComicViewport.kt`, `ui/LibraryScreen.kt`, `ui/ModelsScreen.kt`, `ui/SettingsSheet.kt`, `MainActivity.kt`.
- **Why:** the REA copy PRs (tap zones, fit modes, theme profiles, dimming overlay, read-along UI hooks) and the WO-005 wiring were hand-reviewed only on the VM (no Compose jars here). A wrong Composable signature fails only at Gradle compile time.
- **Gate:** L-01 passing covers it; if L-01 fails on a Compose file, fix there and note the PR.

### L-04 — JVM test harness staleness (`run-jvm-tests.sh`)
- **Files:** `~/workspace/storyweaver/fix/run-jvm-tests.sh` (workdir copy; the repo has no checked-in JVM harness).
- **Problem (found by sweep 2 while verifying):** the harness `MAIN_SRC` list predates current main — it lacks `audio/AmbientBed.kt` (needed by `AmbienceGenerators.kt`) and #41's `BookFormat.kt` / `DocumentRegistry.kt` / `ReaderPlugin.kt`; `CopyCXRayTest` accesses `internal` main members the two-invocation harness cannot see; the full test dir no longer compiles against it (`TtsFileRecorderTest` references unlisted main files).
- **Acceptance:** a single-module compile (main + tests together, as Gradle does via friend modules) that compiles the whole current test dir clean; or the harness is retired in favour of `./gradlew testDebugUnitTest` (L-01) as the only supported JVM path. Do not keep maintaining a stale list.
- **Gate:** harness (or its retirement note) verified against main `11284ef1` or later.

### L-05 — D5 theme wiring at the MainActivity level (pre-existing gap)
- **Files:** `ui/SettingsSheet.kt`, `MainActivity.kt`, `ui/ReaderScreen.kt`, theme-store files from Copy-D D5.
- **Problem (found by sweep 1):** D5 theme profiles are unwired at the MainActivity level — no theme state, no theme callbacks to SettingsSheet, no theme params to ReaderScreen — so the theme picker is a no-op and the reader uses Day defaults.
- **Acceptance:** picking a theme in Settings changes the reader (Day/Night/Sepia/AMOLED + line-spacing), persists across relaunch, and the choice is visible in `user_state.db` (or the documented store).
- **Gate:** Gradle build (L-01) + Moto G visual check (screenshots Day vs Night in `docs/evidence/`).

### L-06 — TTS unification follow-up (two narration paths)
- **Files:** `ai/LocalNarrationEngine.kt` (WO-005 GGUF-directed), `ai/AndroidLocalTtsNarrationEngine.kt` (WO-004), `audio/StoryPlaybackService.kt`, `MainActivity.kt` (`speakCursorSentence()` helper).
- **Problem:** WO-005 left an open follow-up (recorded in its WO doc + PR #7 body): unify the two TTS paths / route GGUF-directed PCM through Bus 1 via the service. Today the orb tap branches: GGUF-directed engine when a model is loaded, otherwise WO-004's pulse.
- **Acceptance:** one narration path — GGUF-directed PCM flows through Bus 1 via `StoryPlaybackService` (the single owner of audio); no-model-loaded degrades to exactly WO-004 behaviour; no duplicated utterance state.
- **Gate:** L-01 + Moto G narration leg (orb tap with and without a model loaded, logcat clean).

### L-07 — m-11 windowed `loadBook` (memory)
- **Files:** reader loading path (`data/` book loading; `loadBook` call sites).
- **Problem (audit m-11, SPEC):** `loadBook` is Android-only (no VM compile); paging it needs restructuring of cues/durations/prefetch/director/seek interplay, needing Gradle + device verification. B2 (#36) and B3 (#37) both merged into the same playback path mid-run. The pure-DB half (windowed query) alone does not fix the memory issue.
- **Acceptance:** bounded memory on a large book (no whole-book load); seek/prefetch/director behaviour unchanged per existing tests.
- **Gate:** L-01 + Moto G large-book leg with memory observations.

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
- **Why:** 40+ merges landed in one day (WO-005/006, 18 REA copies, 12 audit fixes, 20 handbooks). The VM verified JVM subsets only.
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
- **Problem:** the release proxy URL is a dead `.invalid` AND the cloud TTS adapter is an unimplemented stub — premium narration can only ever return mock sine (`app/build.gradle.kts:32`, `proxy/app/main.py:123-133`).
- **Options:** (a) Glenn picks a TTS vendor + a real domain and the adapter is implemented against it (recommend — vendor is Glenn's call); (b) ship local-only narration and remove the premium cloud path from the product (then WO-006's proxy is dev-only).
- **Gate:** a premium narration request against the deployed proxy returns real vendor audio (not mock sine), end to end on device.

### G-05 — CI workflow fix (M-08, workflow half)
- **Problem:** README was fixed (#40 merged) but `ci.yml` still runs only secret-scan + schema/JSON validation — no unit-test job, no APK build. The token here cannot touch `.github/workflows/*`.
- **Options:** (a) Glenn adds the Gradle test + assemble jobs via his browser/laptop (recommend); (b) leave CI as-is and keep Gradle as a laptop-only gate (then stop calling CI green a build gate).
- **Gate:** a CI run on main that includes the Gradle jobs, green.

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
- **D5 theme wiring** — see L-05.
- **TTS unification** — see L-06.
- **Voice packs** — see G-08.
- REA coordinator status at spec time: its copy queue is fully merged (A1–A4, B1–B3, C1–C4, D1–D6 — 18 PRs); whether the coordinator itself has formally completed is unverified (status check failed with a DB timeout at spec time) — confirm with the parent before treating the REA program as closed.

## 5. What "done" looks like
All of §1–§2 gated green on the laptop/device with evidence in `docs/evidence/`, all of §3 decided by Glenn with the decisions recorded in the blueprint/README, and a fresh adversarial audit run against the resulting main showing zero BLOCKERs. Until then, this file is the remainder list — do not delete items from it without the gate evidence or Glenn's decision on record.
