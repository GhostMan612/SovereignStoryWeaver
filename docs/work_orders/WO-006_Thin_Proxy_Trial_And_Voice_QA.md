# WO-006: Thin FastAPI Metered Proxy, 10-Day Trial Entitlement & Spoiler-Safe Voice Q&A

**Repo:** `C:\SovereignStoryWeaver` (`GhostMan612/SovereignStoryWeaver`)  
**Build JDK:** `JAVA_HOME=C:\Users\612co\.jdks\jbr-21.0.11`  
**Note:** `WO-005` is reserved for the in-flight `wo-005-shared-gguf-on-device-narration` branch.  
**References:** `Metered AI Proxy, Trial Guardrails & Audio FinOps (10-Pack Masterbook)` (Packs 1, 2, 4, 7, 8, 9) & `Spoiler-Safe Literary RAG & Strict Grounding Guardrails (10-Pack Masterbook)` (Packs 4, 8, 9, 10)

## 1. Concrete Files, Interfaces & Invariants
1. **Thin Metered Proxy (`proxy/app/`):**
   - Stateless FastAPI service with zero prose persistence and redacted logging (log only `uid_hash`, `char_count`, `voice_tier`, `ttfb_ms`, `cache_hit` — **never** log book text, titles, or Q&A transcripts).
   - **Entitlement & 10-Day Trial State Machine (`proxy/app/entitlements.py`):** Server-side states (`FREE_READER`, `TRIAL_ACTIVE`, `PREMIUM_ACTIVE`, `GRACE_PERIOD`), 10-day trial clock, daily trial caps (60 min/day narration, 25 Q&A turns/day), and idempotent Google Play RTDN webhook handler (`/v1/webhooks/play-rtdn`) deduplicated by `message_id`. (M-03: the store is an **in-memory skeleton** — `EntitlementStore` keeps records in a dict, so a proxy restart resets trials, quotas, and RTDN dedupe. The state machine is authoritative only within one process lifetime; a durable backing store is a pre-deployment item.)
   - **Endpoints (`proxy/app/main.py`):**
     - `GET /v1/entitlement` — returns tier, `trial_days_remaining`, and quota state (`OK`, `WARN_80`, `EXCEEDED`).
     - `POST /v1/narrate/stream` — verifies entitlement/quota, resolves `voice_profile_id` from `manifests/voice_profiles.json`, streams 24 kHz PCM via swappable `UpstreamTtsAdapter` (ship deterministic `LocalMockTtsAdapter` — mock sine-tone audio, not a real voice — for zero-key CI/local dev + env-var cloud adapter interface; a real upstream + domain are Glenn's call, M-05).
     - `POST /v1/qa` — accepts **only** client-retrieved excerpts (`<= 2,500` tokens total) + user question, applies the strict closed-world text-only system prompt, and returns `GroundedReply(spoken_text, cited_orders)`.
2. **Android Proxy Client & Entitlement (`app/src/main/kotlin/com/sovereign/storyweaver/network/`):**
   - Implement `ProxyEntitlementProvider : EntitlementProvider` and `ProxyNarrationEngine : NarrationEngine` (TLS-only base URL via `BuildConfig`, 10 s per-read timeout, exponential backoff, graceful fallback to `AndroidLocalTtsNarrationEngine` when offline or on `FREE_READER`).
   - **Hard Invariant:** On `FREE_READER` (or expired trial), the onscreen EPUB/CBZ reader, bookmarks, notes, and static Godot room make **zero** proxy calls and stay 100% unlocked.
3. **Spoiler-Safe Interactive Voice Q&A (`app/src/main/kotlin/com/sovereign/storyweaver/qa/VoiceQaCoordinator.kt`):**
   - Triggered by tapping the Godot **Companion Orb** (`requestVoiceTurn()`), TalkBack mirror button, or Ask-AI voice trigger (Push-to-Talk first — no always-on Bluetooth SCO downgrade).
   - Flow: pause narration + duck ambient bed `-18 dB` -> `CompanionVisualState.LISTENING` -> capture speech via `SpeechRecognizer` (or typed Ask bar fallback) -> `CompanionVisualState.THINKING` -> `SqliteFts5RagEngine.searchUpToCursor(bookId, query, currentGlobalOrder)` -> `/v1/qa` -> `verifyNoSpoilerLeak(reply, cursor, unseenFutureEntities)` -> speak reply on Bus 1 -> resume narration with 1.5 s rewind.
   - Maintain cursor-bound `VoiceQaSession` (max 4 turns; auto-clears if reading cursor advances `> 20` sentences).
4. **Trial Status UI (`SettingsSheet.kt`):**
   - Compact **Account / Trial** row inside the existing Settings bottom sheet showing tier (`Free Reader`, `10-Day Trial — X days left`, `Premium`) plus a debug-only toggle to simulate Trial Active vs. Expired Revert.
5. **Preserve All `WO-001`–`WO-004` Invariants:**
   - `androidx.sqlite:sqlite-bundled:2.5.0`, Godot `4.7.2.stable` 16 KB (`0x4000`) alignment, `noCompress` `sovereign_room.pck`, hoisted Activity-root `GodotFragment` with container-existence gate, `StoryPlaybackService` explicit `startForeground`, two-DB split, SQL spoiler barrier, and zero API keys in APK.

## 2. Explicit Edge Cases
- **Post-Generation Spoiler Trap:** `verifyNoSpoilerLeak()` blocks any reply containing `citedOrder > cursor` or any proper noun from `unseenFutureEntities`, substituting `"That hasn't come up yet in what we've read so far."`
- **Zero-Evidence Fast Refusal:** If `SqliteFts5RagEngine` returns 0 hits and the query isn't a recency recap, refuse locally without calling `/v1/qa`.
- **Quota Mid-Sentence Grace:** Hitting 100% daily trial quota finishes the active sentence cleanly before switching to free/local mode.
- **Prefetch Quota Trade-off (m-01):** `PrefetchNarrationQueue` pre-renders 2 sentences ahead through the metered proxy, so prefetched sentences are charged even when a seek/pause drops them unheard, and their text leaves the device before the user reads it. Accepted trade-off for now; revisit when quota is charged on playback rather than on stream.
- **CI Coverage:** Add `pytest proxy/tests/` to `.github/workflows/ci.yml`.

## 3. Objective Exit Criteria
Run from `C:\SovereignStoryWeaver` with `JAVA_HOME=C:\Users\612co\.jdks\jbr-21.0.11`:
1. `pytest proxy/tests/` — 100% pass (10-day trial start/expiry, quota `OK -> WARN_80 -> EXCEEDED`, RTDN idempotency, redacted-log check, `/v1/narrate/stream` + `/v1/qa` mock contracts).
2. `./gradlew testDebugUnitTest` — 100% pass (all 38+ existing tests + `verifyNoSpoilerLeak` trapping `Clementine`/`emberglass` at Ch. 1 cursor, `VoiceQaSession` 4-turn & cursor-advance reset, zero-evidence fast refusal, `FREE_READER` zero-network check).
3. `./gradlew assembleDebug` — exits 0; all `.so` remain `0x4000`; secret scan clean.
4. **Device Smoke (`ZT4222BMWN` Moto G 2025 / `7040016025040287` B160V):** Run local proxy via `adb reverse tcp:8080 tcp:8080`; tap Companion Orb mid-narration; verify `-18 dB` duck, grounded Ch. 1 answer, safe refusal on Ch. 3 `"What is emberglass?"`, clean resume, and clean Trial Expired revert to free reader. Commit screenshots + logcat + pytest output to `docs/evidence/WO-006/`.
