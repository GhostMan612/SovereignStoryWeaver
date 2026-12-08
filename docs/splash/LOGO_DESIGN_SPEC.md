# Logo design task — Sovereign StoryWeaver (WO-009 follow-up)

**Status:** SPEC ONLY. No artwork is designed, drawn, or invented in the
WO-009 splash PR. This document is the design brief for the separate logo
task; landing the artwork is Glenn's call and a later PR.

## Why this exists

The WO-009 splash build (HuntingDog P6 template, 3 layers) found the repo
has **no logo drawable and no launcher icon at all**:

- `app/src/main/res/` contains only `xml/network_security_config.xml` —
  no `values/`, no `drawable/`, no `mipmap/`.
- `AndroidManifest.xml` sets no `android:icon` / `android:roundIcon` on
  the application, so the installed app shows the platform default icon.
- No `ic_launcher`, no `logo`, no splash image anywhere in the tree
  (verified live on main `518f536` via the GitHub tree API + code search).

The splash layers were therefore built without an image: Layer 1/2 use
the reader-profile background colors, Layer 3 shows the app name in
Material typography. The image slots are reserved and wired here.

## Deliverables (all in-repo, no web-fetched images)

1. **Launcher icon** — adaptive icon, `mipmap-*/ic_launcher.png` +
   `ic_launcher_round.png` (hdpi–xxxhdpi), plus
   `mipmap-anydpi-v26/ic_launcher.xml` with foreground/background
   drawables. Must read at 48dp and at launcher scale; must work on a
   dark wallpaper (no white halo).
2. **Splash mark** — `drawable/ic_splash_logo.xml`, a single-color-friendly
   vector (108dp viewport, same shape language as HuntingDog's
   `ic_splash_hound.xml` — a simple geometric mark, not a photograph).
   Suggested motif, Glenn's call: an open book whose pages form a
   storyteller's hearth/flame, or a bookmark quill. **Do not copy**
   another reader app's mark (Mihon/KOReader/Librera/FBReader).
3. **(Optional) Title image for Layer 3** — a full-bleed
   `drawable-nodpi/bg_splash_title.jpg` in the HuntingDog pattern, day +
   night variants, only if the mark alone feels thin on the launch screen.

## Wiring points (already reserved — the later PR touches only these)

- `app/src/main/res/values-v31/themes.xml`: add
  `windowSplashScreenAnimatedIcon` → `@drawable/ic_splash_logo`.
- `app/src/main/kotlin/com/sovereign/storyweaver/ui/SplashScreen.kt`:
  add an `Image` with the splash mark above the app-name text.
- `app/src/main/AndroidManifest.xml`: add
  `android:icon="@mipmap/ic_launcher"` and
  `android:roundIcon="@mipmap/ic_launcher_round"` on `<application>`.
- `docs/work_orders/WO-009_Splash_Screen.md`: record the landing SHA.

## Acceptance criteria

- [ ] Icon + splash mark render on Moto G 2025 cold start (API 35) and
      B160V (lower-end leg); no white/black flash at any point.
- [ ] Splash mark is legible at 108dp and at the 432dp system-splash
      icon size; no clipping on API 31+ (icon background color is the
      splash background, already set).
- [ ] `assembleDebug` + `testDebugUnitTest` green in CI; 16 KB ELF gate
      unaffected (no native libs added).
- [ ] No web-fetched image, no copied mark, no invented third-party logo.
- [ ] Red-light: not applicable — StoryWeaver has no red-light mode
      (see WO-009). Dark variant is the Night profile background, already
      live in `values-night/colors.xml`.
