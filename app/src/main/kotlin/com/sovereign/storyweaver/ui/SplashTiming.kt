package com.sovereign.storyweaver.ui

/**
 * WO-009 splash: pure timing + color rules for the launch screen.
 *
 * Dependency-free (no Android / Compose imports) so it is unit-testable on
 * the plain JVM. The launch screen is bounded on both sides: it never
 * flashes away before [MIN_SPLASH_MS], and it never holds the screen past
 * [MAX_SPLASH_MS] even if the startup load is still running — after the
 * maximum the library/reader renders and the load finishes behind it.
 */
object SplashTiming {

    /** Minimum display: the splash is never a sub-second flash. */
    const val MIN_SPLASH_MS = 1_200L

    /** Maximum display: the splash never holds the screen indefinitely. */
    const val MAX_SPLASH_MS = 5_000L

    /** Fade-in ramp for the app-name text. */
    const val FADE_IN_MS = 600L

    /**
     * Whether the launch screen should still be showing [elapsedMs] after
     * launch. Before the minimum it always shows; between minimum and
     * maximum it shows only while the startup load is still running.
     */
    fun shouldShowSplash(loading: Boolean, elapsedMs: Long): Boolean =
        elapsedMs < MIN_SPLASH_MS || (loading && elapsedMs < MAX_SPLASH_MS)

    /** Fade-in alpha for the splash content: 0 at launch, 1 after [FADE_IN_MS]. */
    fun fadeAlpha(elapsedMs: Long): Float =
        (elapsedMs.toFloat() / FADE_IN_MS).coerceIn(0f, 1f)

    /**
     * Splash background as an ARGB Long, taken from the real reader profiles
     * — Day paper in the light scheme, Night background in the dark scheme.
     * Single source of truth: [ReadingThemeProfiles].
     */
    fun backgroundColor(darkTheme: Boolean): Long =
        if (darkTheme) ReadingThemeProfiles.NIGHT.colors.background
        else ReadingThemeProfiles.DAY.colors.background

    /** Splash text color, from the same reader profile as the background. */
    fun textColor(darkTheme: Boolean): Long =
        if (darkTheme) ReadingThemeProfiles.NIGHT.colors.text
        else ReadingThemeProfiles.DAY.colors.text
}
