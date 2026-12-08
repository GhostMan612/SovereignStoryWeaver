# WO-005: shared GGUF store (Documents/.Sovereign_GGUFs) + on-device narration

**Branch:** `wo-005-shared-gguf-on-device-narration` · **Base:** main `cc125a8` (WO-003) · **Draft — do not merge**

## What this is

StoryWeaver adopts the cross-repo shared GGUF model store (SPEC v1, `~/workspace/shared-gguf-store/SPEC.md` §13) as its 6th app, and wires the loaded local model into on-device narration.

- **Canonical shared folder: `/storage/emulated/0/Documents/.Sovereign_GGUFs`** — inside Documents, folder name exactly `.Sovereign_GGUFs`. This is the store as shipped in HuntingDog/MemoirForge (SPEC v1 D2).
- **Path reversal, recorded honestly:** Glenn first decided the internal-storage root (`/storage/emulated/0/.Sovereign_GGUFs`, 21:14 CST), then reversed the call in plain words in the main chat (22:13 CST): **keep Documents**. The root-path code existed only in an uncommitted working tree — no root-path commit or PR was ever made. This PR was reworked to Documents before commit. No root path remains anywhere in the diff except the WO-005 doc's reversal note (3 lines, historical accuracy only).
- **Numbering:** this is WO-005, not WO-004. WO-004 is reserved in-repo for the 3-bus audio mixer + `MediaSessionService` (per the landed WO-003 doc). WO-003's file is untouched by this PR.

## The narration boundary (enforced, not blurred)

A GGUF LLM generates **text, not speech**. In this WO the local model **directs** narration only: it takes the current sentence and produces directed narration text / expressive phrasing plus prosody cues (`[pause N]` ≤ 600 ms, 128-token cap, prompt = current sentence only, implausible-completion guard). **Android TTS speaks** — `LocalNarrationEngine` implements `NarrationEngine` and renders speech through the new `AndroidTtsSpeaker` (synthesize-to-file → PCM → `PcmChunk`). With no model loaded, or when direction fails / is implausible, the engine degrades to TTS-only narration of the sentence text with the `DirectedSentence` style/pace applied. No fake PCM anywhere. The production proxy neural-TTS path is untouched.

## SAF shape

SAF only, no `MANAGE_EXTERNAL_STORAGE`. Onboarding guides the user to pick the `.Sovereign_GGUFs` folder **inside Documents** (a subfolder pick, which the picker allows); if it does not exist yet, the user creates it inside Documents (e.g. via the Files app) and then picks it. The store adopts an existing folder — it never creates a second one, never falls back to root or Documents-elsewhere. Direct-pick of the folder itself (rather than HuntingDog's parent-pick) is a deliberate minimal-grant choice: the grant covers only the model folder, not all of Documents. Grant loss re-prompts; nothing ever falls back to an app-private download.

## What is in the diff (30 files, +5,041/−12)

- `ai/` (17 new files): `SharedGgufModels` (one canonical constant `SHARED_GGUF_STORE_PATH`), `GgufHeaderParser`, `ModelsJson` (hand-rolled, no kotlinx.serialization plugin in repo), `SharedGgufIndex` (`models.json`, atomic write), `SharedGgufGrantStore`, `SharedGgufStore` (SAF shell + Documents validation), `SharedGgufLoader` (fd → `/proc/self/fd/<n>`, hold fd for model lifetime), `SharedGgufMigration` (**recorded no-op stub** — StoryWeaver has no legacy GGUF folder, stated not faked), `HardwareTierAdvisor`, `SharedModelSuggester` (Moto G 2025 4 GB: Qwen3.5-0.8B or LFM3-1.7B only, never 3B+), `SharedGgufDownloader` (.tmp + SHA-256 verify + move, no partial files), `LlamaRuntimeBridge`, `NativeLlamaRuntime`, `LocalNarrationEngine`, `WavPcm`, `AndroidTtsSpeaker`, `GgufModelManager`.
- `audio/PcmAudioPlayer.kt`, `ui/ModelsScreen.kt` (Settings → Models: folder, scanned models + verified state, suggestion, download, Change folder, Rescan), `cpp/CMakeLists.txt` + `storyweaver_llama_jni.cpp` (llama.cpp FetchContent, HuntingDog pattern).
- Wiring: `MainActivity.kt` (+160), `SettingsSheet.kt` (+21), `Contracts.kt` (`PcmChunk` gains `sampleRateHz`/`channels`; the only genuinely needed WO-003 wiring touch), `build.gradle.kts` (NDK 27.2.12479018 + CMake 3.22.1 + androidTest deps).
- Tests: `Wo005SharedGgufTest.kt` (41 unit tests), `Wo005DeviceTest.kt` (fd load + grant loss, `@Ignore`d for the Moto G leg).
- Docs: `docs/work_orders/WO-005_SharedGguf_OnDeviceNarration.md`, blueprint §1 invariant 7 + §2 narration row, README Models section.

## Verified vs laptop/CI-only

**Verified on this VM (re-run by the coordinator from source, not just the builder):**
- kotlinc 2.2.0, JDK 17 Temurin: compile exit 0, 0 errors (3 parameter-name warnings in `AndroidTtsSpeaker`, same as the builder's log).
- JUnit 4.13.2: **41/41 tests pass** (`OK (41 tests)`), run twice — once from the builder's compiled output and once from a fresh from-source compile.
- Greps on the pushed head: zero `emulated/0/.Sovereign`, zero `SHARED_GGUF_ROOT_PATH`, zero "storage root" outside the WO doc's reversal note; zero `wo-004` strings in `app/`; `SHARED_GGUF_STORE_PATH = "/storage/emulated/0/Documents/.Sovereign_GGUFs"` present in code, UI, tests, and docs.
- Zero-key invariant preserved (no secrets in the diff). WO-001/WO-002/WO-003 invariants preserved: two-database split, SQL spoiler barrier, Godot room untouched.

**NOT verified — laptop/CI-only, stated plainly:** full Gradle Android build (`./gradlew testDebugUnitTest`, `assembleDebug`), CMake/llama.cpp native compile, `libstoryweaver_llama.so` 16 KB ELF alignment, Moto G `ZT4222BMWN` fd-load + grant-loss device legs, Compose/`MainActivity`/`ModelsScreen` compilation (no Compose jars on this VM; reviewed by hand). This repo's CI has no Gradle job (secret scan + schema/JSON validation only), so the laptop Gradle build is the compile gate.

## Main-merge (added 6 Dec ~22:45 CST, before any review)

WO-004 landed on main as `63f74cf` while this WO was being built, and main has since moved on with handbook placements (#5, #6, #8). The branch was merged with main `fe7ce97` as a true two-parent merge commit (parents: this PR's head + `fe7ce97`; merged tree verified exact against the local merge). WO-004 brings its own on-device TTS narration (`AndroidLocalTtsNarrationEngine` → Bus 1 via `StoryPlaybackService`, the single owner of audio), so the seam changed: the orb tap now speaks through the GGUF-directed engine **only when a GGUF model is loaded**; with no model loaded it is exactly WO-004's pulse and settles to the `PlaybackCoordinator` state. Conflict resolution was both-sides-kept in all 3 files (`README.md`, `MainActivity.kt`, `SettingsSheet.kt`) — verified: merged tree vs branch parent = exactly main's files, vs main parent = exactly this WO's 30 files, no silent deletions. Open follow-up: unify the two TTS paths / route GGUF-directed PCM through Bus 1 via the service (recorded in the WO-005 doc, not done here).

## Open follow-ups (not this WO)

- Qwen3.5-0.8B has no pinned download URL/hash — not downloadable until Glenn picks a publisher build (Glenn's call). LFM3-1.7B hash/URL copied from HuntingDog's catalog entry (recorded verified 2026-12-06, not re-checked live here).
- Cross-repo flag: LexiForge merged a root re-point as PR #144 (~21:50 CST) before the reversal — it now conflicts with the canonical Documents parent and needs its own re-point back (LexiForge lane, not this WO).
