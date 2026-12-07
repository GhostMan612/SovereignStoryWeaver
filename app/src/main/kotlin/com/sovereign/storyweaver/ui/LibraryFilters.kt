// Portions of this file are adapted from Mihon (https://github.com/mihonapp/mihon,
// main 3ba8b8d8), licensed under the Apache License, Version 2.0
// (https://www.apache.org/licenses/LICENSE-2.0). Adapted with attribution;
// see NOTICE at the repository root.
//
// Original sources:
// - domain/src/main/java/tachiyomi/domain/library/service/LibraryPreferences.kt
//   (TriState filters filterDownloaded/Unread/Started/Bookmarked/Completed
//   + per-tracker filterTracking(id); badges downloadBadge/unreadBadge/
//   localBadge/languageBadge with defaults false/true/true/false)
// - core/common/src/main/kotlin/tachiyomi/core/common/preference/TriState.kt
//   (DISABLED / ENABLED_IS / ENABLED_NOT)
// Neither Mihon source file carries a per-file license header; the
// repository-level Apache-2.0 license governs (verified 7 Dec 2026).
//
// Adaptations for StoryWeaver:
// - Rewritten as pure Kotlin with no Android dependency so the filter
//   semantics are unit-testable on the JVM. Mihon persists each filter as a
//   Preference<TriState>; StoryWeaver carries the same state in a plain data
//   class the caller owns (persistence is the caller's job).
// - StoryWeaver books are all local SAF imports, so isDownloaded is true for
//   every row: filterDownloaded ENABLED_IS matches all, ENABLED_NOT matches
//   none. That is the honest mapping of "downloaded" onto a library with no
//   remote source; it is documented, not hidden.
// - StoryWeaver has no bookmark store yet, so isBookmarked is false for every
//   row: filterBookmarked ENABLED_IS matches nothing until bookmarks land.
//   The filter is present in the model so the UI shape is complete.
// - StoryWeaver has no trackers, so the per-tracker filter map is carried
//   but ignored by applyTo (documented).
// - LibraryBook carries no language, so the language badge is never emitted
//   (the setting is still ported, with Mihon's default false).

package com.sovereign.storyweaver.ui

import com.sovereign.storyweaver.domain.LibraryBook

/**
 * Three-state filter, ported from Mihon's TriState: DISABLED (filter off),
 * ENABLED_IS (only matching books), ENABLED_NOT (everything except matching
 * books). Cycles DISABLED -> ENABLED_IS -> ENABLED_NOT -> DISABLED.
 */
enum class TriState {
    DISABLED,
    ENABLED_IS,
    ENABLED_NOT;

    fun next(): TriState = when (this) {
        DISABLED -> ENABLED_IS
        ENABLED_IS -> ENABLED_NOT
        ENABLED_NOT -> DISABLED
    }

    /** Whether a book whose flag is [matches] passes this filter. */
    fun matches(matches: Boolean): Boolean = when (this) {
        DISABLED -> true
        ENABLED_IS -> matches
        ENABLED_NOT -> !matches
    }
}

/** Which library filter is being cycled, in Mihon's preference order. */
enum class LibraryFilterKind(val label: String) {
    DOWNLOADED("Downloaded"),
    UNREAD("Unread"),
    STARTED("Started"),
    BOOKMARKED("Bookmarked"),
    COMPLETED("Completed"),
}

/**
 * The library filter state, ported from Mihon's LibraryPreferences filter
 * block. All filters default to DISABLED, as in Mihon.
 */
data class LibraryFilterState(
    val downloaded: TriState = TriState.DISABLED,
    val unread: TriState = TriState.DISABLED,
    val started: TriState = TriState.DISABLED,
    val bookmarked: TriState = TriState.DISABLED,
    val completed: TriState = TriState.DISABLED,
    val tracking: Map<Int, TriState> = emptyMap(),
) {
    /** Cycle one filter to its next state. */
    fun cycle(kind: LibraryFilterKind): LibraryFilterState = when (kind) {
        LibraryFilterKind.DOWNLOADED -> copy(downloaded = downloaded.next())
        LibraryFilterKind.UNREAD -> copy(unread = unread.next())
        LibraryFilterKind.STARTED -> copy(started = started.next())
        LibraryFilterKind.BOOKMARKED -> copy(bookmarked = bookmarked.next())
        LibraryFilterKind.COMPLETED -> copy(completed = completed.next())
    }

    fun stateOf(kind: LibraryFilterKind): TriState = when (kind) {
        LibraryFilterKind.DOWNLOADED -> downloaded
        LibraryFilterKind.UNREAD -> unread
        LibraryFilterKind.STARTED -> started
        LibraryFilterKind.BOOKMARKED -> bookmarked
        LibraryFilterKind.COMPLETED -> completed
    }

    /**
     * Keep only the rows passing every active filter. The per-tracker map is
     * ignored: StoryWeaver has no trackers.
     */
    fun applyTo(rows: List<LibraryFilterRow>): List<LibraryFilterRow> =
        rows.filter { row ->
            downloaded.matches(row.isDownloaded) &&
                unread.matches(row.isUnread) &&
                started.matches(row.isStarted) &&
                bookmarked.matches(row.isBookmarked) &&
                completed.matches(row.isCompleted)
        }
}

/**
 * Badge switches, ported from Mihon's LibraryPreferences badge block, with
 * Mihon's defaults: download off, unread on, local on, language off.
 */
data class LibraryBadgeSettings(
    val downloadBadge: Boolean = false,
    val unreadBadge: Boolean = true,
    val localBadge: Boolean = true,
    val languageBadge: Boolean = false,
)

/** Badges a library row can show. */
enum class LibraryBadge(val label: String) {
    UNREAD("Unread"),
    DOWNLOAD("Downloaded"),
    LOCAL("Local"),
    LANGUAGE("Language"),
}

/**
 * One library row plus the flags the filters and badges read. Derived
 * progress flags come from the book itself: unread is progress 0, completed
 * is progress at the last sentence/page, started is in between. Comics use
 * totalPages, text books use totalSentences.
 */
data class LibraryFilterRow(
    val book: LibraryBook,
    val isDownloaded: Boolean = true,
    val isBookmarked: Boolean = false,
) {
    val total: Int
        get() = if (book.isComic) book.totalPages else book.totalSentences

    val isUnread: Boolean
        get() = book.progressOrder <= 0

    val isCompleted: Boolean
        get() = total > 0 && book.progressOrder >= total - 1

    val isStarted: Boolean
        get() = book.progressOrder > 0 && !isCompleted
}

/**
 * Badges to render for [row] under [settings]. The language badge is never
 * emitted: LibraryBook carries no language. LOCAL and DOWNLOAD both key off
 * isDownloaded — every StoryWeaver book is a local SAF import.
 */
fun badgesFor(row: LibraryFilterRow, settings: LibraryBadgeSettings): List<LibraryBadge> {
    val badges = mutableListOf<LibraryBadge>()
    if (settings.unreadBadge && row.isUnread) badges += LibraryBadge.UNREAD
    if (settings.downloadBadge && row.isDownloaded) badges += LibraryBadge.DOWNLOAD
    if (settings.localBadge && row.isDownloaded) badges += LibraryBadge.LOCAL
    return badges
}
