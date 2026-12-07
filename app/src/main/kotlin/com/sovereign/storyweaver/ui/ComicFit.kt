// Portions of this file are adapted from Mihon (https://github.com/mihonapp/mihon,
// main 3ba8b8d8), licensed under the Apache License, Version 2.0
// (https://www.apache.org/licenses/LICENSE-2.0). Adapted with attribution;
// see NOTICE at the repository root.
//
// Original source:
// - app/src/main/java/eu/kanade/tachiyomi/ui/reader/setting/ReaderPreferences.kt
//   (ScaleType enum with stored values 1-6 and fromValue default FIT_SCREEN;
//   DualPageView enum; dualPageSplit/Invert/RotateToFit preferences for the
//   paged and webtoon viewers)
// The Mihon source file carries no per-file license header; the
// repository-level Apache-2.0 license governs (verified 7 Dec 2026).
//
// Adaptations for StoryWeaver:
// - Rewritten as pure Kotlin with no Compose/Android dependency so the fit
//   math is unit-testable on the JVM: fit scales are plain Float pairs,
//   dual-page pairing is a pure function of page count and settings.
// - Mihon stores ScaleType as an Int preference and applies it inside its
//   image views; StoryWeaver maps the enum to Compose ContentScale at the
//   ComicViewport call site instead.
// - SMART_FIT semantics are stated here, not copied: Mihon does not document
//   the rule in the enum, so StoryWeaver defines it as FIT_WIDTH when the
//   page is wider (relative to the viewport) and FIT_SCREEN otherwise.
// - The webtoon split/invert/rotate toggles are carried in the model for a
//   future continuous-scroll viewer; StoryWeaver's comic viewer is paged, so
//   only the paged toggles apply today (see DualPageSettings).

package com.sovereign.storyweaver.ui

/** Image fit modes, ported from Mihon's ReaderPreferences.ScaleType. */
enum class ComicScaleType(val value: Int) {
    FIT_SCREEN(1),
    STRETCH(2),
    FIT_WIDTH(3),
    FIT_HEIGHT(4),
    ORIGINAL_SIZE(5),
    SMART_FIT(6);

    companion object {
        fun fromValue(value: Int): ComicScaleType =
            entries.find { it.value == value } ?: FIT_SCREEN
    }
}

/** When a dual-page spread is shown, ported from Mihon's DualPageView. */
enum class DualPageView {
    NEVER,
    ALWAYS,
    WIDE, // Only when the viewport is landscape (wide).
}

/**
 * Dual-page toggles, ported from Mihon's dualPage* preferences. Paged and
 * webtoon viewers have separate toggles in Mihon; StoryWeaver keeps both so
 * the model stays faithful, but only the paged set applies to ComicViewport
 * today (see [ComicFit.pagedSettings]).
 */
data class DualPageSettings(
    val view: DualPageView = DualPageView.NEVER,
    val splitPaged: Boolean = false,
    val invertPaged: Boolean = false,
    val splitWebtoon: Boolean = false,
    val invertWebtoon: Boolean = false,
    val rotateToFit: Boolean = false,
    val rotateToFitInvert: Boolean = false,
    val rotateToFitWebtoon: Boolean = false,
    val rotateToFitInvertWebtoon: Boolean = false,
)

/** Pure fit + dual-page math for the comic viewport. */
object ComicFit {

    /**
     * Scale factors (x, y) that fit a page of [pageWidth] x [pageHeight] into
     * a viewport of [viewportWidth] x [viewportHeight] under [scaleType].
     * Non-positive dimensions return (1, 1) rather than dividing by zero.
     */
    fun fitScales(
        pageWidth: Int,
        pageHeight: Int,
        viewportWidth: Int,
        viewportHeight: Int,
        scaleType: ComicScaleType,
    ): Pair<Float, Float> {
        if (pageWidth <= 0 || pageHeight <= 0 || viewportWidth <= 0 || viewportHeight <= 0) {
            return 1f to 1f
        }
        val ratioX = viewportWidth.toFloat() / pageWidth
        val ratioY = viewportHeight.toFloat() / pageHeight
        return when (scaleType) {
            ComicScaleType.FIT_SCREEN -> {
                val s = minOf(ratioX, ratioY)
                s to s
            }
            ComicScaleType.STRETCH -> ratioX to ratioY
            ComicScaleType.FIT_WIDTH -> ratioX to ratioX
            ComicScaleType.FIT_HEIGHT -> ratioY to ratioY
            ComicScaleType.ORIGINAL_SIZE -> 1f to 1f
            ComicScaleType.SMART_FIT -> {
                // Wide page relative to the viewport: fit width, else fit screen.
                val pageAspect = pageWidth.toFloat() / pageHeight
                val viewportAspect = viewportWidth.toFloat() / viewportHeight
                if (pageAspect > viewportAspect) ratioX to ratioX else {
                    val s = minOf(ratioX, ratioY)
                    s to s
                }
            }
        }
    }

    /** Whether a dual-page spread applies at all, for this viewport. */
    fun spreadApplies(settings: DualPageSettings, isLandscape: Boolean): Boolean =
        when (settings.view) {
            DualPageView.NEVER -> false
            DualPageView.ALWAYS -> true
            DualPageView.WIDE -> isLandscape
        }

    /** Invert flag for the viewer in use (paged vs webtoon). */
    fun invertFor(settings: DualPageSettings, isWebtoon: Boolean): Boolean =
        if (isWebtoon) settings.invertWebtoon else settings.invertPaged

    /** Split flag for the viewer in use (paged vs webtoon). */
    fun splitFor(settings: DualPageSettings, isWebtoon: Boolean): Boolean =
        if (isWebtoon) settings.splitWebtoon else settings.splitPaged

    /**
     * Whether a wide page (aspect ratio [pageAspect], width / height) should
     * be shown split into two halves. Only when the split toggle for the
     * viewer is on and the page is wider than 1.8:1 (a spread, not a panel).
     */
    fun shouldSplitWidePage(pageAspect: Float, settings: DualPageSettings, isWebtoon: Boolean): Boolean =
        splitFor(settings, isWebtoon) && pageAspect > 1.8f

    /**
     * Whether a portrait page should be rotated to fit a landscape viewport.
     * Only when the rotate toggle for the viewer is on, the page is portrait,
     * and the viewport is landscape. The invert variant mirrors the rotation
     * direction and is a render-time concern; the predicate is the same.
     */
    fun shouldRotateToFit(
        pageWidth: Int,
        pageHeight: Int,
        viewportWidth: Int,
        viewportHeight: Int,
        settings: DualPageSettings,
        isWebtoon: Boolean,
    ): Boolean {
        val rotate = if (isWebtoon) settings.rotateToFitWebtoon else settings.rotateToFit
        if (!rotate) return false
        return pageHeight > pageWidth && viewportWidth > viewportHeight
    }

    /**
     * The pages shown together for [currentIndex]: a singleton, or a pair in
     * reading order (swapped when the invert toggle is on). Indices are
     * clamped to [0, pageCount); a lone last page stays a singleton.
     */
    fun pagesForSpread(
        pageCount: Int,
        currentIndex: Int,
        settings: DualPageSettings,
        isLandscape: Boolean,
        isWebtoon: Boolean,
    ): List<Int> {
        if (pageCount <= 0) return emptyList()
        val current = currentIndex.coerceIn(0, pageCount - 1)
        if (!spreadApplies(settings, isLandscape)) return listOf(current)
        if (current + 1 >= pageCount) return listOf(current)
        val pair = listOf(current, current + 1)
        return if (invertFor(settings, isWebtoon)) pair.reversed() else pair
    }

    /**
     * Full pairing walk for a page list: consecutive pairs while a spread
     * applies, singletons otherwise. Used by the viewport to lay out rows.
     */
    fun pageGroups(
        pageCount: Int,
        settings: DualPageSettings,
        isLandscape: Boolean,
        isWebtoon: Boolean,
    ): List<List<Int>> {
        if (pageCount <= 0) return emptyList()
        if (!spreadApplies(settings, isLandscape)) return (0 until pageCount).map { listOf(it) }
        val groups = mutableListOf<List<Int>>()
        var i = 0
        while (i < pageCount) {
            if (i + 1 < pageCount) {
                val pair = listOf(i, i + 1)
                groups += if (invertFor(settings, isWebtoon)) pair.reversed() else pair
                i += 2
            } else {
                groups += listOf(i)
                i += 1
            }
        }
        return groups
    }
}
