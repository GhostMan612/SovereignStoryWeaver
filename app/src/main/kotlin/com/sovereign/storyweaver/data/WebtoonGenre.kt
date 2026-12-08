/*
 * Auto-webtoon genre classification, adapted from Komikku
 * (https://github.com/komikku-app/komikku), Apache License, Version 2.0.
 * See NOTICE for the full attribution.
 * Source: app/src/main/java/exh/util/MangaType.kt — mangaType(),
 * defaultReaderType(), and the is*Tag / is*Source matchers
 * (Komikku master, verified live 8 Dec 2026).
 *
 * Adaptations for StoryWeaver (offline, local-only library):
 * - Komikku classifies from a title's genre tags OR its source name
 *   (isWebtoonSource / isManhwaSource / ... matchers over network-source
 *   names such as "webtoons", "toonily"). StoryWeaver has no sources —
 *   every book is a local SAF import — so the source-name half is
 *   dropped and only the genre-tag half is kept. The input here is the
 *   ComicInfo.xml genre + tags string (copy-A A3 joins them into one
 *   comma-separated value), which is the local equivalent of Komikku's
 *   genre list.
 * - The check order is Komikku's verbatim: manga first, then webtoon,
 *   comic, manhua, manhwa — so a genre containing both "manga" and a
 *   webtoon marker still classifies as manga (Komikku's mangaType()
 *   returns TYPE_MANGA in that case, and defaultReaderType() returns
 *   null). Blank / missing genre classifies as manga, as in Komikku's
 *   else branch.
 * - Komikku's defaultReaderType() returns the WEBTOON flag for
 *   manhua / manhwa / webtoon types and null otherwise; here
 *   [defaultReadingMode] returns [ReadingMode.WEBTOON] for those types
 *   and [ReadingMode.DEFAULT] otherwise, so the caller can apply it
 *   only when no explicit per-book mode is stored yet.
 */

package com.sovereign.storyweaver.data

/** Genre-derived comic type (Komikku's MangaType, renamed). */
enum class WebtoonGenre {
    MANGA,
    MANHWA,
    MANHUA,
    COMIC,
    WEBTOON,
}

/**
 * Pure genre → comic-type classifier (Komikku MangaType.kt, tag half).
 * Pure + JVM-testable; no Android dependencies.
 */
object WebtoonGenreClassifier {

    /**
     * Classifies a ComicInfo genre/tags string. Matches Komikku's
     * mangaType() check order and matchers (substring, case-insensitive,
     * including the Cyrillic variants).
     */
    fun classify(genre: String?): WebtoonGenre {
        val tags = genre.orEmpty()
        return when {
            isMangaTag(tags) -> WebtoonGenre.MANGA
            isWebtoonTag(tags) -> WebtoonGenre.WEBTOON
            isComicTag(tags) -> WebtoonGenre.COMIC
            isManhuaTag(tags) -> WebtoonGenre.MANHUA
            isManhwaTag(tags) -> WebtoonGenre.MANHWA
            else -> WebtoonGenre.MANGA
        }
    }

    /**
     * True when the genre classifies as a vertical-strip type — the
     * types Komikku's defaultReaderType() maps to the WEBTOON flag.
     */
    fun isWebtoonType(genre: String?): Boolean =
        classify(genre) in setOf(
            WebtoonGenre.MANHUA,
            WebtoonGenre.MANHWA,
            WebtoonGenre.WEBTOON,
        )

    /** Komikku's defaultReaderType(), as a StoryWeaver [ReadingMode]. */
    fun defaultReadingMode(genre: String?): ReadingMode =
        if (isWebtoonType(genre)) ReadingMode.WEBTOON else ReadingMode.DEFAULT

    private fun isMangaTag(tag: String): Boolean =
        tag.contains("manga", ignoreCase = true) ||
            tag.contains("манга", ignoreCase = true)

    private fun isManhuaTag(tag: String): Boolean =
        tag.contains("manhua", ignoreCase = true) ||
            tag.contains("маньхуа", ignoreCase = true)

    private fun isManhwaTag(tag: String): Boolean =
        tag.contains("manhwa", ignoreCase = true) ||
            tag.contains("манхва", ignoreCase = true)

    private fun isComicTag(tag: String): Boolean =
        tag.contains("comic", ignoreCase = true) ||
            tag.contains("комикс", ignoreCase = true)

    private fun isWebtoonTag(tag: String): Boolean =
        tag.contains("long strip", ignoreCase = true) ||
            tag.contains("webtoon", ignoreCase = true)
}
