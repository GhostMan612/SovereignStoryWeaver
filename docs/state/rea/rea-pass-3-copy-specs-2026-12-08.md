# REA pass-3 — auto-distill specs (8 Dec 2026)

Companion to the pass-2 specs (`rea-pass-2-copy-specs-2026-12-08.md`).
Auto-copy + auto-distill run, Glenn's directive 8 Dec ~17:10 CST ("Auto-copy
auto-distill", delivered twice, run once).

## Outcome in one line

**Zero copyable code found in this run — 0 copy PRs opened.** All four new
candidates are proprietary (behavioral specs only); the Mihon/Komikku
refresh found no new copyable patterns. Everything below is a clean-room
behavioral spec a future step can build from. No decompiled source, no
pasted upstream code — behavioral description + class/package names +
file paths only.

## Base state (verified live)

- Main `10741b7` ("WO-008 zero-decision batch: windowed playback load
  (m-11), bubble feed (L-08), cast-voice wiring (m-03), proxy CI scan
  (M-08), dead PcmAudioPlayer, handbook nit") — landed after round 3
  closed at `2a9a093`. Round-3 laptop-only items closed by that batch:
  m-11 windowed playback load, L-08 bubble feed, m-03 cast-voice
  wiring, M-08 proxy CI scan. Specs below are written against this
  main; file mappings verified live against its `audio/`, `ui/`,
  `comic/`, and `data/` directory listings.
- Already on main (do not re-propose): Mihon A1–A4, D1–D6, jsoup (#60),
  Komikku auto-webtoon (#62), vertical navigator (#69), LAME
  registration (#70), C1 bubble-index sidecar (#71).
- Still do-not-touch (Glenn's call outstanding): foliate-js
  (WebView-path call), Lectern / Moon+ binaries, Tesseract traineddata
  store, Mihon WebGPU factory (MPL-2.0 transitive dep + no Compose
  viewer target), Komikku cover theme (no cover surface — do not copy
  dead code). Kindle jadx ~16% stays unproven; not re-run in this pass.

## Per-candidate verdicts

| # | Candidate | License verdict | Disposition |
|---|---|---|---|
| 1 | @Voice Aloud Reader (Hyperionics, `com.hyperionics.avar`) | PROPRIETARY — no open-source repo found (vendor guide + Play listing + third-party listings read live 8 Dec 2026) | Spec-only (§1) |
| 2 | Voice Dream Reader (Voice Dream LLC) | PROPRIETARY — no open-source repo found (vendor site + App Store read live 8 Dec 2026) | Spec-only (§2) |
| 3 | Panels (panels.app) | PROPRIETARY — closed source, Apple-only (vendor site + wares.gg read live 8 Dec 2026). Correction to the brief: there is NO Android version. | Spec-only (§3) |
| 4 | Audible (Amazon, `com.audible.application`) | PROPRIETARY — commercial Amazon service, no source repo (Play + App Store listings read live 8 Dec 2026) | Spec-only (§4) |
| 5 | Mihon refresh | Apache-2.0, LICENSE blob unchanged (`d9a10c0d…`) | 1 new commit, not applicable (§5) |
| 6 | Komikku refresh | Apache-2.0, LICENSE blob unchanged | 0 new commits (§5) |

Rank by relevance to StoryWeaver: @Voice #1 (Android TTS reader, same
system-TTS architecture as our narration core), Voice Dream #2
(best-in-class highlighting + per-book memory, but Apple-centred),
Panels #1 of its pair (closest direct analogue to our comic surface),
Audible #2 of its pair (reference design for narration playback/sync).
Neither voice candidate is a comic/manga reader — their value is purely
narration/read-along interaction design; bubble-aware narration (which
bubble is speaking, panel reading order) is StoryWeaver-original work
with no model in either app. Neither candidate uses GGUF speech — both
use OS TTS engines (+ paid/cloud voices) — which reinforces the WO-005
open question rather than answering it.

---

## §1. @Voice Aloud Reader — behavioral specs

Vendor feature guide (hyperionics.com/atVoice/AppFeatures.html) + Play
listing read live 8 Dec 2026. Free with ads; Premium licence $20
(secondary source, not vendor checkout — re-check before citing as a
live price).

### 1A. Multi-voice / dialogue casting — highest value

- Behavior: assign different voices to narrator vs characters so books
  "sound more like audiobooks." Dialog-detection wizard: user picks a
  sentence where dialog starts; the app analyses quote/dash style and
  sets up alternating voices automatically. Named voice groups (saved,
  reusable); per-role engine + voice + rate + pitch + volume
  (narrator, dialog voice 1, dialog voice 2, other aliases); built-in
  voice testing per role; rewind can swap dialog voices if the speaker
  assignment was guessed wrong; voice-change instructions hidden from
  visible text. Voice-scripted EPUBs: if an EPUB already contains
  embedded voice-cast files, @Voice loads those groups directly;
  advanced users can save edited casts back into the book's metadata.
  In-text voice annotations: embedded voice-change markers, pauses,
  silent spans. Translation and dialog voices do not run together.
- StoryWeaver touch (verified files exist on main `10741b7`):
  `audio/CastVoices.kt` (exists — cast-voice wiring landed in the
  m-03 batch; verify its shape before building on it) +
  `audio/UnifiedLocalNarrationEngine.kt` +
  `audio/AndroidLocalTtsNarrationEngine.kt` + a per-book voice-cast
  table in `user_state` (`data/UserStateDatabase.kt`) + a reader-UI
  voice-cast editor (`ui/ReaderScreen.kt` / `ui/SettingsSheet.kt`).
- Why it matters: StoryWeaver is EPUB/CBZ/PDF comic-manga — speech
  bubbles are inherently multi-speaker. This is the direct model for
  per-character narration casting.
- Blocker: needs a bubble/speaker-attribution source StoryWeaver does
  not yet have (bubble → character). **Glenn's call on scope** — is
  per-character casting in scope for manga bubbles?

### 1B. Read-along highlighting / sync

- Behavior: sentence highlighting (current spoken sentence); word
  highlighting "when the TTS engine supports word-level callbacks";
  centre the current sentence; auto-scroll follow mode so the spoken
  sentence stays in view; boldify/bionic-style emphasis (bold leading
  part of words); paged vs continuous scroll, 1- or 2-page layouts,
  page-curl effect, full-screen mode, auto-hide controls. PDF
  companion: jump from the current spoken sentence back to the
  original PDF page and matching area. OCR-aware PDF workflows for
  scanned/image-heavy PDFs.
- StoryWeaver touch: `audio/ReadAlongHighlighter.kt` +
  `audio/SentenceChunker.kt` + `ui/ReaderScreen.kt` +
  `ui/ComicViewport.kt` + `data/UserStateDatabase.kt` (position store).
- Design rule to carry: word highlighting is explicitly
  engine-callback-dependent — Android TTS `onRangeStart` availability
  varies by engine. Design for sentence-level fallback when word
  callbacks are absent.

### 1C. Voice handling

- Behavior: works with installed engines (Google TTS, Samsung TTS,
  RHVoice, Acapela, others); pick a specific voice per engine; default
  language fixed or auto-detected; prompt when a required voice is
  missing; local + cloud voices where the engine provides them. Precise
  rate control (very slow/fast + min/max range), custom rate step size,
  pitch independent of speed, in-app speech volume separate from device
  audio. BYO API key for premium AI cloud voices (Google Cloud,
  Microsoft, Amazon) — pay only for what is used; no subscription for
  voices. Custom pronunciation rules (names, abbreviations, technical
  terms), "see the final spoken text" after replacements,
  Roman-numeral conversion, sync rules across devices via Dropbox.
- StoryWeaver touch: `audio/AndroidLocalTtsNarrationEngine.kt` +
  `audio/VoiceStore.kt` + `data/ReaderSettingsStore.kt`.
- Tension to record: this is a system-TTS + BYO-cloud model, not GGUF
  speech. A bundled cloud key would violate the zero-key APK invariant;
  a BYO key would not, in principle. **Glenn's call** — allow
  user-supplied cloud voice keys, or stay fully offline?

### 1D. Playback controls / comfort

- Behavior: sleep timer 1 min–5 hours, remembers last setting, restart
  by shaking the phone; repeat each sentence N× (memorisation/language
  study); extra pauses after sentences/paragraphs/between articles;
  article transitions (gong or spoken announcement); pause/duck on
  notifications/calls; pause when screen turns on; headset
  connect/disconnect start/stop; wired/Bluetooth media buttons for
  play/pause/back/next, reassignable (incl. bookmark-from-headset);
  shake-to-play/pause with auto-disable on excess shaking; background
  music compatibility / audio-stream selection; special Bluetooth fade
  workaround (very low background sound to avoid fade-in/out between
  sentences). Background reading with screen off / in other apps;
  auto-start on load/share; auto-advance through queue; floating button
  + notification/lock-screen controls; Android Auto plugin support.
- StoryWeaver touch: `audio/StoryPlaybackService.kt` +
  `audio/ThreeBusAudioMixer.kt` + `audio/PlaybackCoordinator.kt`.
- Notes: sleep-timer + shake-restart + headset-bookmark are cheap,
  high-delight narration features; the Bluetooth fade workaround is a
  real-world Android quirk worth speccing.

### 1E. Position sync / library

- Behavior: track progress per item; reading position sync across
  devices (Dropbox sync of positions, bookmarks, lists, pronunciation
  rules); transfer text + progress + bookmarks together to another
  device; bookmarks (text + notes, colour-coded, search/sort,
  import/export `.bmk`, recover/correct shifted bookmarks after file
  change); multiple reading lists, per-list auto-advance/delay, convert
  list to EPUB; recent-items history with source labels + retention
  control.
- StoryWeaver touch: `data/UserStateDatabase.kt` +
  `data/Bookmarks.kt` + `ui/LibraryScreen.kt`.
- Note: @Voice's sync is Dropbox-based; StoryWeaver is SAF-only with
  two local SQLite DBs and no cloud sync. Position sync is a spec-only
  idea — do not assume a sync backend exists. **Glenn's call** on
  backend/privacy.
- AI assistant handoff: send current text to ChatGPT/Claude/Gemini/
  Copilot/Perplexity/Lumo with a saved prompt; large-text trim from
  start/end; DRM-aware limits — blocks AI export if the licence would
  be violated. Closest analog to StoryWeaver's spoiler-safe voice Q&A —
  but @Voice sends full text to a third-party AI. StoryWeaver's FTS5
  spoiler gate must sit BEFORE any such handoff; the DRM-aware blocking
  pattern (refuse export when gated) is the behaviour to copy, not the
  export itself.

### 1F. Formats (verified)

PDF, EPUB, AZW3, FB2, Word, HTML, plain text, AVAR saved articles,
Readium LCP-protected ebooks, Bookshare. Built-in reader strips
ads/clutter; desktop `@Voice Connector` extension (Chrome/Edge/Brave/
Firefox) sends pages to phone.

---

## §2. Voice Dream Reader — behavioral specs

Vendor site (voicedream.com/features) + App Store listing (id
`496177674`, 2021 Apple Design Award winner) read live 8 Dec 2026.
**Untested:** whether the Android app is still sold/maintained — older
sources list an Android app (Play id `voicedream.reader`, $4.99 in
2017); the vendor site as read lists Apple only (iPhone/iPad/Mac).
Needs a live Play check by the parent/browser agent if Android parity
matters.

### 2A. Synchronized highlighting — the reference implementation

- Behavior: "Seeing the words smoothly synchronized with speech
  improves comprehension and knowledge retention." Synchronized word
  AND line highlighting, with option to disable either; auto-scrolling;
  full-screen distraction-free mode; Focused Reading Mode (reduced text
  area + auto-scrolling).
- StoryWeaver touch: `audio/ReadAlongHighlighter.kt` +
  `ui/ReaderScreen.kt` + narration cursor state
  (`audio/PlaybackCoordinator.kt`).
- Why it matters: this is the read-along bar to beat. The highlighting
  model itself (word cursor + line cursor + auto-scroll + focused mode)
  is platform-agnostic and directly portable as a spec.

### 2B. Per-book narration memory — the most copyable interaction pattern

- Behavior: remembers where you stopped in EACH book/article;
  remembers the voice and speech rate used for EACH book/article; save
  speech rate per article/book; configurable default rate/pitch/volume
  PER VOICE; save last visual location IN ADDITION TO the speech cursor
  (two cursors, not one). Shows elapsed + remaining time per item.
- StoryWeaver touch: `data/UserStateDatabase.kt` — per-book narration
  prefs + dual-cursor position rows.
- Why it matters: two-cursor state (speech cursor vs visual cursor) +
  per-book voice/rate is a precise, small spec adoptable without any
  voice-engine work. **Schema decision — recommend yes, Glenn's call.**

### 2C. Sentence-boundary navigation

- Behavior: rewind/fast-forward by sentence, paragraph, page, chapter,
  highlights, bookmarks, 15/30/60 seconds; full-sentence rewind ("when
  you rewind 30 seconds, the app will start reading from the beginning
  of a full sentence if it's close enough"); rewind/fast-forward through
  bookmarks and highlights; previous/next book/article; playlist for
  back-to-back listening. Change voice and speed on the fly (50–500 wpm
  per archived list; 50–700 wpm per LOC summary — range differs by
  source/era, untested which is current); change voice on the fly;
  remote-control (Bluetooth headset) buttons assignable to specific
  rewind/forward functions. Sleep timer; repeats; word-by-word and
  sentence-by-sentence reading modes; Pac-Man speed-reading mode;
  finger-reading mode (run finger under each word). Continues reading
  when you exit the app or lock the screen.
- StoryWeaver touch: `audio/StoryPlaybackService.kt` +
  `audio/PlaybackCoordinator.kt` + playback-controls UI
  (`ui/ReaderScreen.kt`).
- Why it matters: sentence-snapping rewind is a small, high-quality
  detail (never resume mid-sentence); navigation-unit configurability
  (sentence/paragraph/page/chapter/time) is a clean settings model.

### 2D. Pronunciation + text hygiene

- Behavior: personal pronunciation dictionary — change how a word is
  pronounced OR skip any text; skip margin text and citations; skip
  text in PDF header/footer.
- StoryWeaver touch: narration text-preparation pipeline
  (`audio/SentenceChunker.kt` + `audio/UnifiedLocalNarrationEngine.kt`)
  + a pronunciation table in `user_state` / `book_content`.
- Why it matters: "skip this text" + header/footer/citation skipping
  maps directly onto comics (skip sound-effect text? skip credits
  page?) and onto StoryWeaver's spoiler gate (skip gated spans).

### 2E. Voices (mostly negative — do not adopt the model)

- Behavior: 36 built-in iOS voices in 27 languages free; 200+ premium
  voices in 30 languages from Acapela/NeoSpeech/Ivona via in-app
  purchase; all voices work offline, play in background even with
  screen locked.
- Why it matters: this is an iOS-voice + paid-Acapela model. Nothing
  here is portable to Android except the principle "bundle one good
  offline voice, sell more." Acapela voices are commercial/licensed —
  do not assume they can be bundled.

### 2F. Other (verified)

EPUB (DRM-free only), PDF, DAISY text/audio, Word/PowerPoint/RTF/plain
text, web articles; Bookshare native access; Dropbox/Google Drive/
iCloud/Pocket/Instapaper/Evernote; library sync via iCloud (folders,
positions, bookmarks, annotations); bookmarking, text highlighting +
annotation, highlights/notes export; full-text search; built-in
dictionary; OCR scan of printed pages on-device; AI summary / "Ask
about a document" (current vendor page — overlaps StoryWeaver's
spoiler-safe voice Q&A; same spoiler-gate caution as §1E, on-device vs
cloud is Glenn's call); Apple Watch companion plays reading list
offline.

---

## §3. Panels — behavioral specs

panels.app + App Store listing (v3.13.11, 11 Nov 2026) + wares.gg read
live 8 Dec 2026. Proprietary, Apple-only (iPad/iPhone/Mac), free app
with Premium subscription/one-time purchase. No source repo exists;
unrelated same-name projects (ashmod/panels, ernestdefoe/panels,
raidel7/panelshelf) are not panels.app.

### 3A. Panels View (guided panel-by-panel) — direct validation of WO-007

- Behavior: focuses on one panel at a time, immersive; was an
  experimental feature, "graduates from experiment" in Panels 4 (blog,
  27 Oct 2026). Reading presets include horizontal, vertical, or
  panel-by-panel guided view, user-creatable.
- Spec to build: a guided mode that steps panel → panel in reading
  order (RTL for manga), with manual zoom/pan override at any time.
- StoryWeaver touch: `ui/ComicViewport.kt` + `ui/ReaderScreen.kt` +
  `data/StripPlan.kt` + `comic/PanelSegmenter.kt` + `data/BubbleIndex.kt`
  (v1 sidecar, PR #71) + the L-08 bubble feed (landed in main
  `10741b7`). This is the UX that panel segmentation exists to serve.

### 3B. Reading presets

- Behavior: named, savable presets (scroll direction, page animations,
  etc.); user can create their own.
- Spec: save a named bundle of mode + direction + animation + fit.
- StoryWeaver touch: `data/ReadingMode.kt` +
  `data/ReaderSettingsStore.kt` (+ `ui/SettingsSheet.kt`). Small UX
  layer on top of existing mode storage — low effort, high feel.

### 3C. Live Text + subject detection

- Behavior: select any text on a page to copy/translate; create
  stickers from favourite characters.
- StoryWeaver touch: `data/BubbleIndex.kt` + `ui/XRayPanel.kt`.
- Why it matters: OCR text on comic pages is a shipped, user-facing
  feature elsewhere, not just an index. Translation of selected bubble
  text is a natural v2 for the bubble index.

### 3D. Library organisation

- Behavior: custom folder colours, logos, cover images; themes
  (Light/Dark + others); handles thousands of comics; rebuilt library
  indexer in v3.11 (Mar 2026) for speed/reliability.
- Spec: library indexer should be incremental and survive thousands of
  books; per-collection colour/cover is cheap polish.
- StoryWeaver touch: `ui/LibraryScreen.kt` +
  `ui/LibraryFilters.kt`. The gap is scale (indexer performance) and
  customisation (folder colour/cover).

### 3E. OPDS 1.x client — the one standards-based opening

- Behavior: stream, search and download from any OPDS 1.x server
  (Komga, Kavita, Codex, Ubooquity); stream-or-download per series;
  reading progress syncs across devices when the library is
  cloud-backed.
- Spec: implement an OPDS *client* (browse + stream + download) from
  the public OPDS spec — no Panels IP involved. Fits SAF-only storage
  (downloads land in the SAF tree) and the two-DB model (progress lives
  in `user_state`).
- StoryWeaver touch: new `data/OpdsClient.kt` +
  `data/SafBookImporters.kt`; progress key already exists in
  `data/UserStateDatabase.kt`.
- **Untested:** whether any OPDS server's catalogue shape conflicts
  with SAF-only import; needs a spike against Komga/Kavita.
  **Glenn's call:** build or not — it adds a network client to a
  deliberately offline/SAF-only app.

### 3F. Page filters

- Behavior: Reduce Noise, Increase Sharpness, Reduce Moiré, Crop
  Borders (Premium).
- StoryWeaver touch: `data/ImageDownsampling.kt` + `ui/ComicFit.kt`.
- Why it matters: scan-quality reality for CBZ/PDF — moiré +
  border-crop are real reader pains. Cheap to spec; needs a Moto G
  perf gate.

### 3G. Smaller items

- Privacy lock + Incognito (lock any comic/folder with password/Face
  ID; Incognito hides reading sessions) — spoiler-gate adjacent, but a
  per-book lock is a privacy feature, not a spoiler feature. Low
  priority; note only.
- One-finger zoom (single-finger gesture to zoom/pan a page) —
  `ui/ComicViewport.kt` + `ui/TapZoneMap.kt`. Small UX spec.
- RTL manga reading, first-class — confirm RTL is a first-class toggle
  in `data/ReadingMode.kt`, not an afterthought.
- Cross-device sync + iCloud/Dropbox/OneDrive import — the import half
  is already free (Dropbox/OneDrive work as SAF document providers
  through the SAF picker, no code needed); the sync half conflicts
  with the offline invariant and is **Glenn's call**, not a build item.

---

## §4. Audible — behavioral specs

Amazon help + Play listing (`com.audible.application`, updated
10 Nov 2026) + App Store listing (v4.82) + audiobookaddicts.com Nov
2026 guide, read live 8 Dec 2026. Proprietary Amazon service; no
source repo.

### 4A. Whispersync for Voice / Read & Listen + Page Sync — the single most important pattern

- Behavior: position syncs between the audiobook and the matching
  Kindle eBook; switch devices/modes without losing your place.
  Product pages flag "Whispersync for Voice-ready." Page Sync: "Jump
  to any page in the text and your audio will follow automatically."
- Spec: ONE canonical position (book + chapter + sentence/word offset)
  stored in `user_state`, with both the reader and the narrator
  reading/writing it, so pausing narration and opening the text lands
  on the same sentence and vice versa. From the text side: tapping a
  page/sentence seeks narration.
- StoryWeaver touch: `audio/PlaybackCoordinator.kt` +
  `audio/ListenModeSession.kt` + `data/UserStateDatabase.kt` +
  `audio/ReadAlongHighlighter.kt` + `ui/ReaderScreen.kt`.
- Why it matters: StoryWeaver's narration (Android TTS / GGUF) and its
  EPUB text are two views of one position. This is the spec that makes
  them one product instead of two features.

### 4B. Immersion Reading — word-level highlight

- Behavior: Kindle text shown while the narrator reads, with the
  current word/phrase highlighted in real time. "Better focus, better
  retention." Synchronised highlighting while audio plays; can be
  turned off.
- Spec: highlight at word/phrase granularity (not whole-sentence),
  toggleable. Must survive the narration-vs-TTS split — Immersion
  needs word timings, which plain TTS `onRangeStart` gives but a
  GGUF→TTS pipeline must preserve. (Sharpens the WO-005 blocker; does
  not resolve it.)
- StoryWeaver touch: `audio/ReadAlongHighlighter.kt` (exists) +
  `audio/SentenceChunker.kt` — Immersion Reading is the product name
  for exactly that.

### 4C. End-of-chapter sleep timer with fade — high-value, cheap

- Behavior: timer icon → preset time, custom length, or end of chapter;
  audio fades out (not a hard cut); if still awake, shake the phone
  while fading to add the same time again (toggleable in Settings →
  Player). Alexa: "stop reading in 20 minutes."
- Spec: the distinctive option is "end of chapter" — a timer that stops
  at a narrative boundary, not a clock boundary. Fade the narration bus
  (keep/duck the ambience bus) via the 3-bus mixer.
- StoryWeaver touch: `audio/StoryPlaybackService.kt` +
  `data/ChapterRecognition.kt` + `audio/ThreeBusAudioMixer.kt`.
  Shake-to-extend is optional polish.
- **Glenn's call:** for comics, the natural boundary is end-of-page or
  end-of-issue, not chapter — what are the timer's boundary options for
  CBZ/PDF?

### 4D. Narration speed 0.5x–3.5x, per-title memory

- Behavior: speed set in player, remembered per title.
- Spec: the TTS engine already supports rate; the per-book remembered
  speed is the spec detail.
- StoryWeaver touch: `audio/AndroidLocalTtsNarrationEngine.kt` +
  `data/ReaderSettingsStore.kt`. Trivial.

### 4E. Bookmarks + Clips

- Behavior: bookmark at any point; "+Clip" saves the last 30 s,
  trimmable to 5–44 s with draggable handles, note attachable; every
  clip also adds a bookmark; all under "Clips & Notes."
- Spec: StoryWeaver's gap is AUDIO bookmarks (position = chapter +
  offset, not just page) and the clip concept. For TTS narration, a
  "clip" is a text span + voice note: bookmark stores canonical
  position + optional user note; clips are a v2.
- StoryWeaver touch: `data/Bookmarks.kt` +
  `data/UserStateDatabase.kt`.

### 4F. Chapter navigation + Listen Mode UI

- Chapter navigation: chapter list / jump in player. Spec: expose
  `data/ChapterRecognition.kt` as a chapter-jump sheet in the
  narration player, not just in the reader. Touch:
  `ui/ReaderScreen.kt` + `audio/ListenModeSession.kt`.
- Car Mode / hands-free / lock-screen / Wear OS: simplified
  large-target player for driving; hands-free via CarPlay, Alexa, Wear
  OS, Bluetooth; lock-screen controls. Spec: a minimal Listen Mode UI
  (play/pause, ±30 s, sleep timer) usable without looking, plus Android
  lock-screen / media-session controls via `StoryPlaybackService.kt`
  (MediaSession). **Untested:** whether the Godot room + MediaSession
  coexist cleanly; needs a device check.
- Library organisation (collections/playlists; "continue listening"
  shelf): `ui/LibraryScreen.kt`. Kids Profile / sharing: out of scope
  (conflicts with spoiler-gate + local-only design). Maven (AI title
  recommendations): note only — StoryWeaver already has spoiler-safe
  voice Q&A; title recommendation is a different surface.
- Offline downloads: no work — StoryWeaver is offline-first by design
  (SAF books on device; GGUF models in Documents/.Sovereign_GGUFs).
  The inverse lesson: Audible's downloads are DRM-bound; ours are the
  user's own files, so "offline" is the default, not a feature.

---

## §5. Mihon + Komikku refresh (since pass 2, 7 Dec 2026)

Verified live via GitHub API, 8 Dec 2026 ~17:1x CST.

| Repo | Pass-2 head | Head now | New commits | New copyable patterns |
|---|---|---|---|---|
| Mihon (`mihonapp/mihon`) | `db0da61` (7 Dec) | `0ea2a8a` (8 Dec) | 1 | 0 |
| Komikku (`komikku-app/komikku`) | `a4e8a62` (7 Dec) | `a4e8a62` (7 Dec) | 0 | 0 |

- Mihon LICENSE at `0ea2a8a` still reads Apache License 2.0 (blob SHA
  `d9a10c0d…`, identical to pass 2). Komikku LICENSE at `a4e8a628`
  still Apache-2.0 (same blob).
- The one new Mihon commit (`0ea2a8a`, "Match enhanced trackers to
  their sources by source ID instead of class name (#4419)") touches
  `CHANGELOG.md`, `SettingsTrackingScreen.kt`, `EnhancedTracker.kt`,
  `Kavita.kt`, `Komga.kt`, `Suwayomi.kt`: enhanced-tracker/source
  matching moves from a source's fully-qualified class name to its
  stable numeric source ID. **Not applicable to StoryWeaver** — no
  tracker integrations, no online sources, no extension/source registry
  (local EPUB/CBZ/PDF reader, SAF-only). Adopting it would mean
  inventing a tracker system StoryWeaver does not have. Note (assumed):
  if online-source/tracker support is ever added, ID-based matching is
  the correct pattern — but that is a new feature decision, not a copy.
- WebGPU factory and Komikku cover theme were NOT re-proposed (still
  spec-only / blocked per pass-2 specs).

---

## Ranked build order (distilled specs, highest value first)

1. **Canonical text↔narration position + Page Sync** (§4A) — one
   position in `user_state`; reader and narrator share it.
2. **Word/phrase Immersion highlighting** (§4B + §2A) — word cursor +
   line cursor, toggleable, sentence fallback; preserve timings across
   the GGUF→TTS split.
3. **Dialogue / multi-voice casting** (§1A) — narrator vs character
   voices, dialog-detection wizard, per-role settings; builds on the
   `CastVoices.kt` + m-03 wiring landed in main `10741b7`. Needs
   speaker attribution — Glenn's call on scope.
4. **Panels View guided panel stepping** (§3A) — panel→panel in reading
   order, RTL for manga, manual override; builds on WO-007 + PR #71
   sidecar + L-08 bubble feed.
5. **End-of-chapter sleep timer with mixer fade** (§4C + §1D) — narrative
   boundary, not clock boundary; fade, don't cut. Comic boundary
   (page/issue) is Glenn's call.
6. **Per-book narration memory + dual cursors** (§2B) — per-book voice +
   rate, speech cursor vs visual cursor, elapsed/remaining. Schema
   decision — recommend yes.
7. **Sentence-snapping rewind + navigation units** (§2C) — never resume
   mid-sentence; nav units sentence/paragraph/page/chapter/time.
8. **Audio bookmarks + clips** (§4E) — audio bookmark = chapter +
   offset + note; clips v2.
9. **OPDS 1.x client from the open spec** (§3E) — browse + stream +
   download into SAF tree; needs a Komga/Kavita spike; Glenn's call
   (network client in an offline app).
10. **Reading presets** (§3B) — named bundles of mode + direction +
    animation + fit.
11. **Page filters** (§3F) — denoise/sharpen/moiré/border-crop; Moto G
    perf gate.
12. **Pronunciation dictionary + skip-text** (§2D + §1C) — per-word
    pronunciation, skip margin/header/footer/citations; maps to
    spoiler-gate skip spans.
13. **Per-title speed memory** (§4D) + rate/pitch independence (§1C).
14. **Chapter-jump sheet in the narration player** (§4F).
15. **Simplified Listen Mode UI + lock-screen / MediaSession** (§4F) —
    minimal eyes-free player; Godot room + MediaSession coexistence
    untested, device check needed.
16. **Library collections + continue-listening shelf + incremental
    indexer** (§3D + §4F).
17. **One-finger zoom + first-class RTL toggle** (§3G).
18. **BYO cloud voice keys** (§1C) — Glenn's call (product/privacy;
    zero-key permits BYO in principle).
19. **AI handoff with DRM-aware blocking** (§1E) — spoiler gate BEFORE
    any handoff; Glenn's call (on-device vs cloud).

## Needs Glenn's call (collected)

1. Dialogue casting scope — per-character voices for manga bubbles?
   (Needs speaker attribution first.)
2. BYO cloud voice keys — allow user-supplied Google/Microsoft/Amazon
   keys, or stay fully offline?
3. Narration-vs-TTS split (WO-005) — @Voice's system-TTS-default
   model, or hold out for on-device GGUF speech? Decides the narration
   architecture; Immersion timings depend on it.
4. OPDS client — build or not? (Network client in a deliberately
   offline/SAF-only app.)
5. Cross-device sync — explicitly out of scope? (Both Panels and
   Audible sync; our invariants point to no cloud sync — confirm so no
   one specs it later.)
6. Sleep-timer boundary for comics — end-of-page / end-of-issue?
7. Per-book voice/rate + dual cursors — adopt as `user_state` schema?
   (Recommend yes.)
8. TTS-output recording (MP3/OGG/WAV, @Voice feature) — likely out of
   scope / licensing-sensitive; do not assume.
9. Voice Dream Android parity — is the Android app still sold? Needs a
   live Play check (parent/browser agent) if it matters.
10. "Ask about a document" AI summary (Voice Dream) — overlaps
    spoiler-safe voice Q&A; on-device vs cloud is Glenn's call.

## Claim labels

- Licenses, head SHAs, commit counts, feature descriptions: **verified**
  (live vendor/store/GitHub reads, 8 Dec 2026, by the three research
  workers; Mihon/Komikku heads re-verified in §5).
- StoryWeaver file mappings: **verified** against live main `10741b7`
  directory listings (`audio/`, `ui/`, `comic/`, `data/`).
- Effort judgements ("cheap", "trivial", "low effort"): **assumed** —
  no build attempted in this research-only run.
- **Untested:** OPDS server catalogue shape vs SAF-only import (needs a
  Komga/Kavita spike); Godot room + MediaSession coexistence (device
  check); Voice Dream Android currency (live Play check); @Voice $20
  Premium price as live (secondary source); Voice Dream wpm range
  currency (50–500 vs 50–700 by source/era).
- No decompilation performed in this run. No APKs downloaded or
  examined. No repo changes, no PRs — 0 copy PRs (zero copyable code
  found).
