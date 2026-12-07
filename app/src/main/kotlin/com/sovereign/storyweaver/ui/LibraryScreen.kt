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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sovereign.storyweaver.domain.BookFormat
import com.sovereign.storyweaver.domain.LibraryBook

/**
 * WO-003 library: every imported book with progress, plus the SAF import
 * entry point (EPUB/CBZ/TXT via the system picker).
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
    modifier: Modifier = Modifier
) {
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
                        "${books.size} books",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (hasCurrentBook) {
                        TextButton(onClick = onBack) { Text("Back") }
                    }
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

            HorizontalDivider()

            if (books.isEmpty()) {
                Text(
                    "No books yet. Import an EPUB, CBZ or TXT file to start your library.",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(24.dp)
                )
            } else {
                LazyColumn(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(books, key = { it.bookId }) { book ->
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
                            Text(
                                progressLabel(book),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

private fun formatLabel(format: BookFormat): String = when (format) {
    BookFormat.EPUB -> "EPUB"
    BookFormat.CBZ -> "Comic (CBZ)"
    BookFormat.CBR -> "Comic (CBR)"
    BookFormat.PDF_COMIC -> "PDF comic"
    BookFormat.PDF_TEXT -> "PDF"
    BookFormat.TXT -> "Text"
}

private fun progressLabel(book: LibraryBook): String = if (book.isComic) {
    if (book.totalPages == 0) "No pages"
    else "Page ${book.progressOrder.coerceIn(0, book.totalPages - 1) + 1} of ${book.totalPages}"
} else {
    if (book.totalSentences == 0) "No text extracted"
    else "Sentence ${book.progressOrder.coerceIn(0, book.totalSentences - 1) + 1} of ${book.totalSentences}"
}
