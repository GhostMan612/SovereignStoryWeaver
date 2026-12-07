# WO-005: Shared GGUF Store (.Sovereign_GGUFs in Documents) + On-Device Narration

**Repo:** `C:\SovereignStoryWeaver` (`GhostMan612/SovereignStoryWeaver`)

**Build JDK:** `JAVA_HOME=C:\Users\612co\.jdks\jbr-21.0.11`

**Predecessors:** WO-001 (seed slice, two-DB SQLite, spoiler gate), WO-002
(Godot room), WO-003 (SAF EPUB/CBZ import, Library, comic viewport).

**Numbering — read first:** this is **WO-005, not WO-004**. WO-004 is the
3-bus audio mixer shell + `MediaSessionService` foreground playback: WO-003's
doc line 9 ("the 3-bus audio mixer and MediaSessionService playback get
their own WO-004") and its footer ("Once WO-003 is green, WO-004 wires the
3-bus audio mixer shell and MediaSessionService foreground playback"). The
GGUF / on-device-narration work was first drafted as WO-004 before that
reservation was noticed; it is WO-005 here and everywhere in the code.

**Main-merge note (added at merge time, 6 Dec 2026 ~22:40 CST):** WO-004
landed on main as `63f74cf` while this WO was being built, so this branch
was merged with main `fe7ce97` before the PR went up. WO-004 brings its own
on-device TTS narration (`AndroidLocalTtsNarrationEngine` → Bus 1 via
`StoryPlaybackService`, the single owner of audio) — that changes the seam:
the orb tap now speaks through the GGUF-directed engine **only when a GGUF
model is loaded**; with no model loaded it is exactly WO-004's pulse and
settles to the `PlaybackCoordinator` state, so there is no second TTS path
in the common case. **Open follow-up (not this WO):** unify the two TTS
paths — route GGUF-directed PCM through Bus 1 via the service instead of
the local `PcmAudioPlayer`, or make the service's engine pluggable so the
GGUF direction layer feeds it directly. Do not claim that unification is
done here.

**Decisions (Glenn, confirmed — do not relitigate):**
- Shared folder: `/storage/emulated/0/Documents/.Sovereign_GGUFs` —
  Documents is the parent, folder name exactly `.Sovereign_GGUFs` (dot, two
  Gs, case-sensitive). SPEC v1 D2's Documents parent stands.
- **Path reversal (recorded honestly):** Glenn first decided the
  internal-storage root as the parent on 6 Dec 2026 21:14 CST, and this WO
  was first built against that root path. He reversed the call the same
  evening, 22:13 CST (main chat, plain words): KEEP Documents. The root
  path was never shipped in any commit or PR — everything in this WO was
  reworked to Documents before committing. Do not claim root was ever
  shipped; the root code existed only in an uncommitted working tree.
  StoryWeaver has NO legacy GGUF folder, so migration is a recorded no-op
  stub — never a faked one.
- Purpose: ON-DEVICE NARRATION. Honest boundary, enforced in code: a GGUF
  LLM generates TEXT, not speech. The local model DIRECTS narration
  (expressive phrasing + `[pause N]` markers for the sentence being read);
  Android TTS SPEAKS (renders directed text to PCM). When no model is loaded
  or the runtime is unavailable, the direction step is skipped and the
  sentence is still spoken via TTS. Never fake PCM, never claim llama.cpp
  speaks.
- Platform: Android only. No Windows `C:\` work. No MANAGE_EXTERNAL_STORAGE
  (Play rejects it).

## 1. Concrete Files, Interfaces & Invariants

1. **Shared store (`ai/SharedGgufModels.kt`, `GgufHeaderParser.kt`,
   `ModelsJson.kt`, `SharedGgufIndex.kt`, `SharedGgufGrantStore.kt`,
   `SharedGgufStore.kt`, `SharedGgufLoader.kt`, `SharedGgufMigration.kt`):**
   - Port of HuntingDog `core/ai/` (main `3602a6e`): the seven shared-store
     files, adapted to the Documents parent. `SharedGgufModels.kt` keeps the same
     catalog (Qwen3.5-0.8B unverified — no publisher hash pinned, never
     invented; LFM3-1.7B with the hash/URL copied from HuntingDog's catalog
     entry, which records them as VERIFIED 2026-12-06 from
     LiquidAI/LFM3-1.7B-GGUF — this WO did not re-check them live).
   - **Direct-pick — the one deliberate shape change vs HuntingDog:**
     HuntingDog stores the *parent* tree URI and adopts/creates
     `.Sovereign_GGUFs` inside it (a broad Documents grant). StoryWeaver
     stores the tree URI of the `.Sovereign_GGUFs` folder ITSELF: the user
     picks that folder — inside Documents (a subfolder pick, which the
     picker allows) — as the tree, so the grant covers only the model
     folder. The store NEVER creates a folder: if `.Sovereign_GGUFs` does
     not exist yet in Documents, onboarding guides the user to create it
     with the Files app first, then pick it. There is no parent-pick path,
     no fallback to any other parent, no second folder anywhere.
     `SharedGgufStoreLogic.validatePickedFolder` enforces the exact folder
     name; `isDocumentsTreeDocumentId` checks the tree document id is
     `primary:Documents/.Sovereign_GGUFs` and the UI warns (does not
     silently accept) when a same-named folder elsewhere is picked.
   - Scanner (SPEC §5): GGUF header parse, `models.json` cross-check,
     unrecognized files listed, never suggested/loaded. SHA-256 before first
     load (D4); fd loader (SPEC §8: `/proc/self/fd/<n>`, hold fd for model
     lifetime, never copy to app-private storage).
   - `SharedGgufIndex` does NOT use kotlinx.serialization (this repo has no
     serialization plugin): `models.json` goes through `ModelsJson`, a
     ~150-line hand-rolled JSON reader/writer with the same wire behavior
     (unknown fields ignored, malformed JSON → empty index, merge-on-read
     keyed by sha256). Wire field names are identical to HuntingDog's, so
     the two apps can read each other's index files.
   - Migration (`SharedGgufMigration.kt`) is a recorded no-op stub:
     `pendingPlan()` is always empty, `hasLegacyModels()` false, with the
     reason in `NOT_APPLICABLE_REASON`. A future WO that introduces a
     private-dir model location replaces the stub with the real
     copy-verify-delete flow.
2. **Suggester (`ai/HardwareTierAdvisor.kt`, `ai/SharedModelSuggester.kt`):**
   port of HuntingDog's, renamed. Moto G 2025 (4 GB) → LITE_1B_Q4 tier,
   cap 2.0B params: Qwen3.5-0.8B or LFM3-1.7B only, NEVER 3B+. Fit math:
   paramsB × 0.58 GiB + 256 MiB KV reserve, ≤ half total RAM. Prefers a
   verified present model, else the smallest fitting catalog entry.
3. **Downloader (`ai/SharedGgufDownloader.kt`):** SPEC §7, `HttpURLConnection`
   only (no new dependency; INTERNET permission already declared).
   Streams to `<file>.tmp` in the shared folder (HTTP Range resume where
   the host supports it), SHA-256s the temp file, moves it into place only
   on a match, writes the index entry. Mismatch → temp deleted, error names
   the file. Cancel → temp deleted, no partial file. Only catalog entries
   with a verified URL + hash are downloadable (LFM3-1.7B today; Qwen3.5-0.8B
   has neither, so the Models screen never offers it for download until
   Glenn picks a publisher build to pin — draft Q3, still open).
4. **Native runtime (`ai/LlamaRuntimeBridge.kt`, `ai/NativeLlamaRuntime.kt`,
   `app/src/main/cpp/CMakeLists.txt`,
   `app/src/main/cpp/storyweaver_llama_jni.cpp`):** faithful port of
   HuntingDog's FetchContent + JNI pattern, renamed (`hound_llama` →
   `storyweaver_llama`, package `com.sovereign.storyweaver.ai`, llama.cpp
   pin `b8999`). `NativeLlamaRuntime` implements load/complete/unload;
   `nativeTokenize`/`nativeReplaceStaticPrefix` are declared (JNI implements
   them) but unused by this app today. `build.gradle.kts` gains
   `ndkVersion = "27.2.12479018"` + the CMake `externalNativeBuild` block.
   **CI/laptop consequence:** the build now needs the NDK + CMake 3.22.1
   and network at build time (FetchContent clones llama.cpp). The native
   compile and the `libstoryweaver_llama.so` 16 KB ELF alignment are
   laptop/CI-verified, NOT verified on this VM (no Android SDK here).
   `UnavailableLlamaRuntime` keeps the app working when the `.so` is absent:
   narration stays TTS-only, honestly.
5. **Narration (`ai/LocalNarrationEngine.kt`, `ai/AndroidTtsSpeaker.kt`,
   `ai/WavPcm.kt`, `audio/PcmAudioPlayer.kt`):**
   - `LocalNarrationEngine : NarrationEngine` (providerId `local-gguf`).
     Per sentence: (1) DIRECTION — when the runtime is available and a model
     is loaded, the model rewrites the sentence with expressive phrasing +
     `[pause N]` markers (`NarrationDirection.buildDirectionPrompt` — the
     prompt contains ONLY the current sentence, never future text, so the
     spoiler barrier of blueprint §1.2 holds for the local model exactly as
     for the proxy; a failed/empty/implausible completion falls back to the
     sentence text); (2) SPEECH — each directed segment is rendered to PCM
     by the `TtsSpeaker` with the cue's style/pace (`ttsParams` mapping is
     an approximation, not calibrated prosody; WHISPER is slower +
     lower-pitched, not a true whisper) and emitted as `VoiceEvent.PcmChunk`.
     No model / runtime unavailable ⇒ step 1 skipped, sentence still spoken.
     `wordOffsetsMs` is empty on this path (`synthesizeToFile` gives no word
     timing) — documented, never faked. Speaker failure ⇒ `VoiceEvent.Error`,
     never fake PCM.
   - `AndroidTtsSpeaker`: `TextToSpeech.synthesizeToFile` → temp WAV in the
     app cache dir → `WavPcm.parse` (walks subchunks, never assumes a
     44-byte header; PCM only; 8-bit converted to 16-bit; sample rate from
     the file, never assumed) → PCM + rate/channels → temp file deleted.
     No audio ever touches shared storage.
   - `Contracts.kt`: `VoiceEvent.PcmChunk` gains `sampleRateHz: Int` and
     `channels: Int = 1` (the player must know the rate; the only
     constructor in the repo is this engine's — no other call sites).
   - `PcmAudioPlayer`: minimal streaming `AudioTrack` player for the PCM
     chunks + real `computeRms` (16-bit samples → 0..1) for the room feed.
     NOT the 3-bus mixer (WO-004 owns that): no ducking, no gain staging,
     no limiter here.
   - Wiring (`MainActivity.kt`): `GgufModelManager` owns store/loader/
     runtime/downloader/engine; the orb voice turn speaks the sentence at
     the cursor through the engine (comics / no-book keep the WO-002 pulse);
     PCM chunks feed real RMS to both room bridges and play through
     `PcmAudioPlayer`. `RoomSettingsSheet` gains a Models entry; the Models
     screen is a full-screen composable reached the same way as the Library.
6. **Models screen (`ui/ModelsScreen.kt`, `ai/GgufModelManager.kt`):**
   folder label + not-inside-Documents warning, scanned models + verified
   state, suggestion + download (verified entries only), Change folder,
   Rescan, load/unload, unknown-hash confirmation dialog naming file +
   SHA-256 (spec §11 — resolved in the UI before the load call). Onboarding
   copy says Documents throughout. The loaded model lives in memory only: the
   choice is NOT persisted across restarts (loading ~1 GB at startup would
   stall launch); persisting the last-used model for one-tap reload is a
   follow-up, not this WO.
7. **Tests:** `Wo005SharedGgufTest` (JVM: header parse, fit math, index
   merge, Documents-parent adoption, narration direction/degradation,
   downloader hash-reject, loader gate, grant store, WAV parse, RMS,
   migration no-op)
   + `Wo005DeviceTest` (instrumented, `@Ignore`d: fd load + grant loss,
   Moto G leg — see the file header for the manual setup).

## 2. Explicit Edge Cases

- **Folder picked is not `.Sovereign_GGUFs`:** rejected with the reason on
  screen; the grant is never stored for it. A same-named file (not a
  directory) is rejected the same way.
- **Folder picked is `.Sovereign_GGUFs` but not inside Documents** (e.g.
  at the storage root): adopted (the name is the hard gate) but flagged
  non-canonical with a warning that other Sovereign apps will not see
  these models. The app never creates a second folder to "fix" it.
- **Grant lost (revoked / app data cleared):** scan/enumerate return empty,
  the screen re-prompts with the same picker flow. Never a silent
  app-private download.
- **Unrecognized `.gguf` (header does not parse):** listed, never suggested,
  never loaded — the loader gate refuses it without hashing.
- **Hash mismatch (download or load):** file refused/deleted, error names
  the file. No fallback load, ever.
- **Unknown hash (in no index or catalog):** loads only after the dialog
  names the file + hash and the user confirms. The confirmation is a
  parameter of the load call, never an automatic bypass.
- **Download cancelled / network fails / rename fails:** temp file deleted,
  no partial file in the shared folder.
- **No native library on the device:** `NativeLlamaJni.isLoaded` false,
  runtime unavailable, narration stays TTS-only. The Models screen says so.
- **Model runs away in direction (empty / 4× too long / 4× too short):**
  the completion is distrusted, the original sentence is spoken.
- **TTS engine missing / init fails / language unavailable:** `synthesize`
  throws, the engine emits `VoiceEvent.Error` (`tts-unavailable`,
  non-retryable when the speaker is known-absent). No fake PCM.
- **Direction prompt scope:** only the current sentence is ever sent to the
  local model. The model never sees future text; the spoiler barrier holds.
- **SPEC §10 (now agrees — no inconsistency):** SPEC v1 D2 says Documents
  and its §10 onboarding copy says "Pick Documents (recommended)". This
  WO's onboarding copy says Documents everywhere. (History: D2 was briefly
  re-pointed to the storage root on 6 Dec 2026 21:43 CST and this WO was
  first built to it; Glenn reversed the call at 22:13 CST the same evening
  and D2 stands at Documents. See the Decisions block above.)
- **Cross-repo note:** Documents is canonical again, so HuntingDog and
  MemoirForge — which ship the Documents parent — are already aligned with
  StoryWeaver. LexiForge merged a root re-point as PR #144 (6 Dec 2026,
  ~21:50 CST) before the reversal; that re-point now conflicts with the
  canonical Documents parent and needs its own re-point back — flagged as
  a follow-up for the LexiForge lane, not this WO.

## 3. Objective Exit Criteria

Run from `C:\SovereignStoryWeaver` with
`JAVA_HOME=C:\Users\612co\.jdks\jbr-21.0.11`:

1. **JVM Unit Tests:** `./gradlew testDebugUnitTest` — 100% pass (28 prior +
   new WO-005 tests, at minimum):
   - GGUF header parse (name/arch/quant/params, bad magic, bad version,
     truncation); file_type never yields `Q4_K_M` from the header alone.
   - Index round-trip, unknown fields ignored, malformed JSON → empty
     index, merge-on-read keyed by sha256, hash-less entries dropped,
     path-traversal filenames dropped from verified entries.
   - Documents adoption: exact folder name accepted (in-Documents true
     only for `primary:Documents/.Sovereign_GGUFs`, false for a same-named
     folder elsewhere), wrong name / file rejected, grant-lost detection.
   - Scan: verified + unrecognized files listed correctly; non-`.gguf`
     files ignored.
   - Suggester: Moto G profile suggests Qwen3.5-0.8B with nothing present,
     prefers a verified present LFM3-1.7B, never suggests 3B+, refuses
     when nothing fits; tier advisor gates on ABI/RAM.
   - Loader gate: verified loads without re-hash; mismatch / unrecognized /
     unconfirmed refuse; confirmed unknown-hash loads; refusal never
     reaches the native runtime; fd held across load, closed on unload.
   - Downloader: temp naming, hash match/mismatch/unavailable verdicts.
   - Narration: direction prompt contains only the current sentence;
     `[pause N]` parsing + clamping; style→TTS mapping; LLM direction used
     when loaded, TTS-only degradation without a model, degradation on
     direction failure / implausible completion, `tts-unavailable` error
     when the speaker is absent, error (no PCM) when TTS fails.
   - WAV parse (rate/channels/PCM, extra chunks, 8-bit conversion,
     non-WAV rejected); RMS silence ≈ 0, full-scale ≈ 1.
   - Migration is a recorded no-op (empty plan, reason present).
2. **Debug APK & 16 KB ELF Gate:** `./gradlew assembleDebug` exits 0;
   inspect every `.so` inside `app-debug.apk` confirming 16 KB (`0x4000`)
   `LOAD` alignment, including `libstoryweaver_llama.so` from the new
   CMake build and any `.so` the NDK toolchain pulls in. (Laptop/CI-only:
   no Android SDK on the build VM used for this WO.)
3. **Physical Device Gate (Moto G `ZT4222BMWN`):**
   - Settings → Models → Choose model folder → pick `.Sovereign_GGUFs`
     inside Documents; folder label reads "Documents /
     .Sovereign_GGUFs"; Rescan lists models with verified state.
   - Download LFM3-1.7B from the suggestion; verify it lands in the shared
     folder with a verified hash + index entry; kill & relaunch — the grant
     persists, the model is still listed as verified.
   - Load the model; tap the companion orb — the current sentence is
     narrated aloud (LLM-directed phrasing + pauses), the room reacts to
     real voice RMS; unload the model and confirm the orb still speaks
     the sentence via TTS-only.
   - Revoke the folder permission (system Settings) and relaunch: the
     Models screen re-prompts instead of downloading privately.
   - Un-ignore + run `Wo005DeviceTest` (`connectedDebugAndroidTest`): fd
     load generates, no `.gguf` copy in app-private storage afterwards.
   - Capture clean `logcat` (zero `FATAL EXCEPTION`, `SQLiteException`,
     `SecurityException`) + screenshots (Models screen, folder picker
     flow, narration in progress) to `docs/evidence/WO-005/`.

## Out of scope (explicitly not WO-005)

The 3-bus audio mixer shell + `MediaSessionService` (WO-004, reserved);
PDF/CBR import; comic panel OCR / LiteRT; EPUB image rendering; Director
cues; spoiler-safe voice Q&A (the local model is narration-only in this
WO); Google Play Billing / entitlements; calibrated LUFS metering;
persisting the last-used model across restarts (follow-up); Qwen3.5-0.8B
download pinning (Glenn picks the publisher build first — draft Q3, open);
Windows `C:\` GGUF work; MANAGE_EXTERNAL_STORAGE.

## Deviations from the draft / SPEC (recorded)

- **Numbering:** drafted as WO-004, built as WO-005 — WO-004 is the mixer
  (see header). Branch `wo-005-shared-gguf-on-device-narration`.
- **Path reversal:** first built to the storage-root parent (Glenn's
  21:14 CST call), reworked entirely to Documents before committing after
  his 22:13 CST reversal. No root-path code is committed; the only root
  mentions in this WO are this note and the §2 edge case (a same-named
  folder at the root is adopted but flagged, never canonical).
- **SAF shape:** direct-pick of the `.Sovereign_GGUFs` folder itself
  instead of HuntingDog's parent-pick — a minimal grant covering only the
  model folder, not all of Documents. The store never creates a folder.
  See §1.1.
- **JSON:** hand-rolled `ModelsJson` instead of kotlinx.serialization
  (no serialization plugin in this repo); same wire behavior, same field
  names. See §1.1.
- **LFM3 hash:** copied from HuntingDog's verified catalog entry
  (2026-12-06, LiquidAI/LFM3-1.7B-GGUF); not re-checked live in this WO.
- **Native + device legs unverified on the build VM:** no Android SDK here,
  so the Gradle Android build, the CMake/llama.cpp compile, the
  `libstoryweaver_llama.so` 16 KB alignment, and the Moto G fd-load leg are
  all laptop/CI-only, specced in §3 with exact commands. Nothing in this WO
  claims a device load that did not run.

## Hardened status quo — global shared path (7 Dec 2026, SPEC D9–D14 + D6 gate)

Glenn adopted the hardened status quo as the global shared-GGUF design
(7 Dec 2026 ~16:06 CST); the deletion guard was decided separately
(7 Dec 2026 ~16:13 CST, lease/refcount, 30-day stale). Built in
`gguf-global-hardened-status-quo` on main `699b29d`. Root-path sweep before
building: no surviving root-path reference anywhere in the repo
(`"/storage/emulated/0/.Sovereign_GGUFs"` 0 hits; `ROOT_PATH`/`ROOT_FOLDER`/
`getExternalStorageDirectory` 0 hits) — nothing to fix on that front.

- **D9 convergence hint:** `MainActivity` launches the GGUF folder picker
  with the canonical folder URI (`DocumentsContract.buildDocumentUri`,
  `primary:Documents/.Sovereign_GGUFs`) so `OpenDocumentTree` puts it in
  `EXTRA_INITIAL_URI`. Display hint only. Device leg T1 (exact URI +
  not-yet-created-folder case) still open.
- **D10 rename-resilient resolution:** the grant file now stores the folder's
  document ID alongside the tree URI (two-line record, backward-compatible
  with one-line files). `storeFolder()` resolves: stored tree URI, then the
  tree URI rebuilt from the stored document ID, then name lookup under a
  persisted ancestor grant. HONEST LIMIT: external-storage document IDs are
  path-based, so a rename breaks the stored ID too, and this app holds no
  parent grant to search by — a renamed folder is detected (`GrantState.MISSING`
  + Models screen copy) and the user renames it back in Files and re-picks;
  the store never creates a second folder. Device leg T7 proves that.
- **D11 grant recovery:** `refresh()` first calls `recoverGrant()` — if no
  grant is stored but the OS still lists a persisted grant for the folder
  (exact canonical document-ID match, then root-name match), it is re-stored
  instead of re-prompting. Device leg T2 (grant survival after data-clear)
  still open.
- **D12 index hardening:** `publishIndexUpdate()` merges on read before
  writing (loader verify write-back, downloader entry write, lease refresh);
  `rebuildIndex()` rescans the folder and rebuilds `models.json` from disk
  (pure `rebuildFromScan`), wired to `rescanAndRebuildIndex()`.
- **D13 deletion guard (DECIDED):** `leases` array in `models.json`
  (`{package, file, last_open}`), one lease per (package, file), refreshed
  on model open only via the loader seam. Live lease (opened within 30 days)
  blocks deletion with a prompt naming the file and the leasing package;
  stale lease does not block and is removed on delete; deleting the only copy
  of a catalog entry needs explicit confirmation naming the file. Missing or
  corrupt `leases` degrades to the only-copy confirmation, never a load
  failure. `SharedGgufStore.deleteModel()` + `GgufModelManager.deleteModel()`
  are the entry points; no delete button in the Models screen yet (follow-up).
- **D6 onboarding copy:** Models screen NONE/LOST copy now names
  `Documents/.Sovereign_GGUFs` explicitly; new MISSING copy added.
- **Pre-existing gap (NOT fixed here):** `GgufModelManager` is never
  constructed and the Models screen is never hosted in `MainActivity`; the
  onboarding GGUF pick stores `ggufFolderUri` in storage prefs but nothing
  bridges it into the store's grant file. Hosting + bridging is a separate,
  laptop-verified change.
- **D14 missing-model scan:** `SharedGgufStoreLogic.missingModels` diffs the
  catalog against the folder inventory (scan + `models.json`): absent, or
  present with a wrong size/hash (unrecognized header, index-recorded size
  mismatch, pinned-hash mismatch) counts as missing. The Models screen shows
  each missing model with expected RAM, size, fits-this-device, and a download
  button; the suggester's recommendation is highlighted when it is missing.
  Catalog `approxBytes` is display-only (Qwen's is approximate). Downloads use
  the existing D6 flow, never auto-download.
- **D6 free-space gate (spec value 2×):** `SharedGgufDownloader` blocks a
  download before creating the temp file when free space is below 2× the model
  size (transient holds temp + copy), with a message naming the space needed
  and the space available. `GgufModelManager` passes its free-`/data` lambda
  to the downloader. `HardwareTierAdvisor.hasHeadroom` already encoded the 2×
  rule for the load path; this is the download-path enforcement.
