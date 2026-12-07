package com.sovereign.storyweaver.data

import com.sovereign.storyweaver.domain.CanonicalSentence
import com.sovereign.storyweaver.domain.ChapterRange
import com.sovereign.storyweaver.domain.DeliveryStyle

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
    fun importSeed(seed: SeedBook, bookId: String, sourceUri: String): Int {
        if (bookExists(bookId)) return totalSentences(bookId)
        return sql.inTransaction {
            val total = seed.chapters.sumOf { chapter ->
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
                listOf(bookId, seed.title, seed.author, seed.format, total, sourceUri, System.currentTimeMillis())
            )
            var order = 0
            val chapterRows = mutableListOf<ChapterRange>()
            seed.chapters.forEach { chapter ->
                val startOrder = order
                chapter.paragraphs.forEachIndexed { paragraphIdx, sentences ->
                    val chunkStart = order
                    sentences.forEachIndexed { sentenceInParagraph, text ->
                        val sentenceId = "ch%02d:%03d:%03d".format(chapter.chapterIdx, paragraphIdx, sentenceInParagraph)
                        sql.execute(
                            """
                            INSERT INTO sentences
                                (book_id, global_order, chapter_idx, paragraph_idx, sentence_id, text, style_hint, speaker_key)
                            VALUES (?, ?, ?, ?, ?, ?, 'CALM', 'narrator')
                            """.trimIndent(),
                            listOf(bookId, order, chapter.chapterIdx, paragraphIdx, sentenceId, text)
                        )
                        order++
                    }
                    // One FTS chunk per paragraph; end_order is the spoiler-gate anchor.
                    val chunkId = "${bookId.take(12)}-ch%02d-p%03d".format(chapter.chapterIdx, paragraphIdx)
                    sql.execute(
                        """
                        INSERT INTO book_chunks (chunk_id, book_id, chapter_idx, start_order, end_order, speaker_tags, text)
                        VALUES (?, ?, ?, ?, ?, 'narrator', ?)
                        """.trimIndent(),
                        listOf(chunkId, bookId, chapter.chapterIdx, chunkStart, order - 1, sentences.joinToString(" "))
                    )
                }
                chapterRows += ChapterRange(chapter.chapterIdx, chapter.title, startOrder, order - 1)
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
