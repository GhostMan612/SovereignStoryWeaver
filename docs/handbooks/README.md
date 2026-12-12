# SovereignStoryWeaver Handbooks

Masterbook placements from Glenn's Google Drive folder `coding cheat sheets`.
Each set is placed as one complete masterbook PDF plus an index section below,
verified against live code at the base named in the section. Nothing here is
authored — the books are the reference source; the Fit / Corrections /
Decisions notes are repo-specific and verified in code.

Placement order follows the StoryWeaver gap audit of 6 Dec 2026 (base
`cc125a8`): the five blueprint sets first, then the packs the live code
already depends on. One draft PR per set, sequential merges — every placement
touches this index.

Note on CI (corrected 8 Dec 2026, WO-008 merged): the live `.github/workflows/ci.yml`
`gates` job runs the Zero-Key APK Secret Scan grep, the Proxy Test Suite
(`pytest proxy/tests/ -q`), `gradlew testDebugUnitTest assembleDebug` (JDK 21,
Android SDK platform 35, NDK 27.2.12479018), the 16 KB ELF Alignment + Godot
Pack Gate (`scripts/check_elf_alignment.py` on the debug APK), a Zero Dead
Assets check, and SQLite-schema + JSON-manifest validation. Placement PRs are
verified against that workflow. Device (ADB) gates still run manually.

## Ebook Reader Engines & Comic-Manga Panel-OCR Pipelines (10-Pack)

- **File:** `docs/handbooks/ebook_reader_engines_comic_manga_panel_ocr_complete_masterbook.pdf` — 401,702 bytes, 11 pages, SHA-256 `78b4f91b671466e4…` (full: `78b4f91b671466e493faa9897484ce040127cdacda26f611e36d1c0314ea37d7`)
- **Source:** Google Drive folder `coding cheat sheets`, file id `1rZnLLclxkOFkPML4NF-lfCx_h3ij8Bw2` (downloaded 6 Dec 2026, byte count verified exact)
- **Rank:** #1 in the StoryWeaver gap audit — the core reader surface; WO-003 was built from this book before any copy was placed.

### Pack map

- Pack 1: Canonical Book & Comic Ingestion Pipeline — the WO-003 import path.
- Pack 2: EPUB 2/3 OCF Container, OPF & Spine Parsing — the EPUB parser.
- Pack 3: Deterministic Sentence Segmentation & CFI Anchors — sentence_id / global_order anchors.
- Pack 4: Minimal Distraction-Free Compose Reader UI — the reader surface.
- Pack 5: CBZ, CBR & PDF Comic Streaming & Bitmap Pool — the comic viewport cache.
- Pack 6: Comic Panel Segmentation & Guided Panel View — shipped in WO-007 (`comic/PanelSegmenter.kt`, `data/PanelDetector.kt`, `ui/XRayPanel.kt`).
- Pack 7: Speech Bubble Detection, OCR & Bubble Ordering — shipped in WO-007 (`comic/ComicOcrPipeline.kt`, `data/BubbleIndex.kt`).
- Pack 8: Vision Scene Tagging for Silent Comic Panels — next import work, not shipped.
- Pack 9: Two-Database Split: Immutable Book vs User State — the shipped schema split.
- Pack 10: Parser, Panel-OCR & Golden Fixture QA Suite — next import work, not shipped.

### Fit (verified against live main `cc125a8`)

- Pack 1: `BookImporter.importFromUri` returns a SHA-256 bookId — `app/src/main/kotlin/com/sovereign/storyweaver/domain/Contracts.kt:31–33`; SAF import streams to a temp file and comic pages land in `filesDir/books/<bookId>/pNNNN.<ext>` — `data/SafBookImporters.kt:14–21`.
- Pack 2: pure EPUB2/3 parser, container.xml → OPF spine → XHTML, no Android deps — `data/EpubParser.kt:7–14`.
- Pack 5: CBZ pages in natural reading order — `data/CbzParser.kt:12–18`; bounded 24 MB sampled-bitmap LRU — `ui/ComicViewport.kt:46`; power-of-two `inSampleSize` from a bounds-only first pass — `data/ImageDownsampling.kt:9–10`, used at `ui/ComicViewport.kt:189`.
- Pack 9: two-database split is shipped — `schema/book_content_v1.sql` (immutable books/chapters/sentences) vs `schema/user_state_v1.sql` (progress/bookmarks/notes/cast); format set `EPUB/PDF_TEXT/PDF_COMIC/CBZ/CBR/TXT` — `schema/book_content_v1.sql:10`.
- Packs 6–8 hook: `sentences` already carries `speaker_key`, `page_idx`, and `bbox_norm_json` for comic speech bubbles — `schema/book_content_v1.sql:29–39`; `CanonicalSentence.bboxNormJson` — `domain/Models.kt:23`.

### Corrections

- The book's architecture invariant ("Every imported EPUB, PDF, CBZ, or CBR compiles once into an immutable `book_content.db`") presumes PDF and CBR import. That is not built: code search for `PdfParser` / `CbrParser` / `PdfBox` returns 0 hits on main. Only the schema format CHECK (`schema/book_content_v1.sql:10`) and `BookFormat` (`domain/Models.kt:3`) accept PDF/CBR. WO-003 covers EPUB/CBZ/TXT only. Packs 8 (vision scene tagging — no scene-tag code on main) and 10 (panel-OCR QA suite) are next import work, not a description of shipped code. Packs 6–7 shipped in WO-007; see the Pack map above.

### Decisions for Glenn

- None for placement. (PDF/CBR import and panel OCR scope is a future work-order call, not a placement decision.)

---

## Adaptive Soundscapes, Generative SFX & Godot 4 Virtual Room Sync (10-Pack)

- **File:** `docs/handbooks/adaptive_soundscapes_generative_sfx_godot4_room_complete_masterbook.pdf` — 405,511 bytes, 11 pages, SHA-256 `c531fab887eb7266…` (full: `c531fab887eb72666ef57497b279cdbbe47450fa0a288b32d5acd645bbf6ff84`)
- **Source:** Google Drive folder `coding cheat sheets`, file id `1HSetJC7hdxHFuWfVz5MbeTxSJJPl3LRT` (downloaded 6 Dec 2026, byte count verified exact)
- **Rank:** #2 in the StoryWeaver gap audit — the next work order's material (mixer, Godot bridge, asset manifest, thermal QA).

### Pack map

- Pack 1: 3-Bus Dynamic Mixer & Sidechain Ducking — shipped in WO-004 (`audio/ThreeBusAudioMixer.kt`, `audio/ThreeBusMixerCore.kt`, `audio/StoryPlaybackService.kt` as `MediaSessionService`).
- Pack 2: LLM Director Pass & Scene Timeline Schema — implemented as a rule-based offline director in WO-004 (`audio/RuleBasedMoodDirector.kt`); the LLM pass itself is still unbuilt.
- Pack 3: Hybrid Soundbank + Generative SFX API Cache — future; no SFX fetching in code.
- Pack 4: Seamless Loops, Equal-Power Crossfades & Transitions — future mixer work.
- Pack 5: LUFS Loudness Normalization & Hearing Safety — targets already in the asset manifest.
- Pack 6: Embedding Godot 4 inside Native Kotlin Android — shipped (WO-002).
- Pack 7: Virtual Reading Room: Mood, Lighting & Weather Sync — bridge + presets shipped.
- Pack 8: Interactive Room Companion & Voice Feedback State — RMS throttle shipped.
- Pack 9: Asset Manifest Contract & Procedural Fallbacks — manifest shipped, assets pending.
- Pack 10: Thermal, Battery & Audio-Visual QA Gates — thermal policy shipped.

### Fit (verified against live main `cc125a8`)

- Pack 1: three-bus shape is the contract — `AudioMixerEngine.setBusGains(voice, ambience, sfx)` — `app/src/main/kotlin/com/sovereign/storyweaver/domain/Contracts.kt:22–29`. Implemented in WO-004 (`audio/ThreeBusAudioMixer.kt`, `audio/ThreeBusMixerCore.kt`); see Corrections for the still-unbuilt native half.
- Pack 2: `DirectorEngine.directWindow` — `domain/Contracts.kt:18–20`, implemented by `audio/RuleBasedMoodDirector.kt` (WO-004 §1.3: keyword-scans a look-ahead window, emits a validated `DirectorCue`, caches cue JSON in `director_cues_cache`); `DirectorCue` carries `ambienceTag`, `roomPreset`, `sfxCues` — `domain/Models.kt:51–57`. Rule-based, not LLM — the LLM director pass is still unbuilt.
- Pack 6: Godot bridge via lazy plugin provider — `godot/GodotVirtualRoomBridge.kt:17–21`; Godot pinned `4.7.2.stable` — `app/build.gradle.kts:78`; room capped at 30 FPS, GL Compatibility — `godot_room/project.godot:13`.
- Pack 7: `VirtualRoomBridge.applyRoomPreset` — `domain/Contracts.kt:47–54`; `RoomPreset` (`presetKey`, `lightHex`, `energy`, `weather`) — `domain/Models.kt:37–42`.
- Pack 8: 20 Hz / 50 ms RMS throttle so the JNI signal never floods the render thread — `godot/VoiceRmsThrottle.kt:4–8`, wired in `godot/GodotVirtualRoomBridge.kt:21`.
- Pack 9: ambience beds at −28/−30 LUFS with named procedural fallbacks (`procedural_pink_crackle`, `procedural_rain_bed`) — `manifests/assets_manifest.json:6–11`; every `sha256` is still `PENDING_PHASE1_ASSET` (no real `.ogg` files yet).
- Pack 10: at thermal MODERATE or higher, cap Godot to 15 FPS and disable weather particles; otherwise 30 FPS — `godot/ThermalPolicy.kt:6–7`, caps at `:13–14`.
- `FOREGROUND_SERVICE_MEDIA_PLAYBACK` is declared in `app/src/main/AndroidManifest.xml`, but no service class exists in code.

### Corrections

- The book's invariant describes the production Oboe/C++ 3-bus mixer with envelope ducking. At `cc125a8` that mixer did not exist; WO-004 has since shipped the Kotlin 3-bus mixer (`audio/ThreeBusAudioMixer.kt`, `audio/ThreeBusMixerCore.kt`) behind a `MediaSessionService` (`audio/StoryPlaybackService.kt`, `androidx.media3:media3-session:1.4.1` in `app/build.gradle.kts`). The Oboe/C++ native mixer itself is still unbuilt — do not read Packs 1, 4, or 6 as describing native audio.
- CI now runs the JVM tests and builds the debug APK (WO-008; see the header note), so Pack 10 QA-gate wording that presumes CI enforcement applies to the JVM/APK gates — device gates are still manual.

### Decisions for Glenn

- **WO-004 numbering collision — RESOLVED:** WO-004 is the 3-bus mixer / `MediaSessionService` (shipped), WO-005 is the GGUF / on-device-narration work (shipped, PR #52). Both work orders are on main; no renumbering remains. No other decision needed for placement.

---

## Expressive Neural TTS, Realtime Voice & Barge-In (10-Pack)

- **File:** `docs/handbooks/expressive_neural_tts_realtime_voice_barge_in_complete_masterbook.pdf` — 399,856 bytes, 11 pages, SHA-256 `51225b30b36c155e…` (full: `51225b30b36c155e520e4ecf36b69829905dd4844472d48728470bc1b263308b`)
- **Source:** Google Drive folder `coding cheat sheets`, file id `1rV59QIjvIW2Mas6EBbF7TcQIDpq2twVE` (downloaded 6 Dec 2026, byte count verified exact)
- **Rank:** #3 in the StoryWeaver gap audit — Pack 1 is the exact narration interface in code; Packs 6 and 8 are the narration build's critical path.

### Pack map

- Pack 1: NarrationEngine Interface & Provider Abstraction — the exact interface in `domain/Contracts.kt`.
- Pack 2: Prosody, Natural Cadence & Emotion Tagging — `DeliveryStyle` / `styleHint` already in the schema.
- Pack 3: Look-Ahead Pre-Fetch & Gapless Sentence Queue — future; no queue or provider impl in code.
- Pack 4: Realtime Voice Turns: WebSocket vs WebRTC — future; no voice-turn transport in code.
- Pack 5: VAD, Acoustic Echo Cancellation & Barge-In — future; no VAD or mic code in the app.
- Pack 6: Media3, MediaSession & Lock-Screen Controls — shipped in WO-004 (`audio/StoryPlaybackService.kt`, `androidx.media3:media3-session:1.4.1`).
- Pack 7: Multi-Character Attribution & Voice Casting — `book_cast_overrides` + voice profiles shipped.
- Pack 8: Audio-to-Text Sync & Live Word Highlighting — sync hooks shipped (`wordOffsetsMs`, `playback_offset_ms`).
- Pack 9: Offline Degradation, Retries & Network Resilience — future; no provider impl yet.
- Pack 10: Voice QA Harness, Latency Benchmarks & Sign-Off — future; CI runs no voice tests.

### Fit (verified against live main `cc125a8`)

- Pack 1: `NarrationEngine.synthesizeStream(DirectedSentence): Flow<VoiceEvent>` + `cancelActive()` — `app/src/main/kotlin/com/sovereign/storyweaver/domain/Contracts.kt:12–16`; `DirectedSentence` carries `speakerKey`, `voiceProfileId`, `paceMultiplier`, `pauseBeforeMs`/`pauseAfterMs` — `domain/Models.kt:26–35`. Interface only; no implementation exists on main.
- Pack 2: `DeliveryStyle` (`CALM`, `TENSE`, `WHISPER`, `EXCITED`, `SOMBER`, `SARCASM`, `URGENT`) — `domain/Models.kt:7`; `sentences.style_hint` in `schema/book_content_v1.sql`.
- Pack 5: no voice-input code in the app — code search for `VAD` returns 0 hits, and `RECORD_AUDIO` appears only in `godot_room/export_presets.cfg`, not in app code.
- Pack 6: no Media3/MediaSession in code — search for `Media3` hits only the blueprint doc; `app/build.gradle.kts:57–81` has no Media3/ExoPlayer dependency; `MediaSessionService` appears only in docs. `FOREGROUND_SERVICE_MEDIA_PLAYBACK` is declared in the manifest with no service behind it.
- Pack 7: per-book character→voice mapping — `book_cast_overrides` (`book_id`, `character_key`, `voice_profile_id`) — `schema/user_state_v1.sql:33–38`; four profiles (2 narrator, 2 character; tiers STANDARD/ULTRA) — `manifests/voice_profiles.json`.
- Pack 8: word-level sync hook — `VoiceEvent.PcmChunk.wordOffsetsMs` — `domain/Contracts.kt:7`; resume offset persisted — `reading_progress.playback_offset_ms` — `schema/user_state_v1.sql:10`.

### Corrections

- Pack 1's interface matches `Contracts.kt` exactly, and now has an implementation: `audio/AndroidLocalTtsNarrationEngine.kt` (WO-004) plus `ai/AndroidTtsSpeaker.kt`. The book's streaming machinery (Packs 3, 9: prefetch queue, retries, offline fallback) is still unbuilt — read Packs 3–5, 9–10 as the build spec, not as shipped behavior. Pack 6 (Media3/MediaSession lockscreen) has code behind it now (`audio/StoryPlaybackService.kt`).

### Decisions for Glenn

- None for placement.

---

## Spoiler-Safe Literary RAG & Strict Grounding Guardrails (10-Pack)

- **File:** `docs/handbooks/spoiler_safe_literary_rag_strict_grounding_complete_masterbook.pdf` — 405,092 bytes, 11 pages, SHA-256 `4ed463ed30d3580f…` (full: `4ed463ed30d3580f078487275da57025c9e8d30c465dca75e9a9caaecbdd6dfd`)
- **Source:** Google Drive folder `coding cheat sheets`, file id `177RR7lbW0gDwa9MSfIi8mx2cr6VqCyB2` (downloaded 6 Dec 2026, byte count verified exact)
- **Rank:** #4 in the StoryWeaver gap audit — Pack 1 is the shipped FTS5 spoiler gate; Packs 3, 5, 10 are the production RAG the blueprint promises.

### Pack map

- Pack 1: Position-Gated SQLite Retrieval Architecture — shipped (FTS5 + SQL barrier).
- Pack 2: Literary Chunking & Scene-Aware Overlapping — chunk tables shipped; scene-aware overlap not yet.
- Pack 3: Hybrid Retrieval: FTS5 + sqlite-vec RRF Fusion — future; FTS5-only today.
- Pack 4: Strict Text-Only Grounding & Refusal Prompting — SQL barrier shipped; prompt layer not built.
- Pack 5: Chapter-Scoped Character & Entity State Ledger — future; no entity ledger in code.
- Pack 6: Progressive 'Previously On...' Recap Engine — future; no recap code.
- Pack 7: Context-Aware Vocabulary & Lore Lookup — future; no lore lookup.
- Pack 8: Multi-Turn Voice Q&A Memory & Context Pruning — future; no Q&A memory.
- Pack 9: Post-Generation Grounding Audit & Citation Check — future; no audit step in code.
- Pack 10: Anti-Spoiler & Grounding Evaluation Harness — future; no eval harness exists, and no CI gate for one (CI now runs JVM tests + APK, WO-008, but no eval job).

### Fit (verified against live main `cc125a8`)

- Pack 1: the hard invariant is the contract — `SpoilerSafeRagEngine.searchUpToCursor(bookId, query, currentGlobalOrder, limit)` with "every returned hit MUST satisfy `hit.endOrder <= currentGlobalOrder`" — `app/src/main/kotlin/com/sovereign/storyweaver/domain/Contracts.kt:35–45`; enforced in SQL, never by prompt — `WHERE chunks_fts MATCH ? AND c.book_id = ? AND c.end_order <= ?` — `data/SqliteFts5RagEngine.kt:36–38`, with query sanitization at `:24` and a defensive in-code filter as second line.
- Pack 2: chunk retrieval joins `chunks_fts` to `book_chunks` returning `chunk_id`, `chapter_idx`, `start_order`, `end_order`, `text`, `rank` — `data/SqliteFts5RagEngine.kt:28–35`.
- Pack 3: hybrid RRF is blueprint-future only — code search for `sqlite-vec` hits only `docs/ARCHITECTURE_BLUEPRINT.md` (the production-implementation column); no vector code on main.
- Pack 4: grounding today is the SQL barrier alone; there is no LLM call, refusal prompt, or citation check in the shipped RAG path.
- Pack 10: no eval harness exists, and the live CI could not run one — `.github/workflows/ci.yml` is secret-scan grep + schema/manifest validation only (full file verified).

### Corrections

- Pack 10 assumes CI scoring gates for the anti-spoiler eval harness. Live `.github/workflows/ci.yml` now runs the JVM tests and builds the debug APK (WO-008), but has no eval job. The harness and its CI gate both still need building. No correction on Pack 1: the book's invariant ("`WHERE chunk_end_order <= :currentCursor` at the SQL layer — never as a post-hoc prompt hint") matches the shipped code exactly.

### Decisions for Glenn

- None for placement.

---

## Metered AI Proxy, Trial Guardrails & Audio FinOps (10-Pack)

- **File:** `docs/handbooks/metered_ai_proxy_trial_guardrails_audio_finops_complete_masterbook.pdf` — 404,993 bytes, SHA-256 `46d063b73121f0dc…`, 11 pages (measured with `pdfinfo`)

### Pack map

- Pack 1: Zero-Key Android Client & Thin Proxy Architecture
- Pack 2: 10-Day Free Trial & Entitlement State Machine
- Pack 3: Google Play Billing & RTDN Webhook Integrity
- Pack 4: Trial Abuse Prevention & Play Integrity Attestation
- Pack 5: Audio FinOps — Cost-Per-Listening-Hour Math
- Pack 6: Shared SFX Caching & Privacy-Safe Script Reuse
- Pack 7: Real-Time Quota Metering & Soft/Hard Limit UX
- Pack 8: Zero-Retention Privacy for User-Loaded Books
- Pack 9: Multi-Provider Failover & Circuit Breakers
- Pack 10: FinOps Telemetry, Spend Alerts & Launch Checklist

### Fit

- The proxy is no longer a two-endpoint skeleton (WO-006, proxy v0.2.0): `proxy/app/main.py` exposes six routes — `GET /v1/health`, `POST /v1/narrate/preview-check` (600-char cap), `GET /v1/entitlement`, `POST /v1/narrate/stream` (`StreamingResponse`, audio/L16, atomic quota reservation, bounded LRU cache), `POST /v1/qa` (extractive mock answer with a cursor trust-boundary), and `POST /v1/webhooks/play-rtdn`. Quota/tier enforcement IS built (`proxy/app/entitlements.py`: 10-day trial from first sight of a uid, daily caps 60 min narration / 25 QA turns, OK / WARN_80 / EXCEEDED, RTDN idempotent by message_id). Still unbuilt: no cloud TTS upstream (`EnvCloudTtsAdapter` is a 503 seam), no request auth (uid is a plain request field), no durable backing store (in-memory by design, single replica). Packs 2 and 7 are now partly built; Packs 3–4 (billing client, Play Integrity) still have no app-side code.
- Zero-key invariant is already the design: the proxy docstring says "zero keys in Android APK", and `narrate_preview_check` never logs `req.text` (SHA-256 hash, first 12 hex, only); the other endpoints log only allow-listed fields (`log_event`). Pack 1 (zero-key proxy) and Pack 8 (zero-retention) codify what the service already does.
- Audit flag 4 is closed (WO-006): `EntitlementProvider` now has an implementation (`network/ProxyEntitlementProvider.kt`, with `network/ProxyNarrationEngine.kt` and `qa/VoiceQaCoordinator.kt`), and `schema/user_state_v1.sql` has a dedicated `trial_state` table (M-09, singleton row `trial_id = 1`, trial clock starts offline). The 10-day trial persists both on-device (trial_state) and server-side (`EntitlementStore`); Pack 2 is the shipped design, not a design to build against.
- No billing code exists in the app: code search for `BillingClient` returns only this README's own mention, and `app/build.gradle.kts` has no billing dependency. Pack 3's RTDN half now exists server-side (`POST /v1/webhooks/play-rtdn`, idempotent by message_id); Play Integrity (Pack 4) still has no code anywhere.
- Live CI runs the JVM tests and builds the debug APK (WO-008; see the header note), but no premium-path job exists: the proxy has no billing/quota/auth code for CI to exercise yet.

### Corrections

- The header note's old CI claim ("secret-scan + schema validation only") was stale: WO-008 added the JVM-test job and the debug APK build, so `ci.yml` now covers secret scan, schema, unit tests, and APK (see the header note). The 383 JVM tests exist and CI runs them. (Audit flag 2 is closed for the JVM/APK gates; Pack 10's launch checklist still assumes billing/quota gates that do not exist yet.)

### Decisions for Glenn

- **Trial persistence — RESOLVED (WO-006 / M-09):** both — a dedicated `trial_state` table in `user_state.db` (trial clock starts offline) and the server-side `EntitlementStore`. No decision remains.
- **Proxy hosting/ops:** who runs the FastAPI proxy in production (Pack 10 launch checklist)? Still open — the proxy has no deploy target (no Dockerfile/deploy config in the tree), no request auth, and an in-memory store (single replica by design).

---

## On-Device AI & Local LLMs (10-Pack box set)

- **File:** `docs/handbooks/on_device_ai_local_llms_complete_masterbook.pdf` — 1,721,385 bytes, SHA-256 `01dbaed97445afcf…`, 24 pages (measured with `pdfinfo`)
- **Placed file is the 10-pack complete only.** The 4-pack combined (836,115 bytes) is NOT placed; the box-set complete is the file.

### Pack map

- Pack 1: GGUF, Quantization, KV & Decoding (Q4_K_M–Q8_0, RAM math, prefill vs decode, sampling, GBNF)
- Pack 2: Runtimes — llama-server, Ollama & RAG (runtime chooser, -ngl/-fa/-ctk, Modelfile, JNI, whisper)
- Pack 3: Agents, MCP, Context & Pitfalls (ReAct loop, MCP stdio/HTTP, 4K context budget, guardrails)
- Pack 4: KV-Prefix Caching & Sessions (prefix layout, seq_rm eviction, slot pinning)
- Pack 5: Android NDK Inference (llama.cpp, threads, thermal & OOM)
- Pack 6: Constrained Decoding
- Pack 7: Embeddings & VLMs
- Pack 8: Model Delivery & Integrity (crash-safe download, Range + SHA-256 + rename, storage hygiene)
- Pack 9: Benchmarking & CI (peak RSS, 5 live turns, model gates)
- Pack 10: Gallery & Index

### Fit

- On-device narration is shipped (WO-005, PR #52 merged, merge commit `d5399cb`): `ai/GgufHeaderParser.kt`, `ai/GgufModelManager.kt`, `ai/SharedGgufStore.kt`, `ai/SharedGgufLoader.kt`, `ai/SharedGgufDownloader.kt`, `ai/SharedGgufIndex.kt`, `ai/SharedGgufGrantStore.kt`, `ai/SharedGgufMigration.kt`, `ai/SharedGgufModels.kt`, with `Wo005SharedGgufTest.kt` and `GgufGlobalHardeningTest.kt`. The vendored llama.cpp runtime (`storyweaver_llama`) is built via the NDK/CMake block in `app/build.gradle.kts` — native code now exists in the repo.
- Pack 1 (GGUF/quant/KV) and Pack 5 (Android NDK llama.cpp) are the WO-005 shipped material; the code now exists to check the book against.
- Pack 8 (offline model delivery / SHA-256 / storage hygiene) maps to the repo's existing SHA-256 practice: WO-003's `SafBookImporter` does temp-file streaming SHA-256 (commit `cc125a8` message, verified live), now also applied to model delivery in the GGUF store.
- Pack 9 (benchmarking / CI model gates): CI now runs the JVM tests and builds the debug APK (WO-008; see the header note) — the model-gate shape the book describes has CI to hook into, but no model benchmark gate exists yet.
- The shared model store is the shared `.Sovereign_GGUFs` folder at `Documents/.Sovereign_GGUFs` — canonical parent `/storage/emulated/0/Documents/.Sovereign_GGUFs`, per Glenn's 22:13 CST call (KEEP Documents; root is out), matching HuntingDog/MemoirForge as shipped. WO-005 (on-device narration) is shipped (first as PR #7, squash `c601ef2`; the GGUF global-store hardening merged as PR #52, `d5399cb`).

### Corrections

- None found in this pass.

### Decisions for Glenn

- **Shared GGUF store parent folder — DECIDED:** Documents, canonical path `/storage/emulated/0/Documents/.Sovereign_GGUFs` (Glenn, 22:13 CST — KEEP Documents; root is out). This matches HuntingDog/MemoirForge as shipped.
- **WO-004 numbering collision (audit flag 1) — RESOLVED:** WO-004 is the mixer, WO-005 is the GGUF work; both shipped and on main. (This placement followed the parent brief's "WO-005 in flight" wording; it has since landed as PR #52.)

---

## Jetpack Compose (10-Pack)

- **File:** `docs/handbooks/jetpack_compose_complete_masterbook.pdf` — 2,200,787 bytes, SHA-256 `39370a1989c08227…`, 63 pages (measured with `pdfinfo`)

### Pack map

- Pack 1: UI & Screen Architecture (splash, title, menu, transitions, loading, icons, cards, drawers, orbs)
- Pack 2: Canvas HUDs, Maps & Audio/EQ (compass tape, radar cones, map overlays, waveforms, EQ curves, knobs)
- Pack 3: Motion, Gestures & AGSL Shaders (springs, hold-to-talk PTT, snap sheets, AGSL plasma shaders, blur)
- Pack 4: Architecture, StateFlow & Data (UDF, side-effects matrix, Room/FTS5, SQLCipher vaults, WorkManager)
- Pack 5: Testing, ADB QA & Release (Compose UI tests, ADB commands, 16 KB alignment, R8, Free/Pro flavors)
- Pack 6: Material 3 Theming & Adaptive (surface ladder, Dark/Tactical/Red Night themes, tokens, WindowSizeClass)
- Pack 7: AI, Voice & Hardware Quick-Peek (visual diagrams for GGUF LLM, PTT voice, sensors, CameraX, BLE mesh)
- Pack 8: Visual UI Wireframe Gallery (18 mini wireframes of bars, sheets, dialogs, chips, cards, orbs)
- Pack 9: Full-Screen Archetypes Gallery (12 complete phone screen blueprints — Dashboard, Map HUD, Studio, Chat)
- Pack 10: Master Index & Prompt-Builder (A–Z cross-pack lookup, fill-in-the-blank UI spec prompts)

### Fit

- The entire UI surface is Compose: `app/build.gradle.kts` pins `compose-bom 2024.12.01`, `material3`, `activity-compose 1.9.3`, `buildFeatures { compose = true }`. All four screens are Compose — `ui/ReaderScreen.kt`, `ui/LibraryScreen.kt`, `ui/ComicViewport.kt`, `ui/SettingsSheet.kt`.
- Pack 4 (architecture / StateFlow / offline data) is the most-used: `ReaderScreen.kt` binds a virtualized `LazyColumn` to `roomBridge.activePreset.collectAsState()`, and `domain/Contracts.kt` is StateFlow throughout (`AudioMixerEngine.isPlaying`/`voiceRms`, `EntitlementProvider.tier`/`trialDaysRemaining`). The two-database SQLite + FTS5 offline store behind it is Pack 4's data half.
- Pack 5 (testing / ADB QA / release hardening) maps to the 383 JVM tests in `app/src/test/` (35 test files, incl. `GodotRoomBridgeTest`, `SchemaInitTest`, `Wo003ImportTest`) — and live CI runs them (WO-008). The book's 16 KB / R8 / Free-Pro-flavor material matches the repo's release config (`isMinifyEnabled = true`, `useLegacyPackaging = false`, single free flavor so far).
- Pack 6 (M3 theming) covers the Settings sheet's Minimal Mode + 3 room presets (`ui/SettingsSheet.kt`, `godot/RoomPresets.kt`); Pack 1 covers the reader/library screen architecture itself.

### Corrections

- The header note's old CI claim ("secret-scan + schema validation only") was stale: WO-008 added the JVM-test job and the debug APK build, so `ci.yml` now covers secret scan, schema, unit tests, and APK (see the header note) — the audit's flag 2 is closed for those gates. Pack 5's release-hardening material assumes ADB/device gates that still do not exist yet.

### Decisions for Glenn

- None in this pass. No open call is gated on this book — it documents the UI surface already shipped.

---

## Godot 4 (10-Pack box set)

- **File:** `docs/handbooks/godot4_complete_masterbook.pdf` — 1,750,089 bytes, SHA-256 `a4f7d915640e92f0…` (full: `a4f7d915640e92f0d1170464ffccd0d575fcb749bb33f93a805094b03c0095ff`), 25 pages (measured with `pdfinfo`)
- **Source:** Google Drive `coding cheat sheets`, file id `1DoA6au__geOTMJan08botd0a7KtEG2Vf` — "00 - Master Godot 4 Handbook (10-Pack Complete Edition v1.1).pdf", modified 2026-12-07T15:24:38.929Z
- **Placed file is the 10-pack complete only.** The 4-pack combined (866,266 bytes) is NOT placed; the box-set complete is the file.

### Pack map

- Pack 1: UI, Menus, HUDs & Transitions (Control anchors, CanvasLayer, StyleBoxFlat, SubViewport, Tween)
- Pack 2: Shaders, Lighting, Particles & Audio (ShaderMaterial, PointLight2D, Glow, GPUParticles, AudioBus)
- Pack 3: Architecture, Signals, FSMs & Save (Call Down/Signal Up, %UniqueNode, .tres, FSM, user://, CI)
- Pack 4: Profiler, Monitors & Mobile GPU (Script/Visual Profiler, Performance API)
- Pack 5: HD-2D & Tactical Grids
- Pack 6: Physics & Determinism
- Pack 7: Async Loading & Memory (.pck vaults & memory)
- Pack 8: Android Export & 16 KB ELF
- Pack 9: Testing & Headless CI
- Pack 10: Architecture Gallery & Master Index (4 blueprints, 18-row superset decoder)

### Fit

- The room is built and shipped: `app/build.gradle.kts` pins `org.godotengine:godot:4.7.2.stable`, and `godot_room/project.godot` is Godot 4.7, Compatibility/GLES3 renderer, `run/max_fps=30`, 1280×720 canvas-items stretch.
- Pack 8 (Android export / 16 KB ELF) is the evidence base for the repo's 16 KB hard invariant: the `build.gradle.kts` comment records the WO-002 measurement — 4.3.0/4.4.1 AAR libs are 0x1000 (4 KB) aligned and fail, 4.7.2 is 0x4000 (16 KB); `packaging.jniLibs.useLegacyPackaging = false` enforces it.
- Pack 7 (.pck vaults & memory) covers the STORED pack: `app/src/main/assets/sovereign_room.pck` (12.7 KB exported pack) with `androidResources.noCompress += "pck"` — a DEFLATED entry fails pack mounting on device, per the `build.gradle.kts` comment.
- The Kotlin bridge is Pack 3 / Pack 6 territory: `godot/GodotVirtualRoomBridge.kt` (50 ms RMS throttle via `VoiceRmsThrottle`), `godot/StoryWeaverGodotPlugin.kt`, `godot/ThermalPolicy.kt`, `godot/RoomModeSelector.kt` (3 GiB floor), and `godot_room/scripts/room_controller.gd` (3 s tweens, orb states/tap, thermal).
- **Godot drift note:** no Drive book mentions Godot 4.7.2 — the audit's Drive fullText search for `4.7.2` returned zero hits. Version specifics are unverified from the books; the 4.7.2 pin rests on WO-002's direct AAR measurement (4.7.2.stable 0x4000 aligned, 4.3/4.4 fail), not on book text. Trust the measurement, not the books, on version specifics.

### Corrections

- v1.1 re-place (8 Dec 2026): the placed file was the pre-patch Drive bytes (1,749,554 bytes, SHA-256 `6830f9d7e894dea5…`); replaced with the patched v1.1 (1,750,089 bytes, SHA-256 `a4f7d915640e92f0…`). The patch updates the version wording Godot 4.4+ → 4.5+ and the export guidance to "Use Godot 4.5+ / NDK r28b export". The 4-pack combined (866,266 bytes) remains NOT placed.

### Decisions for Glenn

- None in this pass. The 4.7.2 pin is already decided and measured; this book is reference for the room's next work, not a decision input.

---

## SQL & SQLite (10-Pack Complete Masterbook)

- **File:** `docs/handbooks/sql_sqlite_complete_masterbook.pdf` — 1,844,512 bytes, 24 pages
- **SHA-256:** `c599d23c75c89bb3…` (full: `c599d23c75c89bb3a0962ea926a6c40a8cbeb391b5bfaf91f2a635a83e10d3cc`)
- **Source:** Google Drive `coding cheat sheets`, file id `1veL9gIYUPqzh4oRFhdpUtNwGCjX1w4Wv`
- **Placed:** the 10-pack complete masterbook only. The 4-pack combined (871,341 bytes) was NOT placed.

### Pack map

- Pack 1 — Core Queries, Joins, Grouping & CTEs: execution order, JOINs, UPSERT, CTEs.
- Pack 2 — FTS5, JSONB, sqlite-vec & Graph CTEs: `bm25()`, JSONB, vec0 KNN, RRF.
- Pack 3 — Indexing, WAL PRAGMAs & Pitfalls: B-tree rules, EXPLAIN, 5 PRAGMAs.
- Pack 4 — Window Functions & Keyset: ROWS frames, LAG/LEAD, FILTER, cursor paging.
- Pack 5 — Transactions, WAL & Lock: BEGIN IMMEDIATE, checkpoints, `busy_timeout`.
- Pack 6 — Schema Craft: STRICT & Triggers: STRICT tables, WITHOUT ROWID, triggers.
- Pack 7 — Covering Indexes & EXPLAIN PLAN: Equality-Range-Cover, partial/expression indexes.
- Pack 8 — Migrations, Backups & Recovery: 12-step rebuild, `foreign_key_check`, VACUUM INTO.
- Pack 9 — Python, Room, Node & CI Gates: connection factories, query-plan CI tests.
- Pack 10 — Schema Gallery & Master Index: 4 blueprints, 18-row superset decoder, agent prompts.

### Fit (verified against live main `cc125a8`)

- Two-database split, both STRICT: `schema/book_content_v1.sql` (all tables end `) STRICT;`, e.g. `books` L17) and `schema/user_state_v1.sql` (all tables `STRICT`, e.g. `reading_progress` L13).
- FTS5 spoiler gate: `schema/book_content_v1.sql:72-78` — `chunks_fts` external-content FTS5 table (`tokenize='unicode61 remove_diacritics 2'`) synced by insert/delete triggers; spoiler barrier is `book_chunks.end_order` (L63) queried as `end_order <= :cursor`.
- WAL + timeouts: `app/src/main/kotlin/com/sovereign/storyweaver/data/DatabaseFactory.kt` — `PRAGMA journal_mode = WAL`, `PRAGMA busy_timeout = 5000`, `PRAGMA foreign_keys = ON` (code search, `journal_mode` hit).
- Bundled SQLite: `app/build.gradle.kts:70` — `androidx.sqlite:sqlite-bundled:2.5.0` (framework SQLite lacks FTS5 on the gate device; comment L64-67).
- Pack 2's sqlite-vec / RRF hybrid RAG is future only: no vec0 in the schema; the shipped engine is FTS5-only (`data/SqliteFts5RagEngine.kt`, per the audit). Pack 8's migration discipline applies when the next schema version lands — no migration exists yet.

### Corrections

- None found in this pass. Note: the brief's shorthand "Pack 3 WAL PRAGMAs/migrations" splits in the book itself — WAL PRAGMAs are Pack 3, migrations are Pack 8; the map above uses the book's own index titles (verified from the PDF text).

### Decisions for Glenn

- None. Placement only; no open call arises from this set.

---

## Android Gradle KTS, NDK & 16 KB Compliance (10-Pack)

- **File:** `docs/handbooks/android_gradle_kts_ndk_16kb_complete_masterbook.pdf` — 1,857,423 bytes, 21 pages
- **SHA-256:** `c1f957284d9a60ac…` (full: `c1f957284d9a60ac96032929097a56fe60b107f86d34926f1a1888fb5de4dc94`)
- **Source:** Google Drive `coding cheat sheets`, file id `1nhG-Q4KYX6KfA_8t9M6li1PVECAmgU87`

### Pack map

- Pack 1 — Gradle KTS & Version Catalogs: 3-phase lifecycle, `settings.gradle.kts`, `libs.versions.toml`.
- Pack 2 — Build Types & Product Flavors: dual-edition free/pro flavors, `applicationIdSuffix`.
- Pack 3 — BOMs, KSP & Convention Plugins: `implementation` vs `api`, KSP replacing KAPT, build-logic.
- Pack 4 — R8 Shrinking & ProGuard Rules: `proguard-android-optimize`, `isShrinkResources`, JNI.
- Pack 5 — Android NDK, CMake & ABIs: `externalNativeBuild`, arm64-v8a, `c++_shared` vs static.
- Pack 6 — Play Store 16 KB Compliance: NDK r27+, `-Wl,-z,max-page-size=16384`, `zipalign -P 16`.
- Pack 7 — APK/AAB Signing & Bundletool: upload keys, V2/V3 `apksigner verify`, bundletool local install.
- Pack 8 — Build Speed & Cache Isolation: config cache, build cache.
- Pack 9 — Android CI/CD & Release Gates: GitHub Actions `setup-gradle@v4`, dual-flavor tests, 16 KB gates.
- Pack 10 — Master Index & Visual Gallery: 4 blueprints, 15-row bug decoder, agent prompts.

### Fit (verified against live main `cc125a8`)

- Gradle 8.9 / AGP 8.7.3: `gradle/wrapper/gradle-wrapper.properties` (`gradle-8.9-bin.zip`); root `build.gradle.kts:2` (`com.android.application` version `8.7.3`).
- SDKs: `app/build.gradle.kts:9` `compileSdk = 35`, L13 `minSdk = 26`, L14 `targetSdk = 35`.
- arm64-v8a only: `app/build.gradle.kts:18-20` — `ndk { abiFilters += listOf("arm64-v8a") }`.
- 16 KB invariant: `app/build.gradle.kts:40-44` — `packaging.jniLibs.useLegacyPackaging = false` (comment: "Mandatory for 16 KB ELF alignment on Android 15+"); Godot pinned `4.7.2.stable` at L78 because 4.3.0/4.4.1 AARs measured 4 KB ELF align (comment L73-77).
- R8: `app/build.gradle.kts:25-26` — release `isMinifyEnabled = true` with `proguard-android-optimize.txt` (Pack 4).
- NDK/CMake block now exists (WO-005): the vendored llama.cpp runtime (`storyweaver_llama`) is built via `externalNativeBuild` — Pack 5 is the shipped native leg, not a future one. (The leg landed as WO-005; the book's "WO-004" label for it predates the renumbering.)
- CI now runs the JVM tests and builds the debug APK with the 16 KB ELF gate (WO-008; see the header note) — Pack 9's CI/CD shape is partly descriptive now, not aspirational: the unit-test + APK + 16 KB gates exist; matrix/dual-flavor/release gates do not yet.

### Corrections

- None found in this pass.

### Decisions for Glenn

- None. Placement only; no open call arises from this set.

---

## Google Play Billing & Store Release Engineering (10-Pack)

- **File:** `docs/handbooks/google_play_billing_store_release_complete_masterbook.pdf` — 1,387,868 bytes, 14 pages
- **SHA-256:** `a73f55d7c4b36e57…` (full: `a73f55d7c4b36e573f21be95df31595341a6ab8d30f7d4b7b7addee45bacba10`)
- **Source:** Google Drive `coding cheat sheets`, file id `1MnShX7j8wVzkv4jy-n7RY113ewvJonmK`

### Pack map

- Pack 1 — PBL 9.1 Core & Products: `billing-ktx 9.1.0`, auto-reconnect, product details.
- Pack 2 — Ack, Pending & Restore: 3-day ack rule, PENDING purchases, restore flow.
- Pack 3 — Offline Entitlements & Flavors: free/pro flavors, Keystore HMAC cache, offline grace.
- Pack 4 — Subscriptions & RTDN: grace period, account hold, RTDN verification.
- Pack 5 — Play Integrity API: `StandardIntegrityTokenProvider`, `requestHash`.
- Pack 6 — App Signing & AAB Hygiene: upload key, Play App Signing, `apksigner`.
- Pack 7 — R8, Symbols & 16 KB / API 36: Aug 31 2026 API 36, Feb 1 2027 16 KB ELF deadline.
- Pack 8 — Tracks, Vitals & Auto Backup: internal/closed/staged tracks, vitals thresholds.
- Pack 9 — Billing QA & Release CI: license testers, 5-min renewals, Billing Lab.
- Pack 10 — Gallery, Decoder & Index: 4 blueprints, 22-row decoder, prompts.

### Fit (verified against live main `cc125a8`)

- **Billing is entirely unbuilt — stated plainly.** Code search for `BillingClient` returns only this README's own mention; `app/build.gradle.kts` has no billing dependency. The proxy's RTDN webhook (`POST /v1/webhooks/play-rtdn`) exists server-side, but nothing in the app purchases or verifies anything yet.
- The billing-adjacent code is the interface plus its proxy implementation: `app/src/main/kotlin/com/sovereign/storyweaver/domain/Contracts.kt:56-60` — `EntitlementProvider` (`tier: StateFlow<EntitlementTier>`, `trialDaysRemaining`, `refreshEntitlement()`), implemented by `network/ProxyEntitlementProvider.kt` (WO-006) against the proxy's `GET /v1/entitlement`.
- Tier model exists and now persists: `domain/Models.kt` — `EntitlementTier { FREE_READER, TRIAL_ACTIVE, PREMIUM_ACTIVE, GRACE_PERIOD }`; `schema/user_state_v1.sql` has a dedicated `trial_state` table (M-09, singleton row, trial clock starts offline) alongside the generic `audio_preferences` key/value table.
- Pack 1's Play Billing Library 9.1 is recorded here as **the pin to use when billing is built, not as shipped code** — nothing in the repo uses it today.
- Pack 3 (dual flavors) has no build counterpart yet: `app/build.gradle.kts` declares a single `applicationId = "com.sovereign.storyweaver"` (L12) with no `productFlavors` block.
- Pack 7's 16 KB deadline is already covered by the repo's own invariant (`app/build.gradle.kts:43`, `useLegacyPackaging = false`; Godot 4.7.2 pin at L78).

### Corrections

- None found in this pass.

### Decisions for Glenn

- **Confirm the dual-flavor plan before the billing WO:** Pack 3 assumes free/pro flavors (`applicationIdSuffix`), but the build declares a single applicationId today. Decide whether the premium edition ships as a flavor (`.pro` suffix, as in sibling repos) or as an in-app upgrade inside one APK — the billing WO cannot be specced until that is settled.

---

## Android Audio, Oboe & Whisper ASR (10-Pack)

- **File:** `docs/handbooks/android_audio_oboe_whisper_complete_masterbook.pdf` — 1,794,661 bytes, 21 pages
- **SHA-256:** `2e059e0f874ea7e5…` (full: `2e059e0f874ea7e5c8cb7b32159c583da3fb841003c6b148d72cb7eedbdb868e`)
- **Source:** Google Drive `coding cheat sheets`, file id `1vJTIawOuEhZQOyb2M_Mukfh2vXAjROuk`

### Pack map

- Pack 1 — Android Audio Stack & APIs: AAudio MMAP vs AudioFlinger, Oboe vs AudioRecord vs Media3.
- Pack 2 — Oboe C++ Shell & Prefab: Gradle Prefab `oboe::oboe`, `AudioStreamBuilder`, lock-free queues.
- Pack 3 — Disconnects, Buffers & XRuns: `onErrorAfterClose` recovery, 2x burst tuning.
- Pack 4 — Lock-Free JNI Audio Bridges: C++20 `SpscRingBuffer` (alignas 64), `DirectByteBuffer`.
- Pack 5 — Mic, AudioFocus & Foreground: `RECORD_AUDIO`, Android 14+ FGS microphone, focus handling.
- Pack 6 — Voice DSP, Resampling & VAD: 80 Hz HPF, anti-aliased 48→16 kHz, Silero VAD, 300 ms frames.
- Pack 7 — On-Device whisper.cpp: NDK 16 KB build, Q5_1 models, `n_threads=4`.
- Pack 8 — Playback, Media3 & Metronomes: sample-accurate Oboe metronome clock, SoundPool, Media3.
- Pack 9 — Audio Testing, Latency & CI: OboeTester, `adb dumpsys audio_flinger`/`meminfo`, host gates.
- Pack 10 — Master Index & Visual Gallery: 4 blueprints, 15-row bug decoder, agent prompts.

### Fit (verified against live main `cc125a8`)

- **No Oboe and no Whisper in the repo today — stated plainly.** Code search for `oboe` returns 0 hits (the blueprint's old planned Oboe row is gone; the shipped mixer is the Kotlin `ThreeBusAudioMixer`); `whisper` hits only the blueprint mention and the unrelated `DeliveryStyle.WHISPER` narration-style enum in `domain/Models.kt`. Native code DOES exist now (vendored llama.cpp via the NDK/CMake block, WO-005), and `RECORD_AUDIO` is declared in the manifest (M-01 voice Q&A) — the "no native code / no mic permission" half of this note is stale.
- The mixer is shipped (WO-004): `audio/ThreeBusAudioMixer.kt` implements `AudioMixerEngine` (`domain/Contracts.kt:22-29` — `setBusGains(voice, ambience, sfx)`, `setAmbienceBed`, `triggerSpotSfx`, `pauseAll`), with `audio/StoryPlaybackService.kt` as the `MediaSessionService` and `androidx.media3:media3-session:1.4.1` in `app/build.gradle.kts`. (The `cc125a8` commit message's "Media3 mixer shell landed" was an overstatement at the time; the shell has since become the shipped implementation.)
- The FGS hook the mixer needs is declared and built: `app/src/main/AndroidManifest.xml` declares `FOREGROUND_SERVICE_MEDIA_PLAYBACK` and the `<service>` element for `StoryPlaybackService`.
- Mic is explicitly off at the Godot layer: `godot_room/export_presets.cfg` sets `permissions/record_audio=false`. `RECORD_AUDIO` is now declared in the app manifest (M-01 voice Q&A), but Pack 5 (mic/FGS) and Pack 7 (Whisper Q&A input) remain future work — Whisper itself is still unbuilt.
- The room bridge the mixer will drive already exists: `Contracts.kt:47-54` `VirtualRoomBridge` (`updateVoiceAmplitude(rms)`), backed by the shipped Godot bridge — Packs 2–4, 8 are the build material for wiring the real mixer behind `AudioMixerEngine`.

### Corrections

- None found in this pass. The audit's flag 3 (commit message overstates the mixer) is restated in Fit above rather than re-litigated here.

### Decisions for Glenn

- **WO-004 number collision — RESOLVED:** WO-004 is the mixer, WO-005 is the GGUF work; both shipped and on main. This set is the mixer's working material; the decision no longer gates its use.

---

## Testing & QA Master

- **File:** `docs/handbooks/testing_qa_master_complete_masterbook_v1_2.pdf` — 1,601,566 bytes, SHA-256 `1a512ebdb2ece3b9…`, 21 pages (measured with `pdfinfo`)
- **Source:** Google Drive folder `coding cheat sheets` — v1.2 complete 10-pack masterbook only. The v1.1 masterbook (also on Drive) is NOT placed.

### Pack map

- Pack 1 — Test Pyramid, Unit Tests & Doubles (fakes vs mocks, Clock/Random DI)
- Pack 2 — Integration, Contract, DB & Flows (Room in-memory, StateFlow/Turbine)
- Pack 3 — E2E, Device Smoke & CI Gates (testTag, honest CI, ADB release QA)
- Pack 4 — Property, Fuzzing & Mutation QA (Hypothesis, Kotest PBT, shrinking)
- Pack 5 — Visual, Snapshot & Golden QA (Paparazzi/Roborazzi, Playwright diffs)
- Pack 6 — Async, Concurrency & Race QA (virtual time, TSan/ASan)
- Pack 7 — AI, RAG & Agent Evaluation (golden JSONL, Recall@5/MRR, schema checks)
- Pack 8 — Load, Benchmarks & Leak Soaks (k6 p95 thresholds, tracemalloc)
- Pack 9 — Flake Triage, Coverage & CI (flake cures, branch coverage)
- Pack 10 — QA Strategy Gallery & Master Index (4 pillars, 20-row superset decoder)

### Fit

- 383 JVM tests exist across 35 test files (verified live at main `d93db6a` by counting `@Test` in every `app/src/test` Kotlin file; spot-checked `Wo003ImportTest` 12, `SchemaInitTest` 8, `Wo007ComicTest` 7) and CI runs them (`testDebugUnitTest`, WO-008). Test deps are declared in `app/build.gradle.kts` (`testImplementation junit:4.13.2`, `kotlinx-coroutines-test:1.9.0`, `sqlite-jdbc:3.46.1.3`, `org.json:20240303`); test sources live under `app/src/test/kotlin/` (verified live).
- No QA run-file discipline: `docs/qa/` does not exist in the repo (verified live — path lookup fails). Packs 9–10 are the template for adopting one.
- No device-test CI gates: CI now runs the JVM tests and builds the debug APK (WO-008), but device gates still run manually — B160V legs are recorded in the WO commit messages and `docs/evidence/`, not in CI. Pack 3 covers the ADB device-smoke + CI-gate shape for when that is added.
- Pack 7 fits the spoiler gate: `SpoilerSafeRagEngine` is an interface at `app/src/main/kotlin/com/sovereign/storyweaver/domain/Contracts.kt:35`, implemented by `SqliteFts5RagEngine` with a SQL-level `end_order <= cursor` barrier (WO-001). Golden-set evaluation is the missing piece — no golden JSONL exists in the repo.
- Pack 2 fits the two-database split: `schema/book_content_v1.sql` + `schema/user_state_v1.sql` are executed verbatim by the JVM tests via sqlite-jdbc.

### Corrections

- None found in this pass. The audit's "28 JVM tests" count is superseded (383 now; see Fit above); "no `docs/qa/`" and "no device-test CI gates" still check out against live code.

### Decisions for Glenn

- Adopt the book's `docs/qa/` run-file discipline (per-run JSON, cf. Pack 10) for JVM + device gates, or keep gate evidence in commit messages / `docs/evidence/` only?
- Add an ADB device-smoke job per Pack 3, or keep device gates manual? The CI unit-test + APK jobs landed in WO-008 (audit flag 2 closed for those gates); the device-smoke job is the remaining open call.

---

## Android Security Hardening

- **File:** `docs/handbooks/android_security_hardening_complete_masterbook.pdf` — 1,598,953 bytes, SHA-256 `4f18ef7b8bc73bc1…`, 21 pages (measured with `pdfinfo`)
- **Source:** Google Drive folder `coding cheat sheets` — 10-pack complete masterbook only. The 4-pack combined handbook (735,354 bytes, also on Drive) is NOT placed.

### Pack map

- Pack 1 — Secrets, Keystore & Cryptography (Tink AES256_GCM, Keystore, Argon2id)
- Pack 2 — Network, TLS, OkHttp & WebView (network_security_config, SPKI pins)
- Pack 3 — Manifest, IPC, Storage & Release (exported=false, FLAG_IMMUTABLE, allowBackup)
- Pack 4 — Biometrics, CryptoObject & TEE fallback (Class 3 CryptoObject)
- Pack 5 — SQLCipher, Scoped Storage & FLAG_SECURE (Room SQLCipher, zeroize)
- Pack 6 — Deep Links, IPC & Tapjacking (App Links, Intent Redirection)
- Pack 7 — NDK Memory Safety, JNI & ELF (RELRO, stack-protector, 16 KB ELF)
- Pack 8 — OAuth2 PKCE, Passkeys & Credential Manager (Custom Tabs PKCE)
- Pack 9 — Security Testing, R8 & SHA CI (MASVS self-audit, R8 log strip, apksigner)
- Pack 10 — Threat Gallery & Master Index (4 defense layers, 20-row superset decoder)

### Fit

- Zero-key invariant: `.github/workflows/ci.yml` runs a "Zero-Key APK Secret Scan" that greps `app/` and `godot_room/` for `sk-…`, `xi-api-key`, and `AIza…` patterns and fails the job on a hit. No keys are in code — the scan is the gate.
- `allowBackup=false`: `app/src/main/AndroidManifest.xml:10` (`android:allowBackup="false"`). Pack 3 covers this directly; the manifest also declares `FOREGROUND_SERVICE_MEDIA_PLAYBACK` (line 6) with no service yet — the mixer WO's surface.
- SAF storage: WO-003 landed `SafBookImporter` (temp-file streaming SHA-256, content sniffing) behind `BookImporter` — see the `cc125a8` commit message. Pack 3 (scoped storage) and Pack 5 (storage hygiene) are the reference for that surface.
- 16 KB ELF invariant: `app/build.gradle.kts` sets `useLegacyPackaging = false` and pins Godot `4.7.2.stable` (measured 0x4000 LOAD alignment vs 4 KB in 4.3.0/4.4.1). Pack 7 covers the NDK/ELF hardening behind the pin.
- Not current fit, future only: no SQLCipher (Pack 5 — repo uses plain AndroidX bundled SQLite `2.5.0`), no BiometricPrompt (Pack 4), no OAuth/Passkeys (Pack 8), no BillingClient/okhttp dependency in `app/build.gradle.kts`. Media3 IS a dependency now (`androidx.media3:media3-session:1.4.1`, WO-004) — the old "no Media3" clause is stale.

### Corrections

- Stated plainly: the CI "secret scan" is a `grep`, not a dedicated secret scanner (no gitleaks/trufflehog step). Pack 9 covers real secret-scan CI (gitleaks, R8 log strip, apksigner) — none of that runs today. The grep is the whole gate; do not describe it as a scanner.
- No other corrections in this pass. The audit's "zero-key invariant, `allowBackup=false`, SAF storage" all check out against live code.

### Decisions for Glenn

- Adopt a real secret scanner (gitleaks, Pack 9) in CI to replace/augment the grep, or keep the grep?
- SQLCipher for the two databases (Pack 5) vs plain bundled SQLite — the vault is not encrypted today; is that a later WO or accepted?

---

## Python & API

- **File:** `docs/handbooks/python_api_complete_masterbook.pdf` — 1,926,359 bytes, SHA-256 `550d88e3a114451b…`, 24 pages (measured with `pdfinfo`)
- **Source:** Google Drive folder `coding cheat sheets` — 10-pack complete masterbook only. The v1.1 master (1,933,338 bytes) and the 4-pack combined handbook (908,395 bytes), both also on Drive, are NOT placed.

### Pack map

- Pack 1 — Routes, Pydantic v2 & Async (ASGI pipeline, verbs/statuses, BaseModel)
- Pack 2 — Auth, Databases, Streaming & Jobs (JWT/API keys, SQLAlchemy 2.0, WAL)
- Pack 3 — Testing, uv/ruff, MCP Tools & Pitfalls (TestClient overrides, FastMCP)
- Pack 4 — SSE Streaming, Backpressure & Heartbeats (bounded queues, 15 s heartbeats)
- Pack 5 — Advanced Asyncio & Offloading (TaskGroup, Semaphore, timeout, to_thread)
- Pack 6 — Production API Security (strict JWT/RBAC, SSRF IP guard, path jail)
- Pack 7 — Background Jobs, Idempotency & 202 Accepted (Idempotency-Key, 409 on replay)
- Pack 8 — Resilient httpx & Ollama/LLM (lifespan pools, NDJSON streaming, jitter)
- Pack 9 — Observability, Alembic & SHA (structlog correlation IDs, batch migrations)
- Pack 10 — Architecture Gallery & Master Index (4 blueprints, master decoder)

### Fit

- The proxy is a six-route metered service (WO-006, proxy v0.2.0): `proxy/app/main.py` (verified live) is FastAPI with Pydantic v2 (`BaseModel`, `Field`), `async def` handlers, and six routes — `GET /v1/health`, `POST /v1/narrate/preview-check`, `GET /v1/entitlement`, `POST /v1/narrate/stream`, `POST /v1/qa`, `POST /v1/webhooks/play-rtdn`. Pack 1 maps to the file's shape; Packs 2, 6, 7 now have live code to reconcile against (see the Metered Proxy section).
- Privacy invariant already in code: `main.py` never logs `req.text` — it logs only `char_count` and the first 12 hex chars of the SHA-256 of the text. `NarrateRequest` caps `text` at 600 chars (`max_length=600`) and `voice_profile_id` at 64.
- Pack 3 fits the proxy test story: `proxy/tests/` exists (`conftest.py`, `test_proxy.py`) and CI runs `pytest proxy/tests/ -q` (WO-008). TestClient overrides are the pattern in use.
- Still future only: no request auth, no billing client, no background jobs, no durable database in the proxy (in-memory `EntitlementStore` by design); no Ollama/LLM call (Pack 8 — the WO-005 narration path decides what the proxy actually calls; on-device narration shipped in WO-005, but the proxy still makes no LLM call). Quotas are no longer future: the proxy enforces daily narration/QA caps (see the Metered Proxy section).

### Corrections

- The proxy HAS streaming now: `POST /v1/narrate/stream` returns a `StreamingResponse` (audio/L16, 8 KB chunks) — the old "no streaming" correction is stale. Note the shape: chunked PCM download, not SSE; Packs 4 and 8 cover streaming design, and the narration WO's 2-sentence prefetch design is still the open shape for the client side.
- No other corrections in this pass.

### Decisions for Glenn

- None for this placement — the proxy is a skeleton and this book is reference for its growth. The live call (which WO wires narration through the proxy, and whether streaming lands with it) belongs to the narration WO, not to this placement.

---

## Git & GitHub Actions CI-CD

- **File:** `docs/handbooks/git_github_actions_ci_cd_complete_masterbook_v1_1.pdf` — 1,608,836 bytes, SHA-256 `af18dd0827f44492…`, 20 pages (measured with `pdfinfo`)
- **Source:** Google Drive folder `coding cheat sheets` — 10-pack complete v1.1 only. The 4-pack combined handbook (722,976 bytes, also on Drive) is NOT placed.

### Pack map

- Pack 1 — Git Mastery, Branching, Rescue & Reflog (revert, force-with-lease, `gh run`)
- Pack 2 — Actions Workflows, Matrix & Caching (concurrency, paths, fail-fast, retention)
- Pack 3 — Security, OIDC, Releases & Reusable Workflows (env quoting, OIDC id-token, v* tags)
- Pack 4 — Worktrees, Bisect & Clean Rebase (worktree, bisect run, rebase --onto)
- Pack 5 — Supply-Chain & 40-Char SHA (SHA pins, persist-credentials:false, zizmor)
- Pack 6 — Release Engineering & Attestations (release.yml, SHA256SUMS, attest-build-provenance)
- Pack 7 — Portability & Composite Actions (mawk/gawk trap, set -euo pipefail)
- Pack 8 — Rulesets, CODEOWNERS & PR (rulesets, squash merge, draft PRs)
- Pack 9 — .gitattributes, Hooks & Secret Scanning (eol=lf, gitleaks, git filter-repo)
- Pack 10 — CI/CD Gallery & Master Index (4 blueprints, 20-row superset decoder)

### Fit

- Live CI (verified in `.github/workflows/ci.yml`, main `d93db6a`): one job, `gates`, on `ubuntu-latest`, using `actions/checkout@v4`, with eight steps — the "Zero-Key APK Secret Scan" grep, the Proxy Test Suite (`pytest proxy/tests/`), JDK 21 + Android SDK setup, "JVM Unit Tests + Debug APK" (`gradlew testDebugUnitTest assembleDebug`), the 16 KB ELF Alignment + Godot Pack Gate, the Zero Dead Assets check, and "Validate SQLite Schemas & JSON Manifests" (Python `json.load` + `sqlite3` executescript on both schema files and both manifests). The unit-test and APK jobs landed in WO-008.
- Pack 2 covers the workflow shape to grow it (matrix, concurrency/cancel-in-progress, paths filters, retention); Pack 3 covers CI security (OIDC, reusable workflows, release triggers) for when the pipeline grows past one job.
- Pack 5 is directly applicable today: the workflow pins `actions/checkout@v4` — a mutable major-version tag, not a 40-char SHA. Pack 9's gitleaks step is the upgrade path for the current grep-based secret scan.
- Repo history is now PR-driven: 50+ PRs merged (WO-004 through WO-009, GGUF #52, REA Copy-C, handbook placements #31/#50 and the 8 Dec placement run) — Pack 8 (rulesets, squash merge, draft PRs) describes the workflow the repo practices, including the handbook-placement PRs themselves.

### Corrections

- The README's old CI claim ("secret scan, schema, unit tests, APK") was once an overstatement and is now accurate: WO-008 added the unit-test job and the APK build, and the 383 JVM tests run in CI. Audit flag 2 is closed for the JVM/APK gates.
- No other corrections in this pass.

### Decisions for Glenn

- The CI unit-test + APK jobs landed in WO-008 (audit flag 2 closed for those gates). Remaining: SHA-pin Actions (`actions/checkout@<40-char SHA>`, Pack 5) vs keep mutable `@v4` tags?
- SHA-pin Actions (`actions/checkout@<40-char SHA>`, Pack 5) vs keep mutable `@v4` tags?

---

## Offline Knowledge Graphs, sqlite-vec & Python ETL

File: `docs/handbooks/offline_knowledge_graphs_sqlite_vec_python_etl_complete_masterbook.pdf` — 1,879,515 bytes, 21 pages, SHA-256 `ef515f9f7e3351ab…` (full hash in `manifest.json`).

Pack map:

- Pack 1 — Single-File Graph + Vector DB: unified nodes/edges/JSONB + FTS5 + sqlite-vec schema, safe pragmas.
- Pack 2 — Graph Schema & Recursive CTEs: bidirectional covering indexes, cycle guards, generated JSONB columns.
- Pack 3 — sqlite-vec Vector Search: vec0 tables, float/int8/bit quantization, PARTITION KEY, L2 norm.
- Pack 4 — Hybrid FTS5 + vec0 + Graph: external-content FTS5 BM25, RRF (k=60) SQL fusion, query sanitization.
- Pack 5 — Idempotent Python ETL: streaming JSONL, NFC Unicode, canonical slugs, 2-pass batch upserts.
- Pack 6 — Embeddings, Chunking & Caching: context-prefixed chunking, Ollama/ONNX batching, SHA-256 cache.
- Pack 7 — Packaging Read-Only SQLite DBs: post-load indexes, ANALYZE, DELETE journal, VACUUM, integrity_check, zstd.
- Pack 8 — Android Prebuilt DB + sqlite-vec: atomic asset unpack, split RO/RW DBs, 64 MB mmap, 16 KB vec0.so.
- Pack 9 — ETL Testing & Golden QA: idempotency x2 test, 50-row fixture, NaN/zero-norm guard, Recall@5.
- Pack 10 — Master Index & Visual Gallery: 4 blueprints, 15-row bug decoder, 3 Muse prompts, 10 golden rules.

Fit — future hybrid RAG only, NOT shipped code:

- RAG today is FTS5-only: `app/src/main/kotlin/com/sovereign/storyweaver/data/SqliteFts5RagEngine.kt:29` (class), FTS5 `MATCH` at `:68`, SQL spoiler barrier `c.end_order <= ?` at `:72`, defensive in-code filter at `:102`. No vec0, no embeddings, no vector search anywhere in code.
- "sqlite-vec" appears in code search only in the blueprint, never in `.kt`/`.sql` — the hybrid is promised, not built: `docs/ARCHITECTURE_BLUEPRINT.md:82` (production column for `SpoilerSafeRagEngine` reads "Hybrid FTS5 + `sqlite-vec` RRF + entity ledger").
- The blueprint names this book in its reference map: `docs/ARCHITECTURE_BLUEPRINT.md:102–103` ("Existing Reusable Packs").
- Packs 3, 4, 8 are the ones that matter when the hybrid lands: vec0 on Android, RRF fusion, and the 16 KB `vec0.so` note — the repo's 16 KB ELF invariant is already load-bearing (`app/build.gradle.kts:150` pins Godot 4.7.2 for 0x4000 alignment).
- The interface the hybrid will implement already exists: `app/src/main/kotlin/com/sovereign/storyweaver/domain/Contracts.kt:62–82` (`SpoilerSafeRagEngine`), hard invariant at `:66` (`hit.endOrder <= currentGlobalOrder`).

Corrections: none found in this pass.

Decisions for Glenn: none specific to this set — no open call beyond the global place/don't-place decision. (The sqlite-vec-vs-bundled-SQLite implementation choice is a future WO call, not a placement call: the book's Pack 8 / decoder row 12 calls for custom NDK SQLite + static sqlite-vec, while the repo ships `androidx.sqlite:sqlite-bundled:2.5.0`, `app/build.gradle.kts:134`.)

---

## Generative Asset Forge

File: `docs/handbooks/generative_asset_forge_complete_masterbook.pdf` — 1,360,611 bytes, 12 pages, SHA-256 `57d0676533e50c7d…` (full hash in `manifest.json`).

Pack map:

- Pack 1 — Backend Ladder & Auto-Detect: ComfyUI → API → Diffusers → Procedural precedence, probes.
- Pack 2 — ComfyUI, Cloud APIs & Model Defaults: sd_xl_base_1.0, gpt-image-1, sdxl-tier defaults.
- Pack 3 — SSRF Hardening & SDXL: is_global CGNAT, every-DNS check, TOCTOU guard.
- Pack 4 — Deterministic Procedural: SHA-256[:4] seeds, stage offsets (+0/+100/+200/+300).
- Pack 5 — STORED-Media ZIP & PNG: −91.5% ZIP wall time (+0.55% size), PNG level 3 (6.5× faster).
- Pack 6 — Pure-NumPy BS.1770-4: zero-SciPy K-weighting biquads, 400ms/75% gates, +0.06 LU vs ffmpeg loudnorm.
- Pack 7 — Audio Content-QA CI: silent / clip / DC / LUFS fail gates.
- Pack 8 — Determinism & ZIP Round-Trip: two-process byte compare + sensitivity control.
- Pack 9 — Hardened Local Services: stdlib headers, port-0 tests, 0600 token mint.
- Pack 10 — Visual Capstone & Index: architecture gallery, prompt builder, master index.

Fit — procedural art/audio QA for the room and assets manifest; lower priority:

- The manifest names procedural fallbacks, but no real `.ogg` assets exist yet: `app/src/main/assets/manifests/assets_manifest.json:7` (note: "Procedural fallback assets and studio master assets share identical relative filenames"), fallbacks `procedural_pink_crackle` (`:19`), `procedural_rain_bed` (`:33`), `procedural_warm_roomtone` (`:47`), `procedural_low_drone` (`:61`). Every `sha256` in the file is `"PENDING_PHASE1_ASSET"` (`:21`, `:35`, `:49`, `:63`, `:81`, `:95`, `:109`).
- `app/src/main/assets/` holds only `manifests/`, `schema/`, `seed/`, and `sovereign_room.pck` — no `audio/` directory, no `.ogg` files (verified by directory listing).
- LUFS targets in the manifest match the book's QA frame: ambience −28 LUFS (`:15`, `:29`), SFX −22 LUFS (`:89`, `:103`); the blueprint pins voice −16 / ambience −28 / SFX −22 with a −1.0 dBFS limiter (`docs/ARCHITECTURE_BLUEPRINT.md:42`). Book Pack 6 targets −16 LUFS / −1 dBFS — the same numbers, for the voice bus.
- Book Packs 4, 6, 7 are the applicable ones (deterministic procedural art, BS.1770-4 audio QA, content-QA CI). Packs 1–3, 5, 8–9 (ComfyUI/cloud backends, SSRF, ZIP packaging, local services) have no live surface in this repo yet.
- Manifest-driven assets are a blueprint invariant: `docs/ARCHITECTURE_BLUEPRINT.md:60–61`.

Corrections: none found in this pass.

Decisions for Glenn: none specific to this set.

---

## Godot 4 Profiling, Mobile Frame Budgets & Asset Optimization (v1.2)

File: `docs/handbooks/godot4_profiling_frame_budgets_complete_masterbook_v1_2.pdf` — 1,236,633 bytes, 12 pages, SHA-256 `5986671b92adfd12…` (full hash in `manifest.json`). v1.2 only — the unversioned complete (1,229,447 bytes) and v1.1 (1,230,145 bytes) are NOT placed.

Pack map:

- Pack 1 — Frame Budgets & Monitors: Performance API, GPU render ms, Visual Profiler, orphans.
- Pack 2 — Batching & Renderers: MultiMesh, shared materials, Compatibility vs. Mobile.
- Pack 3 — VRAM & Vault Budgets: ETC2/ASTC compression, mipmaps, mesh LODs, audio limits.
- Pack 4 — GDScript Hot-Loop Opt: static typing, @onready, distance_squared_to, culling.
- Pack 5 — Shader PSO & Lighting: PSO warmup pass, shadow cascades, baked lightmaps.
- Pack 6 — Async Load & Pooling: load_threaded_request, object pools, 20-cycle soak test.
- Pack 7 — Physics & Interpolation: max_physics_steps, primitive shapes, Jolt, interpolation.
- Pack 8 — ADB, Perfetto & Thermal: dumpsys gfxinfo, RenderDoc, scaling_3d_scale, 60 FPS cap.
- Pack 9 — Headless & Vault CI: --headless leak gate, asset linter, device perf logs.
- Pack 10 — Gallery, Decoder & Index: 4 workflows, 22-row decoder, 4 agent prompts, 8 golden rules.

Fit — frame budgets / thermal for the room; lower priority, the room is a lightweight 2D scene:

- The room is a 2D scene at 30 FPS: `godot_room/project.godot:18` (main scene `res://rooms/cozy_study_2d.tscn`), `:22` (`run/max_fps=30`), `:40–42` (`gl_compatibility` renderer), 1280×720 viewport.
- Thermal stepdown already exists in code: `app/src/main/kotlin/com/sovereign/storyweaver/godot/ThermalPolicy.kt:12–14` (MODERATE+ → 15 FPS cap, weather particles off; otherwise room default 30 FPS), `:23` / `:25` / `:27` (`STATUS_MODERATE=2`, `DEFAULT_FPS_CAP=30`, `THROTTLED_FPS_CAP=15`), `evaluate()` at `:30–40`.
- Godot pinned 4.7.2.stable with measured 16 KB alignment: `app/build.gradle.kts:150`, pin rationale at `:140–148`.
- The blueprint names this book in its reference map: `docs/ARCHITECTURE_BLUEPRINT.md:102–103` ("Existing Reusable Packs").
- No profiling / frame-budget CI exists in the repo: `.github/workflows/ci.yml` now runs the JVM tests and builds the debug APK (WO-008), but there is still no perf gate. (The README's old CI claim is fixed by the header note; that was the audit's flag 2, not this book.)

Corrections — drift note (verified, not a book error): no Drive book mentions Godot 4.7.2 (audit's Drive fullText search for "4.7.2" returned zero files), so version specifics in this book are unverified against 4.7.2. WO-002 measured the 4.7.2 AAR directly (`app/build.gradle.kts:140–148`) — trust the measurement, not the book, on 4.7.2-specific embedding detail.

Decisions for Glenn: none specific to this set.

---

## Android Background Work, Foreground Services, Sensors & Thermal (v1.1)

File: `docs/handbooks/android_background_sensors_thermal_complete_masterbook_v1_1.pdf` — 1,431,565 bytes, 12 pages, SHA-256 `e5bb632827d382a26…` (full hash in `manifest.json`). v1.1 only — the unversioned complete (1,431,496 bytes) is NOT placed; v1.1 is newer (Drive modified 2026-12-05T18:03Z vs 16:42Z) and is the version LexiForge placed.

Pack map:

- Pack 1 — Background Decision Tree: coroutines vs WorkManager vs UDT vs FGS vs AlarmManager.
- Pack 2 — FGS Types & 6-Hr Timeout: API 35–36 onTimeout(), dataSync / mediaProcessing, Play review.
- Pack 3 — WorkManager 2.12.0: enqueueUniqueWork, constraints, backoff, 10-min checkpoints.
- Pack 4 — Location & Raw GNSS: distance filtering, monotonic timestamps, GnssStatus, Play policy.
- Pack 5 — Hardware Sensors: TYPE_ROTATION_VECTOR, GeomagneticField, barometer, batching.
- Pack 6 — big.LITTLE Core Affinity: dynamic P-core count (cpuinfo_max_freq), ADPF, avoiding E-core stalls.
- Pack 7 — Thermal Headroom (API 36): getThermalHeadroom() 1 Hz rule, API 36 listener, shedding ladder.
- Pack 8 — Doze, Buckets & WakeLocks: Doze windows, Standby Buckets, bounded acquire(timeoutMs).
- Pack 9 — ADB Profiling & QA: force-idle, thermalservice, Perfetto, WorkManagerTestInitHelper.
- Pack 10 — Gallery, Decoder & Index: 4 blueprints, 22-row decoder, agent prompts, golden rules.

Fit — MediaSessionService FGS + thermal policy for the mixer WO:

- The mixer is shipped (WO-004): `audio/ThreeBusAudioMixer.kt` implements `AudioMixerEngine` (`domain/Contracts.kt:38–52`, 3-bus `setBusGains(voice, ambience, sfx)`), backed by `audio/StoryPlaybackService.kt` as a `MediaSessionService` with `androidx.media3:media3-session:1.4.1` in `app/build.gradle.kts`.
- The FGS permission is declared and the service is built: `app/src/main/AndroidManifest.xml` declares `FOREGROUND_SERVICE_MEDIA_PLAYBACK` and a `<service android:name=".audio.StoryPlaybackService" android:foregroundServiceType="mediaPlayback">` element.
- The blueprint promises the service twice, and neither exists yet: `docs/ARCHITECTURE_BLUEPRINT.md:45` ("Audio runs inside an Android `MediaSessionService` foreground service") and `:54` ("`StoryPlaybackService` continues audio seamlessly" when Godot pauses on background).
- Thermal policy exists and is the live half of this book's fit: `app/src/main/kotlin/com/sovereign/storyweaver/godot/ThermalPolicy.kt:12–14` (MODERATE+ → 15 FPS, particles off), `:23–27`, `evaluate()` at `:30–40`. Book Pack 7 (thermal headroom / shedding ladder) maps to it; Pack 2 (FGS types) maps to the unbuilt service.

Corrections: none found in this pass.

Decisions for Glenn: WO-004 number collision (audit flag 1) — RESOLVED: WO-004 is the mixer, WO-005 is the GGUF work; both shipped and on main.

---


---

## Open-Source Licensing, Commercial Compliance & SBOM Governance (10-Pack)

- **File:** `docs/handbooks/oss_licensing_compliance_sbom_masterbook_v1_2.pdf` — 1,502,228 bytes, 12 pages, SHA-256 `a1379f98a01d1aa31bc118a8989163955ed98b1153600c865b2815fc84481aca`
- **Source:** Google Drive folder `coding cheat sheets`, set folder id `1HK0khQ4KuBNpskjEEkDdlEZSiD6_Fd61`, PDF file id `1qUDdTdWyTasAEaBUIVh5jOKdPwTCqbSG` (downloaded 8 Dec 2026, md5 `490cc606ee65fd35da28d4e8a7791272` verified exact against Drive)
- **Rank:** Codex Brain check-in NEED-NEW (8 Dec 2026) — SW-4 live proof: no SBOM, no CI license gate, unattributed deps. Placed v1.2 only — the v1.1 and unversioned complete masterbooks are NOT placed.

### Pack map

- Pack 1 — License Taxonomy
- Pack 2 — Copyleft & Linking
- Pack 3 — AI Model & Weight Terms
- Pack 4 — Media, Fonts & Maps
- Pack 5 — Android Attribution
- Pack 6 — Polyglot Auditing
- Pack 7 — SBOM Standards (2026)
- Pack 8 — Dual-License & NOTICE
- Pack 9 — CI License & SBOM Gates
- Pack 10 — Gallery, Decoder & Index

### Fit (verified against live main `d93db6a`)

- `NOTICE` names exactly two third-party components: Mihon (Apache-2.0) and libarchive-android — verified live. Unattributed in `NOTICE`: the vendored llama.cpp runtime (`storyweaver_llama`, `app/build.gradle.kts` WO-005 comment), Godot `4.7.2.stable`, and `androidx.media3:media3-session:1.4.1`. Pack 5 (Android Attribution) and Pack 8 (Dual-License & NOTICE) are the fix material.
- No SBOM artifact exists on main (tree search for `sbom` returns nothing; the single code-search hit for `SBOM` is a mention inside `app/src/test/kotlin/com/sovereign/storyweaver/Wo003ImportTest.kt`, not an artifact). Pack 7 (CycloneDX 1.7 / SPDX 3.0) is greenfield.
- No CI license gate: live `.github/workflows/ci.yml` (verified in full) runs secret-scan grep, proxy pytest, `testDebugUnitTest` + `assembleDebug`, the 16 KB ELF gate, dead-asset check, and schema/manifest validation — no license/SBOM step. Pack 9 is greenfield; a gate is a future workflow change (token-blocked from this VM — workflow scope).
- Pack 3 (AI model & weight terms) applies to the WO-005 on-device narration path: vendored llama.cpp + shared GGUF store (`Documents/.Sovereign_GGUFs`) with no weight-license tracking in code. Pack 6 (polyglot auditing) covers the native `.so` blind spot the book flags — Gradle/pip scanners miss NDK C++ libraries.

### Corrections

- **C1 OVERCORRECTED — still wrong in v1.2.** Pack 6 labels both JUCE and Tracktion as GPLv3 ("Dual-licensed frameworks (JUCE/Tracktion GPLv3 vs. Commercial)"; "offer GPLv3 (not AGPLv3 — no SaaS network-use trigger)"). Right for Tracktion (GPL-3.0-or-later or commercial), WRONG for JUCE 9.0.5, which is AGPL-3.0-only or commercial — the AGPL network-use trigger DOES apply to JUCE. Do not cite GPLv3 for JUCE. No corrected Drive version exists; this README note is the erratum.
- **C3 STILL WRONG in v1.2.** Pack 9's printed Trivy fragment retains `scanners: "license"` + `severity: "HIGH,CRITICAL"` verbatim — license findings carry no severity. Do not copy the fragment as-is.
- **C2 PARTIALLY FIXED in v1.2.** Pack 9's workflow fragment now has `on: [pull_request, push]` and all three actions as `<40-char-commit-sha>` placeholders with "(never @v4/@v0/@master!)" warnings — but a placeholder is not a pin, and the fragment still lacks `name:`, `permissions:`, and step names. Resolve real SHAs before any gate lands.
- **C18 — unsourced framing.** Pack 7's "CISA 2026 elements" is unsourced; CISA's SBOM minimum-elements guidance is 2021. Treat the year as the book's framing, not a cited standard.

### Decisions for Glenn

- None for placement. The Pack 9 CI license/SBOM gate adoption (and its SHA-pinning) is a future work-order call, not a placement decision. No Drive rebuild is owed for C1/C3 — the errata above carry them until a corrected version exists.

---

## Offline Backup, Restore, Encrypted Portability & Schema Migration (10-Pack)

- **File:** `docs/handbooks/offline_backup_restore_encrypted_portability_complete_masterbook.pdf` — 1,299,748 bytes, 12 pages, SHA-256 `94cc3bc15206f2ca5d5483a076ae7bb28c3a57091d8dc8b068de6bc8b30a8fef`
- **Source:** Google Drive folder `coding cheat sheets`, set folder id `1zRF9LAsIUU-_cLMgyL7Cl05VedbWPTr-`, PDF file id `13SLvktVhGjraRM1wri8BF0EWw3HhGthL` (downloaded 8 Dec 2026, md5 `5b4ce0e1893d32cefa6481a8fdaf1a63` verified exact against Drive)
- **Rank:** Codex Brain check-in NEED-NEW (8 Dec 2026) — SW-8 live proof: two-database split with no export/import/backup path; uninstall loses all user state.

### Pack map

- Pack 1 — Archive Format & Zip-Slip
- Pack 2 — SQLite Hot Backups
- Pack 3 — Encrypted Portable .sbk
- Pack 4 — Android SAF Streaming
- Pack 5 — Atomic Staged Restore
- Pack 6 — Schema-Versioned Restore
- Pack 7 — Media Dedup & Paths
- Pack 8 — Android Auto Backup
- Pack 9 — Golden & Fuzz Restore CI
- Pack 10 — Gallery, Decoder & Index

### Fit (verified against live main `078be48e`)

- The two-database split this book backs up is shipped: `schema/book_content_v1.sql` (immutable books/chapters/sentences) vs `schema/user_state_v1.sql` (progress/bookmarks/notes/cast). Both are STRICT tables, executed verbatim by the JVM tests via sqlite-jdbc.
- No backup/restore path exists: tree search for `export`/`backup` returns only `godot_room/export_presets.cfg`; code search for `exportDatabase`/`importDatabase` returns 0 hits; the three `Backup` hits in Kotlin sources are mentions (`UserStateDatabase.kt`, `SharedGgufStore.kt`, `SharedGgufGrantStore.kt`), not an export/import implementation. Packs 1–6 are the build material for the missing path.
- Pack 4 (SAF streaming) maps to the existing import pattern: WO-003's `SafBookImporter` does temp-file streaming SHA-256 for book import — the same streaming shape, not yet applied to backup bundles.
- Pack 8 (Android Auto Backup) is explicitly opted out of: `app/src/main/AndroidManifest.xml:10` sets `android:allowBackup="false"`. Any Pack 8 adoption is a deliberate reversal of that manifest decision, not a default.
- Pack 6 (schema-versioned restore) has no migration to restore against yet: no schema migration exists on main (Pack 8 of the SQL book notes the same). The book is the discipline to adopt when the next schema version lands.
- Pack 3's encrypted portable format is the only encryption story for user state: the vault is not encrypted today (plain AndroidX bundled SQLite `2.5.0`; see the Security Hardening section's open SQLCipher question).

### Corrections

- **Argon2id is not in the Android SDK.** Pack 3 prescribes Argon2id (64 MiB, 3 iters) + AES-256-GCM for the portable `.sbk` format. On Android that needs a KDF dependency (Bouncy Castle / libsodium) — do not read it as stdlib-available. The zero-dependency floor is PBKDF2WithHmacSHA256 at 600k iterations.
- No other corrections in this pass.

### Decisions for Glenn

- None for placement. Where the backup lives (SAF user-chosen bundle vs Auto Backup reversal vs proxy-side copy) and whether the `.sbk` format adopts Argon2id-via-dependency or the PBKDF2 floor are work-order calls, not placement decisions.

---

## Android Graphics — Filament, Lottie & Compose Canvas (4-Pack)

- **File:** `docs/handbooks/android_graphics_filament_lottie_compose_canvas_complete_masterbook.pdf` — 785,299 bytes, 9 pages, SHA-256 `111f276cd33daac708d619da8a44a6a9ee016ee0dc422e68cea799759be10532`
- **Source:** Google Drive folder `coding cheat sheets`, set folder id `1AdGXyrP8UqAqyBb9L2f7F9a2Ht1oVktl`, PDF file id `1O53YCtdMyYUySDDx-gonJQtUbWG2RdOR` (downloaded 8 Dec 2026, md5 `f1c47f14a3e8837b9c23afd7dd28afbc` verified exact against Drive)
- **Rank:** Placement follow-on to the Codex Brain check-in (8 Dec 2026) — the graphics surface the reader UI does not yet use. Placed 4-pack only — the 10-pack complete box set (same Drive folder, subfolder `10-Pack Masterbook (Complete Box Set)`) is NOT placed.

### Pack map

- Pack 1 — Google Filament & .filamat PBR Materials
- Pack 2 — Lottie & DotLottie in Jetpack Compose
- Pack 3 — Jetpack Compose Canvas, DrawScope & AGSL
- Pack 4 — Visual Android Graphics Gallery & Master Index

### Fit (verified against live main `4e000ec1`)

- Filament is not used anywhere: code search for `Filament` returns 0 hits, and `app/build.gradle.kts` has no Filament dependency. Pack 1 is future-only material for any 3D/PBR surface (the Godot room is the current 3D surface, not Filament).
- Lottie is not a dependency: code search for `Lottie` returns 0 hits (the WO-009 splash that would have used it was reverted in PR #73) — the Layer 3 animated image "waits on (Lottie / Coil / animated WebP)". Pack 2 is the decision input for that WO-009 choice, not a description of shipped code.
- Pack 3 maps to the existing Compose UI surface: the whole UI is Compose (`compose-bom 2024.12.01`, `material3`), all four screens in `ui/` — but no DrawScope/AGSL code exists yet (code search for `DrawScope` returns 0 hits; the single `Canvas(` hit is in `ui/ReaderScreen.kt`). Pack 3 is the build material for custom Canvas/AGSL work (waveforms, gauges, reader HUDs).
- Pack 4 is the gallery/index for the set; no code to reconcile against.

### Corrections

- None found in this pass.

### Decisions for Glenn

- None for placement. The WO-009 splash was reverted (PR #73), so there is no open Lottie/Coil/animated-WebP call; this book remains reference material — it belongs to WO-009, not to this placement.
