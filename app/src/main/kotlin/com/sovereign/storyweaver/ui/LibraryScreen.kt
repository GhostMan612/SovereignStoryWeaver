package com.sovereign.storyweaver.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sovereign.storyweaver.domain.BookFormat
import com.sovereign.storyweaver.domain.LibraryBook

/**
 * WO-003 library: every imported book with progress, plus the SAF import
 * entry point (EPUB/CBZ/TXT via the system picker).
 */
/**
 * Copy-D D3: TriState library filters + badges (Mihon LibraryPreferences,
 * Apache-2.0). [filters] cycles DISABLED -> IS -> NOT per filter; [badges]
 * switches each badge independently. Defaults preserve the WO-003 library:
 * no filter active, Mihon badge defaults (unread + local on).
 */
@Composable
fun LibraryScreen(
    books: List<LibraryBook>,
    importing: Boolean,
    statusMessage: String?,
    hasCurrentBook: Boolean,
    onImportClick: () -> Unit,
    onBookClick: (LibraryBook) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenModels: () -> Unit = {},
    filters: LibraryFilterState = LibraryFilterState(),
    badges: LibraryBadgeSettings = LibraryBadgeSettings(),
    onFiltersChange: (LibraryFilterState) -> Unit = {},
) {
    val rows = remember(books) { books.map { LibraryFilterRow(it) } }
    val visibleRows = filters.applyTo(rows)
    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Library", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        if (visibleRows.size == books.size) "${books.size} books"
                        else "${visibleRows.size} of ${books.size} books",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (hasCurrentBook) {
                        TextButton(onClick = onBack) { Text("Back") }
                    }
                    TextButton(onClick = onOpenModels) { Text("Models") }
                    Button(onClick = onImportClick, enabled = !importing) {
                        Text(if (importing) "Importing…" else "Import")
                    }
                }
            }

            if (importing) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            }
            if (statusMessage != null) {
                Text(
                    statusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                LibraryFilterKind.entries.forEach { kind ->
                    val state = filters.stateOf(kind)
                    TextButton(onClick = { onFiltersChange(filters.cycle(kind)) }) {
                        Text("${kind.label} ${triStateSymbol(state)}")
                    }
                }
            }

            HorizontalDivider()

            if (books.isEmpty()) {
                Text(
                    "No books yet. Import an EPUB, CBZ or TXT file to start your library.",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(24.dp)
                )
            } else if (visibleRows.isEmpty()) {
                Text(
                    "No books match the active filters.",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(24.dp)
                )
            } else {
                LazyColumn(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(visibleRows, key = { it.book.bookId }) { row ->
                        val book = row.book
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable { onBookClick(book) }
                                .padding(vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(book.title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${book.author} · ${formatLabel(book.format)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            // ComicInfo.xml metadata (copy-A A3): series +
                            // number, writer, year, genre. The summary is
                            // deliberately never shown here — it is
                            // spoiler-bearing and waits for a gated surface.
                            comicMetaLine(book)?.let { metaLine ->
                                Text(
                                    metaLine,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                progressLabel(book),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val rowBadges = badgesFor(row, badges)
                            if (rowBadges.isNotEmpty()) {
                                Text(
                                    rowBadges.joinToString(" · ") { it.label },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

/** TriState chip symbol: off / only / except. */
private fun triStateSymbol(state: TriState): String = when (state) {
    TriState.DISABLED -> "–"
    TriState.ENABLED_IS -> "✓"
    TriState.ENABLED_NOT -> "✗"
}

private fun formatLabel(format: BookFormat): String = when (format) {
    BookFormat.EPUB -> "EPUB"
    BookFormat.CBZ -> "Comic (CBZ)"
    BookFormat.CBR -> "Comic (CBR)"
    BookFormat.PDF_COMIC -> "PDF comic"
    BookFormat.PDF_TEXT -> "PDF"
    BookFormat.TXT -> "Text"
}

private fun comicMetaLine(book: LibraryBook): String? {
    val seriesPart = book.comicSeries?.let { series ->
        book.comicNumber?.let { "$series #$it" } ?: series
    } ?: book.comicNumber?.let { "#$it" }
    return listOfNotNull(seriesPart, book.comicWriter, book.comicYear?.toString(), book.comicGenre)
        .joinToString(" · ")
        .takeIf { it.isNotEmpty() }
}

private fun progressLabel(book: LibraryBook): String = if (book.isComic) {
    if (book.totalPages == 0) "No pages"
    else "Page ${book.progressOrder.coerceIn(0, book.totalPages - 1) + 1} of ${book.totalPages}"
} else {
    if (book.totalSentences == 0) "No text extracted"
    else "Sentence ${book.progressOrder.coerceIn(0, book.totalSentences - 1) + 1} of ${book.totalSentences}"
}
