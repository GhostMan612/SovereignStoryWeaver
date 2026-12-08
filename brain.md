<!-- Genesis: new file, 8 Dec 2026 — SovereignStoryWeaver repo-root cognitive file, 4-file protocol (Glenn round-2 order ~02:13 CST). Structure mirrors the Vision-Engine pilot (PR #47); content is StoryWeaver's own, verified against live main 9197f33. -->
# brain.md — SovereignStoryWeaver

**What this file is.** SovereignStoryWeaver's repo-root cognitive file
under the 4-file Cognitive Root Protocol. A map, not an encyclopedia:
directory / module topology, entry points, commands, and typed links
to external knowledge. Pointers only — never inline full docs. Every
path in the on-main sections below was verified against main's tree
(`231588a`, 8 Dec 2026, round-3 refresh). Distinct from the Codex Brain skill and from
the Drive/SQLite Codex store. If this file disagrees with
`docs/ARCHITECTURE_BLUEPRINT.md`, the blueprint wins on architecture.

## Read order

`soul.md` → `intent.md` → `memory.md` → `brain.md`, before touching
code. (There is no repo-root `AGENTS.md` to carry this instruction
yet — adding one is a follow-up, not part of this placement.)

## Topology (on main)

```
.                               # repo root
├── soul.md / intent.md / memory.md / brain.md
│                               # 4-file cognitive root (this placement)
├── README.md                   # product model, layout, quickstart
├── LICENSE / NOTICE
├── build.gradle.kts            # root: AGP 8.7.3, Kotlin 2.0.21
├── settings.gradle.kts / gradle.properties / gradlew[.bat]
├── app/                        # native Kotlin + Jetpack Compose app
│                               # (com.sovereign.storyweaver, minSdk 26,
│                               # targetSdk 35, NDK 27.2.12479018, arm64-v8a)
├── godot_room/                 # Godot 4.7 Compatibility (GLES3) room
│                               # project.godot, rooms/cozy_study_2d.tscn,
│                               # scripts/room_controller.gd
├── schema/                     # book_content_v1.sql, user_state_v1.sql
├── manifests/                  # assets_manifest.json, voice_profiles.json
├── proxy/                      # thin FastAPI metered proxy (Python)
├── scripts/                    # check_elf_alignment.py (16 KB + pck gate)
├── docs/                       # ARCHITECTURE_BLUEPRINT.md, REPO_STATE.md,
│                               # audit/, evidence/WO-001..008, handbooks/
│                               # (23 PDFs), rea-copy-c/, splash/,
│                               # state/ (7 Dec snapshot via #53,
│                               # refreshed 8 Dec round 3),
│                               # work_orders/WO-001..009
└── .github/workflows/          # ci.yml — single `gates` job (WO-008)
```

## Modules

- `app/src/main/kotlin/com/sovereign/storyweaver/`
  - `ai/` (18 files) — GGUF store + narration: `SharedGgufStore`,
    `SharedGgufLoader`, `SharedGgufDownloader`, `SharedGgufIndex`,
    `SharedGgufGrantStore`, `SharedGgufMigration`, `SharedGgufModels`,
    `SharedGgufStoreLogic`, `GgufModelManager`, `GgufHeaderParser`, `LocalNarrationEngine`,
    `LlamaRuntimeBridge`, `NativeLlamaRuntime`, `ModelsJson`,
    `HardwareTierAdvisor`, `SharedModelSuggester`, `AndroidTtsSpeaker`,
    `WavPcm`.
  - `data/` (37 files) — two-DB layer + import: `BookContentDatabase`,
    `UserStateDatabase`, `DatabaseFactory`, `SqliteFts5RagEngine`
    (spoiler gate), `EpubParser`, `CbzParser`, `SafBookImporters`,
    `ArchiveReader`/`ZipArchiveReader`/`LibArchiveReader`,
    `PanelDetector`, `BubbleIndex`, `BubbleOcrIndexer`, `EntityIndex`, `ComicInfo`,
    `DocumentRegistry`, `SeedBook`, `ReaderSettingsStore`, `WebtoonGenre`.
  - `audio/` (24 files) — 3-bus mixer + narration: `ThreeBusMixerCore`,
    `ThreeBusAudioMixer`, `StoryPlaybackService`,
    `AndroidLocalTtsNarrationEngine`, `UnifiedLocalNarrationEngine`,
    `ReadAlongHighlighter`,
    `SentenceChunker`, `RuleBasedMoodDirector`, `AmbientBed`,
    `ProceduralSfx`, `VoiceStore`, `TtsFileRecorder`.
  - `ui/` (16 files) — Compose screens: `ReaderScreen`,
    `LibraryScreen`, `ComicViewport`, `XRayPanel`, `SettingsSheet`,
    `SplashScreen` + `SplashTiming`, `ModelsScreen`, `TapZoneMap`,
    `LibraryFilters`, `ReadingTheme`, `ComicFit`, `ChapterNavigator`.
  - `godot/` (8 files) — room bridge: `StoryWeaverGodotPlugin`
    (`"StoryWeaverBridge"`), `GodotVirtualRoomBridge`,
    `StoryWeaverGodotFragment`, `RoomPresets`, `ThermalPolicy`,
    `VoiceRmsThrottle`, `RoomModeSelector`.
  - `comic/` (3), `domain/` (2), `network/` (4), `qa/` (2).
  - `MainActivity.kt` (root of the package).
- `app/src/main/cpp/` — vendored llama.cpp JNI
  (`storyweaver_llama_jni.cpp`, `CMakeLists.txt`).
- `app/src/main/assets/` — `schema/book_content_v1.sql`,
  `schema/user_state_v1.sql`, `seed/seed_book.json`,
  `sovereign_room.pck`, `manifests/assets_manifest.json`.
- `proxy/app/` — `main.py`, `entitlements.py` (FastAPI thin proxy);
  `proxy/tests/` — pytest suite (12/12, 7 Dec snapshot).
- `godot_room/` — Godot 4.7 project, Compatibility renderer,
  `run/max_fps=30`, main scene `rooms/cozy_study_2d.tscn`.

## Entry points

- `app/src/main/kotlin/com/sovereign/storyweaver/MainActivity.kt`
  — app entry. (D5: theme picker wired at this level by #64;
  device proof still owed.)
- `app/src/main/kotlin/.../ui/ReaderScreen.kt` — reader; cursor
  is truth (tap-paragraph sets cursor, persisted in `user_state.db`).
- `app/src/main/kotlin/.../ui/LibraryScreen.kt` + `data/
  SafBookImporters.kt` — SAF import + library.
- `app/src/main/kotlin/.../ui/ComicViewport.kt` + `data/
  PanelDetector.kt` — zero-OOM comic viewport + panel OCR (WO-007).
- `app/src/main/kotlin/.../data/SqliteFts5RagEngine.kt` — FTS5
  spoiler-gated retrieval (`chunk_end_order <= :currentCursor`).
- `app/src/main/kotlin/.../ai/SharedGgufStore.kt` — canonical
  `Documents/.Sovereign_GGUFs` store (SAF grant, index, migration).
- `app/src/main/kotlin/.../godot/StoryWeaverGodotPlugin.kt` —
  `"StoryWeaverBridge"` (`on_mood_changed`, `on_voice_amplitude`,
  `on_companion_state_changed`, `on_thermal_mode`; inbound
  `@UsedByGodot requestVoiceTurn`).
- `app/src/main/kotlin/.../audio/StoryPlaybackService.kt` —
  MediaSession + 3-bus playback (WO-004).
- `proxy/app/main.py` — thin metered proxy entry (not a billing
  boundary yet — see soul.md).
- `scripts/check_elf_alignment.py` — 16 KB ELF + Godot pack gate.

## Commands (exact; CI is the JVM/APK authority, device gates manual)

- JVM tests + debug APK (CI `gates` job, JDK 21):
  `bash gradlew testDebugUnitTest assembleDebug --console=plain`
  — 433 JVM tests (counted live at main `231588a`, 8 Dec 2026).
- Proxy tests: `pytest proxy/tests/ -q` — 12/12 (7 Dec snapshot).
- 16 KB ELF + Godot pack gate:
  `python3 scripts/check_elf_alignment.py
  app/build/outputs/apk/debug/app-debug.apk`
- Schema + manifest validation: runs in CI (`gates` job) over
  `schema/*.sql` and `manifests/*.json` (+ `app/src/main/assets/`).
- Full CI (single job, `.github/workflows/ci.yml`): zero-key
  secret scan, proxy pytest, JVM tests + debug APK, ELF/pck gate,
  zero-dead-assets check, schema/manifest validation.
- Device gates (manual, laptop + ADB): B160V serial
  `7040016025040287` (Android 14 / API 34); Moto G 5G (2025,
  Android 16) serial `ZT4222BMWN`. Evidence lands in
  `docs/evidence/WO-00N/`.

## Knowledge links (typed)

- **Handbooks on main** (`docs/handbooks/`, 23 PDFs + `README.md`
  index): Ebook Reader Engines & Comic-Manga Panel-OCR (10-Pack),
  Soundscapes, Neural TTS, Spoiler-Safe RAG, Metered Proxy,
  On-Device AI, Compose, Godot 4, SQL, Gradle/NDK, Billing,
  Android Audio, QA v1.2, Security, Python/API, Git CI-CD,
  Knowledge Graphs, Asset Forge, Godot Profiling v1.2,
  Background/FGS v1.1, OSS Licensing/SBOM v1.2, Offline Backup
  Restore & Encrypted Portability, Android Graphics (Filament,
  Lottie & Compose Canvas, 4-Pack). Placement order follows the
  6 Dec gap audit (base `cc125a8`).
- **Blueprints** (`docs/`): `ARCHITECTURE_BLUEPRINT.md` (Phase 0
  master architecture & invariants), `REPO_STATE.md`,
  `work_orders/WO-001..009` (all landed), `splash/
  LOGO_DESIGN_SPEC.md` (logo spec only — no asset yet).
- **State snapshot** (`docs/state/`, on main via #53, refreshed
  8 Dec round 3): `README.md` index, `REPO_STATE.md` (round-3
  refresh), `laptop-handoff-2026-12-08.md`, `audits/`
  (adversarial 7 Dec, brain-gap 6 Dec, re-check 8 Dec round 3),
  `gguf/` (global design + WO-005 bodies),
  `rea/` (pass 1 + pass 2 + jadx addendum + copy specs),
  `specs/` (reconciliation local spec, refreshed round 3, +
  shared-GGUF draft WO), `sweeps/`, `verification/`,
  `work-orders/` (WO-003 draft + push-blocked note).
- **Audit + REA** (`docs/`): `audit/HOSTILE_AUDIT_REPORT.md`
  (1 blocker / 9 major / 15 minor, 7 Dec); `rea-copy-c/
  C1-panel-zoom.md`, `C2-xray.md`, `C3-registry.md`,
  `C4-bookmarks.md` (clean-room specs).
- **Device evidence** (`docs/evidence/WO-001..008/`): logcat
  gates, B160V/Moto screenshots per WO.
- **Drive — "coding cheat sheets" folder** (Google Drive, link only
  — do not move; the Codex Brain skill inventories it by path).
  PDFs are human reading; the canonical agent memory is Markdown.
- **Fleet shared specs** (outside this repo): shared GGUF store
  spec `~/workspace/shared-gguf-store/SPEC.md`; council overlay
  `RULES.md` (Sovereign Directives).

## Pending — in open PRs, NOT on main (do not cite as on-main paths)

- None. Zero open PRs at snapshot time (8 Dec ~14:05 CST, main
  `231588a`, round-3 refresh) — the C1 sidecar (#71), Komikku
  navigator (#69), and LAME registration (#70) all merged.
  Re-verify before citing; PRs land fast here.
