// Portions of this file are adapted from Mihon (https://github.com/mihonapp/mihon,
// main 3ba8b8d8), licensed under the Apache License, Version 2.0
// (https://www.apache.org/licenses/LICENSE-2.0). Adapted with attribution;
// see NOTICE at the repository root.
//
// Original sources:
// - app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/ViewerNavigation.kt
//   (invertible tap-zone map, NavigationRegion with debug colors, RTL flip)
// - app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/navigation/LNavigation.kt
// - app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/navigation/KindlishNavigation.kt
// - app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/navigation/EdgeNavigation.kt
// - app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/navigation/RightAndLeftNavigation.kt
// - app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/navigation/DisabledNavigation.kt
// - app/src/main/java/eu/kanade/tachiyomi/ui/reader/viewer/ViewerSettings.kt
//   (NavigationSettings factory: six navigation modes)
// - app/src/main/java/eu/kanade/tachiyomi/ui/reader/setting/ReaderPreferences.kt
//   (NavigationMode, TappingInvertMode enums)
// None of the Mihon source files carries a per-file license header; the
// repository-level Apache-2.0 license governs (verified 7 Dec 2026).
//
// Adaptations for StoryWeaver:
// - Rewritten as pure Kotlin with no Compose/Android dependency so the map is
//   unit-testable on the JVM: regions are plain Float rects in normalized
//   [0, 1] viewport coordinates; debug colors are ARGB Longs, not Compose Color.
// - Mihon's StringResource region names are replaced by plain display names.
// - The DEFAULT mode's 3x3 grid is taken from the grid diagram documented in
//   Mihon's LNavigation.kt KDoc (top row PREV, middle PREV/MENU/NEXT, bottom
//   row NEXT); in Mihon the default map itself is supplied per viewer.
// - FBReader's TapZoneMap (GPL-2.0-or-later, IDEAS-ONLY) informed the design
//   only: its configurable 2-5 x 2-5 grid, four predefined XML maps, and
//   per-tap-type bindings (single / singleNotDouble / double) motivated the
//   mode + region-list shape. No FBReader code was copied.

package com.sovereign.storyweaver.ui

/** The six tap-zone layouts, ported from Mihon's ReaderPreferences.NavigationMode. */
enum class TapNavigationMode(val value: Int) {
    DEFAULT(0),
    L_SHAPED(1),
    KINDLISH(2),
    EDGE(3),
    RIGHT_AND_LEFT(4),
    DISABLED(5);

    companion object {
        fun fromValue(value: Int): TapNavigationMode =
            entries.find { it.value == value } ?: DEFAULT
    }
}

/** Which axes a tap-zone map is mirrored on, ported from Mihon's TappingInvertMode. */
enum class TapInvertMode(
    val shouldInvertHorizontal: Boolean = false,
    val shouldInvertVertical: Boolean = false,
) {
    NONE,
    HORIZONTAL(shouldInvertHorizontal = true),
    VERTICAL(shouldInvertVertical = true),
    BOTH(shouldInvertHorizontal = true, shouldInvertVertical = true),
}

/** What a tap does. Mirrors Mihon's ViewerNavigation.Action. */
enum class TapAction { MENU, FORWARD, BACKWARD }

/**
 * A tap-zone region kind. Debug colors are Mihon's NavigationRegion colors,
 * as ARGB Longs (0xCC alpha): MENU mauve, PREV orange, NEXT green,
 * LEFT dark red, RIGHT pale blue.
 */
enum class TapRegionKind(val displayName: String, val debugColorArgb: Long) {
    MENU("Menu", 0xCC95818DL),
    PREV("Previous", 0xCCFF7733L),
    NEXT("Next", 0xCC84E296L),
    LEFT("Left", 0xCC7D1128L),
    RIGHT("Right", 0xCCA6CFD5L),
}

/**
 * One tap zone: a rect in normalized viewport coordinates ([0, 1] on both
 * axes) plus its kind. Ported from Mihon's ViewerNavigation.Region.
 */
data class TapRegion(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val kind: TapRegionKind,
) {
    fun contains(x: Float, y: Float): Boolean =
        x >= left && x < right && y >= top && y < bottom

    /** Mirror this region per [invertMode], exactly as Mihon's Region.invert. */
    fun inverted(invertMode: TapInvertMode): TapRegion {
        val horizontal = invertMode.shouldInvertHorizontal
        val vertical = invertMode.shouldInvertVertical
        if (!horizontal && !vertical) return this
        return copy(
            left = if (horizontal) 1f - right else left,
            top = if (vertical) 1f - bottom else top,
            right = if (horizontal) 1f - left else right,
            bottom = if (vertical) 1f - top else bottom,
        )
    }
}

/**
 * The reader's tap-zone settings. DISABLED preserves the pre-existing tap
 * behaviour (paragraph/page tap); any other mode resolves taps through the map.
 */
data class TapZoneSettings(
    val mode: TapNavigationMode = TapNavigationMode.DISABLED,
    val invertMode: TapInvertMode = TapInvertMode.NONE,
) {
    companion object {
        val DISABLED = TapZoneSettings(TapNavigationMode.DISABLED, TapInvertMode.NONE)
    }
}

/**
 * The invertible tap-zone map, ported from Mihon's ViewerNavigation plus its
 * navigation subclasses (L, Kindlish, Edge, RightAndLeft, Disabled).
 * order; the first region containing the tap wins, and a tap matching no
 * region resolves to [TapAction.MENU] (Mihon's getAction fallback).
 */
object TapZoneMap {

    /** Regions for [mode] with [invertMode] applied, in declaration order. */
    fun regionsFor(mode: TapNavigationMode, invertMode: TapInvertMode): List<TapRegion> {
        val regions: List<TapRegion> = when (mode) {
            TapNavigationMode.DEFAULT -> listOf(
                // Top row: previous.
                TapRegion(0f, 0f, 1f, 0.33f, TapRegionKind.PREV),
                // Middle row: previous / menu / next.
                TapRegion(0f, 0.33f, 0.33f, 0.66f, TapRegionKind.PREV),
                TapRegion(0.33f, 0.33f, 0.66f, 0.66f, TapRegionKind.MENU),
                TapRegion(0.66f, 0.33f, 1f, 0.66f, TapRegionKind.NEXT),
                // Bottom row: next.
                TapRegion(0f, 0.66f, 1f, 1f, TapRegionKind.NEXT),
            )
            TapNavigationMode.L_SHAPED -> listOf(
                TapRegion(0f, 0.33f, 0.33f, 0.66f, TapRegionKind.PREV),
                TapRegion(0f, 0f, 1f, 0.33f, TapRegionKind.PREV),
                TapRegion(0.66f, 0.33f, 1f, 0.66f, TapRegionKind.NEXT),
                TapRegion(0f, 0.66f, 1f, 1f, TapRegionKind.NEXT),
            )
            TapNavigationMode.KINDLISH -> listOf(
                TapRegion(0.33f, 0.33f, 1f, 1f, TapRegionKind.NEXT),
                TapRegion(0f, 0.33f, 0.33f, 1f, TapRegionKind.PREV),
            )
            TapNavigationMode.EDGE -> listOf(
                TapRegion(0f, 0f, 0.33f, 1f, TapRegionKind.NEXT),
                TapRegion(0.33f, 0.66f, 0.66f, 1f, TapRegionKind.PREV),
                TapRegion(0.66f, 0f, 1f, 1f, TapRegionKind.NEXT),
            )
            TapNavigationMode.RIGHT_AND_LEFT -> listOf(
                TapRegion(0f, 0f, 0.33f, 1f, TapRegionKind.LEFT),
                TapRegion(0.66f, 0f, 1f, 1f, TapRegionKind.RIGHT),
            )
            TapNavigationMode.DISABLED -> emptyList()
        }
        return regions.map { it.inverted(invertMode) }
    }

    /**
     * Resolve a tap at normalized viewport coordinates ([x], [y] in [0, 1])
     * to an action. [isRightToLeft] mirrors Mihon's isReversed: for RTL books
     * the right side goes back, so LEFT/RIGHT swap their actions.
     */
    fun actionAt(
        settings: TapZoneSettings,
        isRightToLeft: Boolean,
        x: Float,
        y: Float,
    ): TapAction {
        val region = regionsFor(settings.mode, settings.invertMode)
            .find { it.contains(x, y) } ?: return TapAction.MENU
        return actionOf(region.kind, isRightToLeft)
    }

    /** Map a region kind to an action, ported from Mihon's actionOf. */
    fun actionOf(kind: TapRegionKind, isRightToLeft: Boolean): TapAction = when (kind) {
        TapRegionKind.MENU -> TapAction.MENU
        TapRegionKind.NEXT -> TapAction.FORWARD
        TapRegionKind.PREV -> TapAction.BACKWARD
        TapRegionKind.RIGHT -> if (isRightToLeft) TapAction.BACKWARD else TapAction.FORWARD
        TapRegionKind.LEFT -> if (isRightToLeft) TapAction.FORWARD else TapAction.BACKWARD
    }
}
