# SovereignStoryWeaver — Masterbook Gap Audit (read-only)

- **Date:** 6 Dec 2026 ~21:54 CST
- **Base:** remote main `cc125a8` — verified live via the GitHub connector
  (`list_commits`): WO-003 SAF EPUB/CBZ import + Library + ComicViewport
  landed 21:38 CST as a direct commit; WO-001 + WO-002 before it. 4 commits,
  0 PRs, 0 issues.
- **Brain:** Google Drive folder `coding cheat sheets`
  (id verified via Drive search), **49 set-folders inventoried by listing**
  — count verified by this audit, not quoted from another repo's audit.
- **Method:** repo stack inventoried from live code (tree via GitHub API,
  `app/build.gradle.kts`, `AndroidManifest.xml`, `domain/Contracts.kt`,
  `MainActivity.kt`, `schema/*.sql`, `proxy/app/main.py`,
  `godot_room/project.godot`, `.github/workflows/ci.yml`, README, blueprint,
  WO-001/002/003 docs, code search for every interface/dependency named
  below). Each Drive set's contents verified by listing its folder
  (20 sets sampled in full: all 5 StoryWeaver-specific 10-packs + 15
  reusable packs; all complete, 00–10 PDFs present). Read-only throughout:
  no Drive writes, no repo writes, no PRs, no branches. WO-004 builder
  work in `~/workspace/storyweaver/wo004-work/` untouched; WO-003/WO-004
  drafts untouched.

## Verdict

**No new masterbooks needed. Zero brain gaps.**

The brain already covers every real surface in this repo. The gap is
entirely **placement**: the repo holds **0 of 49 sets** — there is no
`docs/handbooks/` in the repo at all (verified from the recursive tree).
The blueprint itself names the 5 StoryWeaver 10-packs as its reference map
(`docs/ARCHITECTURE_BLUEPRINT.md` §3, README "Quickstart" step 3), and
none of them has ever been placed.

Secondary gap, same shape: **no local notes files exist for the five
StoryWeaver-specific sets** in `~/workspace/research_notes/` or
`~/workspace/knowledge/` (verified by full listing + grep). The generic
sets have notes (e.g. `local-ai-master-handbook-notes.md`,
`sql-sqlite-master-handbook-notes.md`, `godot4-master-handbook-notes.md`,
`play-billing-release-master-handbook-notes.md`,
`jetpack-compose-handbook-notes.md`); the five blueprint sets do not.
That is a notes gap, not a book gap — the books are on Drive.

Glenn's decision is therefore small: place books (in the ranked order
below), or don't — nothing needs authoring or commissioning.

## Repo surface inventory (live code, cc125a8)

| Surface | Live evidence | Drive set that covers it | Placed? |
|---|---|---|---|
| Compose UI (Reader, Library, ComicViewport, Settings) | `app/build.gradle.kts`: compose-bom 2024.12.01, material3; `ui/*.kt` | Jetpack Compose (10-Pack) | No |
| EPUB/CBZ/TXT import via SAF, Library, comic viewport | `data/SafBookImporters.kt`, `EpubParser.kt`, `CbzParser.kt`, `ui/LibraryScreen.kt`, `ui/ComicViewport.kt`, `data/ImageDownsampling.kt` | Ebook Reader Engines & Comic-Manga Panel-OCR (10-Pack) | No |
| Two-DB SQLite, FTS5 spoiler gate, STRICT, WAL | `schema/book_content_v1.sql`, `schema/user_state_v1.sql`; `androidx.sqlite:sqlite-bundled:2.5.0`; `data/SqliteFts5RagEngine.kt` | SQL & SQLite (4-Pack); Ebook Reader Pack 9; Spoiler-Safe RAG Pack 1 | No |
| Spoiler-safe Ask / RAG (FTS5-only today) | `domain/Contracts.kt`: `SpoilerSafeRagEngine` (interface only); `SqliteFts5RagEngine` | Spoiler-Safe Literary RAG (10-Pack) | No |
| Narration (interface only; no impl) | `Contracts.kt`: `NarrationEngine`, `DirectedSentence`, `VoiceEvent`; `manifests/voice_profiles.json`; `user_state`: `book_cast_overrides` | Expressive Neural TTS, Realtime Voice & Barge-In (10-Pack) | No |
| 3-bus mixer + MediaSessionService (interface only; no impl) | `Contracts.kt`: `AudioMixerEngine` (interface only); no Media3/AudioTrack/MediaPlayer/ExoPlayer/SoundPool anywhere in code (code search, 0 hits); `FOREGROUND_SERVICE_MEDIA_PLAYBACK` declared, no service | Adaptive Soundscapes, Generative SFX & Godot 4 Virtual Room Sync (10-Pack); Android Audio, Oboe & Whisper (10-Pack) | No |
| Godot 4 room (built) | `org.godotengine:godot:4.7.2.stable`; `godot_room/project.godot` (GLES3, 30 FPS); `godot/StoryWeaverGodotPlugin.kt`, `GodotVirtualRoomBridge.kt`, `ThermalPolicy.kt`, `VoiceRmsThrottle.kt`; `.pck` STORED | Godot 4 (4-Pack + 10-Pack box set); Godot 4 Profiling (10-Pack, v1.2) | No |
| Director / mood cues (interface only) | `Contracts.kt`: `DirectorEngine` (interface only) | Adaptive Soundscapes Pack 2 (LLM Director) | No |
| FastAPI proxy (skeleton only) | `proxy/app/main.py`: `/v1/health` + `/v1/narrate/preview-check` only; no TTS call, no billing, no quotas, no auth | Metered AI Proxy, Trial Guardrails & Audio FinOps (10-Pack); Python & API (4-Pack) | No |
| Trial / Play Billing (nothing built) | `Contracts.kt`: `EntitlementProvider` (interface only); no BillingClient dep; no trial table in `user_state_v1.sql` (only generic `audio_preferences`) | Metered AI Proxy Packs 2–4; Google Play Billing & Store Release Engineering (10-Pack) | No |
| Shared GGUF / on-device narration (WO-004, in flight, NOT in repo) | 0 hits for llama/GGUF/Media3/billing/okhttp in code search | On-Device AI & Local LLMs (4-Pack + 10-Pack box set) | No |
| Gradle / NDK / 16 KB | Gradle 8.9, AGP 8.7.3, compileSdk/targetSdk 35, minSdk 26, arm64-v8a only, `useLegacyPackaging=false` | Android Gradle KTS, NDK & 16 KB Compliance (10-Pack) | No |
| CI | `.github/workflows/ci.yml`: secret-scan grep + schema/manifest validation only | Git & GitHub Actions CI-CD (4-Pack + v1.1 box set); Testing & QA Master (4-Pack, v1.2 on Drive); Gradle Pack 9 | No |
| Security / zero-key APK | `allowBackup=false`; CI secret scan; no keys in code | Android Security Hardening (4-Pack) | No |
| Kotlin / coroutines / Flow | `kotlinx-coroutines-android:1.9.0`; `StateFlow` contracts | Kotlin & Android (4-Pack) | No |
| Future: hybrid RAG (FTS5 + sqlite-vec RRF + entity ledger, per blueprint §2) | Not in code (FTS5 only) | Spoiler-Safe RAG Pack 3; Offline Knowledge Graphs, sqlite-vec & Python ETL (10-Pack) | No |
| Future: panel OCR, CBR, PDF text | Schema accepts `PDF_TEXT`/`PDF_COMIC`/`CBR`; WO-003 covers EPUB/CBZ/TXT only; README promises PDF + CBR | Ebook Reader Packs 5–8, 10 (PdfBox named in Pack 1 + complete book, verified by Drive fullText search) | No |
| Future: Whisper ASR voice-Q&A input, Oboe native mixer | No mic code, no `RECORD_AUDIO`, no native code | Android Audio Packs 2–4, 7, 8 | No |
| Future: procedural assets / LUFS targets (-16/-28/-22) | `manifests/assets_manifest.json` (procedural fallbacks named, no real `.ogg` files yet) | Generative Asset Forge (10-Pack, Packs 4, 6, 7); Adaptive Soundscapes Pack 9 | No |
| Future: FGS playback + thermal | `ThermalPolicy.kt` exists; no service | Android Background Work, Foreground Services, Sensors & Thermal (10-Pack) | No |

## Ranked placement gaps (all PLACEMENT, none BRAIN)

Order is by real risk to the next work, not by book size. All five
blueprint sets first — they are the repo's own reference map — then the
packs the live code already depends on.

1. **Ebook Reader Engines & Comic-Manga Panel-OCR Pipelines (10-Pack)** —
   HIGHEST. The core reader surface; WO-003 just landed built from it
   without a placed copy. Packs 1–2 (ingestion/EPUB parser), 5 (CBZ/CBR/PDF
   streaming bitmap cache), 9 (two-database split) map 1:1 to shipped
   code; Packs 6–8, 10 (panel segmentation, speech-bubble OCR, golden
   test suite) are the next import work (panel OCR, CBR, PDF text).
2. **Adaptive Soundscapes, Generative SFX & Godot 4 Virtual Room Sync
   (10-Pack)** — Pack 1 (three-bus mixer), Pack 6 (Godot 4 Android
   embedding / Kotlin bridge), Pack 9 (asset manifest + procedural
   fallbacks), Pack 10 (thermal/battery QA) are the next WO's working
   material; Pack 2 (LLM Director) covers the unbuilt Director.
3. **Expressive Neural TTS, Realtime Voice & Barge-In (10-Pack)** —
   Pack 1 (NarrationEngine provider abstraction) is the exact interface
   in `Contracts.kt`; Pack 6 (Media3/MediaSession lockscreen) and Pack 8
   (audio-text sync / word highlighting) are the narration build's
   critical path; Pack 7 (multi-character voice casting) maps to
   `book_cast_overrides` in the schema.
4. **Spoiler-Safe Literary RAG & Strict Grounding Guardrails (10-Pack)**
   — Pack 1 (position-gated SQLite RAG) is the shipped FTS5 gate;
   Packs 3 (hybrid RRF), 5 (entity ledger), 10 (anti-spoiler eval
   harness / CI) are the production RAG the blueprint promises.
5. **Metered AI Proxy, Trial Guardrails & Audio FinOps (10-Pack)** —
   the proxy is a two-endpoint skeleton; Packs 1–4, 7 (zero-key proxy,
   trial state machine, RTDN verification, Play Integrity, quota
   metering) are the whole premium path, none of it built yet.
6. **On-Device AI & Local LLMs (4-Pack + 10-Pack box set)** — WO-004
   (in flight) needs Pack 1 (GGUF/quant/KV), Pack 5 of the box set
   (Android NDK llama.cpp, threads, thermal & OOM), Pack 8 (offline
   model delivery, SHA-256, storage hygiene), Pack 9 (benchmarking,
   peak RSS, CI model gates).
7. **Jetpack Compose (10-Pack)** — the entire UI surface is Compose;
   Pack 4 (architecture/StateFlow/offline data) and Pack 5 (testing/ADB
   QA/release hardening) are the most-used.
8. **Godot 4 (4-Pack + 10-Pack box set)** — Pack 8 of the box set
   (Android export, 16 KB ELF) is the evidence base for the repo's
   16 KB hard invariant; Pack 7 (.pck vaults & memory) for the STORED
   pack. See drift note below.
9. **SQL & SQLite (4-Pack)** — Pack 2 (FTS5, JSONB, sqlite-vec) and
   Pack 3 (WAL PRAGMAs, migrations) map to the two databases.
10. **Android Gradle KTS, NDK & 16 KB Compliance (10-Pack)** — Pack 6
    (16 KB page-size compliance), Pack 5 (NDK/CMake, for the future
    llama.cpp native leg), Pack 9 (Android CI-CD, 16 KB gates).
11. **Google Play Billing & Store Release Engineering (10-Pack)** —
    billing is entirely unbuilt; Pack 1 pins Play Billing Library 9.1,
    Pack 3 covers offline-first entitlements / dual flavors, Pack 4
    subscriptions + RTDN.
12. **Android Audio, Oboe & Whisper ASR (10-Pack)** — future Oboe
    native mixer (Packs 2–4, 8) and Whisper Q&A input (Pack 7).
13. **Testing & QA Master (4-Pack)** — 28 JVM tests exist, but there is
    no QA run-file discipline (`docs/qa/` does not exist) and no
    device-test CI gates; Drive holds **v1.2** (and v1.1 — use v1.2).
    Pack 7 (AI/RAG/agent evaluation, golden sets) fits the spoiler gate.
14. **Android Security Hardening (4-Pack)** — zero-key invariant,
    `allowBackup=false`, SAF storage; the CI secret scan is a grep.
15. **Python & API (4-Pack)** — FastAPI proxy skeleton (Pydantic v2,
    async, streaming).
16. **Git & GitHub Actions CI-CD (4-Pack + v1.1 box set)** — the live
    CI workflow is minimal (see flag below); Pack 2/3 cover workflows
    and CI security.
17. **Offline Knowledge Graphs, sqlite-vec & Python ETL (10-Pack)** —
    future hybrid RAG only (Packs 3, 4, 8: sqlite-vec on Android).
18. **Generative Asset Forge (10-Pack)** — procedural art/audio QA for
    the room and assets manifest (Packs 4, 6, 7: LUFS, content-QA CI).
    Lower priority; the manifest's procedural fallbacks are named but
    no real assets exist yet.
19. **Godot 4 Profiling, Mobile Frame Budgets & Asset Optimization
    (10-Pack, v1.2)** — frame budgets / thermal for the room; the room
    is a lightweight 2D scene, so lower priority now.
20. **Android Background Work, Foreground Services, Sensors & Thermal
    (10-Pack)** — MediaSessionService FGS + thermal policy for the
    mixer WO.

### Checked and cleared (NOT gaps — do not commission or place for this repo)

Federal Trust Accounting, Federal & Indigenous Archival Records, Transit
GTFS, OSINT Engineering, Offline Mesh/CRDT, Sensors/GNSS/CameraX,
ZDoom-GZDoom, Dart & Flutter, Flutter Play Billing, React & Tailwind,
TypeScript/MCP Servers, Docker & Local DevOps, HTML/CSS/JS, Windows
Desktop Packaging, Tracktion Engine & AI DAW, C++ & JUCE Audio,
Multimedia Tagging/MediaStore/FFmpeg (Tagger-oriented; Whisper overlap
is already covered by Android Audio Pack 7), Offline Document Publishing
(export — this repo reads books, it does not publish them), Offline
Backup/Restore (no backup surface in the product model;
`allowBackup=false` is deliberate), MCP Servers & Agent Orchestration,
Performance Profiling (generic; Godot Profiling covers the room),
Android Graphics Filament/Lottie (room is Godot), Geospatial/MapLibre
(no maps), TypeScript & Node.js (proxy is Python).

## Brain-gap candidates checked and cleared

- **PDF text extraction:** cleared. Drive fullText search for `PdfBox`
  hits Ebook Reader Pack 1 and the complete masterbook — the book names
  the tool. No new book needed for the PDF leg.
- **Godot 4.7.2:** partial drift note, not a gap. Drive fullText search
  for `4.7.2` returns **zero** files — no book mentions the repo's pinned
  Godot version. The topics are covered (Godot 10-pack Pack 8: Android
  export + 16 KB ELF; Godot Profiling v1.2), but 4.7.2-specific embedding
  detail is unverified from the books; verify against the 4.7.2 AAR
  (as WO-002 already did by measurement) rather than trusting the books
  on version specifics.
- **Testing & QA v1.1 vs v1.2:** Drive holds both; v1.2 is current.
  Place v1.2.
- **Play Billing Library pin:** the book's Pack 1 title pins 9.1; the
  repo has no billing code, so there is no drift to reconcile — 9.1 is
  the pin to use when billing is built.

## Flags found during the audit (not brain gaps, but Glenn should know)

1. **WO-004 numbering collision.** The landed `docs/work_orders/
   WO-003_SAF_Epub_Cbz_Library_Comic_Viewport.md` says WO-004 wires
   "the 3-bus audio mixer shell and `MediaSessionService`". The GGUF /
   on-device-narration work is also called WO-004 (in
   `~/workspace/storyweaver/shared-gguf-draft-WO.md` and the parent
   brief). Two different scopes, one number. Decide: renumber GGUF to
   WO-005, or fold the mixer into the GGUF WO — before either lands.
2. **README overstates the CI gates.** README's layout line says
   `ci.yml` covers "secret scan, schema, unit tests, APK". The live
   `ci.yml` (verified) runs only the secret-scan grep and the
   schema/manifest validation — no unit-test job, no APK build.
   (The 28 JVM tests exist; CI just doesn't run them.)
3. **WO-003 commit message overstates the mixer.** The `cc125a8`
   message says "3-bus audio mixer shell" landed; in code, the mixer is
   interface-only (`AudioMixerEngine` in `Contracts.kt`, no
   implementation, no Media3 dependency, no audio playback class at
   all). The landed WO-003 doc is honest about this (mixer is WO-004's
   job); the commit message is not. The parent brief's "Media3 3-bus
   mixer shell" phrasing repeats the commit message — there is no
   Media3 in this repo.
4. **No trial/entitlement storage yet.** `EntitlementProvider` is
   interface-only and `user_state_v1.sql` has no trial table; the
   10-day trial has nowhere to persist. The Metered Proxy book
   (Pack 2, trial state machine) covers the design when it is built.

## Decisions needed from Glenn

1. **Place books?** If yes, in the ranked order above (1–5 first — they
   are the blueprint's own reference map and the next WOs' working
   material). Placement is the usual pattern: PDF under
   `docs/handbooks/` + README index section, one draft PR per set,
   sequential merges (README index collisions). Nothing to author.
2. **Distill notes for the five blueprint sets?** The books are on
   Drive, but no local notes files exist for them (unlike the generic
   sets). Optional; useful if other agents will work from notes rather
   than PDFs.
3. **WO-004 number** (flag 1 above) — mixer or GGUF, not both.
