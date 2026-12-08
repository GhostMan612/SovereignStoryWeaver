/*
 * Copyright 2026 GhostMan612 (SovereignStoryWeaver)
 *
 * WO-008 zero-decision batch: m-11 windowed playback load (bounded memory on
 * a huge book), bounded cue/duration caches, and m-03 cast-voice resolution.
 * Pure JVM tests over the real classes with fake loaders.
 */

package com.sovereign.storyweaver

import com.sovereign.storyweaver.audio.CastVoices
import com.sovereign.storyweaver.audio.DurationIndex
import com.sovereign.storyweaver.audio.WindowedCueList
import com.sovereign.storyweaver.audio.WindowedSentenceList
import com.sovereign.storyweaver.domain.CanonicalSentence
import com.sovereign.storyweaver.domain.DeliveryStyle
import com.sovereign.storyweaver.domain.NARRATOR_VOICE_PROFILE_ID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowedPlaybackTest {

    private fun sentence(index: Int, speaker: String = "narrator", text: String = "sentence $index") =
        CanonicalSentence(
            bookId = "book-1",
            globalOrder = index,
            chapterIdx = index / 100,
            paragraphIdx = index / 10,
            sentenceId = "s-$index",
            text = text,
            speakerKey = speaker,
            styleHint = DeliveryStyle.CALM
        )

    // ---------- m-11: WindowedSentenceList ----------

    @Test
    fun hugeBookStaysBoundedToWindowCapacity() {
        val total = 100_000
        var maxLimitRequested = 0
        var loads = 0
        val list = WindowedSentenceList(total, capacity = 64) { offset, limit ->
            loads++
            maxLimitRequested = maxOf(maxLimitRequested, limit)
            (offset until minOf(offset + limit, total)).map { sentence(it) }
        }

        assertEquals(total, list.size)
        // Sequential reading near the start...
        for (i in 0 until 500) assertEquals(i, list[i].globalOrder)
        // ...far jumps...
        assertEquals(50_000, list[50_000].globalOrder)
        assertEquals(99_999, list[99_999].globalOrder)
        // ...and back.
        assertEquals(3, list[3].globalOrder)

        assertTrue("window held ${list.peakLoaded}", list.peakLoaded <= 64)
        assertTrue("loader asked for $maxLimitRequested", maxLimitRequested <= 64)
        // 500 sequential reads + 3 jumps over 100k sentences: a handful of
        // window loads, never one per sentence.
        assertTrue("loads=$loads", loads < 30)
    }

    @Test
    fun windowedListRejectsOutOfBounds() {
        val list = WindowedSentenceList(10, capacity = 4) { offset, limit ->
            (offset until minOf(offset + limit, 10)).map { sentence(it) }
        }
        assertThrows(IndexOutOfBoundsException::class.java) { list[-1] }
        assertThrows(IndexOutOfBoundsException::class.java) { list[10] }
    }

    @Test
    fun emptyBookIsEmptyWithoutLoading() {
        var loads = 0
        val list = WindowedSentenceList(0, capacity = 8) { _, _ -> loads++; emptyList() }
        assertTrue(list.isEmpty())
        assertEquals(0, loads)
    }

    // ---------- m-11: DurationIndex ----------

    @Test
    fun durationIndexEstimatesOverridesAndMapsPositions() {
        val sentences = (0 until 1_000).map { sentence(it, text = "one two three") }
        val index = DurationIndex(sentences, cacheCapacity = 32)
        val estimate = DurationIndex.estimate("one two three")
        assertEquals(estimate, index.durationAt(10))
        assertEquals(estimate * 10, index.cumulativeBefore(10))
        assertEquals(estimate * 1_000, index.totalMs())

        index.putActual(0, 5_000)
        assertEquals(5_000L, index.durationAt(0))
        assertEquals(5_000L + estimate * 9, index.cumulativeBefore(10))

        assertEquals(0, index.indexForPosition(0))
        assertEquals(1, index.indexForPosition(5_000))
        assertEquals(999, index.indexForPosition(Long.MAX_VALUE))

        // LRU bounded: touching 500 distinct sentences never exceeds the cap.
        for (i in 0 until 500) index.durationAt(i)
        assertTrue(index.cachedCount <= 32)
    }

    // ---------- m-03: cast voices + bounded cue cache ----------

    @Test
    fun castVoicesPreferUserOverrideAndFallBackToNarrator() {
        val overrides = mapOf("aria" to "voice-aria")
        assertEquals("voice-aria", CastVoices.voiceFor("aria", overrides))
        assertEquals(NARRATOR_VOICE_PROFILE_ID, CastVoices.voiceFor("bram", overrides))
        assertEquals(NARRATOR_VOICE_PROFILE_ID, CastVoices.voiceFor(null, overrides))
        assertEquals(NARRATOR_VOICE_PROFILE_ID, CastVoices.voiceFor("  ", overrides))
        assertEquals(
            NARRATOR_VOICE_PROFILE_ID,
            CastVoices.voiceFor("aria", mapOf("aria" to " "))
        )
    }

    @Test
    fun cueListResolvesPerSentenceVoiceWithBoundedCache() {
        val sentences = (0 until 1_000).map {
            sentence(it, speaker = if (it % 2 == 0) "aria" else "narrator")
        }
        val overrides = mapOf("aria" to "voice-aria")
        val cues = WindowedCueList(sentences, cacheCapacity = 8) { s ->
            CastVoices.voiceFor(s.speakerKey, overrides)
        }
        // (voiceFor is the last parameter, so the trailing lambda binds to it.)
        assertEquals(1_000, cues.size)
        assertEquals("voice-aria", cues[0].voiceProfileId)
        assertEquals(NARRATOR_VOICE_PROFILE_ID, cues[1].voiceProfileId)
        assertEquals("s-2", cues[2].sentenceId)
        for (i in 0 until 500) cues[i]
        assertTrue("cue cache=${cues.cachedCount}", cues.cachedCount <= 8)
    }
}
