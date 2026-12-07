/*
 * Copyright 2026 GhostMan612 (SovereignStoryWeaver)
 *
 * Per-book flag bitmasks adapted from Mihon (https://github.com/mihonapp/mihon),
 * main 3ba8b8d8, licensed under the Apache License, Version 2.0.
 * See NOTICE for the full attribution. Sources:
 * domain/src/main/java/tachiyomi/domain/manga/model/Manga.kt
 * (viewerFlags / chapterFlags fields + CHAPTER_* masks and accessors) and
 * app/src/main/java/eu/kanade/tachiyomi/ui/reader/setting/ReaderOrientation.kt
 * (orientation flag values + MASK, the other field packed into viewerFlags).
 * Adaptations: Mihon's TriState / ActivityInfo / serialization dependencies
 * are dropped — orientation is a plain enum (no Android ActivityInfo) and
 * the TriState filters become the local [FilterState]. The bit layout is
 * Mihon's verbatim, so flags stay compatible in spirit: reading mode in
 * bits 0–2, orientation in bits 3–5.
 */

package com.sovereign.storyweaver.data

/** Three-state chapter-list filter (Mihon's TriState, slimmed). */
enum class FilterState { DISABLED, ENABLED_IS, ENABLED_NOT }

/** Screen orientation packed into viewerFlags (Mihon's ReaderOrientation values). */
enum class ReaderOrientation(val flagValue: Int) {
    DEFAULT(0x00000000),
    FREE(0x00000008),
    PORTRAIT(0x00000010),
    LANDSCAPE(0x00000018),
    LOCKED_PORTRAIT(0x00000020),
    LOCKED_LANDSCAPE(0x00000028),
    REVERSE_PORTRAIT(0x00000030),
    ;

    companion object {
        const val MASK = 0x00000038
        fun fromFlag(flag: Int?): ReaderOrientation =
            entries.find { it.flagValue == flag } ?: DEFAULT
    }
}

/** Chapter sorting (Mihon's CHAPTER_SORTING_* values). */
enum class ChapterSorting(val flagValue: Long) {
    SOURCE(0x00000000L),
    NUMBER(0x00000100L),
    UPLOAD_DATE(0x00000200L),
    ALPHABET(0x00000300L),
}

/** Chapter display mode (Mihon's CHAPTER_DISPLAY_* values). */
enum class ChapterDisplay(val flagValue: Long) {
    NAME(0x00000000L),
    NUMBER(0x00100000L),
}

/**
 * Per-book viewerFlags (Long) + chapterFlags (Long) bitmasks, ported from
 * Mihon's Manga model. viewerFlags packs reading mode (bits 0–2, see
 * [ReadingMode]) and orientation (bits 3–5, see [ReaderOrientation]);
 * chapterFlags packs sort direction/order, unread/downloaded/bookmarked
 * filters, sorting, and display mode.
 */
object ReaderFlags {

    // Generic filter that does not filter anything
    const val SHOW_ALL = 0x00000000L

    const val CHAPTER_SORT_DESC = 0x00000000L
    const val CHAPTER_SORT_ASC = 0x00000001L
    const val CHAPTER_SORT_DIR_MASK = 0x00000001L

    const val CHAPTER_SHOW_UNREAD = 0x00000002L
    const val CHAPTER_SHOW_READ = 0x00000004L
    const val CHAPTER_UNREAD_MASK = 0x00000006L

    const val CHAPTER_SHOW_DOWNLOADED = 0x00000008L
    const val CHAPTER_SHOW_NOT_DOWNLOADED = 0x00000010L
    const val CHAPTER_DOWNLOADED_MASK = 0x00000018L

    const val CHAPTER_SHOW_BOOKMARKED = 0x00000020L
    const val CHAPTER_SHOW_NOT_BOOKMARKED = 0x00000040L
    const val CHAPTER_BOOKMARKED_MASK = 0x00000060L

    const val CHAPTER_SORTING_SOURCE = 0x00000000L
    const val CHAPTER_SORTING_NUMBER = 0x00000100L
    const val CHAPTER_SORTING_UPLOAD_DATE = 0x00000200L
    const val CHAPTER_SORTING_ALPHABET = 0x00000300L
    const val CHAPTER_SORTING_MASK = 0x00000300L

    const val CHAPTER_DISPLAY_NAME = 0x00000000L
    const val CHAPTER_DISPLAY_NUMBER = 0x00100000L
    const val CHAPTER_DISPLAY_MASK = 0x00100000L

    // viewerFlags accessors (Mihon's Manga.readingMode / readerOrientation)
    fun readingModeOf(viewerFlags: Long): ReadingMode =
        ReadingMode.fromFlag((viewerFlags and ReadingMode.MASK.toLong()).toInt())

    fun orientationOf(viewerFlags: Long): ReaderOrientation =
        ReaderOrientation.fromFlag((viewerFlags and ReaderOrientation.MASK.toLong()).toInt())

    fun withReadingMode(viewerFlags: Long, mode: ReadingMode): Long =
        (viewerFlags and ReadingMode.MASK.toLong().inv()) or mode.flagValue.toLong()

    fun withOrientation(viewerFlags: Long, orientation: ReaderOrientation): Long =
        (viewerFlags and ReaderOrientation.MASK.toLong().inv()) or orientation.flagValue.toLong()

    // chapterFlags accessors (Mihon's Manga.sorting / displayMode / filters)
    fun sortingOf(chapterFlags: Long): ChapterSorting =
        ChapterSorting.entries.find { it.flagValue == (chapterFlags and CHAPTER_SORTING_MASK) }
            ?: ChapterSorting.SOURCE

    fun displayOf(chapterFlags: Long): ChapterDisplay =
        if (chapterFlags and CHAPTER_DISPLAY_MASK == CHAPTER_DISPLAY_NUMBER) {
            ChapterDisplay.NUMBER
        } else {
            ChapterDisplay.NAME
        }

    fun sortDescending(chapterFlags: Long): Boolean =
        chapterFlags and CHAPTER_SORT_DIR_MASK == CHAPTER_SORT_DESC

    fun unreadFilterOf(chapterFlags: Long): FilterState = when (chapterFlags and CHAPTER_UNREAD_MASK) {
        CHAPTER_SHOW_UNREAD -> FilterState.ENABLED_IS
        CHAPTER_SHOW_READ -> FilterState.ENABLED_NOT
        else -> FilterState.DISABLED
    }

    fun bookmarkedFilterOf(chapterFlags: Long): FilterState = when (chapterFlags and CHAPTER_BOOKMARKED_MASK) {
        CHAPTER_SHOW_BOOKMARKED -> FilterState.ENABLED_IS
        CHAPTER_SHOW_NOT_BOOKMARKED -> FilterState.ENABLED_NOT
        else -> FilterState.DISABLED
    }
}
