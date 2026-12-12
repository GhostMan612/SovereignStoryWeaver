# Decisions — 12 Dec 2026 (grill round)

Glenn answered the eight open decision questions. These close G-01–G-08
(see `docs/REPO_STATE.md`) and supersede "undecided" wording in older state
snapshots.

| # | Decision | Answer | Where it lands |
|---|---|---|---|
| G-01 / D-01 | Qwen GGUF build | Keep the **bartowski** `Qwen2.5-1.5B-Instruct` Q4_K_M build (986,048,768 B, SHA-256 `1adf0b11…c3370`) | Pinned in `ai/SharedGgufModels.kt` + test |
| G-02 / M-02 | Proxy auth | **Google ID token** (`Authorization: Bearer`), uid = Google `sub`; RTDN via **Pub/Sub OIDC** | `proxy/app/auth.py` (shipped) |
| G-03 / M-03 | Durable store | **PostgreSQL** on Cloud Run (`DATABASE_URL`); SQLite/in-memory for tests | `proxy/app/db.py` + `migrations/` (shipped) |
| G-04 / M-05 | TTS + release domain | **Google Cloud TTS**; release URL = the **Cloud Run default `*.run.app`** URL for now (no custom domain) | `proxy/app/tts_google.py` (shipped); URL set at first deploy |
| G-05 / M-08 | CI proxy scan | `proxy/` included in the CI secret scan | `.github/workflows/ci.yml` (shipped) |
| G-06 / m-03 | Cast-voice spoiler rule | Offer a per-character voice **only for characters already introduced in unlocked text** (first `entity_facts.source_order` ≤ reading cursor) | Rule recorded; cast UI not built |
| G-07 / m-15 | Account identity | **Google Sign-In** (durable `sub`); signed-out use stays `ANDROID_ID`-keyed for the free reader | `auth/GoogleSignIn.kt` (shipped) |
| G-08 | Voice-pack store | **`Documents/.Sovereign_Voices`** (sibling of `.Sovereign_GGUFs`) | Recorded; voice-pack feature not built |

## Also decided this round

- **Upload keystore:** keep `C:\Users\612co\.android\storyweaver-upload.jks`
  (alias `storyweaver-upload`); Glenn backs up the keystore and the
  passwords in `local.properties`. Release signing is wired.
- **WO-009 splash:** the revert (PR #73, `a2cb9b7`) is **final**. Launcher
  icons stay; the splash screenshots in WO-010 evidence are historical.
- **Billing:** the 10-day free trial attaches to **Standard only**; Ultra is
  paid from day one. Real product IDs are still to be created in Play
  Console (upgrade UI stays hidden while they are unset).
- **Privacy policy:** host on **GitHub Pages** and use the repo contact
  channel. Draft: `docs/PRIVACY_POLICY.md`.
