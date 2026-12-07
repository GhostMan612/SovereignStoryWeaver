package com.sovereign.storyweaver.data

import com.sovereign.storyweaver.domain.CanonicalSentence
import com.sovereign.storyweaver.domain.RagChunkHit
import com.sovereign.storyweaver.domain.SpoilerSafeRagEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * WO-001 §1.3 / §2: FTS5 search with the HARD SQL spoiler barrier.
 *
 * The barrier is enforced in SQL (`c.end_order <= :currentGlobalOrder`),
 * never by prompt instructions or post-filtering alone. A defensive
 * in-code filter is applied afterwards as a second line of defense.
 */
class SqliteFts5RagEngine(private val sql: SqlExecutor) : SpoilerSafeRagEngine {

    override suspend fun searchUpToCursor(
        bookId: String,
        query: String,
        currentGlobalOrder: Int,
        limit: Int
    ): List<RagChunkHit> = withContext(Dispatchers.IO) {
        val match = sanitizeFtsQuery(query)
        if (match.isEmpty()) return@withContext emptyList()
        val rows = sql.query(
            """
            SELECT c.chunk_id AS chunk_id,
                   c.chapter_idx AS chapter_idx,
                   c.start_order AS start_order,
                   c.end_order AS end_order,
                   c.text AS text,
                   f.rank AS score
            FROM chunks_fts f
            JOIN book_chunks c ON c.chunk_rowid = f.rowid
            WHERE chunks_fts MATCH ?
              AND c.book_id = ?
              AND c.end_order <= ?
            ORDER BY f.rank ASC
            LIMIT ?
            """.trimIndent(),
            listOf(match, bookId, currentGlobalOrder, limit)
        )
        rows.map { row ->
            RagChunkHit(
                chunkId = row.stringAt("chunk_id"),
                chapterIdx = row.intAt("chapter_idx"),
                startOrder = row.intAt("start_order"),
                endOrder = row.intAt("end_order"),
                text = row.stringAt("text"),
                score = (row["score"] as? Number)?.toDouble() ?: 0.0
            )
        }.filter { it.endOrder <= currentGlobalOrder } // defense in depth; SQL above is the barrier
    }

    /** Last [limit] sentences at or before the cursor, ascending. WO-001 §1.3 immediate context. */
    suspend fun immediateContext(
        bookId: String,
        currentGlobalOrder: Int,
        limit: Int = 5
    ): List<CanonicalSentence> = withContext(Dispatchers.IO) {
        val rows = sql.query(
            """
            SELECT global_order, chapter_idx, paragraph_idx, sentence_id, text, style_hint, speaker_key, page_idx, bbox_norm_json
            FROM sentences
            WHERE book_id = ? AND global_order <= ?
            ORDER BY global_order DESC
            LIMIT ?
            """.trimIndent(),
            listOf(bookId, currentGlobalOrder, limit)
        )
        rows.map { row ->
            CanonicalSentence(
                bookId = bookId,
                globalOrder = row.intAt("global_order"),
                chapterIdx = row.intAt("chapter_idx"),
                paragraphIdx = row.intAt("paragraph_idx"),
                sentenceId = row.stringAt("sentence_id"),
                text = row.stringAt("text"),
                speakerKey = row.stringAt("speaker_key")
            )
        }.reversed()
    }

    companion object {
        /**
         * WO-001 §2 FTS5 sanitization: strip every character except ASCII
         * letters, digits and spaces, then quote each token and OR-join for
         * bm25-ranked recall (WO-006 gate fix: AND-join made natural questions
         * return zero hits; the spoiler barrier is the SQL end_order predicate,
         * not query shape).
         * Apostrophes/hyphens/quotes/semicolons from user input can therefore
         * never break MATCH syntax or inject FTS operators.
         * Returns "" when nothing searchable remains (caller returns no hits).
         */
        fun sanitizeFtsQuery(raw: String): String =
            raw.lowercase()
                .map { ch -> if (ch.isLetterOrDigit() && ch.code < 128) ch else ' ' }
                .joinToString("")
                .split(Regex("\\s+"))
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString(" OR ") { "\"$it\"" }
    }
}
