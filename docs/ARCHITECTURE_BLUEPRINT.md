# SovereignStoryWeaver — Phase 0 Master Architecture Blueprint

**Repo:** `https://github.com/GhostMan612/SovereignStoryWeaver`  
**Local Path:** `C:\SovereignStoryWeaver`  
**Target Stack:** Native Kotlin / Jetpack Compose Android + Embedded Godot 4 Virtual Room + Thin Python FastAPI Proxy  
**Primary Hardware Gate:** Motorola Moto G (2025) (`arm64-v8a`, 16 KB ELF page alignment mandatory)

## 1. Hard Architectural Invariants

1. **Two-Database Isolation:**
   - `book_content.db` holds immutable parsed books/comics, sentence coordinates (`global_order`), FTS5 index, comic panel rects, temporal entity facts, and cached Director cues. It can be dropped and re-indexed at any time without losing user work.
   - `user_state.db` holds mutable user reading cursors, bookmarks, notes, cast voice overrides, and audio preferences. It is keyed by source-file SHA-256 `book_id` so re-importing a book preserves progress.
2. **Hard SQL Spoiler Barrier:**
   - Every RAG and entity-ledger query MUST enforce `WHERE end_order <= :currentGlobalOrder` (or `source_order <= :currentGlobalOrder`) at the SQLite layer—never solely via prompt instructions.
   - Post-generation output verification checks that no cited order exceeds `currentGlobalOrder` and no unseen-future proper noun leaked from model weights.
3. **Zero-Key Android Client:**
   - Zero third-party AI API keys (`sk-`, `xi-api-key`, `AIza`, etc.) may ever exist in the APK or repository.
   - All premium TTS, Director, SFX generation, and voice Q&A calls route through the thin FastAPI proxy, which enforces Google Play Billing / 10-day trial entitlements and daily/monthly quotas.
   - The 100%-free onscreen reader and static virtual room make **zero** cloud calls.
4. **3-Bus Audio Mixer Priority:**
   - Voice Bus (`-16 LUFS`, master priority) sidechain-ducks Ambient Bed (`-28 LUFS`, `-8` to `-12 dB` duck) and Spot SFX (`-22 LUFS`), followed by a `-1.0 dBFS` soft-clip limiter.
   - Audio runs inside an Android `MediaSessionService` foreground service, completely decoupled from the Godot 4 visual lifecycle.
5. **Godot 4 as a Lightweight Reactive Room (Not App Owner):**
   - Kotlin/Compose owns navigation, SAF file import, SQLite, audio playback, and billing.
   - Godot 4 (`GodotFragment`, Compatibility/GLES3 renderer, capped at 30 FPS) renders the cozy virtual reading room and receives throttled JSON mood events and 20 Hz voice-RMS amplitude signals via `StoryWeaverGodotPlugin`.
   - When the screen locks or the app backgrounds (`onStop`), Godot pauses rendering (`0%` GPU/CPU) while `StoryPlaybackService` continues audio seamlessly.
   - Devices with low RAM (< 3 GB) or users choosing Minimal Mode fall back cleanly to a pure Compose backdrop via `VirtualRoomBridge`.
6. **Manifest-Driven Assets:**
   - `manifests/assets_manifest.json` defines every ambient loop, spot SFX, and room preset with identical filenames for procedural placeholders and final studio assets.
7. **Shared GGUF Store (WO-005, SPEC v1):**
   - One hidden folder `.Sovereign_GGUFs` inside Documents
     (`/storage/emulated/0/Documents/.Sovereign_GGUFs`), reached only
     through SAF. The user picks the folder itself as the tree (a subfolder
     pick, which the picker allows); the app never creates a folder
     elsewhere, never falls back to any other parent, never uses
     `MANAGE_EXTERNAL_STORAGE`.
   - SHA-256 verification runs before the first load of any file the index
     does not already mark verified; a mismatch refuses the load, never a
     fallback. Unrecognized files are listed, never suggested, never loaded.
   - Models load via file descriptor (`/proc/self/fd/<n>` to llama.cpp);
     the fd is held for the model's lifetime. A model is never copied into
     app-private storage for loading.
   - The local model directs narration only (expressive phrasing + pauses
     for the sentence being read); Android TTS is what actually speaks.
     The direction prompt contains only the current sentence — the spoiler
     barrier (§1.2) holds for the local model exactly as for the proxy.

## 2. Narrow Interface Boundaries

All external providers and engines sit behind 7 interfaces in `com.sovereign.storyweaver.domain.Contracts`:

| Interface | MVP / Test Implementation | Production Implementation |
| --- | --- | --- |
| `BookImporter` | JVM test doubles (fixture zips over `EpubParser`/`CbzParser`) | `SafBookImporter` (shipped WO-003): EPUB2/3 (`EpubParser`), CBZ (Zip), CBR/CB7 (libarchive), TXT; comic OCR via ML Kit (shipped WO-007, not LiteRT). PDF import is roadmap. |
| `NarrationEngine` | `FakeSineNarrationEngine` / `AndroidTtsFallback` | Proxy Streaming Neural TTS (2-sentence prefetch); on-device path (WO-005): `LocalNarrationEngine` — local GGUF directs (phrasing + pauses), Android TTS speaks; TTS-only degradation when no model is loaded |
| `DirectorEngine` | `RuleBasedMoodDirector` | Proxy Fast-LLM JSON Director (cached per chapter) |
| `AudioMixerEngine` | `ThreeBusAudioMixer` (Kotlin `AudioTrack` 3-bus, shipped WO-004) | `ThreeBusAudioMixer` — no native Oboe C++ mixer exists |
| `SpoilerSafeRagEngine` | `SqliteFts5RagEngine` (`end_order <= cursor`, shipped) | Hybrid FTS5 + `sqlite-vec` RRF + entity ledger (roadmap — not shipped) |
| `VirtualRoomBridge` | `ComposeFallbackRoomBridge` | `StoryWeaverGodotPlugin` (`GodotFragment` bridge) |
| `EntitlementProvider` | `ProxyEntitlementProvider` (server + persisted offline math, shipped WO-006) | `ProxyEntitlementProvider` + Play RTDN via the proxy |

## 3. Masterbook Reference Map (`docs/handbooks/` — in-repo PDFs)

- **TTS & Realtime Voice:** `Expressive Neural TTS, Realtime Voice & Barge-In (10-Pack Masterbook)`
- **Soundscapes & Godot 4 Room:** `Adaptive Soundscapes, Generative SFX & Godot 4 Virtual Room Sync (10-Pack Masterbook)`
- **EPUB & Comic/Manga OCR:** `Ebook Reader Engines & Comic-Manga Panel-OCR Pipelines (10-Pack Masterbook)`
- **Spoiler-Safe Grounding:** `Spoiler-Safe Literary RAG & Strict Grounding Guardrails (10-Pack Masterbook)`
- **Proxy, Trial & FinOps:** `Metered AI Proxy, Trial Guardrails & Audio FinOps (10-Pack Masterbook)`
- **Existing Reusable Packs:** `Android Audio, Oboe & Whisper ASR`, `Android Gradle KTS, NDK & 16 KB Compliance`, `Offline Knowledge Graphs, sqlite-vec & Python ETL`, `Google Play Billing & Store Release Engineering`, `Godot 4 Profiling, Mobile Frame Budgets & Asset Optimization`.
