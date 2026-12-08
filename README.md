# SovereignStoryWeaver

AI-assisted book and comic/manga reader built **native Android-first (Kotlin + Jetpack Compose)** with an embedded **Godot 4 cozy virtual reading room**.

- **Repository:** `https://github.com/GhostMan612/SovereignStoryWeaver`
- **Local Workspace:** `C:\SovereignStoryWeaver`
- **Package ID:** `com.sovereign.storyweaver`

## Product Model
- **100% Free Forever:** Ebook (EPUB, TXT) and Comic/Manga (CBZ/CBR/CB7) reader, all onscreen typography/themes, bookmarks, notes, and static virtual reading room backdrop. (PDF import is roadmap, not shipped.)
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
└── .github/workflows/ci.yml               # CI gates (secret scan, pytest, schema/manifest + JVM tests, APK build + 16 KB ELF/pck gates)
```

## Quickstart (Phase 0 -> Phase 1)
1. Extract into `C:\SovereignStoryWeaver` and push initial commit to `origin/main`.
2. Hand `docs/work_orders/WO-001_Phase1_Seed_Vertical_Slice.md` to your coding agent.
3. Reference the SovereignStoryWeaver masterbook PDFs in `docs/handbooks/` (20 handbooks, in-repo).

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

## WO-002 Status (2026-12-06): Godot 4 Virtual Room Bridge — DONE (see device caveat)
- **Bridge:** `StoryWeaverGodotPlugin` (`"StoryWeaverBridge"`: `on_mood_changed`,
  `on_voice_amplitude`, `on_companion_state_changed`, `on_thermal_mode`; inbound
  `@UsedByGodot requestVoiceTurn`) wrapped by `GodotVirtualRoomBridge` (50 ms RMS
  throttle); `ComposeFallbackRoomBridge` retained. Room scene
  `godot_room/rooms/cozy_study_2d.tscn` + controller consume the 3 manifest presets
  (3 s tweens, orb states, thermal FPS/particle stepdown); exported pack is 12.7 KB
  at `app/src/main/assets/sovereign_room.pck` (regenerate: Godot 4.7.2 headless
  `--export-pack "Android"`, preset committed in `godot_room/export_presets.cfg`).
- **Version pin:** Godot **4.7.2.stable** — measured: 4.3.0/4.4.1 AAR libs are 4 KB
  ELF-aligned (fail the 16 KB invariant); 4.7.2 is 0x4000. All APK `.so` verified.
  Pack must be STORED (`androidResources.noCompress += "pck"`) and passed via
  `--main-pack res://sovereign_room.pck` (`StoryWeaverGodotFragment.getCommandLine`).
- **Lifecycle:** fragment is mounted once per process and never removed/re-added
  (second engine init aborts natively — verified); Minimal Mode/backgrounding use
  lifecycle caps + container visibility; Activity declares Godot `configChanges`.
- **Device gate:** full Godot path proven on B160V (cozy/storm/sci-fi presets,
  Minimal toggle, HOME/resume, cursor persists) using a **diagnostic build** with
  the RAM threshold temporarily lowered 3 GiB → 2 GiB, because B160V has ~2.75 GiB
  and WO-002 §2 mandates Compose fallback below 3 GiB. Threshold **reverted to
  3 GiB** in the shipped build (verified: shipped build binds fallback on B160V).
  Evidence: `docs/evidence/WO-002/` (diagnostic screenshots labeled `_DIAGNOSTIC`).
  Moto G 2025 (`ZT4222BMWN`) render leg still to run when attached.
- **JVM gate:** 20/20 tests (13 WO-001 + 7 WO-002: preset JSON, RMS throttle,
  thermal threshold, low-RAM selector, manifest/pack validation).

## WO-003 Status (2026-12-06): SAF EPUB/CBZ Import, Library & Comic Viewport — DONE
- **Import:** `SafBookImporter` (streams picked file to temp while SHA-256 hashing —
  no whole-book in memory) sniffs content: EPUB via `EpubParser` (container→OPF
  spine→XHTML text→`SentenceSplitter`, independent of container/OPF fallbacks),
  CBZ via `CbzParser` natural page order into `filesDir/books/<bookId>/` +
  `comic_panels`, TXT via shared sentence path. All insert through the WO-001
  transactional path — re-import idempotent, progress preserved, spoiler barrier
  unchanged (JVM-proven on imported EPUB text).
- **Library:** every book with format/counts/per-book progress; seed auto-opens
  on cold start as in WO-001; switching never detaches the Godot backdrop
  (container hoisted to the Activity root in WO-003).
- **Comic viewport:** LazyColumn, per-page bounds→`inSampleSize`→scale-to-width
  decode on IO into a 24 MB LRU cache (full-res bitmaps never decoded);
  tap page persists cursor. (Caught live: `aspectRatio` takes width/height —
  inverted ratio squashed pages; fixed + pixel-verified h/w=1.506.)
- **Device gate (B160V):** SAF-picked `gatebook.epub` (2 chapters render, entities
  decoded) and 12-page `gatecomic.cbz` (pages 1→12 natural order on screen,
  page-11 tap persists across relaunch); clean logcat. Evidence:
  `docs/evidence/WO-003/`. JVM gate: **28/28** (20 prior + 8 WO-003).

## WO-004 Status (2026-12-06): 3-Bus Mixer, MediaSessionService & Voice-RMS Sync — DONE
- **Mixer:** pure `ThreeBusMixerCore` (voice/ambience/SFX @24 kHz, sidechain ducking
  1.0→0.32 with 40 ms attack / 450 ms release, equal-power crossfades, soft-clip
  limiter at −1.0 dBFS) behind `ThreeBusAudioMixer` (`AudioTrack` USAGE_MEDIA).
  Procedural ambience/SFX generators keyed to the manifest; Night Mode clamps
  `startle_clamped_in_night_mode` cues.
- **Narration:** `FakeSineNarrationEngine` (deterministic, JVM-proven) +
  `AndroidLocalTtsNarrationEngine` (`synthesizeToFile`→24 kHz PCM→Bus 1, temp WAV
  deleted after decode, FakeSine fallback when no TTS voice exists), driven by
  `PrefetchNarrationQueue` (bounded Channel(2), generation-guarded seek/pause flush).
- **Director:** `RuleBasedMoodDirector` keyword rules + 8 s SFX cooldown, cues
  cached in `director_cues_cache`; room preset/ambience/SFX forwarded live.
- **Service:** `StoryPlaybackService` (media3-session `MediaSessionService` +
  `SimpleBasePlayer` bridge): lock-screen/notification controls (play/pause,
  prev/next sentence, rewind-15s), AudioFocus (loss→pause+35 ms fade,
  transient-duck→−12 dB bed, becoming-noisy→pause), 1.5 s resume-rewind after
  >10 s pauses, progress flushed per sentence, screen-off playback continues.
- **Gate live catches (all fixed + re-verified):** `SimpleBasePlayer` main-thread
  rule (posted invalidations); FGS ANR window (explicit `startForeground` on
  LOAD/PLAY — default provider lagged behind first TTS render); FragmentManager
  "No view found for id" on Moto G (container-existence gate before `add()`);
  search-row overflow collapsing the `LazyColumn` (Play/Pause on its own row).
- **Device:** B160V — narration + ducking chain, tap-seek (56→48), HOME/resume,
  lock-screen media card, cursor persisted; **Moto G 2025 now attached: Godot room
  mounts with the shipped build and narrates — WO-002's pending render leg closed.**
  Evidence: `docs/evidence/WO-004/`. JVM gate: **38/38**.

## WO-006 Status (2026-12-06): Thin Proxy, 10-Day Trial & Spoiler-Safe Voice Q&A — DONE
- **Proxy:** stateless FastAPI (`proxy/app/`): entitlement state
  machine (`FREE_READER/TRIAL_ACTIVE/PREMIUM_ACTIVE/GRACE_PERIOD`, 10-day trial
  clock, 60 min/day narration + 25 Q&A/day caps with OK/WARN_80/EXCEEDED),
  idempotent Play RTDN webhook (`message_id` dedupe), deterministic
  `LocalMockTtsAdapter` at 24 kHz behind a swappable upstream interface, and
  redacted logging (`uid_hash/char_count/voice_tier/ttfb_ms/cache_hit` only).
  (M-03: the proxy store is an **in-memory skeleton** — a restart resets
  trials, quotas, and RTDN dedupe; the durable store is a pre-deployment
  item, not shipped. M-05: premium narration returns **mock sine-tone
  audio** until a real upstream + domain land — Glenn's call.)
  `POST /v1/qa` accepts only client excerpts (≤10k chars) under a closed-world
  extractive mock; zero persistence of prose.
- **Android:** `ProxyClient` (HttpURLConnection, 10 s read timeout, backoff,
  TLS-or-loopback only), `ProxyEntitlementProvider` (server snapshot +
  persisted offline trial math + debug simulation toggle — the server
  snapshot is authoritative only while the proxy holds it; see M-03), `ProxyNarrationEngine`
  (FREE/quota/offline → local TTS/FakeSine fallback; mid-sentence quota grace).
  FREE_READER keeps reader/bookmarks/notes/room fully unlocked, zero proxy calls.
- **Voice Q&A:** orb tap → pause + −18 dB duck → LISTENING (SpeechRecognizer,
  typed Ask-bar fallback) → THINKING → cursor-gated RAG → `/v1/qa` excerpts only →
  `verifyNoSpoilerLeak` (cited-order + unseen-entity trap → safe refusal) → speak
  reply on Bus 1 → resume narration. Sessions cap at 4 turns, reset after >20
  sentences of cursor advance; zero-evidence questions refuse locally.
- **Device (Moto G + B160V, `adb reverse`):** proxy narration plays; grounded
  Ch.1 QA answered via `/v1/qa`; emberglass Ch.3 question safely refused;
  FREE-simulated QA short-circuits locally (server QA count unchanged).
  Evidence: `docs/evidence/WO-006/`. Gates: pytest **12/12**, JVM **46/46**.
- Live fix: FTS5 AND→OR ranked recall (natural questions returned 0 hits under
  AND; SQL spoiler predicate unchanged — WO-001 gate test updated to the true
  invariant: no hit may end past cursor or contain the twist).
## WO-005 Status (2026-12-06): Shared GGUF Store + On-Device Narration — BUILT, device gate pending
- **Numbering:** this is WO-005 — WO-004 (3-bus mixer shell + `MediaSessionService`)
  landed on main as `63f74cf` while this WO was being built; the branch was merged
  with main and the two narration paths reconciled (see below).
- **Store:** port of HuntingDog's seven shared-store files to
  `com.sovereign.storyweaver.ai`, adapted to the Documents parent
  `/storage/emulated/0/Documents/.Sovereign_GGUFs`. The user picks the
  `.Sovereign_GGUFs` folder itself, inside Documents (a subfolder pick,
  which the picker allows), as the tree; the store never creates a
  folder elsewhere and never falls back to any other parent. Scanner (GGUF header
  parse + `models.json` cross-check), SHA-256-before-load gate, fd loader
  (`/proc/self/fd/<n>`, never a copy to app-private storage), downloader
  (`.tmp` + verify + move), suggester (Moto G: Qwen3.5-0.8B / LFM3-1.7B
  only, never 3B+). Migration is a recorded no-op — StoryWeaver shipped no
  local model before this WO. `models.json` uses a hand-rolled JSON
  reader/writer (`ModelsJson` — no serialization plugin in this repo).
- **Narration (the honest boundary):** the local GGUF LLM *directs*
  narration only — expressive phrasing + `[pause N]` markers for the
  sentence being read, prompt containing only that sentence (spoiler
  barrier holds). Android TTS *speaks* (`synthesizeToFile` → WAV parse →
  PCM chunks). No model / no runtime ⇒ TTS-only degradation, never
  silence, never fake PCM. Orb tap speaks the sentence at the cursor **only
  when a GGUF model is loaded**; otherwise it is exactly WO-004's pulse and
  the `StoryPlaybackService` stays the single owner of audio. Real RMS feeds
  both room bridges. Models screen: Settings → Models
  (folder, verified state, suggestion, download, Change folder, Rescan).
  Open follow-up: unify the two TTS paths / route GGUF-directed PCM through
  Bus 1 via the service.
- **Native:** `storyweaver_llama` JNI + CMake FetchContent port of
  HuntingDog's (llama.cpp `b8999`); `ndkVersion 27.2.12479018`, CMake
  3.22.1. The native compile, the `libstoryweaver_llama.so` 16 KB ELF
  alignment, the Gradle Android build, and the Moto G fd-load leg are
  laptop/CI-only — no Android SDK on the build VM used for this WO.
  Device tests (`Wo005DeviceTest`) are `@Ignore`d for the Moto G leg.

## WO-007 Status (2026-12-06): Comic Panel OCR & UX Restraint — DONE
- **Segmentation:** pure gutter/connected-component `PanelSegmenter` (≤640 px
  copy, LTR/RTL row-band sort, splash/blank fallback to full-page) + guided
  panel view (tap zones by reading direction, one-tap Full-page/Guided, per-book
  LTR/RTL + guided prefs). Panels persist lazily 3 pages ahead.
- **OCR:** ML Kit text recognition (bundled models, zero keys) assigned per text
  block to panels; ALL-CAPS lettering sentence-cased + de-hyphenated; visual
  SFX lettering (`BOOM`, `CREAK`, `WHOOSH`…) classified per block into Bus-3
  cues while sibling dialogue still narrates. Dialogue inserts into `sentences`
  (sparse stable orders, `bbox_norm_json`) + FTS `book_chunks`, so the mixer and
  spoiler-safe Q&A work on comics unchanged.
- **UX restraint:** tap-to-hide chrome in both comic modes; Play/Pause + active
  panel border highlight; CI + JVM zero-dead-asset checks against
  `manifests/assets_manifest.json` (now registers code assets + Godot files).
- **Gate:** Moto G — guided advance, RTL flip (Panel 1 = top-right), bubble
  narration with following highlight; soak: continuous playback+rendering
  16:23:39→16:34:37 (~11 min) ended by a **system libhwui Skia SIGSEGV**
  (backtrace in evidence; not app/Godot code) after which the START_STICKY
  service restarted the process and playback resumed; 60 s foreground gfxinfo
  = 2574 frames / 0.39% janky; locked 12 s = 9 frames (≈0 FPS). B160V —
  import + guided advance. Evidence: `docs/evidence/WO-007/`.
  JVM gate: **53/53**. Live catches: `aspectRatio` inversion (WO-003),
  `remember` key missing `guidedMode` (Guided empty until fix).

## Build notes
- **JDK:** Gradle 8.9 + AGP 8.7.3 require JDK 17–21. On this machine `java` on PATH
  is JDK 25 (unsupported) — build with e.g.
  `$env:JAVA_HOME='C:\Users\612co\.jdks\jbr-21.0.11'` before calling `gradlew`.
- **SDK:** `local.properties` (gitignored) points AGP at `C:\android\sdk`
  (platform android-35, build-tools 35.0.0); or set `ANDROID_HOME`.
- **Schemas:** canonical SQL lives in `schema/`; byte-identical copies ship in
  `app/src/main/assets/schema/` (parity guarded by `SchemaInitTest`).
