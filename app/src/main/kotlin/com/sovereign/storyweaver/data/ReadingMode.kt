/*
 * Copyright 2026 GhostMan612 (SovereignStoryWeaver)
 *
 * Reading-mode flags + viewer factory adapted from Mihon
 * (https://github.com/mihonapp/mihon), main 3ba8b8d8, licensed under the
 * Apache License, Version 2.0. See NOTICE for the full attribution.
 * Source: app/src/main/java/eu/kanade/tachiyomi/ui/reader/setting/ReadingMode.kt
 * (flag values, MASK, fromPreference, toViewer factory).
 * Adaptations: Mihon's Viewer objects (L2R/R2L/VerticalPagerViewer,
 * WebtoonViewer, WebGpuViewer) are Mihon- and ViewPager-specific and were
 * NOT copied — the factory returns a StoryWeaver [ViewerKind] instead,
 * which the Compose viewport honors (direction + gaps). Mihon's icon /
 * string-resource / ReaderActivity / appGraph dependencies are dropped;
 * the mode is a plain enum so the store and the JVM tests need no Android.
 *
 * CONTINUOUS_VERTICAL semantics, verified against WebtoonViewer.kt +
 * WebtoonPageHolder.kt (not copied blindly): CONTINUOUS_VERTICAL maps to
 * WebtoonViewer(isContinuous = false), and isContinuous = false is the
 * ONLY thing that changes — WebtoonPageHolder adds a 15dp bottom margin
 * per page. So WEBTOON (isContinuous = true, the default) is the seamless
 * long strip with no gaps, and CONTINUOUS_VERTICAL is the same vertical
 * strip with gaps between pages. The mapping is NOT inverted, but the
 * boolean name is misleading, so this port names the kinds explicitly:
 * WEBTOON_SEAMLESS vs WEBTOON_GAPPED.
 */

package com.sovereign.storyweaver.data

/** Which viewer shape a book opens in (StoryWeaver's side of Mihon's toViewer). */
enum class ViewerKind {
    /** Horizontal pager, left to right. */
    PAGER_LTR,
    /** Horizontal pager, right to left (manga). */
    PAGER_RTL,
    /** Vertical pager. */
    PAGER_VERTICAL,
    /** One seamless vertical strip — no gaps between pages. */
    WEBTOON_SEAMLESS,
    /** Vertical strip with a gap between pages (Mihon's 15dp bottom margin). */
    WEBTOON_GAPPED,
}

/**
 * Per-book reading mode (Mihon's ReadingMode flag values, verbatim).
 * Stored in the low 3 bits of viewerFlags ([ReaderFlags.READING_MODE_MASK]).
 */
enum class ReadingMode(val flagValue: Int) {
    DEFAULT(0x00000000),
    LEFT_TO_RIGHT(0x00000001),
    RIGHT_TO_LEFT(0x00000002),
    VERTICAL(0x00000003),
    WEBTOON(0x00000004),
    CONTINUOUS_VERTICAL(0x00000005),
    ;

    companion object {
        /** Mask of the reading-mode bits inside viewerFlags. */
        const val MASK = 0x00000007

        fun fromFlag(flag: Int?): ReadingMode =
            entries.find { it.flagValue == flag } ?: DEFAULT

        /** Whether this mode renders as a horizontal/vertical pager (not a strip). */
        fun isPagerType(flag: Int): Boolean = when (fromFlag(flag)) {
            LEFT_TO_RIGHT, RIGHT_TO_LEFT, VERTICAL -> true
            else -> false
        }

        /**
         * Mihon's toViewer(), minus the Viewer objects: resolves DEFAULT
         * against the [globalDefault] (Mihon resolves the preference before
         * calling toViewer; it throws for unresolved DEFAULT) and returns
         * the viewer kind. StoryWeaver has no legacy ViewPager, so the
         * pager kinds are honored by the Compose viewport as list
         * direction; the webtoon kinds control strip gaps.
         */
        fun toViewerKind(flag: Int?, globalDefault: ReadingMode = LEFT_TO_RIGHT): ViewerKind {
            val mode = if (fromFlag(flag) == DEFAULT) globalDefault else fromFlag(flag)
            return when (mode) {
                LEFT_TO_RIGHT -> ViewerKind.PAGER_LTR
                RIGHT_TO_LEFT -> ViewerKind.PAGER_RTL
                VERTICAL -> ViewerKind.PAGER_VERTICAL
                WEBTOON -> ViewerKind.WEBTOON_SEAMLESS
                CONTINUOUS_VERTICAL -> ViewerKind.WEBTOON_GAPPED
                DEFAULT -> ViewerKind.PAGER_LTR // globalDefault was DEFAULT; fall back to LTR
            }
        }
    }
}
