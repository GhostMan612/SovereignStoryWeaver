package com.sovereign.storyweaver

import com.sovereign.storyweaver.audio.AmbientBed
import com.sovereign.storyweaver.audio.AmbientBedTracks
import com.sovereign.storyweaver.audio.AmbientTrack
import com.sovereign.storyweaver.audio.BrownNoiseGenerator
import com.sovereign.storyweaver.audio.ForestWindGenerator
import com.sovereign.storyweaver.audio.ListenModeSession
import com.sovereign.storyweaver.audio.LivelyReading
import com.sovereign.storyweaver.audio.PreferenceStore
import com.sovereign.storyweaver.audio.SilentBedGenerator
import com.sovereign.storyweaver.audio.VoiceBenchmark
import com.sovereign.storyweaver.audio.VoiceChoice
import com.sovereign.storyweaver.audio.VoiceChoiceStore
import com.sovereign.storyweaver.audio.VoiceInfo
import com.sovereign.storyweaver.audio.VoiceInventory
import com.sovereign.storyweaver.audio.VoiceSelector
import com.sovereign.storyweaver.domain.AudioMixerEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Copy-B3 gates: per-language Auto voice selection with the benchmark,
 * lively-reading styles / pronunciation fixes / spoiler-gated dialogue
 * voices, listen-mode sleep timer + awake-bookmark, and the ambient bed.
 * Pure JVM (the benchmark runner shell is Android-only).
 */
class LecternNarrationTest {

    // ---------- Voice selection ----------

    private fun inventory() = VoiceInventory(
        listOf(
            VoiceInfo("neural-en-us", "en-US", "Neural US", true, naturalnessRank = 10, measuredCharsPerSec = 40f),
            VoiceInfo("slow-neural-en", "en-US", "Slow Neural", true, naturalnessRank = 9, measuredCharsPerSec = 5f),
            VoiceInfo("unmeasured-en", "en-US", "Unmeasured", true, naturalnessRank = 8, measuredCharsPerSec = null),
            VoiceInfo("system-en", "en-US", "System", true, naturalnessRank = 1, measuredCharsPerSec = 60f),
            VoiceInfo("cloud-only-en", "en-US", "Cloud", false, naturalnessRank = 10, measuredCharsPerSec = 100f),
            VoiceInfo("neural-fr", "fr-FR", "Neural FR", true, naturalnessRank = 10, measuredCharsPerSec = 40f)
        )
    )

    @Test
    fun autoPicksMostNaturalSustainableVoice() {
        val sel = VoiceSelector.select("en-US", VoiceChoice.Auto, inventory(), requiredCharsPerSec = 15f)
        assertEquals("neural-en-us", sel.voiceId)
    }

    @Test
    fun autoRejectsMeasuredSlowVoices() {
        // With a very fast playback requirement only the fast system
        // voice sustains; the slow neural voice must never be picked.
        val sel = VoiceSelector.select("en-US", VoiceChoice.Auto, inventory(), requiredCharsPerSec = 50f)
        assertEquals("system-en", sel.voiceId)
    }

    @Test
    fun autoFallsBackToSystemWhenNothingSustains() {
        val sel = VoiceSelector.select("en-US", VoiceChoice.Auto, inventory(), requiredCharsPerSec = 1000f)
        assertNull(sel.voiceId)
        assertTrue(sel.reason.contains("slower than playback"))
    }

    @Test
    fun explicitVoiceWinsAndMissingExplicitFallsBackToAuto() {
        val explicit = VoiceSelector.select(
            "en-US", VoiceChoice.Explicit("unmeasured-en"), inventory(), requiredCharsPerSec = 15f
        )
        assertEquals("unmeasured-en", explicit.voiceId)
        // Cloud-only (not downloaded) explicit falls back to AUTO.
        val fallback = VoiceSelector.select(
            "en-US", VoiceChoice.Explicit("cloud-only-en"), inventory(), requiredCharsPerSec = 15f
        )
        assertEquals("neural-en-us", fallback.voiceId)
        // Unknown language: system default.
        val none = VoiceSelector.select("de-DE", VoiceChoice.Auto, inventory(), requiredCharsPerSec = 15f)
        assertNull(none.voiceId)
    }

    @Test
    fun languageFallbackUsesPrimarySubtag() {
        val sel = VoiceSelector.select("en-GB", VoiceChoice.Auto, inventory(), requiredCharsPerSec = 15f)
        assertEquals("neural-en-us", sel.voiceId)
    }

    @Test
    fun benchmarkMath() {
        assertEquals(15f, VoiceBenchmark.requiredCharsPerSec(1.0f), 0.001f)
        assertEquals(30f, VoiceBenchmark.requiredCharsPerSec(2.0f), 0.001f)
        assertEquals(7.5f, VoiceBenchmark.requiredCharsPerSec(0.5f), 0.001f)
        assertTrue(VoiceBenchmark.isSustainable(15f, 15f))
        assertFalse(VoiceBenchmark.isSustainable(14.9f, 15f))
        assertEquals(20f, VoiceBenchmark.throughputCharsPerSec(1000, 50_000L), 0.001f)
        assertEquals(0f, VoiceBenchmark.throughputCharsPerSec(0, 1000L), 0.001f)
        assertEquals(0f, VoiceBenchmark.throughputCharsPerSec(100, 0L), 0.001f)
    }

    @Test
    fun voiceChoiceStoreRoundTrips() {
        val map = HashMap<String, String>()
        val store = VoiceChoiceStore(object : PreferenceStore {
            override fun get(key: String): String? = map[key]
            override fun set(key: String, value: String) {
                map[key] = value
            }
        })
        assertEquals(VoiceChoice.Auto, store.voiceChoice("en-US"))
        store.setVoiceChoice("en-US", VoiceChoice.Explicit("neural-en-us"))
        assertEquals(VoiceChoice.Explicit("neural-en-us"), store.voiceChoice("en-US"))
        store.setVoiceChoice("en-US", VoiceChoice.Auto)
        assertEquals(VoiceChoice.Auto, store.voiceChoice("en-US"))
        assertNull(store.bookLanguageOverride("book-1"))
        store.setBookLanguageOverride("book-1", "fr-FR")
        assertEquals("fr-FR", store.bookLanguageOverride("book-1"))
    }

    // ---------- Lively reading ----------

    @Test
    fun styleTimingsAreDistinctAndSane() {
        val story = LivelyReading.ReadingStyles.timing(LivelyReading.ReadingStyle.STORY)
        val brisk = LivelyReading.ReadingStyles.timing(LivelyReading.ReadingStyle.BRISK)
        val calm = LivelyReading.ReadingStyles.timing(LivelyReading.ReadingStyle.CALM)
        val plain = LivelyReading.ReadingStyles.timing(LivelyReading.ReadingStyle.PLAIN)
        assertEquals(1.0f, story.rate, 0.001f)
        assertTrue(brisk.rate > story.rate && calm.rate < story.rate)
        assertTrue(brisk.sentencePauseMs < story.sentencePauseMs)
        assertTrue(calm.sentencePauseMs > story.sentencePauseMs)
        assertTrue(calm.paragraphPauseMs > story.paragraphPauseMs)
        assertEquals(220, plain.sentencePauseMs)
    }

    @Test
    fun pronunciationFixesAreWholeWordOnly() {
        val fixes = listOf(
            LivelyReading.PronunciationFix("read", "red"),
            LivelyReading.PronunciationFix("Hermione", "Her-my-oh-nee")
        )
        val out = LivelyReading.PronunciationFixes.apply(
            "Hermione read the book already.", fixes
        )
        assertEquals("Her-my-oh-nee red the book already.", out)
    }

    @Test
    fun dialogueDetectorSplitsQuotes() {
        val spans = LivelyReading.DialogueDetector.splitDialogue(
            "She said, \"Hello there.\" Then she left."
        )
        assertEquals(3, spans.size)
        assertFalse(spans[0].isDialogue)
        assertTrue(spans[1].isDialogue)
        assertEquals("Hello there.", spans[1].text)
        assertFalse(spans[2].isDialogue)
        // Unmatched quote: the tail stays dialogue (never silently dropped).
        val open = LivelyReading.DialogueDetector.splitDialogue("He whispered, \"come here")
        assertEquals(2, open.size)
        assertTrue(open[1].isDialogue)
    }

    @Test
    fun dialogueVoiceGatedOnIntroduction() {
        val introduced = mapOf("elara" to 10, "marcus" to 500)
        val assign = { isDialogue: Boolean, speaker: String, cursor: Int, enabled: Boolean, lang: String ->
            LivelyReading.DialogueVoiceAssigner.assign(
                isDialogue = isDialogue,
                speakerKey = speaker,
                introducedSpeakers = introduced,
                cursorGlobalOrder = cursor,
                livelyEnabled = enabled,
                languageTag = lang,
                narratorVoiceProfileId = "narrator",
                dialogueVoiceProfileId = { "dialogue-$it" }
            )
        }
        // Introduced speaker, cursor past introduction: dialogue voice.
        assertEquals("dialogue-elara", assign(true, "elara", 20, true, "en-US"))
        // Not yet introduced (introduction at 500, cursor at 20): narrator.
        assertEquals("narrator", assign(true, "marcus", 20, true, "en-US"))
        // Unknown speaker: narrator.
        assertEquals("narrator", assign(true, "nobody", 20, true, "en-US"))
        // Narration span: narrator even for an introduced speaker.
        assertEquals("narrator", assign(false, "elara", 20, true, "en-US"))
        // Lively reading off: narrator.
        assertEquals("narrator", assign(true, "elara", 20, false, "en-US"))
        // Non-English book: narrator (dialogue voices are English-only).
        assertEquals("narrator", assign(true, "elara", 20, true, "fr-FR"))
        assertFalse(LivelyReading.DEFAULT_ENABLED)
    }

    // ---------- Listen mode ----------

    @Test
    fun sleepTimerStopNowBookmarksLastCompletedSentence() {
        val session = ListenModeSession("book-1")
        session.onSentenceDone("s0", 0, 0)
        session.onSentenceDone("s1", 1, 0)
        session.arm(ListenModeSession.SleepTimerMode.STOP_NOW)
        assertTrue(session.onTimerFired())
        assertTrue(session.stoppedOnTimer)
        val bookmark = session.awakeBookmark
        assertNotNull(bookmark)
        assertEquals("s1", bookmark!!.currentSentenceId)
        assertEquals(1, bookmark.currentGlobalOrder)
        assertEquals("book-1", bookmark.bookId)
    }

    @Test
    fun sleepTimerAfterSentenceWaitsForBoundary() {
        val session = ListenModeSession("book-1")
        session.onSentenceDone("s0", 0, 0)
        session.arm(ListenModeSession.SleepTimerMode.AFTER_SENTENCE)
        assertFalse(session.onTimerFired()) // not yet at a boundary
        assertFalse(session.stoppedOnTimer)
        session.onSentenceDone("s1", 1, 0) // boundary reached
        assertTrue(session.stoppedOnTimer)
        assertEquals("s1", session.awakeBookmark!!.currentSentenceId)
    }

    @Test
    fun sleepTimerAfterChapterWaitsForChapterEnd() {
        val session = ListenModeSession("book-1")
        session.onSentenceDone("s0", 0, 0)
        session.arm(ListenModeSession.SleepTimerMode.AFTER_CHAPTER)
        assertFalse(session.onTimerFired())
        session.onSentenceDone("s1", 1, 0) // sentence boundary: not enough
        assertFalse(session.stoppedOnTimer)
        session.onChapterDone(0) // chapter boundary: stop here
        assertTrue(session.stoppedOnTimer)
        assertEquals("s1", session.awakeBookmark!!.currentSentenceId)
    }

    @Test
    fun sleepTimerWithNoCompletedSentenceHasNoBookmark() {
        val session = ListenModeSession("book-1")
        session.arm(ListenModeSession.SleepTimerMode.STOP_NOW)
        assertTrue(session.onTimerFired())
        assertNull(session.awakeBookmark)
        assertEquals("awake_bookmark_book-1", ListenModeSession.awakeBookmarkKey("book-1"))
    }

    @Test
    fun sleepTimerMinutesClampToBoundedRange() {
        assertEquals(1, ListenModeSession.clampMinutes(0))
        assertEquals(1, ListenModeSession.clampMinutes(-30))
        assertEquals(30, ListenModeSession.clampMinutes(30))
        assertEquals(
            ListenModeSession.MAX_SLEEP_MINUTES,
            ListenModeSession.clampMinutes(100_000)
        )
    }

    @Test
    fun sleepTimerDisarmCancels() {
        val session = ListenModeSession("book-1")
        session.arm(ListenModeSession.SleepTimerMode.AFTER_SENTENCE)
        session.disarm()
        assertFalse(session.onTimerFired())
        assertEquals(ListenModeSession.State.IDLE, session.state)
    }

    // ---------- Ambient bed ----------

    private class FakeMixer : AudioMixerEngine {
        override val isPlaying: StateFlow<Boolean> = MutableStateFlow(false)
        override val voiceRms: StateFlow<Float> = MutableStateFlow(0f)
        val beds = ArrayList<String>()
        override fun setBusGains(voice: Float, ambience: Float, sfx: Float) {}
        override fun setAmbienceBed(ambienceTag: String, crossfadeMs: Int) {
            beds += ambienceTag
        }

        override fun triggerSpotSfx(sfxTag: String, gainDb: Float) {}
        override fun pauseAll(fadeMs: Int) {}
    }

    @Test
    fun ambientTrackMappingAndBedControl() {
        assertEquals("rain_on_window_night", AmbientBedTracks.mixerTag(AmbientTrack.RAIN))
        assertEquals("cozy_hearth_fireplace", AmbientBedTracks.mixerTag(AmbientTrack.FIREPLACE))
        assertEquals("forest_wind", AmbientBedTracks.mixerTag(AmbientTrack.FOREST))
        assertEquals("brown_noise", AmbientBedTracks.mixerTag(AmbientTrack.BROWN_NOISE))
        assertEquals("silence", AmbientBedTracks.mixerTag(AmbientTrack.NONE))
        val mixer = FakeMixer()
        val bed = AmbientBed(mixer)
        assertFalse(bed.start(AmbientTrack.NONE))
        assertTrue(bed.start(AmbientTrack.FOREST))
        assertEquals(AmbientTrack.FOREST, bed.currentTrack)
        assertEquals(listOf("forest_wind"), mixer.beds)
        bed.stop()
        assertEquals(AmbientTrack.NONE, bed.currentTrack)
        assertEquals(listOf("forest_wind", "silence"), mixer.beds)
    }

    @Test
    fun ambientGeneratorsRenderBoundedDeterministicAudio() {
        val out = FloatArray(4800)
        val silent = SilentBedGenerator()
        silent.renderInto(out, 0, out.size, 0)
        assertTrue(out.all { it == 0f })
        val brown = BrownNoiseGenerator(42L)
        brown.renderInto(out, 0, out.size, 0)
        assertTrue(out.any { it != 0f })
        assertTrue(out.all { it in -1f..1f })
        val brown2 = BrownNoiseGenerator(42L)
        val out2 = FloatArray(4800)
        brown2.renderInto(out2, 0, out2.size, 0)
        assertTrue(out.contentEquals(out2)) // seeded = deterministic
        val forest = ForestWindGenerator(7L)
        forest.renderInto(out, 0, out.size, 0)
        assertTrue(out.any { it != 0f })
        assertTrue(out.all { it in -1f..1f })
        assertTrue(out.any { abs(it) > 0.01f })
    }
}
