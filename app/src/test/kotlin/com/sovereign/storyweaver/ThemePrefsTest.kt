package com.sovereign.storyweaver

import com.sovereign.storyweaver.ui.FooterProgressMode
import com.sovereign.storyweaver.ui.FooterSettings
import com.sovereign.storyweaver.ui.ReaderTextAlignment
import com.sovereign.storyweaver.ui.ReadingThemeProfiles
import com.sovereign.storyweaver.ui.ThemePrefs
import com.sovereign.storyweaver.ui.TypographySettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** D5 theme wiring: ThemePrefs encode/decode round-trips through user_state.db rows. */
class ThemePrefsTest {

    @Test
    fun `defaults are day serif 18sp 120 percent`() {
        val prefs = ThemePrefs()
        assertEquals("day", prefs.profileKey)
        assertEquals(ReadingThemeProfiles.DAY, prefs.profile)
        assertEquals("serif", prefs.typography.fontFamily)
        assertEquals(18f, prefs.typography.fontSizeSp, 0.001f)
        assertEquals(120, prefs.typography.lineSpacingPercent)
        assertEquals(FooterProgressMode.BOTH, prefs.footerSettings.progressMode)
        assertTrue(prefs.footerSettings.showClock)
        assertTrue(prefs.footerSettings.showBattery)
    }

    @Test
    fun `encode decode round-trips every field`() {
        val prefs = ThemePrefs(
            profileKey = "amoled_black",
            typography = TypographySettings(
                fontFamily = "sans",
                fontSizeSp = 22f,
                lineSpacingPercent = 150,
                marginDp = 32,
                alignment = ReaderTextAlignment.JUSTIFY,
                hyphenation = false,
                cssObedience = com.sovereign.storyweaver.ui.CssObedience(
                    obeyFont = false, obeyFontSize = false,
                    obeyLineHeight = true, obeyMargins = false,
                ),
            ),
            footerSettings = FooterSettings(
                progressMode = FooterProgressMode.PERCENT,
                showClock = false,
                showBattery = false,
            ),
        )
        assertEquals(prefs, ThemePrefs.decode(prefs.encode()))
    }

    @Test
    fun `decode of an empty map is the defaults`() {
        assertEquals(ThemePrefs(), ThemePrefs.decode(emptyMap()))
    }

    @Test
    fun `unknown profile key reads as day`() {
        val decoded = ThemePrefs.decode(mapOf(ThemePrefs.KEY_PROFILE to "no-such-theme"))
        assertEquals("day", decoded.profile.key)
        assertEquals(ReadingThemeProfiles.DAY, decoded.profile)
    }

    @Test
    fun `unknown enum names fall back to their defaults`() {
        val decoded = ThemePrefs.decode(
            mapOf(
                ThemePrefs.KEY_ALIGNMENT to "DIAGONAL",
                ThemePrefs.KEY_FOOTER_MODE to "SIDES",
            )
        )
        assertEquals(ReaderTextAlignment.START, decoded.typography.alignment)
        assertEquals(FooterProgressMode.BOTH, decoded.footerSettings.progressMode)
    }

    @Test
    fun `malformed numbers fall back to their defaults`() {
        val decoded = ThemePrefs.decode(
            mapOf(
                ThemePrefs.KEY_FONT_SIZE_SP to "huge",
                ThemePrefs.KEY_LINE_SPACING_PERCENT to "wide",
                ThemePrefs.KEY_MARGIN_DP to "narrow",
                ThemePrefs.KEY_HYPHENATION to "maybe",
            )
        )
        assertEquals(18f, decoded.typography.fontSizeSp, 0.001f)
        assertEquals(120, decoded.typography.lineSpacingPercent)
        assertEquals(20, decoded.typography.marginDp)
        assertTrue(decoded.typography.hyphenation)
    }

    @Test
    fun `out-of-range numbers survive decode and coerce on read`() {
        val decoded = ThemePrefs.decode(
            mapOf(
                ThemePrefs.KEY_FONT_SIZE_SP to "99",
                ThemePrefs.KEY_LINE_SPACING_PERCENT to "300",
                ThemePrefs.KEY_MARGIN_DP to "200",
            )
        )
        assertEquals(32f, decoded.typography.coercedFontSizeSp, 0.001f)
        assertEquals(200, decoded.typography.coercedLineSpacingPercent)
        assertEquals(64, decoded.typography.coercedMarginDp)
    }

    @Test
    fun `encode covers every key`() {
        assertEquals(ThemePrefs.KEYS.sorted(), ThemePrefs().encode().keys.sorted())
    }
}
