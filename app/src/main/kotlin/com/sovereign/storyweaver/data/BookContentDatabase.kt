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
    companion object {
        /** scene_caption sentinel marking WO-007-segmented pages. */
        const val SEGMENTED_SENTINEL = "wo007-segmented"
    }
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
            // m-04: persist the parsed language/direction instead of the old
            // hardcoded 'LTR', 'en' (sanitized: only LTR/RTL, 2–3 letter tag).
            val readingDirection =
                if (parsed.readingDirection == "RTL") "RTL" else "LTR"
            val languageTag = parsed.languageTag.takeIf { it.matches(Regex("[a-z]{2,3}")) } ?: "en"
            // books row first: chapters/sentences/chunks hold FKs to it.
            sql.execute(
                """
                INSERT INTO books
                    (book_id, title, author, format, reading_direction, language_tag,
                     total_sentences, total_pages, source_uri, imported_at_epoch_ms)
                VALUES (?, ?, ?, ?, ?, ?, ?, 0, ?, ?)
                """.trimIndent(),
                listOf(bookId, parsed.title, parsed.author, parsed.format, readingDirection, languageTag, total, sourceUri, System.currentTimeMillis())
            )
            var order = 0
            val chapterRows = mutableListOf<ChapterRange>()
            val orderedSentences = mutableListOf<Pair<Int, String>>()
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
                        orderedSentences += order to text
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
            // M-07: populate entity_facts in the same transaction so the
            // unseen-entity spoiler trap is live on every imported book.
            // (Re-import early-returns above, so facts are never duplicated.)
            insertEntityFacts(bookId, EntityIndex.extractEntities(orderedSentences))
            // Copy-C C2: build the X-Ray entity index at import, in the same
            // transaction (structured metadata tables only; never touches
            // chunks_fts). Uses the non-transactional build: opening a second
            // transaction here would early-commit the import on executors
            // whose nested transactions commit (JVM sqlite-jdbc).
            // Comics have no sentences and skip this path.
            EntityIndexStore(sql).buildForBookInTransaction(bookId)
            total
        }
    }

    /**
     * M-07: inserts [facts] for [bookId] (callers run inside the import
     * transaction). `fact_text` is the first-mention sentence.
     */
    fun insertEntityFacts(bookId: String, facts: List<EntityFact>) {
        facts.forEach { fact ->
            sql.execute(
                """
                INSERT INTO entity_facts (book_id, entity_key, display_name, fact_text, source_order)
                VALUES (?, ?, ?, ?, ?)
                """.trimIndent(),
                listOf(bookId, fact.entityKey, fact.displayName, fact.factText, fact.sourceOrder)
            )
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
        pageCount: Int,
        metadata: ComicBookMetadata? = null,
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
            if (metadata != null) {
                sql.execute(
                    """
                    INSERT INTO comic_metadata
                        (book_id, series, number, summary, writer, artist, genre,
                         year, month, day, publishing_status, has_comic_info)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """.trimIndent(),
                    listOf(
                        bookId, metadata.series, metadata.number, metadata.summary,
                        metadata.writer, metadata.artist, metadata.genre, metadata.year,
                        metadata.month, metadata.day, metadata.publishingStatus,
                        if (metadata.hasComicInfo) 1 else 0,
                    )
                )
            }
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

    /** ComicInfo.xml metadata for one book, if a comic_metadata row exists. */
    fun comicMetadata(bookId: String): ComicBookMetadata? {
        val rows = sql.query(
            """
            SELECT series, number, summary, writer, artist, genre,
                   year, month, day, publishing_status, has_comic_info
            FROM comic_metadata WHERE book_id = ?
            """.trimIndent(),
            listOf(bookId)
        )
        if (rows.isEmpty()) return null
        val row = rows.first()
        fun intOrNull(key: String): Int? = (row[key] as? Number)?.toInt()
        return ComicBookMetadata(
            series = row.stringOrNull("series"),
            number = row.stringOrNull("number"),
            summary = row.stringOrNull("summary"),
            writer = row.stringOrNull("writer"),
            artist = row.stringOrNull("artist"),
            genre = row.stringOrNull("genre"),
            year = intOrNull("year"),
            month = intOrNull("month"),
            day = intOrNull("day"),
            publishingStatus = row.stringOrNull("publishing_status"),
            hasComicInfo = intOrNull("has_comic_info") != 0,
        )
    }

    /** WO-003 library listing: every imported book, newest first. */
    fun libraryBooks(): List<LibraryBook> =
        sql.query(
            """
            SELECT b.book_id, b.title, b.author, b.format, b.total_sentences, b.total_pages,
                   b.imported_at_epoch_ms,
                   m.series AS comic_series, m.number AS comic_number, m.writer AS comic_writer,
                   m.genre AS comic_genre, m.year AS comic_year
            FROM books b LEFT JOIN comic_metadata m ON m.book_id = b.book_id
            ORDER BY b.imported_at_epoch_ms DESC, b.title ASC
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
                importedAtEpochMs = row.longAt("imported_at_epoch_ms"),
                comicSeries = row.stringOrNull("comic_series"),
                comicNumber = row.stringOrNull("comic_number"),
                comicWriter = row.stringOrNull("comic_writer"),
                comicGenre = row.stringOrNull("comic_genre"),
                comicYear = (row["comic_year"] as? Number)?.toInt(),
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

    /** One segmented panel incl. normalized rect (WO-007). */
    data class ComicPanel(
        val pageIdx: Int,
        val panelOrder: Int,
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float,
        val hasDialogue: Boolean
    )

    /** OCR outcome for one panel: normalized dialogue text and/or an SFX tag. */
    data class ComicPanelSpec(
        val x: Float,
        val y: Float,
        val width: Float,
        val height: Float,
        val dialogue: String = "",
        val sfxTag: String? = null
    )

    fun comicPanels(bookId: String): List<ComicPanel> =
        sql.query(
            """
            SELECT page_idx, panel_order, rect_norm_json, has_dialogue
            FROM comic_panels WHERE book_id = ? ORDER BY page_idx ASC, panel_order ASC
            """.trimIndent(),
            listOf(bookId)
        ).map { row ->
            val rect = row.stringAt("rect_norm_json")
                .split(',', '[', ']')
                .mapNotNull { it.trim().toFloatOrNull() }
            ComicPanel(
                pageIdx = row.intAt("page_idx"),
                panelOrder = row.intAt("panel_order"),
                x = rect.getOrElse(0) { 0f },
                y = rect.getOrElse(1) { 0f },
                width = rect.getOrElse(2) { 1f },
                height = rect.getOrElse(3) { 1f },
                hasDialogue = row.intAt("has_dialogue") == 1
            )
        }

    fun isPageSegmented(bookId: String, pageIdx: Int): Boolean =
        sql.query(
            "SELECT 1 AS one FROM comic_panels WHERE book_id = ? AND page_idx = ? AND scene_caption = ? LIMIT 1",
            listOf(bookId, pageIdx, SEGMENTED_SENTINEL)
        ).isNotEmpty()

    /**
     * WO-007: replaces one page's panels + dialogue sentences + FTS chunks.
     * Sentence global_orders are sparse-stable (page*1000 + panel*10 + n) so
     * lazy out-of-order page processing can never reorder the book.
     * SFX-classified panels become a single `sfx:<tag>` speaker sentence.
     */
    fun replaceComicPage(bookId: String, pageIdx: Int, panels: List<ComicPanelSpec>) {
        require(panels.isNotEmpty()) { "replaceComicPage requires at least one panel" }
        sql.inTransaction {
            sql.execute(
                "DELETE FROM comic_panels WHERE book_id = ? AND page_idx = ?",
                listOf(bookId, pageIdx)
            )
            sql.execute(
                "DELETE FROM sentences WHERE book_id = ? AND page_idx = ?",
                listOf(bookId, pageIdx)
            )
            val chunkPrefix = "${bookId.take(12)}-pg%04d-".format(pageIdx)
            sql.execute(
                "DELETE FROM book_chunks WHERE chunk_id LIKE ?",
                listOf("$chunkPrefix%")
            )
            panels.forEachIndexed { panelIdx, spec ->
                val rectJson = "[%.4f,%.4f,%.4f,%.4f]".format(
                    java.util.Locale.US, spec.x, spec.y, spec.width, spec.height
                )
                val caption = if (panelIdx == 0) SEGMENTED_SENTINEL else null
                // SFX sentence first (the sound lands as you arrive), then dialogue.
                val sentencesInPanel: List<Pair<String, String>> =
                    (listOfNotNull(spec.sfxTag?.let { it to "sfx:$it" }) +
                        SentenceSplitter.split(spec.dialogue).map { it to "narrator" })
                sql.execute(
                    """
                    INSERT INTO comic_panels (book_id, page_idx, panel_order, rect_norm_json, has_dialogue, scene_caption)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """.trimIndent(),
                    listOf(
                        bookId, pageIdx, panelIdx, rectJson,
                        if (sentencesInPanel.isNotEmpty()) 1 else 0, caption
                    )
                )
                var firstDialogueOrder = -1
                var lastDialogueOrder = -1
                sentencesInPanel.forEachIndexed { sentenceIdx, (text, speaker) ->
                    val order = pageIdx * 1000 + panelIdx * 10 + sentenceIdx
                    if (speaker == "narrator") {
                        if (firstDialogueOrder < 0) firstDialogueOrder = order
                        lastDialogueOrder = order
                    }
                    val sentenceId = "pg%04d-p%02d-s%02d".format(pageIdx, panelIdx, sentenceIdx)
                    sql.execute(
                        """
                        INSERT INTO sentences
                            (book_id, global_order, chapter_idx, paragraph_idx, sentence_id, text, style_hint, speaker_key, page_idx, bbox_norm_json)
                        VALUES (?, ?, 0, ?, ?, ?, 'CALM', ?, ?, ?)
                        """.trimIndent(),
                        listOf(bookId, order, panelIdx, sentenceId, text, speaker, pageIdx, rectJson)
                    )
                }
                if (firstDialogueOrder >= 0) {
                    sql.execute(
                        """
                        INSERT INTO book_chunks (chunk_id, book_id, chapter_idx, start_order, end_order, speaker_tags, text)
                        VALUES (?, ?, 0, ?, ?, 'narrator', ?)
                        """.trimIndent(),
                        listOf(
                            "$chunkPrefix${"%02d".format(panelIdx)}",
                            bookId, firstDialogueOrder, lastDialogueOrder, spec.dialogue
                        )
                    )
                }
            }
        }
    }

    fun sentences(bookId: String): List<CanonicalSentence> =
        mapSentenceRows(
            bookId,
            sql.query(
                """
                SELECT global_order, chapter_idx, paragraph_idx, sentence_id, text, style_hint, speaker_key, page_idx, bbox_norm_json
                FROM sentences WHERE book_id = ? ORDER BY global_order ASC
                """.trimIndent(),
                listOf(bookId)
            )
        )

    /**
     * m-11 pure-DB half (L-07): one page of a book's sentences, in
     * global_order. The service still loads the whole book today; this is
     * the query the windowed loadBook will page through (service /
     * prefetch / director / seek restructure is the Gradle+device
     * follow-up). `limit` <= 0 returns empty — SQLite treats LIMIT -1 as
     * "no limit", so the guard must happen here; a negative `offset`
     * coerces to 0. Served by the existing (book_id, global_order) PK.
     */
    fun sentencesWindowed(bookId: String, offset: Int, limit: Int): List<CanonicalSentence> {
        if (limit <= 0) return emptyList()
        return mapSentenceRows(
            bookId,
            sql.query(
                """
                SELECT global_order, chapter_idx, paragraph_idx, sentence_id, text, style_hint, speaker_key, page_idx, bbox_norm_json
                FROM sentences WHERE book_id = ? ORDER BY global_order ASC LIMIT ? OFFSET ?
                """.trimIndent(),
                listOf(bookId, limit, offset.coerceAtLeast(0))
            )
        )
    }

    /** m-11: total sentences, so a windowed view knows its size without loading rows. */
    /** A character already met in unlocked text (first mention at [firstOrder]). */
    data class IntroducedEntity(
        val entityKey: String,
        val displayName: String,
        val firstOrder: Int
    )

    /**
     * G-06 cast-picker gate: only entities whose FIRST mention is at or before
     * [cursor] are returned. A character introduced later must never appear in
     * the picker - its very existence is a spoiler.
     */
    fun introducedEntities(bookId: String, cursor: Int): List<IntroducedEntity> =
        sql.query(
            """
            SELECT entity_key, MAX(display_name) AS display_name, MIN(source_order) AS first_order
            FROM entity_facts
            WHERE book_id = ? AND source_order <= ?
            GROUP BY entity_key
            ORDER BY first_order ASC, entity_key ASC
            """.trimIndent(),
            listOf(bookId, cursor)
        ).mapNotNull { row ->
            val key = row.stringOrNull("entity_key") ?: return@mapNotNull null
            IntroducedEntity(
                entityKey = key,
                displayName = row.stringOrNull("display_name") ?: key,
                firstOrder = row.intAt("first_order")
            )
        }

    fun sentenceCount(bookId: String): Int =
        sql.query(
            "SELECT COUNT(*) AS c FROM sentences WHERE book_id = ?",
            listOf(bookId)
        ).firstOrNull()?.intAt("c") ?: 0

    /**
     * m-11: list index of the first sentence at/after [globalOrder], without
     * loading the book. Returns the sentence count when every sentence is
     * before [globalOrder] (caller clamps).
     */
    fun sentenceIndexAtOrAfterOrder(bookId: String, globalOrder: Int): Int =
        sql.query(
            "SELECT COUNT(*) AS c FROM sentences WHERE book_id = ? AND global_order < ?",
            listOf(bookId, globalOrder)
        ).firstOrNull()?.intAt("c") ?: 0

    private fun mapSentenceRows(
        bookId: String,
        rows: List<Map<String, Any?>>
    ): List<CanonicalSentence> = rows.map { row ->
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
