package com.sovereign.storyweaver.qa

import com.sovereign.storyweaver.domain.CanonicalSentence
import com.sovereign.storyweaver.domain.EntitlementProvider
import com.sovereign.storyweaver.domain.EntitlementTier
import com.sovereign.storyweaver.domain.RagChunkHit
import com.sovereign.storyweaver.network.GroundedReply
import com.sovereign.storyweaver.network.QaClient
import com.sovereign.storyweaver.network.QaExcerpt

const val QA_REFUSAL_TEXT = "That hasn't come up yet in what we've read so far."
const val QA_MAX_EXCERPT_CHARS = 10_000 // ~2,500 tokens

/** Context retrieval seam over the spoiler-safe RAG engine (WO-006 §1.3). */
interface QaContextSource {
    suspend fun searchUpToCursor(
        bookId: String,
        query: String,
        currentGlobalOrder: Int,
        limit: Int = 6
    ): List<RagChunkHit>

    suspend fun immediateContext(
        bookId: String,
        currentGlobalOrder: Int,
        limit: Int = 5
    ): List<CanonicalSentence>
}

data class QaTurn(val question: String, val answer: String)

/**
 * Cursor-bound Q&A conversation (WO-006 §1.3): at most [MAX_TURNS] turns,
 * and the whole session resets once the reading cursor advances >20
 * sentences past where it started (stale context must never leak forward).
 */
class VoiceQaSession(val bookId: String, val cursorAtStart: Int) {
    val turns: MutableList<QaTurn> = mutableListOf()
    val isExhausted: Boolean get() = turns.size >= MAX_TURNS

    fun shouldResetAt(cursor: Int): Boolean = cursor - cursorAtStart > CURSOR_ADVANCE_RESET

    companion object {
        const val MAX_TURNS = 4
        const val CURSOR_ADVANCE_RESET = 20
    }
}

sealed interface QaOutcome {
    data class Answered(val reply: GroundedReply) : QaOutcome
    data class Refused(val message: String) : QaOutcome
    data class Failed(val message: String) : QaOutcome
}

/**
 * Post-generation spoiler trap (WO-006 §2): any cited order beyond the
 * cursor, or any unseen-future proper noun in the reply text, replaces the
 * whole reply with the safe refusal. Defense in depth on top of the SQL gate.
 */
object SpoilerVerifier {
    fun verifyNoSpoilerLeak(
        reply: GroundedReply,
        cursor: Int,
        unseenFutureEntities: Set<String>
    ): GroundedReply {
        if (reply.citedOrders.any { it > cursor }) {
            return GroundedReply(QA_REFUSAL_TEXT, emptyList())
        }
        val lowered = reply.spokenText.lowercase()
        if (unseenFutureEntities.any { it.isNotBlank() && lowered.contains(it.lowercase()) }) {
            return GroundedReply(QA_REFUSAL_TEXT, emptyList())
        }
        return reply
    }
}

/**
 * Spoiler-safe interactive voice Q&A coordinator (WO-006 §1.3):
 * RAG (cursor-gated in SQL) → optionally recency context → proxy /v1/qa with
 * excerpts only → post-generation verification. Zero-evidence questions are
 * refused locally without any network call.
 */
class VoiceQaCoordinator(
    private val contexts: QaContextSource,
    private val qaClient: QaClient,
    private val entitlement: EntitlementProvider,
    private val uidProvider: () -> String,
    private val futureEntities: suspend (bookId: String, cursor: Int) -> Set<String> = { _, _ -> emptySet() }
) {
    private val sessions = mutableMapOf<String, VoiceQaSession>()

    @Synchronized
    fun sessionFor(bookId: String, cursor: Int): VoiceQaSession {
        val existing = sessions[bookId]
        if (existing == null || existing.shouldResetAt(cursor)) {
            val fresh = VoiceQaSession(bookId, cursor)
            sessions[bookId] = fresh
            return fresh
        }
        return existing
    }

    suspend fun ask(bookId: String, question: String, cursor: Int): QaOutcome {
        val session = sessionFor(bookId, cursor)
        if (session.isExhausted) {
            return QaOutcome.Refused("Conversation limit reached — turn the page to start a new one.")
        }
        if (entitlement.tier.value == EntitlementTier.FREE_READER) {
            entitlement.refreshEntitlement()
            if (entitlement.tier.value == EntitlementTier.FREE_READER) {
                return QaOutcome.Refused("Voice Q&A needs an active trial or Premium.")
            }
        }

        val hits = contexts.searchUpToCursor(bookId, question, cursor)
        val excerpts: List<QaExcerpt> = when {
            hits.isNotEmpty() -> hits
                .map { QaExcerpt(text = it.text, startOrder = it.startOrder, endOrder = it.endOrder) }
                .takeWithinCap()
            isRecencyQuestion(question) -> {
                val context = contexts.immediateContext(bookId, cursor)
                if (context.isEmpty()) return QaOutcome.Refused(QA_REFUSAL_TEXT)
                listOf(
                    QaExcerpt(
                        text = context.joinToString(" ") { it.text },
                        startOrder = context.first().globalOrder,
                        endOrder = context.last().globalOrder
                    )
                ).takeWithinCap()
            }
            else -> return QaOutcome.Refused(QA_REFUSAL_TEXT) // zero-evidence: no network call
        }

        val reply = qaClient.askQa(uidProvider(), question, excerpts, cursor)
            ?: return QaOutcome.Failed("Q&A service unavailable — check connection and try again.")
        val verified = SpoilerVerifier.verifyNoSpoilerLeak(
            reply = reply,
            cursor = cursor,
            unseenFutureEntities = futureEntities(bookId, cursor)
        )
        session.turns += QaTurn(question, verified.spokenText)
        return QaOutcome.Answered(verified)
    }

    private fun List<QaExcerpt>.takeWithinCap(): List<QaExcerpt> {
        var total = 0
        val out = mutableListOf<QaExcerpt>()
        for (excerpt in this) {
            if (out.isNotEmpty() && total + excerpt.text.length > QA_MAX_EXCERPT_CHARS) break
            out += excerpt
            total += excerpt.text.length
        }
        return out
    }

    companion object {
        private val RECENCY_MARKERS = listOf(
            "just happened", "just read", "last thing", "recap",
            "summary so far", "what did i just", "latest chapter"
        )

        fun isRecencyQuestion(question: String): Boolean {
            val lowered = question.lowercase()
            return RECENCY_MARKERS.any { it in lowered }
        }
    }
}
