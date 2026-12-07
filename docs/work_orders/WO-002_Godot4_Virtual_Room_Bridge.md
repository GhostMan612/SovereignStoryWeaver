# WO-002: Mount Godot 4 Virtual Reading Room (`GodotFragment`) Behind `VirtualRoomBridge`

**Repo:** `C:\SovereignStoryWeaver` (`GhostMan612/SovereignStoryWeaver`)

**Build JDK:** `JAVA_HOME=C:\Users\612co\.jdks\jbr-21.0.11`

**Reference:** `Adaptive Soundscapes, Generative SFX & Godot 4 Virtual Room Sync (10-Pack Masterbook)` (Packs 6–10)

## 1. Concrete Files, Interfaces & Invariants

1. **Godot 4 Android Library & 16 KB Alignment (`app/build.gradle.kts`, `app/libs/` or Maven):**
   - Integrate the official Godot 4 Android Library (`org.godotengine:godot` AAR, `arm64-v8a`, Compatibility/GLES3 renderer).
   - **Hard Invariant:** Every `.so` inside the resulting APK—including `libgodot_android.so` and `libsqliteJni.so`—must remain **16 KB ELF-aligned** (`LOAD` segment `align 0x4000`, `useLegacyPackaging = false`).

2. **Kotlin-to-Godot Plugin Bridge (`app/src/main/kotlin/com/sovereign/storyweaver/godot/`):**
   - Implement `StoryWeaverGodotPlugin(godot: Godot) : GodotPlugin(godot)` registered under plugin name `"StoryWeaverBridge"`.
   - Outbound signals: `on_mood_changed(presetJson: String)`, `on_voice_amplitude(rms: Float)`, `on_companion_state_changed(state: String)`, `on_thermal_mode(fpsCap: Int, disableParticles: Boolean)`.
   - Inbound `@UsedByGodot fun requestVoiceTurn()` forwarding taps on the in-room companion orb back to Kotlin.
   - Wrap it in `GodotVirtualRoomBridge : VirtualRoomBridge` while keeping `ComposeFallbackRoomBridge` intact for Minimal Mode, low-RAM devices, and JVM tests.

3. **Cozy 2D Virtual Reading Room Scene (`godot_room/`):**
   - Build `godot_room/rooms/cozy_study_2d.tscn` (lightweight 2D stylized study/hearth backdrop, desk lamp `PointLight2D` or warm glow sprite, window rain/star `GPUParticles2D`, reactive `CompanionOrb` node, total exported assets `<= 6 MB`).
   - Wire `godot_room/scripts/room_controller.gd` to consume the 3 presets defined in `manifests/assets_manifest.json` (`cozy_hearth`, `storm_candle`, `sci_fi_deck`) with 3.0-second parallel `Tween` lighting transitions and companion orb pulse/state visuals (`IDLE`, `NARRATING`, `LISTENING`, `THINKING`).
   - Export/package into Android `app/src/main/assets/` (matching Godot 4 Android Fragment asset layout) and add a deterministic startup check verifying every preset in `manifests/assets_manifest.json` resolves cleanly.

4. **Compose Integration & UX Restraint (`MainActivity.kt`, `ReaderScreen.kt`, `SettingsSheet.kt`):**
   - Host `GodotFragment` (via `FragmentActivity` / `AndroidViewBinding` or `FragmentContainerView`) behind a calm, translucent prose overlay so the reader remains distraction-free.
   - Put the **Virtual Room / Minimal Mode** toggle and the 3 free static room theme presets (`Cozy Hearth`, `Storm Candle`, `Sci-Fi Deck`) inside a compact bottom Settings sheet—**zero** new top-bar chrome clutter.
   - Persist selected room preset and Minimal Mode preference in `user_state.db` (`audio_preferences` / `user_prefs`).

5. **Preserve All `WO-001` Invariants:**
   - Do **not** revert `androidx.sqlite:sqlite-bundled:2.5.0`, the two-database split (`book_content.db` / `user_state.db`), SQL spoiler-barrier (`end_order <= cursor`), or zero-key APK guarantees.

## 2. Explicit Edge Cases

- **Screen-Off & Background Suspension:** On `Activity.onStop()`, pause Godot rendering immediately (`0 FPS`, `0%` GPU) so future background audio runs independently; resume cleanly on `onStart()`.
- **Thermal Auto-Stepdown:** Register `PowerManager.OnThermalStatusChangedListener` (API 29+); at `THERMAL_STATUS_MODERATE` or higher, cap Godot to `15 FPS` and disable weather particles.
- **20 Hz RMS Throttling:** Drop `updateVoiceAmplitude(rms)` calls arriving faster than every `50 ms` so JNI never floods the Godot thread.
- **Low-RAM & Init Failure Fallback:** If `ActivityManager.MemoryInfo.totalMem < 3 GiB`, Minimal Mode is enabled, or Godot init throws, automatically bind `ComposeFallbackRoomBridge` with zero crash.
- **Accessibility:** Mirror the in-room companion orb tap action with a native Compose semantics control so TalkBack users retain full access.

## 3. Objective Exit Criteria

Run from `C:\SovereignStoryWeaver` with `JAVA_HOME=C:\Users\612co\.jdks\jbr-21.0.11`:

1. **JVM Unit Tests:** `./gradlew testDebugUnitTest` — 100% pass (all 13 `WO-001` tests + new tests covering preset JSON serialization, 20 Hz RMS throttle, thermal stepdown threshold, low-RAM fallback selection, and `manifests/assets_manifest.json` preset validation).
2. **Debug APK & 16 KB ELF Gate:** `./gradlew assembleDebug` exits 0; inspect every `.so` inside `app-debug.apk` confirming `16 KB` (`0x4000`) `LOAD` alignment.
3. **Physical Device Smoke (`7040016025040287` B160V, plus `ZT4222BMWN` Moto G when attached):**
   - Install APK, cold-launch, verify `cozy_study_2d.tscn` renders cleanly behind the translucent seed-book reader.
   - Switch presets (`Cozy Hearth` → `Storm Candle` → `Sci-Fi Deck`), toggle Minimal Mode on and back off, background/resume the app, and confirm cursor persistence still works.
   - Commit device screenshots (room visible + storm preset) and clean `logcat` excerpt (zero `FATAL EXCEPTION`, `UnsatisfiedLinkError`, or GLES crash) to `docs/evidence/WO-002/`.

Once `WO-002` is green, `WO-003` will wire real EPUB/CBZ file import via Android SAF and the 3-bus audio mixer shell.
