package com.sovereign.storyweaver.audio

/**
 * Copy-B2 (clean-room from the Librera read-along pattern, GPLv3 —
 * IDEAS-ONLY, no Librera code): the utterance-ID state machine.
 *
 * No `onRangeStart` anywhere: the reference app has zero hits for it
 * repo-wide, so read-along sync is built from utterance-start/done
 * callbacks alone. The engine speaks one sentence per utterance; after
 * the last sentence of a paragraph it speaks a short *silent* utterance
 * carrying the paragraph-completion ID, and after the last sentence of
 * the page a silent utterance carrying the page-done ID. The silent
 * utterances are the separators — they carry state, not sound.
 *
 * ID scheme (StoryWeaver's own):
 * - `sw:s:<i>` — sentence `i` of the page.
 * - `sw:p:<n>` — paragraph `n` complete (silent separator utterance).
 * - `sw:stop` — the engine was stopped mid-utterance.
 * - `sw:page-done` — the page is finished (silent separator utterance).
 * - `sw:silence:<ms>` — a plain pause separator (no state change).
 *
 * The session is one page's worth of state. Unknown or stale IDs are
 * ignored — a late callback from a previous page can never move the
 * highlight. Pure Kotlin, no Android dependency — JVM-testable.
 */
object UtteranceIds {
    fun sentence(index: Int): String = "sw:s:$index"
    fun paragraphComplete(paragraphIndex: Int): String = "sw:p:$paragraphIndex"
    const val STOP: String = "sw:stop"
    const val PAGE_DONE: String = "sw:page-done"
    fun silence(millis: Int): String = "sw:silence:$millis"

    /** Silence after a paragraph, before the next paragraph starts. */
    const val PARAGRAPH_SEPARATOR_MS: Int = 350

    fun parse(id: String?): UtteranceId {
        if (id == null) return UtteranceId.Unknown
        return when {
            id == STOP -> UtteranceId.Stop
            id == PAGE_DONE -> UtteranceId.PageDone
            id.startsWith("sw:s:") -> id.removePrefix("sw:s:").toIntOrNull()
                ?.let { UtteranceId.Sentence(it) } ?: UtteranceId.Unknown
            id.startsWith("sw:p:") -> id.removePrefix("sw:p:").toIntOrNull()
                ?.let { UtteranceId.ParagraphComplete(it) } ?: UtteranceId.Unknown
            id.startsWith("sw:silence:") -> id.removePrefix("sw:silence:").toIntOrNull()
                ?.let { UtteranceId.Silence(it) } ?: UtteranceId.Unknown
            else -> UtteranceId.Unknown
        }
    }
}

sealed interface UtteranceId {
    data class Sentence(val index: Int) : UtteranceId
    data class ParagraphComplete(val paragraphIndex: Int) : UtteranceId
    object Stop : UtteranceId
    object PageDone : UtteranceId
    data class Silence(val millis: Int) : UtteranceId
    object Unknown : UtteranceId
}

interface ReadAlongListener {
    fun onHighlight(sentenceIndex: Int)
    fun onParagraphComplete(paragraphIndex: Int)
    fun onPageDone()
    fun onStopped(atSentenceIndex: Int)
}

/**
 * One page's read-along session. Driven by the service from the engine's
 * utterance callbacks: `onUtteranceStart` highlights, `onUtteranceDone`
 * advances. [paragraphOfSentence] maps each sentence index to its
 * paragraph index; the session derives paragraph ends from it.
 */
class ReadAlongSession(
    private val sentenceCount: Int,
    private val paragraphOfSentence: List<Int>,
    private val listener: ReadAlongListener
) {
    enum class State { IDLE, SPEAKING, BETWEEN_PARAGRAPHS, PAGE_DONE, STOPPED }

    var state: State = State.IDLE
        private set

    /** Sentence currently highlighted, or -1 before the first highlight. */
    var currentSentence: Int = -1
        private set

    /** Resets the session for a (new) page. */
    fun begin() {
        state = State.IDLE
        currentSentence = -1
    }

    fun onUtteranceStart(id: String?) {
        if (state == State.STOPPED || state == State.PAGE_DONE) return
        when (val parsed = UtteranceIds.parse(id)) {
            is UtteranceId.Sentence -> {
                if (parsed.index < 0 || parsed.index >= sentenceCount) return
                currentSentence = parsed.index
                state = State.SPEAKING
                listener.onHighlight(parsed.index)
            }
            is UtteranceId.Stop -> stop()
            else -> Unit // Separators and markers never highlight on start.
        }
    }

    fun onUtteranceDone(id: String?) {
        if (state == State.STOPPED || state == State.PAGE_DONE) return
        when (val parsed = UtteranceIds.parse(id)) {
            is UtteranceId.Sentence -> {
                if (parsed.index != currentSentence) return // stale callback
                if (isLastSentenceOfParagraph(parsed.index)) {
                    state = State.BETWEEN_PARAGRAPHS
                }
                // Otherwise the next sentence's onStart advances the highlight.
            }
            is UtteranceId.ParagraphComplete -> {
                if (state != State.BETWEEN_PARAGRAPHS) return
                if (currentSentence < 0) return
                if (paragraphOfSentence.getOrNull(currentSentence) != parsed.paragraphIndex) return
                state = State.IDLE
                listener.onParagraphComplete(parsed.paragraphIndex)
            }
            is UtteranceId.PageDone -> {
                state = State.PAGE_DONE
                listener.onPageDone()
            }
            is UtteranceId.Stop -> stop()
            else -> Unit // Silence separators carry no state.
        }
    }

    /**
     * Requests a stop. Returns true when there was live narration to stop
     * (the caller stops the engine now); false when nothing is speaking
     * yet, or already stopped/done. The awake position is the currently
     * highlighted sentence.
     */
    fun requestStop(): Boolean {
        if (state != State.SPEAKING && state != State.BETWEEN_PARAGRAPHS) return false
        stop()
        return true
    }

    private fun stop() {
        if (state == State.STOPPED) return
        state = State.STOPPED
        listener.onStopped(currentSentence.coerceAtLeast(0))
    }

    private fun isLastSentenceOfParagraph(index: Int): Boolean {
        val paragraph = paragraphOfSentence.getOrNull(index) ?: return index == sentenceCount - 1
        val next = paragraphOfSentence.getOrNull(index + 1)
        return next == null || next != paragraph
    }
}
