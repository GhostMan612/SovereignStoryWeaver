# WO-004: 3-Bus Dynamic Audio Mixer, Foreground `MediaSessionService` & Live Voice-RMS Room Sync

**Repo:** `C:\SovereignStoryWeaver` (`GhostMan612/SovereignStoryWeaver`)

**Build JDK:** `JAVA_HOME=C:\Users\612co\.jdks\jbr-21.0.11`

**References:** `Expressive Neural TTS, Realtime Voice & Barge-In (10-Pack Masterbook)` (Packs 1, 3, 6, 8, 10) & `Adaptive Soundscapes, Generative SFX & Godot 4 Virtual Room Sync (10-Pack Masterbook)` (Packs 1, 2, 4, 5, 8)

## 1. Concrete Files, Interfaces & Invariants

1. **3-Bus Dynamic Audio Mixer (`audio/ThreeBusAudioMixer.kt` implementing `AudioMixerEngine`):**
   - Mix 3 independent PCM16 buses (24 kHz mono/stereo via `AudioTrack` with `USAGE_MEDIA` / `CONTENT_TYPE_SPEECH`, keeping all pure DSP math JVM-testable):
   - **Bus 1 (Voice):** Master priority (`-16 LUFS` target). Computes smoothed RMS amplitude (`0.0f..1.0f`) and publishes `voiceRms: StateFlow<Float>`.
   - **Bus 2 (Ambient Bed):** Seamless procedural ambience generators keyed identically to `manifests/assets_manifest.json` (`cozy_hearth_fireplace` warm pink-noise crackle, `rain_on_window_night` filtered rain bed, `starship_bridge_hum` low harmonic drone) with **equal-power crossfades** (`cos(t*pi/2)` / `sin(t*pi/2)`, 3.5 s default) and **automatic sidechain ducking** (`1.0f` idle → `0.32f` when voice is active; `40 ms` attack / `450 ms` release).
   - **Bus 3 (Spot SFX):** One-shot PCM queue (procedural page-turn/chime/creak/thunder fallbacks) honoring **Night Mode startle-SFX clamp** (suppress any cue whose manifest category is `startle_clamped_in_night_mode`).
   - **Master Limiter:** Soft-clip limiter capping output at `-1.0 dBFS` (`<= 0.891f` linear ceiling) so summing all 3 buses never clips.

2. **Swappable Narration Engines & Look-Ahead Queue (`audio/`):**
   - `PrefetchNarrationQueue`: bounded 2-sentence coroutine `Channel` pre-rendering sentences `N+1` and `N+2` ahead of playback with immediate coroutine cancellation + buffer flush on seek or pause.
   - `FakeSineNarrationEngine : NarrationEngine`: deterministic zero-Android-dependency engine generating speech-envelope PCM + word timings for JVM tests.
   - `AndroidLocalTtsNarrationEngine : NarrationEngine`: offline Android `TextToSpeech` adapter using `synthesizeToFile()` into temp WAV/PCM fed through **Bus 1 of `ThreeBusAudioMixer`** (so real speech drives real sidechain ducking and live Companion Orb RMS pulsing, 100% offline with zero API keys).

3. **Offline Rule-Based Director (`RuleBasedMoodDirector : DirectorEngine`):**
   - Scans a 3–5 sentence look-ahead window to emit a validated `DirectorCue` (selecting `cozy_hearth`, `storm_candle`, or `sci_fi_deck` + optional spot SFX with an 8-second cooldown) and caches the JSON in `book_content.db` (`director_cues_cache`).

4. **Foreground `StoryPlaybackService` (`MediaSessionService`):**
   - Add `androidx.media3:media3-session` (and `media3-common`) in `app/build.gradle.kts` and register `StoryPlaybackService` in `AndroidManifest.xml` with `android:foregroundServiceType="mediaPlayback"`.
   - Expose Play, Pause, Previous/Next Sentence, and Rewind 15 s controls in the lock-screen and notification media card.
   - Implement `AudioManager` **AudioFocus** (`AUDIOFOCUS_LOSS` → pause + 35 ms fade; `AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK` → duck bed `-12 dB`; `ACTION_AUDIO_BECOMING_NOISY` → immediate pause, never auto-resume) and **1.5-second context rewind** on resume after any pause `> 10 s`.

5. **Minimal Reader & Settings Wiring (`ReaderScreen.kt`, `SettingsSheet.kt`, `MainActivity.kt`):**
   - Add a single clean **Play / Pause** button on the minimal reader bottom bar plus subtle active-sentence highlighting (tapping any paragraph while playing cancels prefetch and seeks cleanly within 250 ms).
   - Add **Voice / Ambience / SFX** volume sliders + **Voice-Only** and **Night Mode** toggles inside the existing Settings bottom sheet (persisted in `user_state.db` `audio_preferences`; zero new top-bar chrome).
   - Forward `voiceRms` (already 50 ms / 20 Hz throttled in `GodotVirtualRoomBridge`), `CompanionVisualState` (`IDLE` ↔ `NARRATING`), and `DirectorCue.roomPreset` to `VirtualRoomBridge`.

6. **Preserve All `WO-001`–`WO-003` Invariants:**
   - Keep `androidx.sqlite:sqlite-bundled:2.5.0`, Godot `4.7.2.stable` 16 KB (`0x4000`) alignment, `noCompress` `sovereign_room.pck`, hoisted single-mount `GodotFragment`, two-DB isolation, SQL spoiler gate, and zero API keys in APK.

## 2. Explicit Edge Cases

- **Screen-Off Audio Independence:** Locking the screen triggers `Activity.onStop()` → pauses Godot rendering (`0 FPS`) while `StoryPlaybackService` continues 3-bus audio playback and flushes `reading_progress` to `user_state.db` on every sentence advance.
- **Zero Double-Voice Overlap:** Rapidly tapping 5 different paragraphs in 2 seconds must cancel prior prefetch/TTS jobs cleanly so only the final tapped sentence plays.
- **No Unbounded Temp WAV Files:** Delete each sentence's temp `TextToSpeech` WAV file immediately after decoding into the bounded PCM buffer (and clean up stale temp files on service startup).
- **AudioTrack Underrun / Teardown Safety:** Always `stop()` and `release()` `AudioTrack` and `TextToSpeech` cleanly in `StoryPlaybackService.onDestroy()`.

## 3. Objective Exit Criteria

Run from `C:\SovereignStoryWeaver` with `JAVA_HOME=C:\Users\612co\.jdks\jbr-21.0.11`:

1. **JVM Unit Tests:** `./gradlew testDebugUnitTest` — 100% pass (all 28 existing tests + new tests covering: 3-bus sidechain ducking envelope, equal-power crossfade `gA^2 + gB^2 ≈ 1.0`, `-1.0 dBFS` limiter ceiling under full-scale 3-bus sum, Night Mode startle-SFX clamp, `PrefetchNarrationQueue` seek cancellation with zero overlap, `RuleBasedMoodDirector` SQLite cache hit, and 1.5 s post-pause rewind math).
2. **Debug APK & 16 KB ELF Gate:** `./gradlew assembleDebug` exits 0; all `.so` files remain `0x4000` (16 KB) aligned; secret scan clean.
3. **Physical Device Smoke (`7040016025040287` B160V, plus `ZT4222BMWN` Moto G when plugged in):**
   - Open the seed book or imported EPUB → tap Play → confirm spoken narration plays through the 3-bus mixer with ambient bed ducking, active sentence highlight advancing, and lock-screen `MediaSession` notification active.
   - Tap a different paragraph mid-speech → confirm instant seek with zero double-voice overlap.
   - Background / lock screen for ~10 s → confirm audio continues uninterrupted, then resume and verify cursor persisted in `user_state.db`.
   - Commit screenshots (active playback highlight + notification/lock-screen controls + Settings mixer sliders) and clean `logcat` excerpt to `docs/evidence/WO-004/`.

Once `WO-004` is green, `WO-005` will wire the Thin FastAPI Metered Proxy + 10-Day Trial Entitlement + Expressive Cloud TTS & Spoiler-Safe Voice Q&A turn.
