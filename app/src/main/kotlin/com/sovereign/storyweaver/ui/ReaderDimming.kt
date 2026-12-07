// Portions of this file are adapted from Mihon (https://github.com/mihonapp/mihon,
// main 3ba8b8d8), licensed under the Apache License, Version 2.0
// (https://www.apache.org/licenses/LICENSE-2.0). Adapted with attribution;
// see NOTICE at the repository root.
//
// Original source:
// - app/src/main/java/eu/kanade/presentation/reader/ReaderContentOverlay.kt
//   (brightness-as-dimming-overlay: black rect whose alpha is
//   |brightness|/100 for brightness < 0; optional color rect with a blend
//   mode, composable with color filter / grayscale / inverted)
// The Mihon source file carries no per-file license header; the
// repository-level Apache-2.0 license governs (verified 7 Dec 2026).
//
// Adaptations for StoryWeaver:
// - Pure Kotlin, no Compose/Android dependency: the alpha math is
//   unit-testable on the JVM. The Canvas composable lives in ReaderScreen.kt.
// - One deviation: the alpha is clamped to [0, 1]. Mihon relies on its
//   @IntRange(-100, 100) contract; StoryWeaver clamps so an out-of-range
//   stored value can never produce an invalid alpha.

package com.sovereign.storyweaver.ui

import kotlin.math.abs

/**
 * Dimming-overlay settings, ported from Mihon's ReaderContentOverlay:
 * [brightness] in [-100, 100] (negative dims; zero or positive means no
 * dimming — positive brightness is the system brightness's job, not the
 * overlay's), plus an optional color overlay as an ARGB Long.
 */
data class DimmingOverlaySettings(
    val brightness: Int = 0,
    val colorArgb: Long? = null,
) {
    /** Whether anything is drawn at all. */
    val isActive: Boolean
        get() = dimmingAlpha(brightness) > 0f || colorArgb != null
}

/**
 * The black-rect alpha for [brightness]: |brightness| / 100 when brightness
 * is negative, else 0. Brightness is clamped to [-100, 0] first (see the
 * file header).
 */
fun dimmingAlpha(brightness: Int): Float =
    if (brightness < 0) abs(brightness.coerceIn(-100, 0)) / 100f else 0f
