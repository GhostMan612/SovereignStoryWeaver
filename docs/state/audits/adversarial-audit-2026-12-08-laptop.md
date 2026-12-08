# SovereignStoryWeaver — Adversarial Audit (laptop, 8 Dec 2026)

- **Tree audited:** `main` @ `2a9a093` ("living-repo refresh, round 3"), pulled
  fast-forward from `518f536` (20 commits: WO-009 splash, jsoup EPUB, webtoon
  detection, chapter navigator, theme wiring, TTS unification, GGUF hosting,
  C1 bubble-index sidecar, LAME registration, docs/state refresh).
- **Method:** local clone, full Gradle build, code/docs inspection. Every
  claim below was checked against live code in this tree, not quoted from
  earlier audit docs.
- **Gates:** pytest 19/19 · JVM 433/433 (before this batch) ·
  `assembleDebug` OK · every `.so` LOAD `0x4000` · `sovereign_room.pck`
  STORED · secret scan clean · `allowBackup="false"` · no `ATTACH` (two-DB
  split) · FTS spoiler predicate `c.end_order <= ?` · Godot single-mount
  guard · proxy client TLS-or-loopback rule. In debug builds the Godot room
  sheet opens and a guided comic renders on B160V.

## Verdict

**No regressions and no new defects** in the 20 pulled commits. The
documented open-work set was re-verified item by item and is unchanged.

## Re-verified open findings (still present in code)

| # | Finding | Live evidence |
|---|---|---|
| M-02 | Proxy zero auth / unsigned RTDN | `proxy/app/main.py` has no Authorization/signature/HMAC handling; `play_rtdn` trusts the posted event |
| M-03 | In-memory entitlement store | `proxy/app/entitlements.py:70` `_records: dict[...] = {}` |
| M-05 | `.invalid` release URL + stub cloud TTS | `app/build.gradle.kts:36`; `EnvCloudTtsAdapter` raises "not implemented" |
| m-03 | Cast voices dead | `book_cast_overrides` had zero readers; `voiceProfileId = NARRATOR_VOICE_PROFILE_ID` at `StoryPlaybackService` |
| m-11 | Whole-book `loadBook` | `sentences(id)` full list; `sentencesWindowed` existed but only tests called it |
| m-15 | Trial resets on factory reset | `InstallUid` derives from `ANDROID_ID` |
| D-01 | Qwen3.5-0.8B unpinned | `SharedGgufModels.kt` catalog entry `"", null` ("publisher ships SafeTensors only") |
| M-08 residual | CI secret scan excludes `proxy/` | `.github/workflows/ci.yml:17` |
| m-01 | Prefetch burns proxy quota | `PREFETCH_DEPTH = 2` (documented trade-off) |

## Other unfinished work found

- **L-08:** the bubble sidecar producer/hit-test shipped, but
  `bubblesForPage()` had no production caller and `ComicViewport.bubblesByPage`
  was never passed by `MainActivity` — bubble zoom could not receive sidecar
  data on device.
- **WO-009 logo:** splash is image-free; `docs/splash/LOGO_DESIGN_SPEC.md` is
  spec-only, no drawable exists.
- **D-L02:** read-along bar (U7) and lock-screen chapter/sentence progress (U8)
  are not built.
- **Device legs unproven:** D-L01 (GGUF fd-load/grant-loss), D-L03 (full
  regression), T1/T2/T7, cold-start incl. splash, D5 theme visuals, TTS
  narration leg, m-11 long-book leg, C1 comic leg; 2 `@Ignore`d tests in
  `Wo005DeviceTest`.
- **Future-labelled code:** `NativeLlamaRuntime.nativeTokenize` /
  `nativeReplaceStaticPrefix` declared but unused; v1 heuristics in
  `EntityIndex` and `PanelDetector`; `SharedGgufMigration` is a recorded
  no-op (nothing to migrate).
- **Dead code:** `PcmAudioPlayer` was instantiated nowhere in production
  (only `computeRms` used by tests) after the 3-bus mixer superseded it.
- **Glenn decisions:** G-01–G-08 plus Lectern/Moon+/foliate-js calls and
  the Tesseract traineddata store decision.

## Zero-decision batch applied with this report

One scoped commit on top of `2a9a093`:

1. **m-11 windowed playback load** — `WindowedSentenceList` (≤128 sentences
   resident via `sentencesWindowed`), `WindowedCueList` (bounded LRU),
   `DurationIndex` (bounded LRU + position math), `sentenceCount` /
   `sentenceIndexAtOrAfterOrder` SQL. `StoryPlaybackService` no longer
   materializes the book; position math is O(1) on the player thread and
   windowed scans run on the IO scope. JVM test proves a 100k-sentence book
   holds ≤ capacity sentences and performs a handful of loads.
2. **L-08 bubble feed** — `ComicLayoutStore.bubblesForBook` (one query,
   grouped by page) wired through `MainActivity` into
   `ComicViewport.bubblesByPage`, refreshed after OCR prefetch. JVM test
   over real SQLite.
3. **m-03 local cast wiring** — `UserStateDatabase.castOverrides` /
   `setCastOverride` / `clearCastOverride`, `CastVoices.voiceFor` resolution
   point used by the playback cues (narrator fallback). The cast-picker UI
   stays gated on G-06. JVM tests.
4. **M-08 residual** — `proxy/` added to the CI secret-scan path.
5. **Dead code + doc nit** — `PcmAudioPlayer` deleted (`computeRms` moved to
   `Pcm16`); the contradictory WO-005 PR references in
   `docs/handbooks/README.md` reconciled to "PR #7 (`c601ef2`), hardened in
   PR #52 (`d5399cb`)".

**Post-batch gates:** pytest 19/19 · JVM 440/440 · `assembleDebug` OK ·
ELF/pck 0 failures · secret scan (`app/`, `godot_room/`, `proxy/`) clean.
