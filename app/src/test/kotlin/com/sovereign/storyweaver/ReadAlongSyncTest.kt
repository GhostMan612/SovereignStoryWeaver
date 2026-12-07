package com.sovereign.storyweaver

import com.sovereign.storyweaver.audio.ReadAlongHighlighter
import com.sovereign.storyweaver.audio.ReadAlongHighlighter.WordBox
import com.sovereign.storyweaver.audio.ReadAlongListener
import com.sovereign.storyweaver.audio.ReadAlongSession
import com.sovereign.storyweaver.audio.UtteranceId
import com.sovereign.storyweaver.audio.UtteranceIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Copy-B2 gates: the utterance-ID protocol (paragraph-completion IDs,
 * stop signal, page-done signal, silence separators) and backward
 * prefix matching over laid-out words. Pure JVM.
 */
class ReadAlongSyncTest {

    // ---------- Utterance IDs ----------

    @Test
    fun utteranceIdsRoundTrip() {
        assertEquals(UtteranceId.Sentence(3), UtteranceIds.parse(UtteranceIds.sentence(3)))
        assertEquals(
            UtteranceId.ParagraphComplete(1),
            UtteranceIds.parse(UtteranceIds.paragraphComplete(1))
        )
        assertEquals(UtteranceId.Stop, UtteranceIds.parse(UtteranceIds.STOP))
        assertEquals(UtteranceId.PageDone, UtteranceIds.parse(UtteranceIds.PAGE_DONE))
        assertEquals(UtteranceId.Silence(350), UtteranceIds.parse(UtteranceIds.silence(350)))
        assertEquals(UtteranceId.Unknown, UtteranceIds.parse("garbage"))
        assertEquals(UtteranceId.Unknown, UtteranceIds.parse(null))
        assertEquals(UtteranceId.Unknown, UtteranceIds.parse("sw:s:not-a-number"))
        assertEquals(350, UtteranceIds.PARAGRAPH_SEPARATOR_MS)
    }

    // ---------- ReadAlongSession ----------

    private class RecordingListener : ReadAlongListener {
        val events = ArrayList<String>()
        override fun onHighlight(sentenceIndex: Int) {
            events += "highlight:$sentenceIndex"
        }

        override fun onParagraphComplete(paragraphIndex: Int) {
            events += "paragraph:$paragraphIndex"
        }

        override fun onPageDone() {
            events += "page-done"
        }

        override fun onStopped(atSentenceIndex: Int) {
            events += "stopped:$atSentenceIndex"
        }
    }

    @Test
    fun sessionHappyPathAcrossTwoParagraphs() {
        val listener = RecordingListener()
        // Sentences 0,1 in paragraph 0; sentence 2 in paragraph 1.
        val session = ReadAlongSession(3, listOf(0, 0, 1), listener)
        session.begin()
        session.onUtteranceStart(UtteranceIds.sentence(0))
        session.onUtteranceDone(UtteranceIds.sentence(0))
        session.onUtteranceStart(UtteranceIds.sentence(1))
        session.onUtteranceDone(UtteranceIds.sentence(1))
        // Paragraph 0 ends: the silent separator carries the marker.
        session.onUtteranceStart(UtteranceIds.paragraphComplete(0))
        session.onUtteranceDone(UtteranceIds.paragraphComplete(0))
        session.onUtteranceStart(UtteranceIds.sentence(2))
        session.onUtteranceDone(UtteranceIds.sentence(2))
        session.onUtteranceDone(UtteranceIds.PAGE_DONE)
        assertEquals(
            listOf(
                "highlight:0", "highlight:1", "paragraph:0", "highlight:2", "page-done"
            ),
            listener.events
        )
        assertEquals(ReadAlongSession.State.PAGE_DONE, session.state)
    }

    @Test
    fun sessionIgnoresStaleUnknownAndSilenceIds() {
        val listener = RecordingListener()
        val session = ReadAlongSession(2, listOf(0, 0), listener)
        session.begin()
        session.onUtteranceStart("sw:s:99") // out of range
        session.onUtteranceStart("nonsense")
        session.onUtteranceDone(UtteranceIds.silence(350))
        session.onUtteranceStart(UtteranceIds.sentence(0))
        session.onUtteranceDone(UtteranceIds.sentence(1)) // not the current one
        session.onUtteranceDone(UtteranceIds.paragraphComplete(7)) // wrong paragraph, wrong state
        session.onUtteranceDone(UtteranceIds.sentence(0))
        session.onUtteranceDone(UtteranceIds.PAGE_DONE)
        assertEquals(listOf("highlight:0", "page-done"), listener.events)
    }

    @Test
    fun sessionStopReportsAwakeSentenceAndFreezes() {
        val listener = RecordingListener()
        val session = ReadAlongSession(3, listOf(0, 0, 0), listener)
        session.begin()
        session.onUtteranceStart(UtteranceIds.sentence(0))
        session.onUtteranceDone(UtteranceIds.sentence(0))
        session.onUtteranceStart(UtteranceIds.sentence(1))
        assertTrue(session.requestStop())
        assertEquals(listOf("highlight:0", "highlight:1", "stopped:1"), listener.events)
        assertEquals(ReadAlongSession.State.STOPPED, session.state)
        // Late callbacks after the stop are ignored.
        session.onUtteranceDone(UtteranceIds.sentence(1))
        session.onUtteranceStart(UtteranceIds.sentence(2))
        assertEquals(listOf("highlight:0", "highlight:1", "stopped:1"), listener.events)
        // A second stop request is a no-op.
        assertFalse(session.requestStop())
        // ...but begin() re-arms the session for the next page.
        session.begin()
        assertEquals(ReadAlongSession.State.IDLE, session.state)
        session.onUtteranceStart(UtteranceIds.sentence(0))
        assertEquals("highlight:0", listener.events.last())
    }

    @Test
    fun sessionStopWhenIdleIsNoop() {
        val listener = RecordingListener()
        val session = ReadAlongSession(1, listOf(0), listener)
        session.begin()
        assertFalse(session.requestStop())
        assertTrue(listener.events.isEmpty())
        session.onUtteranceDone(UtteranceIds.PAGE_DONE)
        assertFalse(session.requestStop())
    }

    // ---------- ReadAlongHighlighter ----------

    private fun layout(vararg lines: List<String>): List<WordBox> {
        val out = ArrayList<WordBox>()
        var y = 0f
        for (line in lines) {
            var x = 0f
            for (word in line) {
                val w = word.length * 10f
                out += WordBox(word, x, y, x + w, y + 20f)
                x += w + 5f
            }
            y += 30f
        }
        return out
    }

    @Test
    fun highlighterFindsSingleLineSentence() {
        val words = layout(listOf("The", "cat", "sat", "on", "the", "mat", "today."))
        val rects = ReadAlongHighlighter.locate("The cat sat on the mat today.", words, 0, 0)
        assertEquals(1, rects!!.runs.size)
        assertEquals("The cat sat on the mat today.", rects.runs[0].text)
        assertEquals(0f, rects.runs[0].left, 0.01f)
        // A sub-sentence search starts from the word it is expected at.
        val sub = ReadAlongHighlighter.locate("cat sat on the mat", words, 1, 0)
        assertEquals(1, sub!!.runs.size)
        assertEquals("cat sat on the mat", sub.runs[0].text)
        assertEquals(35f, sub.runs[0].left, 0.01f) // "cat" starts after "The "
    }

    @Test
    fun highlighterMergesWrappedLinesIntoRuns() {
        val words = layout(
            listOf("The", "quick", "brown", "fox"),
            listOf("jumps", "over", "the", "lazy", "dog.")
        )
        val rects = ReadAlongHighlighter.locate("quick brown fox jumps over the lazy dog", words, 0, 0)
        assertEquals(2, rects!!.runs.size)
        assertEquals("quick brown fox", rects.runs[0].text)
        assertEquals("jumps over the lazy dog.", rects.runs[1].text)
        assertTrue(rects.runs[1].top > rects.runs[0].top)
    }

    @Test
    fun highlighterBackwardSearchResolvesRepeatedWords() {
        val words = layout(listOf("the", "cat", "sat", "the", "dog", "ran", "the", "bird", "flew"))
        // "the dog ran" must anchor at the middle "the" (index 3), not the first.
        val rects = ReadAlongHighlighter.locate("the dog ran", words, 8, 0)
        assertEquals(1, rects!!.runs.size)
        assertEquals("the dog ran", rects.runs[0].text)
        // left edge: "the"(0-30) "cat"(35-65) "sat"(70-100) "the"(105-135) -> 105.
        assertEquals(105f, rects.runs[0].left, 0.01f)
    }

    @Test
    fun highlighterReturnsNullWhenSentenceIsAbsent() {
        val words = layout(listOf("The", "cat", "sat"))
        assertNull(ReadAlongHighlighter.locate("the dog ran away", words, 0, 0))
        assertNull(ReadAlongHighlighter.locate("", words, 0, 0))
        assertNull(ReadAlongHighlighter.locate("hello", emptyList(), 0, 0))
    }

    @Test
    fun highlighterToleratesPunctuationDifferences() {
        val words = layout(listOf("“Hello,”", "she", "said."))
        val rects = ReadAlongHighlighter.locate("hello she said", words, 0, 0)
        assertEquals(1, rects!!.runs.size)
        assertEquals("“Hello,” she said.", rects.runs[0].text)
    }

    @Test
    fun highlighterLocatePageWalksSentencesInOrder() {
        val words = layout(listOf("One", "two", "three.", "Four", "five", "six.", "Seven", "eight."))
        val results = ReadAlongHighlighter.locatePage(
            listOf("One two three.", "Four five six.", "Seven eight."),
            words
        )
        assertEquals(3, results.size)
        assertEquals("One two three.", results[0]!!.runs[0].text)
        assertEquals("Four five six.", results[1]!!.runs[0].text)
        assertEquals("Seven eight.", results[2]!!.runs[0].text)
    }

    @Test
    fun highlighterLocatePageKeepsGoingAfterAMiss() {
        val words = layout(listOf("Alpha", "beta.", "Gamma", "delta."))
        val results = ReadAlongHighlighter.locatePage(
            listOf("Alpha beta.", "This sentence is nowhere.", "Gamma delta."),
            words
        )
        assertEquals("Alpha beta.", results[0]!!.runs[0].text)
        assertNull(results[1])
        assertEquals("Gamma delta.", results[2]!!.runs[0].text)
    }
}
