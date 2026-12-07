package com.sovereign.storyweaver.data

/**
 * Clean-room X-Ray entity index (copy-C C2) — IDEAS-ONLY from Kindle X-Ray
 * (proprietary, §8 C1–C4 of the REA report): People/Terms tabs with a
 * description + scrolling mention list; tapping a mention jumps to the page
 * with the term highlighted; offline per-book sidecar; "Hide Unread Clips"
 * as an opt-in.
 *
 * Nothing was ported (no Kindle code exists publicly). What was taken is
 * the *shape* — entity index + mention timeline + jump — plus StoryWeaver's
 * own inversion of the spoiler default, which Kindle gets backwards:
 *
 * - Descriptions are generated ONLY from text up to the reader's current
 *   position (local GGUF model if loaded, else the first-mention excerpt
 *   verbatim), with `describedUpTo {chapter, offset}` stamped on the field.
 * - `hideUnread` defaults to TRUE; opting out requires an explicit
 *   per-book confirm (enforced in [XRayPreferencesStore] — setting
 *   hideUnread=false without confirmedOptOut throws).
 * - Every mention/clip/description is filtered at query time by
 *   `mention.offset <= reader.position` (zero lookahead); an entity whose
 *   first mention is ahead is hidden entirely — not shown with an empty
 *   timeline, because an empty row leaks existence.
 * - The mention index lives in structured tables (`xray_entities` /
 *   `xray_mentions` in book_content.db), NEVER as an unfiltered
 *   concordance in the FTS5 content DB: extraction writes no rows to
 *   `book_chunks`/`chunks_fts`, and queries use the same position
 *   predicate as the FTS5 spoiler barrier (SQL first, in-code filter
 *   second — defense in depth, same as [SqliteFts5RagEngine]).
 *
 * Pure Kotlin except for the SQL stores (blocking, Dispatchers.IO by
 * callers, like [BookContentDatabase]). The Compose panel is
 * [com.sovereign.storyweaver.ui.XRayPanel].
 */

/** Entity kinds (Kindle: People / Terms incl. locations, jargon, events, objects). */
enum class EntityKind { PERSON, PLACE, TERM, EVENT, OBJECT }

/** One entity in the index. `firstOrder` is the spoiler-gate anchor. */
data class XRayEntity(
    val entityKey: String, // stable key: canonical display name, lowercased, spaces kept
    val displayName: String,
    val kind: EntityKind,
    val firstChapter: Int,
    val firstOrder: Int, // global_order of the first mention
    val mentionCount: Int, // total mentions in the book (never surfaced past the gate)
    val aliases: List<String> = emptyList()
)

/** One mention of an entity, anchored to the reading position. */
data class EntityMention(
    val entityKey: String,
    val chapterIdx: Int,
    val globalOrder: Int,
    val excerpt: String // the sentence the mention occurs in, verbatim
)

/** A description stamped with how far the reader had read when it was made. */
data class XRayDescription(
    val entityKey: String,
    val text: String, // <= 280 chars (popup budget)
    val describedUpToChapter: Int,
    val describedUpToOrder: Int,
    /** 'first-mention-excerpt' | 'local-gguf' — which source produced the text. */
    val source: String
)

/** Long-press entity popup model (in-flow spoiler-safe Q&A). */
data class EntityPopup(
    val entityKey: String,
    val displayName: String,
    val shortDescription: String, // <= 280 chars
    /** Visible mention count only — never reveals how many mentions lie ahead. */
    val visibleMentionCount: Int
)

/** Jump to a mention, with an exact return point ("Back to page N"). */
data class MentionJump(
    val entityKey: String,
    val targetOrder: Int,
    val targetChapter: Int,
    val returnOrder: Int,
    val returnChapter: Int,
    val returnLabel: String // e.g. "Back to page 12"
)

/** M-07: one row of `entity_facts` — first-mention fact for a capitalised span. */
data class EntityFact(
    /** Lowercase lookup key (e.g. "clementine hale"). */
    val entityKey: String,
    /** Display form as first written (e.g. "Clementine Hale"). */
    val displayName: String,
    /** The first-mention sentence (stored as `fact_text`). */
    val factText: String,
    /** `global_order` of the first mention. */
    val sourceOrder: Int
)

object EntityIndex {
    const val MAX_MENTIONS_PER_BOOK = 500
    const val MAX_DESCRIPTION_CHARS = 280
    const val MIN_SPAN_OCCURRENCES = 2

    // v1 kind hints (heuristic; a local GGUF model refines kind later).
    private val PLACE_HINTS = listOf("city", "river", "mountain", "kingdom", "castle", "forest", "village", "street", "harbor", "island", "valley", "tower")
    private val EVENT_HINTS = listOf("war", "battle", "festival", "treaty", "siege", "coronation", "rebellion")

    // Capitalised multi-word spans: 2+ words, each starting uppercase,
    // allowing lowercase connectors (of/the/van/von/de) inside.
    private val SPAN_REGEX = Regex(
        """\b([A-Z][a-z]+(?:\s+(?:of|the|van|von|de|di))?(?:\s+[A-Z][a-z]+)+)\b"""
    )

    // M-07: first-mention fact spans. Two or more consecutive capitalised
    // words, apostrophes allowed ("O'Brien Hale"); NO lowercase connectors
    // and NO >=2-occurrences threshold — unlike [SPAN_REGEX]/[extract] above,
    // which is the C2 X-Ray rule. Single capitalised words are NOT indexed.
    private val FACT_SPAN_REGEX =
        Regex("""\b([A-Z][a-z]+(?:'[a-z]+)?(?:\s+[A-Z][a-z]+(?:'[a-z]+)?)+)\b""")
    private val STOPWORDS = setOf("The", "A", "An", "And", "But", "For", "With", "From", "Chapter", "Part")

    /**
     * Extracts entities from already-parsed sentences.
     * Each input is (chapterIdx, globalOrder, sentenceText). Spans occurring
     * >= 2 times become entities; aliases merge by shared surname (last
     * token) when one span's words are a subset of another's. Mentions are
     * capped at [MAX_MENTIONS_PER_BOOK] (earliest first) per book.
     */
    fun extract(
        sentences: List<Triple<Int, Int, String>>
    ): Pair<List<XRayEntity>, List<EntityMention>> {
        val occurrences = mutableMapOf<String, MutableList<Triple<Int, Int, String>>>()
        for ((chapterIdx, order, text) in sentences) {
            for (match in SPAN_REGEX.findAll(text)) {
                val span = match.groupValues[1].trim()
                    .removePrefix("The ").removePrefix("A ").removePrefix("An ")
                val words = span.split(Regex("\\s+"))
                if (words.size < 2) continue
                if (words.first() in STOPWORDS) continue
                if (span.length > 80) continue
                occurrences.getOrPut(span) { mutableListOf() } += Triple(chapterIdx, order, text)
            }
        }
        // Merge aliases over ALL spans first: a once-occurring long form
        // ("Lord Eddard Stark") is still an alias of the frequent short
        // form ("Eddard Stark") — filtering to frequent spans before the
        // merge would drop the long form and lose the alias. Then keep
        // only groups whose TOTAL mentions reach the threshold, so a
        // once-occurring span on its own ("Winterfell Castle") never
        // becomes an entity.
        val merged = mergeAliases(occurrences)
        val entities = mutableListOf<XRayEntity>()
        val mentions = mutableListOf<EntityMention>()
        for ((canonical, group) in merged) {
            val allMentions = group.values.flatten().sortedBy { it.second }
            if (allMentions.size < MIN_SPAN_OCCURRENCES) continue
            val first = allMentions.first()
            entities += XRayEntity(
                entityKey = canonical.lowercase(),
                displayName = canonical,
                kind = classify(canonical),
                firstChapter = first.first,
                firstOrder = first.second,
                mentionCount = allMentions.size,
                aliases = group.keys.filter { it != canonical }.sorted()
            )
            for ((chapterIdx, order, text) in allMentions) {
                if (mentions.size >= MAX_MENTIONS_PER_BOOK) break
                mentions += EntityMention(canonical.lowercase(), chapterIdx, order, text)
            }
        }
        return entities.sortedBy { it.firstOrder } to mentions.sortedBy { it.globalOrder }
    }

    /**
     * M-07: extracts one [EntityFact] per distinct capitalised multi-word
     * span (e.g. "Elena Voss", "Clementine Hale"), keyed by its first
     * mention (`source_order`). This is the spoiler trap's second half:
     * `SpoilerVerifier`'s unseen-future-proper-noun check was vacuous in
     * production because nothing ever inserted into `entity_facts`.
     * First-mention order wins per entity; later mentions are ignored. The >=2-occurrences variant was rejected: in
     * the 60-sentence seed book no multi-word name occurs twice, so >=2x
     * would leave the spoiler trap dead on the only shipped book.
     * Pure Kotlin (no Android dependency) so the extractor is JVM-testable.
     */
    fun extractEntities(orderedSentences: List<Pair<Int, String>>): List<EntityFact> {
        val byKey = linkedMapOf<String, EntityFact>()
        for ((order, text) in orderedSentences) {
            for (match in FACT_SPAN_REGEX.findAll(text)) {
                val display = match.groupValues[1].trim()
                val key = display.lowercase()
                if (key !in byKey) {
                    byKey[key] = EntityFact(
                        entityKey = key,
                        displayName = display,
                        factText = text.trim(),
                        sourceOrder = order
                    )
                }
            }
        }
        return byKey.values.toList()
    }

    /** Alias-merge: spans sharing a surname where one span's words are a subset of the other's. */
    internal fun mergeAliases(
        occurrences: Map<String, List<Triple<Int, Int, String>>>
    ): Map<String, Map<String, List<Triple<Int, Int, String>>>> {
        val parent = occurrences.keys.associateWith { it }.toMutableMap()
        fun find(span: String): String {
            var root = span
            while (parent[root] != root) root = parent[root]!!
            return root
        }
        val spans = occurrences.keys.toList()
        for (i in spans.indices) {
            for (j in i + 1 until spans.size) {
                val a = spans[i]
                val b = spans[j]
                if (a.split(" ").last() != b.split(" ").last()) continue
                val aWords = a.split(" ").toSet()
                val bWords = b.split(" ").toSet()
                if (aWords.size == bWords.size) continue
                if (aWords.all { it in bWords } || bWords.all { it in aWords }) {
                    val ra = find(a)
                    val rb = find(b)
                    if (ra != rb) {
                        // Canonical is the longest span.
                        val canonical = if (a.length >= b.length) ra else rb
                        val other = if (canonical == ra) rb else ra
                        parent[other] = canonical
                    }
                }
            }
        }
        val groups = mutableMapOf<String, MutableMap<String, List<Triple<Int, Int, String>>>>()
        for (span in spans) {
            val root = find(span)
            groups.getOrPut(root) { mutableMapOf() }[span] = occurrences[span]!!
        }
        // Canonical key is the longest span in the group.
        return groups.entries.associate { (_, group) ->
            val canonical = group.keys.maxByOrNull { it.length }!!
            canonical to group
        }
    }

    internal fun classify(canonical: String): EntityKind {
        val lower = canonical.lowercase()
        return when {
            PLACE_HINTS.any { lower.contains(it) } -> EntityKind.PLACE
            EVENT_HINTS.any { lower.contains(it) } -> EntityKind.EVENT
            else -> EntityKind.PERSON
        }
    }

    /** First-mention excerpt, verbatim, within the popup budget. */
    fun excerptDescription(entity: XRayEntity, firstMentionText: String): XRayDescription {
        val text = firstMentionText.trim().take(MAX_DESCRIPTION_CHARS)
        return XRayDescription(
            entityKey = entity.entityKey,
            text = text,
            describedUpToChapter = entity.firstChapter,
            describedUpToOrder = entity.firstOrder,
            source = "first-mention-excerpt"
        )
    }

    /**
     * Spoiler gate, in-code (the store enforces the same bound in SQL):
     * with hideUnread on, only entities whose FIRST mention is at or before
     * the cursor are visible at all, and only mentions at or before the
     * cursor are listed. With hideUnread off (explicit per-book opt-out),
     * everything is visible.
     */
    fun visibleEntities(
        entities: List<XRayEntity>,
        mentions: List<EntityMention>,
        cursorOrder: Int,
        hideUnread: Boolean
    ): List<Pair<XRayEntity, List<EntityMention>>> {
        if (!hideUnread) {
            return entities.map { entity ->
                entity to mentions.filter { it.entityKey == entity.entityKey }
            }
        }
        return entities
            .filter { it.firstOrder <= cursorOrder }
            .map { entity ->
                entity to mentions.filter { it.entityKey == entity.entityKey && it.globalOrder <= cursorOrder }
            }
    }

    fun popupFor(
        entity: XRayEntity,
        description: XRayDescription,
        visibleMentionCount: Int
    ): EntityPopup = EntityPopup(
        entityKey = entity.entityKey,
        displayName = entity.displayName,
        shortDescription = description.text.take(MAX_DESCRIPTION_CHARS),
        visibleMentionCount = visibleMentionCount
    )
}

/**
 * SQL store for the X-Ray index (book_content.db — structured metadata
 * tables, NOT the FTS5 content tables). All queries carry the position
 * predicate; callers filter again in code via [EntityIndex.visibleEntities].
 */
class EntityIndexStore(private val sql: SqlExecutor) {

    /**
     * Builds (or rebuilds) the index for a book from its sentences. Idempotent.
     * Owns its own transaction for standalone rebuilds (re-import, hash change).
     */
    fun buildForBook(bookId: String) {
        sql.inTransaction { buildForBookInTransaction(bookId) }
    }

    /**
     * Same build, assuming the caller already holds a transaction. The import
     * path ([BookContentDatabase.importParsedBook]) calls this: opening a
     * second transaction inside the import would early-commit the import's
     * partial rows on executors whose nested transactions commit (the JVM
     * sqlite-jdbc executor), breaking import atomicity. The Android executor
     * joins nested transactions, but this store must not assume that.
     */
    fun buildForBookInTransaction(bookId: String) {
        val rows = sql.query(
            "SELECT chapter_idx, global_order, text FROM sentences WHERE book_id = ? ORDER BY global_order ASC",
            listOf(bookId)
        )
        val sentences = rows.map { Triple(it.intAt("chapter_idx"), it.intAt("global_order"), it.stringAt("text")) }
        val (entities, mentions) = EntityIndex.extract(sentences)
        sql.execute("DELETE FROM xray_mentions WHERE book_id = ?", listOf(bookId))
        sql.execute("DELETE FROM xray_entities WHERE book_id = ?", listOf(bookId))
        for (entity in entities) {
            sql.execute(
                """
                INSERT INTO xray_entities
                    (book_id, entity_key, display_name, kind, first_chapter, first_order, mention_count, aliases_json)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
                listOf(
                    bookId, entity.entityKey, entity.displayName, entity.kind.name,
                    entity.firstChapter, entity.firstOrder, entity.mentionCount,
                    entity.aliases.joinToString("|")
                )
            )
        }
        for (mention in mentions) {
            sql.execute(
                """
                INSERT INTO xray_mentions (book_id, entity_key, chapter_idx, mention_order, excerpt)
                VALUES (?, ?, ?, ?, ?)
                """.trimIndent(),
                listOf(bookId, mention.entityKey, mention.chapterIdx, mention.globalOrder, mention.excerpt)
            )
        }
    }

    /** Entities visible at [cursorOrder]; hideUnread=true is the default. */
    fun visibleEntities(bookId: String, cursorOrder: Int, hideUnread: Boolean = true): List<XRayEntity> {
        val rows = if (hideUnread) {
            sql.query(
                """
                SELECT entity_key, display_name, kind, first_chapter, first_order, mention_count, aliases_json
                FROM xray_entities WHERE book_id = ? AND first_order <= ?
                ORDER BY first_order ASC
                """.trimIndent(),
                listOf(bookId, cursorOrder)
            )
        } else {
            sql.query(
                """
                SELECT entity_key, display_name, kind, first_chapter, first_order, mention_count, aliases_json
                FROM xray_entities WHERE book_id = ? ORDER BY first_order ASC
                """.trimIndent(),
                listOf(bookId)
            )
        }
        return rows.map { row ->
            XRayEntity(
                entityKey = row.stringAt("entity_key"),
                displayName = row.stringAt("display_name"),
                kind = runCatching { EntityKind.valueOf(row.stringAt("kind")) }.getOrDefault(EntityKind.TERM),
                firstChapter = row.intAt("first_chapter"),
                firstOrder = row.intAt("first_order"),
                mentionCount = row.intAt("mention_count"),
                aliases = row.stringOrNull("aliases_json")?.split("|")?.filter { it.isNotEmpty() } ?: emptyList()
            )
        }.filter { !hideUnread || it.firstOrder <= cursorOrder } // defense in depth
    }

    /** Mentions of one entity visible at [cursorOrder] (SQL gate + in-code filter). */
    fun visibleMentions(
        bookId: String,
        entityKey: String,
        cursorOrder: Int,
        hideUnread: Boolean = true
    ): List<EntityMention> {
        val rows = if (hideUnread) {
            sql.query(
                """
                SELECT chapter_idx, mention_order, excerpt FROM xray_mentions
                WHERE book_id = ? AND entity_key = ? AND mention_order <= ?
                ORDER BY mention_order ASC
                """.trimIndent(),
                listOf(bookId, entityKey, cursorOrder)
            )
        } else {
            sql.query(
                """
                SELECT chapter_idx, mention_order, excerpt FROM xray_mentions
                WHERE book_id = ? AND entity_key = ? ORDER BY mention_order ASC
                """.trimIndent(),
                listOf(bookId, entityKey)
            )
        }
        return rows.map { row ->
            EntityMention(entityKey, row.intAt("chapter_idx"), row.intAt("mention_order"), row.stringAt("excerpt"))
        }.filter { !hideUnread || it.globalOrder <= cursorOrder }
    }

    /**
     * Description for an entity, drawn ONLY from text up to [cursorOrder]:
     * the first-mention excerpt verbatim by default, or [generateWithModel]
     * (a local GGUF model loaded from Documents/.Sovereign_GGUFs — supplied
     * by the Android layer, never by this store) applied to that excerpt.
     * Returns null when the entity is not yet introduced at the cursor.
     */
    fun descriptionFor(
        bookId: String,
        entityKey: String,
        cursorOrder: Int,
        generateWithModel: ((String) -> String)? = null
    ): XRayDescription? {
        val rows = sql.query(
            """
            SELECT e.first_chapter AS first_chapter, e.first_order AS first_order,
                   m.excerpt AS excerpt
            FROM xray_entities e
            JOIN xray_mentions m
              ON m.book_id = e.book_id AND m.entity_key = e.entity_key
             AND m.mention_order = e.first_order
            WHERE e.book_id = ? AND e.entity_key = ? AND e.first_order <= ?
            """.trimIndent(),
            listOf(bookId, entityKey, cursorOrder)
        )
        val row = rows.firstOrNull() ?: return null
        val entity = XRayEntity(
            entityKey = entityKey,
            displayName = "",
            kind = EntityKind.TERM,
            firstChapter = row.intAt("first_chapter"),
            firstOrder = row.intAt("first_order"),
            mentionCount = 0
        )
        val excerpt = row.stringAt("excerpt")
        return if (generateWithModel != null) {
            val generated = generateWithModel(excerpt).take(EntityIndex.MAX_DESCRIPTION_CHARS)
            XRayDescription(entityKey, generated, entity.firstChapter, entity.firstOrder, "local-gguf")
        } else {
            EntityIndex.excerptDescription(entity, excerpt)
        }
    }
}

/**
 * Per-book X-Ray spoiler preference (user_state.db — user state, not book
 * content). `hideUnread` defaults to TRUE; turning it off requires the
 * explicit per-book confirm dialog, recorded as `confirmed_opt_out = 1`.
 * The store refuses an unconfirmed opt-out rather than silently allowing it.
 */
class XRayPreferencesStore(private val sql: SqlExecutor) {

    fun hideUnread(bookId: String): Boolean {
        val rows = sql.query(
            "SELECT hide_unread AS h FROM xray_preferences WHERE book_id = ?",
            listOf(bookId)
        )
        return rows.firstOrNull()?.let { (it["h"] as? Number)?.toInt() != 0 } ?: true
    }

    fun setHideUnread(bookId: String, hideUnread: Boolean, confirmedOptOut: Boolean = false) {
        require(hideUnread || confirmedOptOut) {
            "Showing future mentions requires the explicit per-book confirm dialog (confirmedOptOut=true)"
        }
        sql.execute(
            """
            INSERT INTO xray_preferences (book_id, hide_unread, confirmed_opt_out, updated_at_epoch_ms)
            VALUES (?, ?, ?, ?)
            ON CONFLICT(book_id) DO UPDATE SET
                hide_unread = excluded.hide_unread,
                confirmed_opt_out = excluded.confirmed_opt_out,
                updated_at_epoch_ms = excluded.updated_at_epoch_ms
            """.trimIndent(),
            listOf(bookId, if (hideUnread) 1 else 0, if (confirmedOptOut) 1 else 0, System.currentTimeMillis())
        )
    }
}
