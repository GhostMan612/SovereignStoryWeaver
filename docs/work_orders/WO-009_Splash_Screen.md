# WO-009 — Custom startup splash screen (HuntingDog P6 template)

**Base:** main `518f536` (WO-008). **Template:** HuntingDog P6, read live
from `GhostMan612/HuntingDog` main — not copied assets, structural mirror
only. **Authorisation:** Glenn, main chat 7 Dec 2026 ~22:16 CST (every
app gets a custom startup splash; HuntingDog P6 is the template).

## What was found live (before building)

- No splash of any kind: no `themes.xml`, no `colors.xml`, no drawables,
  no `mipmap/`, no `installSplashScreen`, no `core-splashscreen` /
  Lottie / Coil dependency. `res/` held only
  `xml/network_security_config.xml`.
- `AndroidManifest.xml`: application theme was the platform
  `@android:style/Theme.Material.NoActionBar`; no `android:icon` at all.
- `MainActivity.setContent` already had a `loading` state rendering a
  bare `Text("Loading seed book…")` — the Layer 3 slot.
- Reader themes (Copy-D D5, `ui/ReadingTheme.kt`): Day / Night / Sepia /
  AMOLED Black. **No red-light mode exists in this app** (unlike
  HuntingDog's night-vision mode), so no red-light splash variant is
  defined — inventing one is out of scope.
- HuntingDog P6 as-shipped (verified live): theme attrs only —
  `values/themes.xml` (`windowBackground`), `values-v31/themes.xml`
  (+ `windowSplashScreenBackground`, `windowSplashScreenAnimatedIcon`,
  `windowSplashScreenIconBackgroundColor`), `values(-night)/colors.xml`,
  manifest theme, and a title-image launch composable. It has **no**
  `installSplashScreen()` call and **no** `core-splashscreen` dependency
  anywhere in the repo. This PR mirrors that: no new dependency, no
  `installSplashScreen` call. A keep-on-screen condition is a follow-up.

## Layers built

1. **Layer 1 — launch theme.** New `res/values/themes.xml`:
   `Theme.StoryWeaver` (parent `android:Theme.Material.NoActionBar`),
   `windowBackground` → `@color/splash_background`. Manifest application
   theme switched to `@style/Theme.StoryWeaver`. Static, instant, zero
   code.
2. **Layer 2 — system splash (API 31+).** New
   `res/values-v31/themes.xml`: same theme + `windowSplashScreenBackground`
   and `windowSplashScreenIconBackgroundColor`. `windowSplashScreenAnimatedIcon`
   is **deliberately absent** — no logo drawable exists; the system falls
   back to the launcher icon until the logo task lands (below). No new
   Gradle dependency.
3. **Layer 3 — launch composable.** New `ui/SplashScreen.kt` replaces the
   bare loading text in `MainActivity`'s `when` branch. Full-screen splash
   background + app name in Material typography, fading in over 600 ms.
   Image-free by rule (no logo invented); the drawable slot is reserved
   for the logo task. Pure timing/color rules live in `ui/SplashTiming.kt`
   (no Android/Compose imports) with `SplashTimingTest` (5 tests).
   Bounds: min display 1,200 ms, max 5,000 ms — the splash lasts seconds,
   never indefinitely, even if the seed-book load stalls; after the max
   the library/reader renders and the load finishes behind it.

## Colors (single source of truth: `ReadingThemeProfiles`)

- Day / light: `splash_background` `#FDF6E3` (Day paper), text `#1A1A1A`.
- Night / `values-night`: `splash_background` `#121212` (Night
  background), text `#E0E0E0`.
- Sepia / AMOLED are user-selected reader profiles, not system `uiMode`,
  so the splash follows system night mode only — stated, not faked.
- Never plain white/black at cold start, in either scheme.

## Not built / needs Glenn or a later PR

- **Logo + launcher icon** — none exists; specced separately in
  `docs/splash/LOGO_DESIGN_SPEC.md` (adaptive icon + `ic_splash_logo.xml`
  vector + wiring points). The app currently ships with the platform
  default icon — that gap predates this PR.
- **Animated image in Layer 3** (Lottie / Coil / animated WebP) — waits
  on the logo artwork; no dependency added speculatively.
- **`installSplashScreen()` + keep-on-screen condition** — not in the
  live HuntingDog template; follow-up once the laptop gate can verify
  the behaviour.

## Verification

- **VM (this run):** `SplashTimingTest` — 5/5 pass on kotlinc 2.2.0 +
  Temurin JDK 17 (pure-JVM logic only). `SplashScreen.kt` /
  `MainActivity.kt` Compose code is **not** compilable on this VM (no
  Compose jars) — CI's `testDebugUnitTest assembleDebug` is the compile
  gate for it.
- **CI (on the PR):** secret scan + proxy pytest + JVM tests + debug APK
  + 16 KB ELF gate + zero-dead-assets + schema/manifest validation.
  Note: the zero-dead-assets check covers only `app/src/main/assets`
  and `godot_room/` — the new `res/` files are outside its scope.
- **Laptop / device (not done here):** `assembleDebug` already covered
  by CI; cold-start check on Moto G 2025 (API 35, system splash) and
  B160V (launch theme + Layer 3 timing) still owed — record results in
  `docs/evidence/WO-009/` on the laptop leg.

## Invariants

Two-database split, FTS5 spoiler barrier, zero-key APK, 16 KB ELF,
SAF-only storage, `Documents/.Sovereign_GGUFs` — all untouched. No new
dependency, no new permission, no network, no native code, no key.
