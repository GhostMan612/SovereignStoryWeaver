# WO-010 Evidence

> Historical note (12 Dec 2026): the WO-009 splash was reverted on main by
> PR #73 (`a2cb9b7`), so the splash screenshots and "splash logo renders"
> lines below describe a build that is no longer on main. The launcher
> icons and all non-splash WO-010 work remain. Decision record:
> `docs/state/specs/decisions-2026-12-12.md`.

Executed 8 Dec 2026 on `C:\SovereignStoryWeaver`, `JAVA_HOME=C:\Users\612co\.jdks\jbr-21.0.11`.

## Gates

| Gate | Result |
|---|---|
| `pytest proxy/tests/` | **25 passed** (19 existing + 6 WO-010: auth 401/200, RTDN 401, SQLite durability across restart, Google TTS payload/voice mapping, ULTRA voice) |
| `./gradlew testDebugUnitTest` | **445 passed / 0 failed** (440 + 5 WO-010: Qwen pin, metered prefetch 1 vs local 2, proxy URL never `.invalid`, zero-sign-in policy, session `sub` parsing) |
| `./gradlew assembleDebug` | success |
| `./gradlew assembleRelease` | success (R8) |
| `scripts/check_elf_alignment.py` (debug + release) | every `.so` LOAD `0x4000`; `sovereign_room.pck` STORED; 0 failures |
| Secret scan (`app/`, `godot_room/`, `proxy/`) | clean |
| Release URL check | release DEX has no `.invalid`; uses the HTTPS placeholder/config URL. `-PSTORYWEAVER_PROXY_URL=https://proxy.invalid` and `http://…` both fail the build (verified). |

## Qwen pin (D-01) — verified live

`bartowski/Qwen2.5-1.5B-Instruct-GGUF`, file `Qwen2.5-1.5B-Instruct-Q4_K_M.gguf`:
986,048,768 bytes, HF LFS SHA-256
`1adf0b11065d8ad2e8123ea110d1ec956dab4ab038eab665614adba04b6c3370`
(from `https://huggingface.co/api/models/bartowski/Qwen2.5-1.5B-Instruct-GGUF/tree/main`, checked 2026-12-08).

## Device smoke

- **B160V (`7040016025040287`)** - debug AND signed-release builds:
  cold launch clean, WO-009 splash logo renders (`b160v_release_splash.png`),
  launcher icon resources packaged (`launcher_icon_badging.txt`), free
  EPUB/comic reading with **no sign-in prompt**, guided comic view opens
  (`b160v_release_comic.png`), clean logcat (`logcat_clean.txt`).
- **Moto G 2025 (`ZT4222BMWN`)** - **not attached** during this run; that leg
  is flagged missing (no handset to run it on).

## Flagged / not runnable here

- **Authenticated proxy device leg** (`adb reverse` + signed-in flow): the
  device has no Google account/`GOOGLE_OAUTH_CLIENT_ID` configured, so an ID
  token cannot be minted in this environment. The auth contract is instead
  covered by pytest with injected verifiers (missing/malformed/expired -> 401,
  valid -> 200, unsigned RTDN -> 401) and the durable store is proven across
  a simulated restart. The Cloud Run/Play RTDN deployment steps are in
  `proxy/DEPLOY_CLOUD_RUN.md`.
- **Cloud TTS live call**: needs Google credentials; adapter payload/voice
  mapping is tested with a mocked client. `TTS_PROVIDER=mock` remains the
  dev/CI default.

## Moto G leg (added 9 Dec 2026)

- **Moto G 2025 (`ZT4222BMWN`)** attached later: signed-release build installed, cold launch clean, WO-009 logo splash renders (`moto_g_release_splash.png`), clean logcat. The device was in personal use (another app took the foreground afterwards), so only the launch leg was captured.

