package com.sovereign.storyweaver.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SplashTimingTest {

    @Test
    fun `splash shows at launch even when loading already finished`() {
        assertTrue(SplashTiming.shouldShowSplash(loading = false, elapsedMs = 0))
    }

    @Test
    fun `splash enforces a minimum display`() {
        assertTrue(SplashTiming.shouldShowSplash(loading = false, elapsedMs = 1_199))
        assertFalse(SplashTiming.shouldShowSplash(loading = false, elapsedMs = 1_200))
        assertFalse(SplashTiming.shouldShowSplash(loading = false, elapsedMs = 4_999))
    }

    @Test
    fun `splash follows loading up to the maximum, then releases`() {
        assertTrue(SplashTiming.shouldShowSplash(loading = true, elapsedMs = 1_200))
        assertTrue(SplashTiming.shouldShowSplash(loading = true, elapsedMs = 4_999))
        assertFalse(SplashTiming.shouldShowSplash(loading = true, elapsedMs = 5_000))
        assertFalse(SplashTiming.shouldShowSplash(loading = true, elapsedMs = 60_000))
    }

    @Test
    fun `fade ramps over 600ms then holds at full opacity`() {
        assertEquals(0f, SplashTiming.fadeAlpha(0), 0.001f)
        assertEquals(0.5f, SplashTiming.fadeAlpha(300), 0.001f)
        assertEquals(1f, SplashTiming.fadeAlpha(600), 0.001f)
        assertEquals(1f, SplashTiming.fadeAlpha(5_000), 0.001f)
    }

    @Test
    fun `splash colors come from the reader profiles, never white or black paper`() {
        assertEquals(
            ReadingThemeProfiles.DAY.colors.background,
            SplashTiming.backgroundColor(darkTheme = false),
        )
        assertEquals(
            ReadingThemeProfiles.NIGHT.colors.background,
            SplashTiming.backgroundColor(darkTheme = true),
        )
        assertEquals(0xFFFDF6E3L, SplashTiming.backgroundColor(darkTheme = false))
        assertEquals(0xFF121212L, SplashTiming.backgroundColor(darkTheme = true))
        assertEquals(
            ReadingThemeProfiles.DAY.colors.text,
            SplashTiming.textColor(darkTheme = false),
        )
        assertEquals(
            ReadingThemeProfiles.NIGHT.colors.text,
            SplashTiming.textColor(darkTheme = true),
        )
        // Text must stay readable on the background in both schemes.
        assertNotEquals(
            SplashTiming.backgroundColor(darkTheme = false),
            SplashTiming.textColor(darkTheme = false),
        )
        assertNotEquals(
            SplashTiming.backgroundColor(darkTheme = true),
            SplashTiming.textColor(darkTheme = true),
        )
    }
}
