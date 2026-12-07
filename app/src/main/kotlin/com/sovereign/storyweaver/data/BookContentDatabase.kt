package com.sovereign.storyweaver.data

import com.sovereign.storyweaver.domain.BookFormat
import com.sovereign.storyweaver.domain.CanonicalSentence
import com.sovereign.storyweaver.domain.ChapterRange
import com.sovereign.storyweaver.domain.DeliveryStyle
import com.sovereign.storyweaver.domain.LibraryBook

/**
 * Immutable parsed-content store (book_content.db) per WO-001 §1.
 * Schema is schema/book_content_v1.sql (shipped in assets/schema/).
 * NEVER merged with user_state.db — see ARCHITECTURE_BLUEPRINT invariant 1.
 *
 * All functions are blocking; callers must dispatch on Dispatchers.IO.
 */
class BookContentDatabase(
    private val sql: SqlExecutor,
    private val schemaStatements: List<String>
) {
    fun ensureSchema() {
        schemaStatements.forEach { sql.execute(it) }
    }

    fun bookExists(bookId: String): Boolean =
        sql.query("SELECT 1 AS one FROM books WHERE book_id = ? LIMIT 1", listOf(bookId)).isNotEmpty()

    fun bookTitle(bookId: String): String {
        val rows = sql.query("SELECT title AS t FROM books WHERE book_id = ?", listOf(bookId))
        return if (rows.isEmpty()) "Untitled" else rows.first().stringAt("t")
    }

    fun totalSentences(bookId: String): Int {
        val rows = sql.query(
            "SELECT total_sentences AS n FROM books WHERE book_id = ?",
            listOf(bookId)
        )
        return if (rows.isEmpty()) 0 else rows.first().intAt("n")
    }

    /**
     * Imports [seed] under [bookId]. Idempotent (WO-001 §2): if the book_id
     * already exists nothing is re-inserted — no duplicate rows, and
     * user_state.db progress is untouched (separate database by design).
     * Returns total sentence count for the book.
     */
    fun importSeed(seed: SeedBook, bookId: String, sourceUri: String): Int =
        importParsedBook(seed.toParsedBook(), bookId, sourceUri)

    /**
     * WO-003: shared insertion path for seed/EPUB/TXT. Same idempotency and
     * spoiler-barrier chunking as WO-001 (one FTS chunk per paragraph).
     * Returns total sentence count for the book.
     */
    fun importParsedBook(parsed: ParsedBook, bookId: String, sourceUri: String): Int {
        if (bookExists(bookId)) return totalSentences(bookId)
        return sql.inTransaction {
            val total = parsed.chapters.sumOf { chapter ->
                chapter.paragraphs.sumOf { it.size }
            }
            // books row first: chapters/sentences/chunks hold FKs to it.
            sql.execute(
                """
                INSERT INTO books
                    (book_id, title, author, format, reading_direction, language_tag,
                     total_sentences, total_pages, source_uri, imported_at_epoch_ms)
                VALUES (?, ?, ?, ?, 'LTR', 'en', ?, 0, ?, ?)
                """.trimIndent(),
                listOf(bookId, parsed.title, parsed.author, parsed.format, total, sourceUri, System.currentTimeMillis())
            )
            var order = 0
            val chapterRows = mutableListOf<ChapterRange>()
            parsed.chapters.forEachIndexed { chapterIdx, chapter ->
                val startOrder = order
                chapter.paragraphs.forEachIndexed { paragraphIdx, sentences ->
                    val chunkStart = order
                    sentences.forEachIndexed { sentenceInParagraph, text ->
                        val sentenceId = "ch%02d:%03d:%03d".format(chapterIdx, paragraphIdx, sentenceInParagraph)
                        sql.execute(
                            """
                            INSERT INTO sentences
                                (book_id, global_order, chapter_idx, paragraph_idx, sentence_id, text, style_hint, speaker_key)
                            VALUES (?, ?, ?, ?, ?, ?, 'CALM', 'narrator')
                            """.trimIndent(),
                            listOf(bookId, order, chapterIdx, paragraphIdx, sentenceId, text)
                        )
                        order++
                    }
                    // One FTS chunk per paragraph; end_order is the spoiler-gate anchor.
                    val chunkId = "${bookId.take(12)}-ch%02d-p%03d".format(chapterIdx, paragraphIdx)
                    sql.execute(
                        """
                        INSERT INTO book_chunks (chunk_id, book_id, chapter_idx, start_order, end_order, speaker_tags, text)
                        VALUES (?, ?, ?, ?, ?, 'narrator', ?)
                        """.trimIndent(),
                        listOf(chunkId, bookId, chapterIdx, chunkStart, order - 1, sentences.joinToString(" "))
                    )
                }
                chapterRows += ChapterRange(chapterIdx, chapter.title, startOrder, order - 1)
            }
            chapterRows.forEach { range ->
                sql.execute(
                    "INSERT INTO chapters (book_id, chapter_idx, title, start_order, end_order) VALUES (?, ?, ?, ?, ?)",
                    listOf(bookId, range.chapterIdx, range.title, range.startOrder, range.endOrder)
                )
            }
            total
        }
    }

    /**
     * WO-003 comic import: books row (total_pages, zero sentences) + one
     * "Pages" chapter range (page index doubles as global_order cursor) +
     * comic_panels rows with full-page rects (panel detection comes later).
     * Idempotent by book_id like text import. Returns page count.
     */
    fun importComic(
        bookId: String,
        title: String,
        author: String,
        format: String,
        sourceUri: String,
        pageCount: Int
    ): Int {
        require(pageCount > 0) { "Comic import requires at least one page" }
        if (bookExists(bookId)) {
            val rows = sql.query(
                "SELECT total_pages AS n FROM books WHERE book_id = ?",
                listOf(bookId)
            )
            return if (rows.isEmpty()) pageCount else rows.first().intAt("n")
        }
        return sql.inTransaction {
            sql.execute(
                """
                INSERT INTO books
                    (book_id, title, author, format, reading_direction, language_tag,
                     total_sentences, total_pages, source_uri, imported_at_epoch_ms)
                VALUES (?, ?, ?, ?, 'LTR', 'en', 0, ?, ?, ?)
                """.trimIndent(),
                listOf(bookId, title, author, format, pageCount, sourceUri, System.currentTimeMillis())
            )
            sql.execute(
                "INSERT INTO chapters (book_id, chapter_idx, title, start_order, end_order) VALUES (?, 0, 'Pages', 0, ?)",
                listOf(bookId, pageCount - 1)
            )
            repeat(pageCount) { pageIdx ->
                sql.execute(
                    """
                    INSERT INTO comic_panels (book_id, page_idx, panel_order, rect_norm_json, has_dialogue, scene_caption)
                    VALUES (?, ?, 0, '[0,0,1,1]', 0, NULL)
                    """.trimIndent(),
                    listOf(bookId, pageIdx)
                )
            }
            pageCount
        }
    }

    /** WO-003 library listing: every imported book, newest first. */
    fun libraryBooks(): List<LibraryBook> =
        sql.query(
            """
            SELECT book_id, title, author, format, total_sentences, total_pages, imported_at_epoch_ms
            FROM books ORDER BY imported_at_epoch_ms DESC, title ASC
            """.trimIndent()
        ).map { row ->
            LibraryBook(
                bookId = row.stringAt("book_id"),
                title = row.stringAt("title"),
                author = row.stringAt("author"),
                format = runCatching { BookFormat.valueOf(row.stringAt("format")) }
                    .getOrDefault(BookFormat.TXT),
                totalSentences = row.intAt("total_sentences"),
                totalPages = row.intAt("total_pages"),
                importedAtEpochMs = row.longAt("imported_at_epoch_ms")
            )
        }

    /** WO-004 director cue cache (director_cues_cache), keyed by sentence window. */
    fun directorCueJson(bookId: String, startOrder: Int, endOrder: Int): String? {
        val rows = sql.query(
            "SELECT cue_json AS j FROM director_cues_cache WHERE book_id = ? AND start_order = ? AND end_order = ?",
            listOf(bookId, startOrder, endOrder)
        )
        return rows.firstOrNull()?.stringOrNull("j")
    }

    fun putDirectorCueJson(bookId: String, startOrder: Int, endOrder: Int, cueJson: String) {
        sql.execute(
            """
            INSERT INTO director_cues_cache (book_id, start_order, end_order, cue_json, created_at_epoch_ms)
            VALUES (?, ?, ?, ?, ?)
            ON CONFLICT(book_id, start_order, end_order) DO UPDATE SET
                cue_json = excluded.cue_json,
                created_at_epoch_ms = excluded.created_at_epoch_ms
            """.trimIndent(),
            listOf(bookId, startOrder, endOrder, cueJson, System.currentTimeMillis())
        )
    }

    /**
     * WO-006 spoiler trap input: entity names first revealed AFTER [cursor]
     * (entity_facts.source_order > cursor). The Q&A verifier blocks any
     * reply containing these, on top of the SQL citation gate.
     */
    fun futureEntityNames(bookId: String, cursor: Int): Set<String> =
        sql.query(
            """
            SELECT entity_key, display_name FROM entity_facts
            WHERE book_id = ? AND source_order > ?
            """.trimIndent(),
            listOf(bookId, cursor)
        ).flatMap { row ->
            listOfNotNull(row.stringOrNull("display_name"), row.stringOrNull("entity_key"))
        }.filter { it.isNotBlank() }.toSet()

    fun sentences(bookId: String): List<CanonicalSentence> =
        sql.query(
            """
            SELECT global_order, chapter_idx, paragraph_idx, sentence_id, text, style_hint, speaker_key, page_idx, bbox_norm_json
            FROM sentences WHERE book_id = ? ORDER BY global_order ASC
            """.trimIndent(),
            listOf(bookId)
        ).map { row ->
            CanonicalSentence(
                bookId = bookId,
                globalOrder = row.intAt("global_order"),
                chapterIdx = row.intAt("chapter_idx"),
                paragraphIdx = row.intAt("paragraph_idx"),
                sentenceId = row.stringAt("sentence_id"),
                text = row.stringAt("text"),
                speakerKey = row.stringAt("speaker_key"),
                styleHint = runCatching { DeliveryStyle.valueOf(row.stringAt("style_hint")) }
                    .getOrDefault(DeliveryStyle.CALM),
                pageIdx = (row["page_idx"] as? Number)?.toInt(),
                bboxNormJson = row.stringOrNull("bbox_norm_json")
            )
        }

    fun chapters(bookId: String): List<ChapterRange> =
        sql.query(
            "SELECT chapter_idx, title, start_order, end_order FROM chapters WHERE book_id = ? ORDER BY chapter_idx ASC",
            listOf(bookId)
        ).map { row ->
            ChapterRange(
                chapterIdx = row.intAt("chapter_idx"),
                title = row.stringAt("title"),
                startOrder = row.intAt("start_order"),
                endOrder = row.intAt("end_order")
            )
        }
}
