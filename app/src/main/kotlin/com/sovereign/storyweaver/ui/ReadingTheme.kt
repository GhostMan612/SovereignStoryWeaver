// Clean-room implementation written for StoryWeaver from the pattern
// descriptions in the REA report (7 Dec 2026). No source code was copied.
//
// Pattern sources (IDEAS-ONLY):
// - FBReader (GPL-2.0-or-later): ColorProfile.java — named profiles, builtins
//   Day/Night, 12 colors each, arbitrary profiles; ZLTextBaseStyle.java —
//   font family/size DPI-scaled, line spacing 5-20 default 12 (= 120%),
//   auto-hyphenation, four CSS-obedience toggles; FooterOptions.java —
//   progress pages/%/both, clock, battery. Per-book overrides were NOT found
//   in FBReaderJ and are not claimed here.
// - Lectern L6 (proprietary): one-tap reading profiles Standard/Bedtime/
//   Dyslexia/Focus, each a versioned snapshot of the full reader-settings
//   struct, editable after apply; 7 colour themes, 9 fonts.
// StoryWeaver's profiles, color values, and defaults are its own: four
// builtins (Day / Night / Sepia / AMOLED-black) with 12 per-element colors,
// a typography panel (font family/size, line spacing 50-200%, margins,
// alignment, hyphenation, CSS-obedience toggles), and a footer progress
// readout (pages / % / both + clock + battery).

package com.sovereign.storyweaver.ui

/**
 * The 12 per-element colors of a reading theme profile, as ARGB Longs.
 * Mirrors FBReader's 12-color profile shape; the values are StoryWeaver's own.
 */
data class ThemeColors(
    val background: Long,
    val text: Long,
    val secondaryText: Long,
    val link: Long,
    val highlight: Long,
    val selection: Long,
    val footerText: Long,
    val divider: Long,
    val menuBackground: Long,
    val menuText: Long,
    val progressBar: Long,
    val statusText: Long,
)

/** A named, fully recolorable reading theme profile. */
data class ReadingThemeProfile(
    val key: String,
    val displayName: String,
    val colors: ThemeColors,
)

/** The four built-in profiles. */
object ReadingThemeProfiles {

    val DAY = ReadingThemeProfile(
        key = "day",
        displayName = "Day",
        colors = ThemeColors(
            background = 0xFFFDF6E3L,
            text = 0xFF1A1A1AL,
            secondaryText = 0xFF5C5546L,
            link = 0xFF1D4ED8L,
            highlight = 0xFFFFF176L,
            selection = 0xFFBBDEFBL,
            footerText = 0xFF5C5546L,
            divider = 0xFFD8CDB4L,
            menuBackground = 0xFFFDF6E3L,
            menuText = 0xFF1A1A1AL,
            progressBar = 0xFF8D6E63L,
            statusText = 0xFF5C5546L,
        ),
    )

    val NIGHT = ReadingThemeProfile(
        key = "night",
        displayName = "Night",
        colors = ThemeColors(
            background = 0xFF121212L,
            text = 0xFFE0E0E0L,
            secondaryText = 0xFF9E9E9EL,
            link = 0xFF90CAF9L,
            highlight = 0xFF37474FL,
            selection = 0xFF1E3A5FL,
            footerText = 0xFF9E9E9EL,
            divider = 0xFF2C2C2CL,
            menuBackground = 0xFF1E1E1EL,
            menuText = 0xFFE0E0E0L,
            progressBar = 0xFF90CAF9L,
            statusText = 0xFF9E9E9EL,
        ),
    )

    val SEPIA = ReadingThemeProfile(
        key = "sepia",
        displayName = "Sepia",
        colors = ThemeColors(
            background = 0xFFF4ECD8L,
            text = 0xFF433422L,
            secondaryText = 0xFF7A6A52L,
            link = 0xFF6D4C41L,
            highlight = 0xFFFFE082L,
            selection = 0xFFD7CCC8L,
            footerText = 0xFF7A6A52L,
            divider = 0xFFE0D3B8L,
            menuBackground = 0xFFF4ECD8L,
            menuText = 0xFF433422L,
            progressBar = 0xFF8D6E63L,
            statusText = 0xFF7A6A52L,
        ),
    )

    val AMOLED_BLACK = ReadingThemeProfile(
        key = "amoled_black",
        displayName = "AMOLED Black",
        colors = ThemeColors(
            background = 0xFF000000L,
            text = 0xFFE8E8E8L,
            secondaryText = 0xFF9E9E9EL,
            link = 0xFF82B1FFL,
            highlight = 0xFF263238L,
            selection = 0xFF0D47A1L,
            footerText = 0xFF9E9E9EL,
            divider = 0xFF1A1A1AL,
            menuBackground = 0xFF000000L,
            menuText = 0xFFE8E8E8L,
            progressBar = 0xFF82B1FFL,
            statusText = 0xFF9E9E9EL,
        ),
    )

    val ALL: List<ReadingThemeProfile> = listOf(DAY, NIGHT, SEPIA, AMOLED_BLACK)

    fun byKey(key: String): ReadingThemeProfile =
        ALL.find { it.key == key } ?: DAY
}

/** Paragraph alignment. */
enum class ReaderTextAlignment {
    START,
    CENTER,
    JUSTIFY,
}

/**
 * Which publisher CSS the reader obeys, mirroring FBReader's four
 * CSS-obedience toggles (font, font size, line height, margins). When a
 * toggle is off, the reader's own typography setting wins for that aspect.
 */
data class CssObedience(
    val obeyFont: Boolean = true,
    val obeyFontSize: Boolean = true,
    val obeyLineHeight: Boolean = true,
    val obeyMargins: Boolean = true,
)

/**
 * Typography settings. Line spacing is a percentage of font size, clamped
 * to 50-200% (FBReader's line-spacing range, restated as a percentage:
 * FBReader's 5-20 scale at default 12 is 120%).
 */
data class TypographySettings(
    val fontFamily: String = "serif",
    val fontSizeSp: Float = 18f,
    val lineSpacingPercent: Int = 120,
    val marginDp: Int = 20,
    val alignment: ReaderTextAlignment = ReaderTextAlignment.START,
    val hyphenation: Boolean = true,
    val cssObedience: CssObedience = CssObedience(),
) {
    val coercedLineSpacingPercent: Int
        get() = lineSpacingPercent.coerceIn(MIN_LINE_SPACING_PERCENT, MAX_LINE_SPACING_PERCENT)

    val coercedFontSizeSp: Float
        get() = fontSizeSp.coerceIn(MIN_FONT_SIZE_SP, MAX_FONT_SIZE_SP)

    val coercedMarginDp: Int
        get() = marginDp.coerceIn(MIN_MARGIN_DP, MAX_MARGIN_DP)

    /** Line height in sp for [fontSizeSp] (default: the coerced font size). */
    fun lineHeightSp(fontSizeSp: Float = coercedFontSizeSp): Float =
        fontSizeSp * coercedLineSpacingPercent / 100f

    companion object {
        const val MIN_LINE_SPACING_PERCENT = 50
        const val MAX_LINE_SPACING_PERCENT = 200
        const val MIN_FONT_SIZE_SP = 12f
        const val MAX_FONT_SIZE_SP = 32f
        const val MIN_MARGIN_DP = 0
        const val MAX_MARGIN_DP = 64
    }
}

/** What the footer progress readout shows. */
enum class FooterProgressMode {
    PAGES,
    PERCENT,
    BOTH,
}

/** Footer readout settings: progress mode plus clock and battery. */
data class FooterSettings(
    val progressMode: FooterProgressMode = FooterProgressMode.BOTH,
    val showClock: Boolean = true,
    val showBattery: Boolean = true,
)

/**
 * Footer progress text for [currentPage] of [totalPages] (1-based pages).
 * Total of 0 or less renders as "No pages" in every mode.
 */
fun formatFooterProgress(
    currentPage: Int,
    totalPages: Int,
    mode: FooterProgressMode,
): String {
    if (totalPages <= 0) return "No pages"
    val current = currentPage.coerceIn(1, totalPages)
    val percent = current * 100 / totalPages
    return when (mode) {
        FooterProgressMode.PAGES -> "Page $current of $totalPages"
        FooterProgressMode.PERCENT -> "$percent%"
        FooterProgressMode.BOTH -> "Page $current of $totalPages · $percent%"
    }
}

/**
 * Full footer readout: progress plus the clock and battery when enabled and
 * supplied. [clockText] is a preformatted time string (e.g. "21:30");
 * [batteryPercent] is 0-100.
 */
fun formatFooter(
    currentPage: Int,
    totalPages: Int,
    settings: FooterSettings,
    clockText: String? = null,
    batteryPercent: Int? = null,
): String {
    val parts = mutableListOf(formatFooterProgress(currentPage, totalPages, settings.progressMode))
    if (settings.showClock && clockText != null) parts += clockText
    if (settings.showBattery && batteryPercent != null) {
        parts += "${batteryPercent.coerceIn(0, 100)}%"
    }
    return parts.joinToString(" · ")
}

/**
 * D5 theme wiring (MainActivity level): the reader's theme state as one
 * value — profile + typography + footer — persisted in user_state.db as
 * plain preference rows (no schema change; same pattern as RoomPrefs /
 * AudioPrefs). [encode] flattens the value to preference key/value pairs;
 * [decode] rebuilds it, defaulting every missing, malformed, or unknown
 * entry (a hand-edited row can never crash the reader: out-of-range
 * numbers are coerced by [TypographySettings]' coerced getters, unknown
 * enum names fall back to their defaults).
 *
 * The profile key is validated by [ReadingThemeProfiles.byKey] (unknown
 * keys read as Day), so the stored value is always a real profile.
 */
data class ThemePrefs(
    val profileKey: String = "day",
    val typography: TypographySettings = TypographySettings(),
    val footerSettings: FooterSettings = FooterSettings(),
) {
    /** The resolved profile (unknown keys read as Day). */
    val profile: ReadingThemeProfile get() = ReadingThemeProfiles.byKey(profileKey)

    /** Preference key/value pairs for user_state.db. */
    fun encode(): Map<String, String> = mapOf(
        KEY_PROFILE to profileKey,
        KEY_FONT_FAMILY to typography.fontFamily,
        KEY_FONT_SIZE_SP to typography.fontSizeSp.toString(),
        KEY_LINE_SPACING_PERCENT to typography.lineSpacingPercent.toString(),
        KEY_MARGIN_DP to typography.marginDp.toString(),
        KEY_ALIGNMENT to typography.alignment.name,
        KEY_HYPHENATION to typography.hyphenation.toString(),
        KEY_CSS_FONT to typography.cssObedience.obeyFont.toString(),
        KEY_CSS_FONT_SIZE to typography.cssObedience.obeyFontSize.toString(),
        KEY_CSS_LINE_HEIGHT to typography.cssObedience.obeyLineHeight.toString(),
        KEY_CSS_MARGINS to typography.cssObedience.obeyMargins.toString(),
        KEY_FOOTER_MODE to footerSettings.progressMode.name,
        KEY_FOOTER_CLOCK to footerSettings.showClock.toString(),
        KEY_FOOTER_BATTERY to footerSettings.showBattery.toString(),
    )

    companion object {
        const val KEY_PROFILE = "theme_profile"
        const val KEY_FONT_FAMILY = "theme_font_family"
        const val KEY_FONT_SIZE_SP = "theme_font_size_sp"
        const val KEY_LINE_SPACING_PERCENT = "theme_line_spacing_percent"
        const val KEY_MARGIN_DP = "theme_margin_dp"
        const val KEY_ALIGNMENT = "theme_alignment"
        const val KEY_HYPHENATION = "theme_hyphenation"
        const val KEY_CSS_FONT = "theme_css_obey_font"
        const val KEY_CSS_FONT_SIZE = "theme_css_obey_font_size"
        const val KEY_CSS_LINE_HEIGHT = "theme_css_obey_line_height"
        const val KEY_CSS_MARGINS = "theme_css_obey_margins"
        const val KEY_FOOTER_MODE = "theme_footer_mode"
        const val KEY_FOOTER_CLOCK = "theme_footer_clock"
        const val KEY_FOOTER_BATTERY = "theme_footer_battery"

        /** Every preference key this value owns (for bulk load). */
        val KEYS: List<String> = listOf(
            KEY_PROFILE, KEY_FONT_FAMILY, KEY_FONT_SIZE_SP, KEY_LINE_SPACING_PERCENT,
            KEY_MARGIN_DP, KEY_ALIGNMENT, KEY_HYPHENATION, KEY_CSS_FONT,
            KEY_CSS_FONT_SIZE, KEY_CSS_LINE_HEIGHT, KEY_CSS_MARGINS,
            KEY_FOOTER_MODE, KEY_FOOTER_CLOCK, KEY_FOOTER_BATTERY,
        )

        /** Rebuilds the value from preference rows; unknown/missing entries default. */
        fun decode(values: Map<String, String?>): ThemePrefs {
            val defaults = ThemePrefs()
            val typo = defaults.typography
            val footer = defaults.footerSettings
            return ThemePrefs(
                profileKey = values[KEY_PROFILE]?.takeIf { it.isNotBlank() } ?: defaults.profileKey,
                typography = typo.copy(
                    fontFamily = values[KEY_FONT_FAMILY]?.takeIf { it.isNotBlank() } ?: typo.fontFamily,
                    fontSizeSp = values[KEY_FONT_SIZE_SP]?.toFloatOrNull() ?: typo.fontSizeSp,
                    lineSpacingPercent = values[KEY_LINE_SPACING_PERCENT]?.toIntOrNull()
                        ?: typo.lineSpacingPercent,
                    marginDp = values[KEY_MARGIN_DP]?.toIntOrNull() ?: typo.marginDp,
                    alignment = values[KEY_ALIGNMENT]?.let {
                        runCatching { ReaderTextAlignment.valueOf(it) }.getOrNull()
                    } ?: typo.alignment,
                    hyphenation = values[KEY_HYPHENATION]?.toBooleanStrictOrNull() ?: typo.hyphenation,
                    cssObedience = typo.cssObedience.copy(
                        obeyFont = values[KEY_CSS_FONT]?.toBooleanStrictOrNull()
                            ?: typo.cssObedience.obeyFont,
                        obeyFontSize = values[KEY_CSS_FONT_SIZE]?.toBooleanStrictOrNull()
                            ?: typo.cssObedience.obeyFontSize,
                        obeyLineHeight = values[KEY_CSS_LINE_HEIGHT]?.toBooleanStrictOrNull()
                            ?: typo.cssObedience.obeyLineHeight,
                        obeyMargins = values[KEY_CSS_MARGINS]?.toBooleanStrictOrNull()
                            ?: typo.cssObedience.obeyMargins,
                    ),
                ),
                footerSettings = footer.copy(
                    progressMode = values[KEY_FOOTER_MODE]?.let {
                        runCatching { FooterProgressMode.valueOf(it) }.getOrNull()
                    } ?: footer.progressMode,
                    showClock = values[KEY_FOOTER_CLOCK]?.toBooleanStrictOrNull() ?: footer.showClock,
                    showBattery = values[KEY_FOOTER_BATTERY]?.toBooleanStrictOrNull()
                        ?: footer.showBattery,
                ),
            )
        }
    }
}
