# SUPERSEDED — DO NOT PUSH. The StoryWeaver chat's WO-003 build landed on main as `cc125a8` (21:38 CST, 6 Dec 2026) with its own doc `docs/work_orders/WO-003_SAF_Epub_Cbz_Library_Comic_Viewport.md`. This draft's import half is shipped; its mixer half is now WO-004's scope per that landed doc. Its GGUF footer is also stale (GGUF is WO-005, Documents canonical per Glenn's 22:13 CST reversal). Kept for reference only — the mixer half can be re-scoped as a WO-004 draft.

# WO-003: Real EPUB/CBZ Import via SAF + 3-Bus Audio Mixer Shell (DRAFT)

**Status:** DRAFT — 6 Dec 2026, written against main `04daf9f` (Phase 0 + WO-001 + WO-002).
Not yet in the repo. Hand this file to the coding agent; it lands as
`docs/work_orders/WO-003_EpubCbzImport_AudioMixerShell.md`.

**Repo:** `C:\SovereignStoryWeaver` (`GhostMan612/SovereignStoryWeaver`)

**Build JDK:** `JAVA_HOME=C:\Users\612co\.jdks\jbr-21.0.11`

**Scope (from WO-002 §3 footer):** "Once `WO-002` is green, `WO-003` will wire
real EPUB/CBZ file import via Android SAF and the 3-bus audio mixer shell."
That is exactly what this WO does — nothing else. It is NOT the GGUF WO:
shared-GGUF adoption is the next WO (likely WO-004, draft at
`~/workspace/storyweaver/shared-gguf-draft-WO.md`), and it must not be folded
in here or renumbered.

**Reference:** `Ebook Reader Engines & Comic-Manga Panel-OCR Pipelines (10-Pack
Masterbook)` (EPUB/CBZ import) + `Adaptive Soundscapes, Generative SFX &
Godot 4 Virtual Room Sync (10-Pack Masterbook)` (3-bus mixer, Packs 6–10).

**Goal:** The reader stops being seed-only. A real EPUB or CBZ picked from the
user's files via the Storage Access Framework imports into the existing
two-database store, shows up in a Library, opens in the existing
`ReaderScreen`, and the room preset's ambience bed actually plays through a
real 3-bus mixer shell — with the WO-001/WO-002 invariants intact.

## 0. What already exists (verified against main `04daf9f` — build on it, don't re-invent it)

- `domain/Contracts.kt` already declares both interfaces this WO implements.
  **Neither interface changes in WO-003.** `BookImporter` is
  `suspend fun importFromUri(uriString: String): String` (returns the SHA-256
  `book_id`). `AudioMixerEngine` is `isPlaying` / `voiceRms` (`StateFlow`),
  `setBusGains(voice, ambience, sfx)`, `setAmbienceBed(ambienceTag,
  crossfadeMs = 3500)`, `triggerSpotSfx(sfxTag, gainDb = -6.0f)`,
  `pauseAll(fadeMs = 35)`. There is no implementation of either interface in
  the repo today, and no `audio/` package at all.
- `data/BookContentDatabase.importSeed()` is the template every importer must
  follow: `books` row first (FKs point at it), monotonic `global_order`,
  one FTS `book_chunks` row per paragraph with `end_order` as the spoiler-gate
  anchor, `chapters` rows after, everything inside `SqlExecutor.inTransaction`.
- `schema/book_content_v1.sql` already accepts the formats this WO imports:
  `format CHECK (format IN ('EPUB','PDF_TEXT','PDF_COMIC','CBZ','CBR','TXT'))`,
  plus `comic_panels` (`page_idx, panel_order, rect_norm_json`), `sentences`
  with `page_idx` / `bbox_norm_json`, and `books.source_uri`. No schema change
  is needed for WO-003. `schema/user_state_v1.sql` already has the generic
  `audio_preferences (pref_key, pref_value)` table the mixer persists gains in.
- `MainActivity` is seed-only today: its `LaunchedEffect` loads
  `assets/seed/seed_book.json` via `importSeedIfNeeded`, then renders that one
  book in `ReaderScreen`. There is no Library, no file picker, no navigation.
  `ReaderScreen` already takes `onOpenSettings`; the Library entry point goes
  in the same tap-to-reveal chrome, next to Settings.
- `manifests/assets_manifest.json` defines 4 ambience beds and 3 spot SFX —
  but every `sha256` is `PENDING_PHASE1_ASSET`: **no real `.ogg` files exist
  yet.** The mixer shell must therefore play the manifest's named procedural
  fallbacks (`procedural_pink_crackle`, `procedural_rain_bed`,
  `procedural_warm_roomtone`, `procedural_low_drone`) when the file is absent,
  and switch to the real file with zero code change when studio assets land
  under the identical filename. Never crash or stay silent on a missing file.
- `app/build.gradle.kts` has no Media3, no EPUB library, no ZIP library beyond
  the JDK stdlib. EPUB/CBZ parsing uses `java.util.zip` + `android.util.Xml`
  only — no new parser dependency. Media3 is the one new dependency (§1.5).

## 1. Concrete Files, Interfaces & Invariants

1. **SAF import entry + Library (`MainActivity.kt`,
   `ui/LibraryScreen.kt`, `data/BookContentDatabase.kt`):**
   - Add `BookContentDatabase.listBooks(): List<BookSummary>` — one row per
     `books` entry (`book_id, title, author, format, total_sentences,
     total_pages`), ordered by `imported_at_epoch_ms DESC`. Add a
     `deleteBook(bookId)` that deletes the `books` row (FK `ON DELETE CASCADE`
     clears `sentences` / `chapters` / `book_chunks` / `comic_panels`) **and**
     explicitly deletes that `book_id`'s `reading_progress` / bookmarks / notes
     in `user_state.db` (cross-database, so the cascade cannot do it).
     The seed book is never deletable — it is the fallback when the Library
     is empty.
   - `LibraryScreen` (`LazyColumn`, one row per book: title, author, format
     badge, progress `current_global_order / total_sentences` or page count
     for CBZ) with an **Import** action and per-row delete (confirm first).
     It is reached from the reader's existing tap-to-reveal chrome, next to
     Settings — **zero** new persistent top-bar chrome.
   - Import uses `ActivityResultContracts.OpenDocument` with MIME types
     `application/epub+zip` and `application/x-cbz` (plus `application/zip`
     as a fallback, disambiguated by extension — see §2). On pick, call
     `takePersistableUriPermission(uri, FLAG_GRANT_READ_URI_PERMISSION)` and
     pass the URI string to `BookImporter.importFromUri`. Import runs on
     `Dispatchers.IO` with an "Importing…" indicator; picker cancel is a no-op.
   - `MainActivity` gains a loaded-book state: selecting a Library row reloads
     `chapters` / `sentences` / saved progress for that `book_id` into the
     existing `ReaderScreen` (same composable, same cursor persistence on
     `onPause`). The seed book remains the default when the Library is empty.
     The current `sentences.isEmpty()` branch ("Seed book failed to load")
     must learn to distinguish **load failed** from **image-only book**
     (CBZ, §1.3): a CBZ opens to a placeholder ("Comic viewer lands in a
     later WO — import verified, panels stored") instead of the failure text.

2. **EPUB importer (`data/EpubZipImporter.kt : BookImporter`):**
   - Stream the SAF URI through `ContentResolver.openInputStream` into a
     `ZipInputStream` — never hold the whole file in memory. Read
     `META-INF/container.xml` → OPF path → parse OPF (`dc:title`,
     `dc:creator`, `dc:language`, `page-progression-direction`, manifest +
     spine). Spine order is reading order; chapter titles come from the NCX /
     nav doc when present, otherwise one chapter per spine item titled
     `Chapter N` (title = item title or `Chapter N`).
   - Per spine XHTML item, in order: extract `<p>` elements in document
     order, strip tags/entities, split each paragraph into sentences with
     the deterministic splitter (§1.4). Assign monotonic `global_order`
     across the whole book, `sentence_id` in the existing
     `ch%02d:%03d:%03d` shape, `style_hint = 'CALM'`,
     `speaker_key = 'narrator'`. Insert exactly like `importSeed`: `books`
     row (`format='EPUB'`, `reading_direction` from `page-progression-direction`
     (`rtl` → `RTL`, else `LTR`), `language_tag` from `dc:language`),
     one FTS chunk per paragraph, `chapters` rows after.
   - Images inside EPUB are skipped in WO-003 (text only) and counted in the
     import log — image rendering is a later WO, not a silent failure.
   - DRM / encrypted EPUBs are rejected, not worked around (§2).

3. **CBZ importer (`data/CbzImporter.kt : BookImporter`):**
   - Stream the ZIP the same way. Keep entries with image extensions
     (`.jpg` / `.jpeg` / `.png` / `.webp` / `.gif`), ignore everything else,
     sort by **natural sort** (numeric-aware: `page2` before `page10`).
     Each image is one page: `books` row (`format='CBZ'`,
     `total_pages = image count`, `total_sentences = 0`), one
     `comic_panels` row per page (full-page rect `[0,0,1,1]`,
     `has_dialogue = 0` — unknown until panel OCR lands), **zero** `chapters`
     rows and **zero** `sentences` rows. Image bytes are never copied into
     app-private storage and never written into either database — the persisted
     SAF URI in `books.source_uri` is how pages are read back later.
   - A CBZ with zero image entries is rejected (§2), not imported as an
     empty book.

4. **Shared import core (both importers, `data/BookImporterCore.kt` or
   methods on `BookContentDatabase`):**
   - **Streaming SHA-256:** hash the source bytes while streaming them
     (single pass, `MessageDigest` over the `InputStream` — reuse the
     `sha256Hex` shape from `SeedBook.kt`, but over a stream, not a
     `ByteArray`). The hash is the `book_id`, exactly as WO-001 does it.
   - **Idempotency (WO-001 §2, preserved):** if `bookExists(bookId)`,
     return the existing `book_id` and touch nothing — no duplicate rows,
     no progress wipe. Re-importing the same file is a no-op.
   - **All-or-nothing:** the whole insert runs inside one
     `SqlExecutor.inTransaction`. Any parse failure rolls everything back:
     a failed import leaves **zero** rows for that `book_id`.
   - **Deterministic sentence splitter:** split on `[.?!…]` followed by
     whitespace + capital/quote, with a small exception list (`Mr.`, `Mrs.`,
     `Ms.`, `Dr.`, `St.`, `vs.`, `e.g.`, `i.e.`) that does **not** split.
     The splitter is a pure function with JVM unit tests (§3) — the same
     splitter both importers and any later importer use.
   - **No secrets, no network:** import is fully offline. No API keys, no
     cloud calls, no file content leaves the device.

5. **3-bus mixer shell (`audio/Media3StubMixer.kt : AudioMixerEngine`,
   `audio/AmbienceBedResolver.kt`, `audio/ProceduralAudio.kt`):**
   - Blueprint §2 MVP is `Media3StubMixer` — this WO builds the shell, **not**
     the production native Oboe 3-bus mixer. Add **one** dependency:
     `androidx.media3:media3-exoplayer`, pinned to the latest stable release
     available at build time, exact version recorded in the PR body (do not
     use a snapshot). Three `ExoPlayer` instances — voice, ambience, SFX —
     owned by the mixer, all playback on `Dispatchers.IO`-adjacent player
     threads, never the Compose main thread.
   - **Gains (blueprint §1.4, as a documented approximation, not calibrated
     loudness):** ExoPlayer volume is linear 0..1, not LUFS. The shell maps
     Voice `-16 LUFS` → volume `1.0` (reference), Ambience `-28 LUFS` →
     `0.25`, Spot SFX `-22 LUFS` → `0.5`, master limiter `-1.0 dBFS` → hard
     volume cap `0.89` that no bus can exceed. `setBusGains` writes the
     three gains (clamped to the cap) and persists them in
     `user_state.db` `audio_preferences` (`audio_gain_voice`,
     `audio_gain_ambience`, `audio_gain_sfx`); gains reload on startup.
     Calibrated LUFS metering is out of scope — no LUFS meter exists in the
     shell, and the PR must not claim one.
   - **Ducking:** while the voice bus is active, the ambience bus ducks by
     **−10 dB** (inside the blueprint's −8..−12 dB range) and recovers over
     the `crossfadeMs` when voice stops. `triggerSpotSfx` plays a one-shot
     on the SFX bus and does not duck anything.
   - **Ambience resolution:** `AmbienceBedResolver` reads
     `manifests/assets_manifest.json`: if `audio/ambience/<file>` exists in
     assets, play it looped (`loop_ms` from the manifest); if absent, play
     the manifest's named procedural fallback synthesized as loopable PCM
     (`ProceduralAudio`, generated WAV bytes via `ByteArrayDataSource`,
     loop length = manifest `loop_ms`). Same rule for SFX one-shots.
     Studio `.ogg` files therefore replace the procedural source with zero
     code change when they land.
   - **Voice bus, honestly:** no `NarrationEngine` exists yet, so the voice
     bus has no source in WO-003. `voiceRms` is `0.0f` while the voice bus
     is idle and the mixer still feeds it to the room bridge (§1.7) — the
     wiring is live, the source is not. Do not fake RMS from the ambience
     bus. Real voice RMS arrives with narration in a later WO.

6. **Playback service (`audio/StoryPlaybackService.kt`):**
   - A minimal `MediaSessionService` foreground service hosting the mixer
     (blueprint §1.4: audio is decoupled from the Godot visual lifecycle).
     Manifest entries: the service + `FOREGROUND_SERVICE_MEDIA_PLAYBACK`
     permission. One notification, play/pause + stop only — no media
     controls beyond that in WO-003. On `Activity.onStop()` Godot pauses
     rendering per WO-002 while audio continues; the service is **not**
     stopped by lifecycle events, only by explicit user stop or
     `mixer.pauseAll()`.
   - `AUDIO_BECOMING_NOISY` (headphones unplugged) pauses all buses (§2).

7. **Wiring (`MainActivity.kt`, `ui/SettingsSheet.kt`):**
   - Room preset change calls `mixer.setAmbienceBed(preset.defaultAmbience)`
     from the manifest (`cozy_hearth` → `cozy_hearth_fireplace`,
     `storm_candle` → `rain_on_window_night`, `sci_fi_deck` →
     `starship_bridge_hum`) with the default 3500 ms crossfade.
   - `mixer.voiceRms` is collected and forwarded to
     `fallbackBridge.updateVoiceAmplitude(rms)` and
     `godotBridge?.updateVoiceAmplitude(rms)` — the 50 ms throttle already
     lives in `GodotVirtualRoomBridge` (WO-002), do not re-throttle.
   - Settings sheet gains an **Audio** section (inside the existing sheet,
     zero new top-bar chrome): three gain sliders (voice / ambience / SFX),
     an ambience play/pause test toggle, persisted via §1.5.
   - **Preserve all WO-001/WO-002 invariants:** bundled SQLite 2.5.0 (do not
     revert to framework SQLite), two-database split, SQL spoiler barrier
     (`end_order <= cursor`), zero-key APK, Godot 4.7.2 pin + 16 KB ELF
     alignment (verify no new `.so` from the Media3 dependency breaks the
     gate — ExoPlayer core is JVM-only, but verify, don't assume), fragment
     mounted once per process, 3 GiB room floor untouched.

## 2. Explicit Edge Cases

- **Corrupt ZIP / missing `container.xml` / missing OPF / empty spine /
  zero-sentence EPUB / zero-image CBZ:** reject with a typed import error
  surfaced in the Library ("Couldn't import — file looks damaged"), and
  leave zero rows (§1.4 all-or-nothing). Never import a half-book.
- **DRM / encrypted EPUB (`META-INF/encryption.xml` present):** reject with
  "This book is DRM-protected and can't be imported." No workaround, no
  decryption attempt, no library added.
- **PDF (either kind) and CBR:** out of scope for WO-003. PDF needs a text
  extractor, CBR needs a RAR decoder — neither exists in the stdlib. The
  picker does not offer them, and importing one by extension returns the
  same typed rejection as a corrupt file. They are later WOs.
- **Duplicate import:** same SHA-256 → no-op, existing `book_id` returned,
  progress untouched (§1.4). Importing an edited copy (different hash) is a
  new book, by design.
- **SAF grant loss:** if the persisted URI permission is gone
  (`SecurityException` on later access), EPUB text is unaffected (it lives
  in `book_content.db`); CBZ pages show "File unavailable — re-import the
  file" instead of crashing. Never silently re-copy a CBZ into private
  storage to paper over it.
- **RTL books:** `page-progression-direction="rtl"` → `reading_direction`
  `RTL` in the `books` row; `ReaderScreen` already honors
  `reading_direction_override` — WO-003 stores the direction, full RTL
  layout polish is a later WO.
- **Import interrupted (rotation, process death):** the transaction rolls
  back (§1.4). A half-imported book can never exist; re-import after a
  crash is safe.
- **Missing audio files:** every manifest entry without a file falls back
  to its procedural synth (§1.5). A manifest entry with neither file nor
  known fallback name logs a warning and plays nothing — never crashes.
- **Headphones unplugged / audio focus lost:** `AUDIO_BECOMING_NOISY` and
  transient focus loss call `pauseAll()`; focus regain does **not**
  auto-resume (user presses play). Permanent focus loss stops the service.
- **Thermal stepdown (WO-002) does not touch audio:** `ThermalPolicy`
  caps Godot FPS / particles only. The mixer keeps playing at any thermal
  status — do not couple the two.
- **Seed book:** importing a file whose SHA-256 equals the seed fixture is
  a no-op returning the seed `book_id`; the seed stays the undeletable
  fallback (§1.1).

## 3. Objective Exit Criteria

Run from `C:\SovereignStoryWeaver` with
`JAVA_HOME=C:\Users\612co\.jdks\jbr-21.0.11`:

1. **JVM Unit Tests:** `./gradlew testDebugUnitTest` — 100% pass (all 20
   WO-001/WO-002 tests still green + new tests, at minimum):
   - EPUB fixture (minimal EPUB built in test resources: `container.xml` +
     OPF + 2 XHTML chapters with known sentences, incl. `Dr.` / `Mr.`
     abbreviations): title/author/language/direction parsed, monotonic
     `global_order`, chapter boundaries, one FTS chunk per paragraph.
   - CBZ fixture (ZIP with 3 images + 1 junk file, out-of-order names):
     natural sort order, `total_pages = 3`, one full-page panel per page,
     zero sentences, zero chapters.
   - Re-import idempotency for both formats (second import returns the
     same `book_id`, row counts unchanged, a saved progress row survives).
   - Corrupt ZIP / missing OPF / zero-image CBZ / DRM-marker EPUB: each
     rejected with zero rows for that `book_id`.
   - **Hard Spoiler Gate on an imported EPUB:** searching a Chapter 2
     keyword with `cursor = end_of_chapter_1` MUST return 0 hits
     (the WO-001 gate, now over real imported content, not just the seed).
   - Mixer gain math: voice `1.0` / ambience `0.25` / SFX `0.5`, master cap
     `0.89` never exceeded, duck applies −10 dB to ambience while voice is
     active and recovers after.
   - Ambience resolution: manifest entry with no file resolves to its
     procedural fallback; entry with a file resolves to the file.
   - `listBooks` ordering + delete cascade (content rows gone, user-state
     progress gone, seed undeletable).
2. **Debug APK & 16 KB ELF Gate:** `./gradlew assembleDebug` exits 0;
   inspect every `.so` inside `app-debug.apk` confirming 16 KB (`0x4000`)
   `LOAD` alignment, including any `.so` the Media3 dependency pulls in.
3. **Physical Device Gate (B160V `7040016025040287`, plus Moto G
   `ZT4222BMWN` when attached):**
   - Pick a real EPUB from Downloads via SAF, import, open from the
     Library, tap a paragraph, kill & relaunch — cursor persisted.
   - Pick a real CBZ, import, confirm Library row + panel count; opening
     shows the comic-viewer placeholder, not a crash or the failure text.
   - Switch room presets; the matching ambience bed starts (procedural
     fallback is audible); trigger a spot SFX and confirm the bed ducks
     and recovers. Background the app, confirm Godot pauses and audio
     continues; resume cleanly.
   - Capture clean `logcat` (zero `FATAL EXCEPTION`, `SQLiteException`,
     `SecurityException`) + screenshots (Library, imported EPUB open,
     Settings audio section) to `docs/evidence/WO-003/`.

## Out of scope (explicitly not WO-003)

PDF text/comic import, CBR import, comic panel OCR / LiteRT, EPUB image
rendering, narration (`NarrationEngine`), Director cues, voice Q&A, Google
Play Billing / entitlements, the native Oboe mixer, calibrated LUFS metering,
and the shared GGUF store.

Once `WO-003` is green, `WO-004` will adopt the shared GGUF store at the
decided root path `/storage/emulated/0/.Sovereign_GGUFs` (Glenn, 6 Dec 2026)
— still open there: what the on-device GGUF is *for* (spoiler-safe Q&A vs
Director vs narration vs store-only). That decision is Glenn's, not this WO's.
