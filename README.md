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
