# WO-007: Comic/Manga Panel Segmentation, Speech-Bubble OCR & Phase 4 UX Restraint Pass

**Repo:** `C:\SovereignStoryWeaver` (`GhostMan612/SovereignStoryWeaver`)  
**Build JDK:** `JAVA_HOME=C:\Users\612co\.jdks\jbr-21.0.11`  
**References:** `Ebook Reader Engines & Comic-Manga Panel-OCR Pipelines (10-Pack Masterbook)` (Packs 6–8, 10) & `Adaptive Soundscapes, Generative SFX & Godot 4 Virtual Room Sync (10-Pack Masterbook)` (Packs 9–10)

## 1. Concrete Files, Interfaces & Invariants
1. **Comic/Manga Panel Segmentation (`app/src/main/kotlin/com/sovereign/storyweaver/comic/PanelSegmenter.kt`):**
   - Implement fast on-device gutter/connected-component panel segmentation producing normalized `0f..1f` `RectF` panel boxes sorted in **LTR** (Western comics) or **RTL** (Manga) reading order, persisted lazily (3 pages ahead) into `comic_panels` (`book_content.db`).
   - Support smooth **Guided Panel View** zoom transitions inside `ComicViewport` with a one-tap Full-Page / Guided-Panel toggle and per-book LTR/RTL toggle persisted in `user_state.db`.
2. **On-Device Speech-Bubble OCR & Text Normalization (`app/src/main/kotlin/com/sovereign/storyweaver/comic/ComicOcrPipeline.kt`):**
   - Extract bubble text per panel in reading order, de-hyphenate line breaks, and normalize **ALL-CAPS comic lettering** into natural sentence case so TTS never spells words or shouts every line.
   - Classify large non-bubble sound-effect lettering (`WHOOSH`, `CRACK`, `BOOM`) as `SfxCue` triggers for Bus 3 of `ThreeBusAudioMixer` instead of sending them to the narrator voice.
   - Insert extracted bubble dialogue into `sentences` (`bbox_norm_json` populated) and `book_chunks` so the 3-bus audio mixer and SQL spoiler-safe Q&A work seamlessly on comics/manga.
3. **Phase 4 UX Restraint & Zero-Dead-Assets Pass:**
   - Inspect real Moto G 2025 (`ZT4222BMWN`) and B160V (`7040016025040287`) screenshots; remove any top-bar clutter or overlapping controls, verify tap-to-hide chrome works in both Reader and Comic modes, and ensure clean empty/loading states.
   - Add a CI check verifying every asset under `app/src/main/assets/` and `godot_room/` is referenced in `manifests/assets_manifest.json` (zero dead files).
4. **Preserve All Prior Invariants:**
   - `androidx.sqlite:sqlite-bundled:2.5.0`, Godot `4.7.2.stable` 16 KB (`0x4000`), `noCompress` `sovereign_room.pck`, hoisted Activity-root `GodotFragment`, `StoryPlaybackService` explicit `startForeground`, two-DB split, SQL spoiler barrier, zero API keys in APK.

## 2. Explicit Edge Cases
- **Bleedless / Splash Pages:** If gutter detection finds 0 or 1 oversized box, fall back cleanly to full-page rect `(0,0,1,1)` without crashing.
- **Peak RAM Budget:** Run panel segmentation on a downscaled `<= 640 px` copy and recycle intermediate bitmaps immediately so Moto G / B160V stay under `45 MB` peak during OCR.
- **Thermal & Battery Soak:** Verify 15-minute continuous playback on Moto G 2025 with Godot room active stays smooth (`<= 30 FPS`, thermal stepdown to `15 FPS` works cleanly) and drops to `0 FPS` when screen locks.

## 3. Objective Exit Criteria
Run from `C:\SovereignStoryWeaver` with `JAVA_HOME=C:\Users\612co\.jdks\jbr-21.0.11`:
1. `./gradlew testDebugUnitTest` — 100% pass (all prior tests + panel LTR/RTL row-band sort tests, ALL-CAPS comic text normalizer tests, de-hyphenation tests, visual-SFX classification tests, and zero-dead-asset manifest test).
2. `./gradlew assembleDebug` — exits 0; all `.so` remain `0x4000`; secret scan clean.
3. **Dual-Device Gate (`ZT4222BMWN` Moto G 2025 + `7040016025040287` B160V):**
   - Import a multi-panel CBZ fixture, verify Guided Panel View + LTR/RTL flip, verify extracted speech bubbles narrate through the 3-bus mixer with active bubble highlight, and capture post-cleanup screenshots + clean `logcat` in `docs/evidence/WO-007/`.
