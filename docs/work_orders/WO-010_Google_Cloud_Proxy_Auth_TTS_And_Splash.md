# WO-010: Google Cloud TTS, Google Sign-In + Postgres Proxy (Cloud Run), Qwen2.5-1.5B GGUF Pin & WO-009 Splash Asset Wiring

**Repo:** `C:\SovereignStoryWeaver` (`GhostMan612/SovereignStoryWeaver`)
**Build JDK:** `JAVA_HOME=C:\Users\612co\.jdks\jbr-21.0.11`
**Resolves:** Audit findings `M-02`, `M-03`, `M-05`, `m-01`, `m-15`, `D-01`, and `WO-009` splash drawable wiring.
**References:** `Metered AI Proxy, Trial Guardrails & Audio FinOps (10-Pack Masterbook)` & `Expressive Neural TTS, Realtime Voice & Barge-In (10-Pack Masterbook)`

## 1. Concrete Files, Interfaces & Invariants

1. **Proxy Auth & Google Play RTDN Verification (`M-02` / `m-15` — `proxy/app/auth.py`):**
   * Require `Authorization: Bearer <google_id_token>` on all metered endpoints (`/v1/entitlement`, `/v1/narrate/stream`, `/v1/qa`) and verify tokens server-side using `google-auth` (`id_token.verify_oauth2_token`) against configured `GOOGLE_OAUTH_CLIENT_ID` (deriving durable `uid` from Google `sub`, replacing factory-resettable `ANDROID_ID`).
   * Verify Google Pub/Sub push OIDC JWTs on `/v1/webhooks/play-rtdn` against `RTDN_PUBSUB_AUDIENCE` + service account email (reject unsigned requests with `401`).
   * Keep a clean dependency-injection seam so `pytest` injects deterministic test verifiers with zero network calls.

2. **Durable PostgreSQL Entitlement & Quota Store (`M-03` — `proxy/app/db.py`, `proxy/app/entitlements.py`, `proxy/Dockerfile`):**
   * Replace in-memory `_records: dict = {}` with a durable PostgreSQL repository (`DATABASE_URL` env var, SQL migration in `proxy/migrations/001_entitlements.sql` for `user_entitlements`, `daily_usage`, and `rtdn_seen_messages`), keeping an SQLite/in-memory test implementation for `pytest`.
   * Add a production-ready `proxy/Dockerfile` + `proxy/DEPLOY_CLOUD_RUN.md` (stateless Cloud Run container, Secret Manager env vars, zero hardcoded secrets).

3. **Google Cloud Text-to-Speech Adapter (`M-05` — `proxy/app/tts_google.py`):**
   * Implement `GoogleCloudTtsAdapter : UpstreamTtsAdapter` calling Google Cloud Text-to-Speech (`Neural2` voices for `STANDARD` / 10-day trial tier to leverage the 1M chars/mo free tier, with `Chirp 3 HD` / `Studio` mapping for `ULTRA` tier) mapped cleanly from `manifests/voice_profiles.json` (`narrator_warm_baritone`, `narrator_clear_alto`, `cast_expressive_tenor`, `cast_crisp_soprano`).
   * Output 24 kHz `LINEAR16` / `OGG_OPUS` matching the Android `ThreeBusAudioMixer` pipeline; keep `LocalMockTtsAdapter` active when `TTS_PROVIDER=mock` in dev/CI.
   * Replace `.invalid` release `PROXY_BASE_URL` in `app/build.gradle.kts` with a Gradle property / `local.properties` / env-driven `STORYWEAVER_PROXY_URL` (defaulting to a clean documented HTTPS placeholder only if unset, failing release builds if `.invalid` or non-HTTPS).

4. **Android Google Sign-In & Metered Prefetch Guard (`m-15`, `m-01`):**
   * Add Android Credential Manager (`androidx.credentials` + `googleid`) sign-in flow in `SettingsSheet.kt` (optional for the 100%-free onscreen reader; prompted only when starting the 10-day trial or enabling cloud voice/Q&A).
   * Store the signed-in session token safely (never in plaintext logs) and send `Authorization: Bearer <id_token>` on proxy calls.
   * **m-01 Prefetch Guard:** Set `PrefetchNarrationQueue` depth to `1` sentence ahead when using metered cloud `ProxyNarrationEngine` (vs. `2` for local/free TTS) so rapid skips do not burn Google Cloud TTS quota.

5. **Pin `Qwen2.5-1.5B-Instruct` `Q4_K_M` GGUF (`D-01`):**
   * Replace the unpinned `Qwen3.5-0.8B` (`"", null`) catalog entry with `Qwen2.5-1.5B-Instruct` (`qwen2.5-1.5b-instruct-q4_k_m.gguf`) including its verified Hugging Face download URL, exact byte size, and SHA-256 checksum (verified against the live upstream file before committing).

6. **Wire `WO-009` Splash Logo & Launcher Icons (`app/src/main/res/`):**
   * Integrate the provided `SovereignStoryWeaver_WO009_Splash_And_Icon_Assets.zip` (`drawable-nodpi/splash_logo.png`, `mipmap-*/ic_launcher*.png`, `values/splash_colors.xml` `#0F1628`) into the Android 12+ `SplashScreen` theme (`windowSplashScreenBackground = @color/storyweaver_splash_bg`, `windowSplashScreenAnimatedIcon = @drawable/splash_logo`) and `AndroidManifest.xml` launcher icons.

7. **Preserve All Prior Invariants:**
   * `androidx.sqlite:sqlite-bundled:2.5.0`, Godot `4.7.2.stable` (`0x4000` 16 KB ELF on all `.so` libs), `noCompress` `sovereign_room.pck` (`STORED`), hoisted single-mount Activity-root `GodotFragment`, explicit `startForeground()`, two-DB split, SQL spoiler barrier (`end_order <= cursor`), `allowBackup="false"`, strict no-cleartext release config, and zero API keys in repo or APK.

## 2. Explicit Edge Cases

* **Unsigned / Expired Token Rejection:** Proxy MUST reject missing, malformed, or expired Google ID tokens with `401` and unsigned RTDN webhooks with `401` (unit-tested in `pytest`).
* **Free Reader Stays Zero-Sign-In:** Users who decline Google Sign-In can still import and read EPUBs/CBZs, use bookmarks/notes, and view the static Godot room with zero prompts blocking reading.
* **Postgres Connection Safety:** Use parameterized SQL everywhere (`$1, $2` / bound params), handle unique `message_id` conflicts atomically on RTDN retries, and never log book prose, titles, or raw OAuth tokens.

## 3. Objective Exit Criteria

Run from `C:\SovereignStoryWeaver` with `JAVA_HOME=C:\Users\612co\.jdks\jbr-21.0.11`:

1. `pytest proxy/tests/` — 100% pass (all 19 existing tests + new tests for: Google ID token auth 401/200, unsigned RTDN 401 rejection, Postgres/SQLite durable entitlement persistence across restart, `GoogleCloudTtsAdapter` request payload & voice mapping with mocked HTTP transport, redacted log check).
2. `./gradlew testDebugUnitTest` — 100% pass (all 440 existing tests + new tests for: metered `PREFETCH_DEPTH = 1` vs local `2`, `Qwen2.5-1.5B-Instruct` catalog non-empty SHA-256 & URL validation, `FREE_READER` zero-sign-in/zero-network guarantee).
3. `./gradlew assembleDebug` & `./gradlew assembleRelease` — both succeed; `scripts/check_elf_alignment.py` passes `0x4000` on all `.so` libs and `pck` `STORED`; secret scan clean across `app/`, `godot_room/`, `proxy/`.
4. **Device Smoke (`ZT4222BMWN` Moto G 2025 + `7040016025040287` B160V):**
   * Cold-launch verifying the new `#0F1628` + golden storybook/orb splash screen and launcher icon render cleanly.
   * Verify free EPUB/CBZ reading works without signing in, and verify authenticated local proxy flow over `adb reverse tcp:8080 tcp:8080`.
   * Commit screenshots + clean `logcat` to `docs/evidence/WO-010/`, push to `main`, and verify GitHub Actions CI green.
