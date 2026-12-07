package com.sovereign.storyweaver

import com.sovereign.storyweaver.ui.CssObedience
import com.sovereign.storyweaver.ui.FooterProgressMode
import com.sovereign.storyweaver.ui.FooterSettings
import com.sovereign.storyweaver.ui.ReaderTextAlignment
import com.sovereign.storyweaver.ui.ReadingThemeProfiles
import com.sovereign.storyweaver.ui.TypographySettings
import com.sovereign.storyweaver.ui.formatFooter
import com.sovereign.storyweaver.ui.formatFooterProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingThemeTest {

    @Test
    fun `four builtin profiles with distinct backgrounds`() {
        assertEquals(4, ReadingThemeProfiles.ALL.size)
        val backgrounds = ReadingThemeProfiles.ALL.map { it.colors.background }.toSet()
        assertEquals(4, backgrounds.size)
        assertEquals("day", ReadingThemeProfiles.byKey("day").key)
        assertEquals("day", ReadingThemeProfiles.byKey("unknown-key").key)
    }

    @Test
    fun `amoled black profile is pure black`() {
        assertEquals(0xFF000000L, ReadingThemeProfiles.AMOLED_BLACK.colors.background)
        assertNotEquals(
            ReadingThemeProfiles.NIGHT.colors.background,
            ReadingThemeProfiles.AMOLED_BLACK.colors.background,
        )
    }

    @Test
    fun `every profile has twelve distinct-ish colors with opaque alpha`() {
        for (profile in ReadingThemeProfiles.ALL) {
            val c = profile.colors
            val all = listOf(
                c.background, c.text, c.secondaryText, c.link, c.highlight,
                c.selection, c.footerText, c.divider, c.menuBackground,
                c.menuText, c.progressBar, c.statusText,
            )
            assertEquals(12, all.size)
            for (color in all) {
                assertEquals(0xFF000000L, color and 0xFF000000L)
            }
            // Text must differ from background in every profile.
            assertNotEquals(c.background, c.text)
        }
    }

    @Test
    fun `line spacing clamps to 50-200 percent`() {
        assertEquals(50, TypographySettings(lineSpacingPercent = 10).coercedLineSpacingPercent)
        assertEquals(200, TypographySettings(lineSpacingPercent = 300).coercedLineSpacingPercent)
        assertEquals(120, TypographySettings().coercedLineSpacingPercent)
    }

    @Test
    fun `line height is font size times spacing`() {
        assertEquals(21.6f, TypographySettings(fontSizeSp = 18f, lineSpacingPercent = 120).lineHeightSp(), 0.001f)
        assertEquals(36f, TypographySettings(fontSizeSp = 18f, lineSpacingPercent = 200).lineHeightSp(), 0.001f)
        assertEquals(9f, TypographySettings(fontSizeSp = 18f, lineSpacingPercent = 50).lineHeightSp(), 0.001f)
    }

    @Test
    fun `font size and margins clamp to their ranges`() {
        assertEquals(12f, TypographySettings(fontSizeSp = 4f).coercedFontSizeSp, 0.001f)
        assertEquals(32f, TypographySettings(fontSizeSp = 99f).coercedFontSizeSp, 0.001f)
        assertEquals(0, TypographySettings(marginDp = -5).coercedMarginDp)
        assertEquals(64, TypographySettings(marginDp = 200).coercedMarginDp)
    }

    @Test
    fun `typography defaults are serif 18sp 120 percent with hyphenation on`() {
        val defaults = TypographySettings()
        assertEquals("serif", defaults.fontFamily)
        assertEquals(18f, defaults.fontSizeSp, 0.001f)
        assertEquals(120, defaults.lineSpacingPercent)
        assertEquals(20, defaults.marginDp)
        assertEquals(ReaderTextAlignment.START, defaults.alignment)
        assertTrue(defaults.hyphenation)
        assertEquals(CssObedience(), defaults.cssObedience)
    }

    @Test
    fun `footer progress renders pages percent and both`() {
        assertEquals("Page 12 of 240", formatFooterProgress(12, 240, FooterProgressMode.PAGES))
        assertEquals("5%", formatFooterProgress(12, 240, FooterProgressMode.PERCENT))
        assertEquals("Page 12 of 240 · 5%", formatFooterProgress(12, 240, FooterProgressMode.BOTH))
    }

    @Test
    fun `footer progress clamps the current page and handles empty books`() {
        assertEquals("Page 240 of 240", formatFooterProgress(999, 240, FooterProgressMode.PAGES))
        assertEquals("Page 1 of 240", formatFooterProgress(0, 240, FooterProgressMode.PAGES))
        assertEquals("No pages", formatFooterProgress(1, 0, FooterProgressMode.BOTH))
        assertEquals("100%", formatFooterProgress(240, 240, FooterProgressMode.PERCENT))
    }

    @Test
    fun `footer appends clock and battery only when enabled and supplied`() {
        val settings = FooterSettings()
        assertEquals(
            "Page 12 of 240 · 5% · 21:30 · 82%",
            formatFooter(12, 240, settings, clockText = "21:30", batteryPercent = 82),
        )
        assertEquals(
            "Page 12 of 240 · 5%",
            formatFooter(12, 240, settings.copy(showClock = false, showBattery = false)),
        )
        assertEquals(
            "Page 12 of 240 · 5%",
            formatFooter(12, 240, settings),
        )
        assertEquals(
            "42% · 21:30",
            formatFooter(42, 100, FooterSettings(progressMode = FooterProgressMode.PERCENT, showBattery = false), clockText = "21:30"),
        )
    }

    @Test
    fun `footer battery clamps to 0-100`() {
        assertEquals(
            "Page 1 of 2 · 50% · 100%",
            formatFooter(1, 2, FooterSettings(), batteryPercent = 140),
        )
    }
}
