# SovereignStoryWeaver

AI-assisted book and comic/manga reader built **native Android-first (Kotlin + Jetpack Compose)** with an embedded **Godot 4 cozy virtual reading room**.

- **Repository:** `https://github.com/GhostMan612/SovereignStoryWeaver`
- **Local Workspace:** `C:\SovereignStoryWeaver`
- **Package ID:** `com.sovereign.storyweaver`

## Product Model
- **100% Free Forever:** Ebook (EPUB, TXT, PDF) and Comic/Manga (CBZ, CBR, PDF) reader, all onscreen typography/themes, bookmarks, notes, and static virtual reading room backdrop.
- **Premium (with 10-Day Free Trial):** Expressive natural AI narration, dynamic 3-bus ambient music & SFX soundscapes, reactive Godot 4 room lighting/weather sync, and spoiler-safe interactive voice Q&A strictly grounded in the text read so far.

## Repository Layout
```
SovereignStoryWeaver/
├── docs/
│   ├── ARCHITECTURE_BLUEPRINT.md          # Phase 0 master architecture & invariants
│   └── work_orders/
│       └── WO-001_Phase1_Seed_Vertical_Slice.md
├── schema/
│   ├── book_content_v1.sql                # Immutable parsed books, comics, FTS5 & cues
│   └── user_state_v1.sql                  # Mutable user cursors, bookmarks, notes, prefs
├── manifests/
│   ├── assets_manifest.json               # Audio loops, spot SFX & Godot room presets
│   └── voice_profiles.json                # Provider-agnostic narrator & cast voices
├── app/                                   # Native Kotlin + Jetpack Compose Android app
├── godot_room/                            # Godot 4 (GLES3) cozy virtual reading room
├── proxy/                                 # Thin FastAPI metered proxy (zero keys in APK)
└── .github/workflows/ci.yml               # CI gates (secret scan, schema, unit tests, APK)
```

## Quickstart (Phase 0 -> Phase 1)
1. Extract into `C:\SovereignStoryWeaver` and push initial commit to `origin/main`.
2. Hand `docs/work_orders/WO-001_Phase1_Seed_Vertical_Slice.md` to your coding agent.
3. Reference the 5 SovereignStoryWeaver 10-Pack Masterbooks in Google Drive (`coding cheat sheets`).

## WO-001 Status (2026-12-06): Seed Vertical Slice — DONE, device gate passed on attached hardware
- **JVM gate:** `./gradlew testDebugUnitTest` — 13/13 pass. Tests execute the real
  schema SQL + FTS5 spoiler-barrier query on JVM SQLite (sqlite-jdbc), incl. schema
  init (both DBs), STRICT rejection, monotonic `global_order` (60 sentences),
  hard spoiler gate (Ch.3 twist tokens `Clementine`/`emberglass` return 0 hits at
  end-of-Ch.1/Ch.2 cursors), FTS5 punctuation/injection sanitization, re-import
  idempotency with progress preserved.
- **APK:** `./gradlew assembleDebug` — success (8.3 MB). Only native libs are
  Compose graphics-path + bundled SQLite JNI; both verified 16 KB ELF aligned.
- **Device gate:** seed book renders in `ReaderScreen`, tap-paragraph sets cursor,
  cursor survives force-stop + cold relaunch (persisted in `user_state.db`), clean
  logcat (0 `FATAL EXCEPTION` / `SQLiteException`). Evidence: `docs/evidence/WO-001/`.
  - ⚠️ WO-001 names Moto G 2025 (`ZT4222BMWN`); that device was **not** attached.
    The gate ran on the attached B160V (`7040016025040287`, Android 14, arm64-v8a).
    Re-run the Moto G leg when that handset is connected.
  - ⚠️ That device's framework SQLite has **no FTS5** (`no such module: fts5`), so
    Android storage uses the AndroidX **bundled** SQLite driver (2.5.0) — do not
    "simplify" back to `android.database.sqlite`.

## Build notes
- **JDK:** Gradle 8.9 + AGP 8.7.3 require JDK 17–21. On this machine `java` on PATH
  is JDK 25 (unsupported) — build with e.g.
  `$env:JAVA_HOME='C:\Users\612co\.jdks\jbr-21.0.11'` before calling `gradlew`.
- **SDK:** `local.properties` (gitignored) points AGP at `C:\android\sdk`
  (platform android-35, build-tools 35.0.0); or set `ANDROID_HOME`.
- **Schemas:** canonical SQL lives in `schema/`; byte-identical copies ship in
  `app/src/main/assets/schema/` (parity guarded by `SchemaInitTest`).
