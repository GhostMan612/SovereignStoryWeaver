package com.sovereign.storyweaver

import com.sovereign.storyweaver.audio.EqualPowerCrossfade
import com.sovereign.storyweaver.audio.FakeSineNarrationEngine
import com.sovereign.storyweaver.audio.HearthCrackleGenerator
import com.sovereign.storyweaver.audio.Limiter
import com.sovereign.storyweaver.audio.Pcm16
import com.sovereign.storyweaver.audio.PrefetchNarrationQueue
import com.sovereign.storyweaver.audio.ProceduralSfx
import com.sovereign.storyweaver.audio.RainBedGenerator
import com.sovereign.storyweaver.audio.ResumeRewind
import com.sovereign.storyweaver.audio.RuleBasedMoodDirector
import com.sovereign.storyweaver.audio.SfxPolicy
import com.sovereign.storyweaver.audio.StarshipHumGenerator
import com.sovereign.storyweaver.audio.ThreeBusMixerCore
import com.sovereign.storyweaver.data.BookContentDatabase
import com.sovereign.storyweaver.domain.CanonicalSentence
import com.sovereign.storyweaver.domain.DirectedSentence
import com.sovereign.storyweaver.domain.VoiceEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection
import kotlin.math.abs
import kotlin.math.sqrt

/** WO-004 gates: ducking envelope, equal-power crossfade, limiter, night clamp, prefetch seek, director cache, rewind math. */
class Wo004AudioTest {

    private lateinit var bookConn: Connection
    private lateinit var bookExec: JdbcSqlExecutor
    private lateinit var bookDb: BookContentDatabase

    @Before
    fun setUp() {
        val (bc, be) = TestDb.openInMemory()
        bookConn = bc; bookExec = be
        bookDb = BookContentDatabase(be, TestDb.schemaStatements("book_content_v1.sql"))
        bookDb.ensureSchema()
    }

    @After
    fun tearDown() {
        bookConn.close()
    }

    private fun sentences(vararg texts: String): List<CanonicalSentence> =
        texts.mapIndexed { index, text ->
            CanonicalSentence(
                bookId = "book-1",
                globalOrder = index,
                chapterIdx = 0,
                paragraphIdx = index,
                sentenceId = "ch00:%03d:000".format(index),
                text = text
            )
        }

    private fun cues(count: Int): List<DirectedSentence> =
        (0 until count).map { i ->
            DirectedSentence(
                sentenceId = "s$i",
                speakerKey = "narrator",
                voiceProfileId = "narrator_warm_baritone",
                text = "Sentence number $i has several words in it"
            )
        }

    @Test
    fun sidechainDuckingAttacksToActiveAndReleasesToIdle() {
        val core = ThreeBusMixerCore()
        core.setBusGains(voice = 1f, ambience = 1f, sfx = 0f)
        // Loud voice → ambience ducks toward 0.32 with 40 ms attack.
        repeat(30) {
            core.pushVoice(FloatArray(ThreeBusMixerCore.BLOCK_SAMPLES) { 0.8f })
            core.renderBlock()
        }
        assertTrue("duckGain=${core.duckGain}", core.duckGain < 0.4f)
        assertTrue("voiceRms=${core.voiceRms}", core.voiceRms > 0.3f)

        // Silence → release (450 ms) back toward 1.0.
        repeat(250) { core.renderBlock() }
        assertTrue("duckGain=${core.duckGain}", core.duckGain > 0.95f)
        assertTrue("voiceRms=${core.voiceRms}", core.voiceRms < 0.05f)
    }

    @Test
    fun equalPowerCrossfadeConservesEnergy() {
        listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { t ->
            val a = EqualPowerCrossfade.gainA(t)
            val b = EqualPowerCrossfade.gainB(t)
            assertEquals(1.0, (a * a + b * b).toDouble(), 1e-5)
        }
        assertEquals(1f, EqualPowerCrossfade.gainA(0f), 1e-6f)
        assertEquals(0f, EqualPowerCrossfade.gainB(0f), 1e-6f)
        assertEquals(0f, EqualPowerCrossfade.gainA(1f), 1e-6f)
        assertEquals(1f, EqualPowerCrossfade.gainB(1f), 1e-6f)
    }

    @Test
    fun limiterCapsFullScaleThreeBusSumBelowCeiling() {
        assertTrue(Limiter.apply(3f) <= Limiter.CEILING + 1e-6f)
        assertTrue(Limiter.apply(-3f) >= -Limiter.CEILING - 1e-6f)
        assertEquals(0.5f, Limiter.apply(0.5f), 1e-6f) // identity below knee

        val core = ThreeBusMixerCore()
        core.setBusGains(voice = 1.5f, ambience = 1.5f, sfx = 1.5f)
        repeat(5) {
            core.pushVoice(FloatArray(ThreeBusMixerCore.BLOCK_SAMPLES) { 1.0f })
            core.triggerSfx(FloatArray(ThreeBusMixerCore.BLOCK_SAMPLES) { 1.0f }, "ui", 0f)
            val block = core.renderBlock()
            val ceilingShort = (Limiter.CEILING * 32767).toInt() + 1
            assertTrue(
                "sample exceeds -1dBFS ceiling: ${block.maxOf { abs(it.toInt()) }} > $ceilingShort",
                block.all { abs(it.toInt()) <= ceilingShort }
            )
        }
    }

    @Test
    fun nightModeSuppressesStartleSfxOnly() {
        assertTrue(!SfxPolicy.shouldPlay(SfxPolicy.STARTLE_CATEGORY, nightMode = true))
        assertTrue(SfxPolicy.shouldPlay(SfxPolicy.STARTLE_CATEGORY, nightMode = false))
        assertTrue(SfxPolicy.shouldPlay("ui", nightMode = true))

        val core = ThreeBusMixerCore()
        core.setBusGains(voice = 0f, ambience = 0f, sfx = 1f)
        core.setNightMode(true)
        core.triggerSfx(ProceduralSfx.thunder(), SfxPolicy.STARTLE_CATEGORY, 0f)
        val silent = core.renderBlock()
        assertTrue("startle cue must be clamped silent", silent.all { it == 0.toShort() })

        core.triggerSfx(ProceduralSfx.pageTurn(), "ui", 0f)
        var heard = false
        repeat(20) {
            if (core.renderBlock().any { it != 0.toShort() }) heard = true
        }
        assertTrue("non-startle cue must still play at night", heard)
    }

    @Test
    fun prefetchSeekCancelsStaleSentencesWithZeroOverlap() = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO)
        try {
            val queue = PrefetchNarrationQueue(FakeSineNarrationEngine(), scope)
            val cues = cues(6)
            queue.start(cues, startIndex = 0)
            val first = queue.next()
            assertEquals(0, first.index)

            queue.seek(cues, index = 3)
            val afterSeek = queue.next()
            assertEquals("stale prefetch leaked after seek", 3, afterSeek.index)
            val following = queue.next()
            assertEquals(4, following.index)

            // Rapid successive seeks: only the final target may be delivered.
            queue.seek(cues, index = 1)
            queue.seek(cues, index = 5)
            val last = queue.next()
            assertEquals(5, last.index)
            queue.pauseFlush()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun fakeSineEngineIsDeterministicWithWordTimings() = runBlocking {
        val engine = FakeSineNarrationEngine()
        val cue = cues(1).first()
        fun collectAll() = runBlocking {
            engine.synthesizeStream(cue).toList()
        }
        val firstRun = collectAll().filterIsInstance<VoiceEvent.PcmChunk>()
        val secondRun = collectAll().filterIsInstance<VoiceEvent.PcmChunk>()
        assertEquals(firstRun.size, secondRun.size)
        firstRun.zip(secondRun).forEach { (a, b) -> assertTrue(a.pcm.contentEquals(b.pcm)) }
        val offsets = firstRun.first().wordOffsetsMs
        assertEquals(cue.text.split(" ").size, offsets.size)
        assertTrue((1 until offsets.size).all { offsets[it] >= offsets[it - 1] })
        val totalSamples = firstRun.sumOf { it.pcm.size / 2 }
        assertTrue("duration=${totalSamples / 24}ms", totalSamples / 24 > 1500)
    }

    @Test
    fun ruleBasedDirectorSelectsPresetAndCachesInSqlite() = runBlocking {
        // Parent books row required by director_cues_cache FK.
        bookExec.execute(
            "INSERT INTO books (book_id, title, author, format, reading_direction, language_tag, " +
                "total_sentences, total_pages, source_uri, imported_at_epoch_ms) " +
                "VALUES ('book-1', 'T', 'A', 'TXT', 'LTR', 'en', 3, 0, 'test', 0)"
        )
        var nowMs = 100_000L
        val director = RuleBasedMoodDirector(bookDb, clockMs = { nowMs })

        val stormWindow = sentences(
            "The storm hammered the harbour wall.",
            "Thunder rolled over the bay.",
            "Rain lashed the windows all night."
        )
        val cue = director.directWindow("book-1", stormWindow)
        assertEquals("storm_candle", cue.roomPreset.presetKey)
        assertEquals("rain_on_window_night", cue.ambienceTag)
        assertEquals(1, cue.sfxCues.size)
        assertEquals("distant_thunder_roll", cue.sfxCues.first().tag)

        // Second call: SQLite cache hit — identical cue, still one cache row.
        val cached = director.directWindow("book-1", stormWindow)
        assertEquals(cue, cached)
        val rows = bookExec.query(
            "SELECT COUNT(*) AS n FROM director_cues_cache WHERE book_id = ?",
            listOf("book-1")
        ).single()["n"].let { (it as Number).toInt() }
        assertEquals(1, rows)

        val calm = director.directWindow(
            "book-1",
            sentences("She poured tea.", "The lamp burned warm.")
        )
        assertEquals("cozy_hearth", calm.roomPreset.presetKey)

        val sciFi = director.directWindow(
            "book-1",
            listOf(
                CanonicalSentence("book-1", 10, 1, 0, "ch01:000:000", "The starship changed orbit."),
                CanonicalSentence("book-1", 11, 1, 0, "ch01:000:001", "Telemetry showed the hull intact.")
            )
        )
        assertEquals("sci_fi_deck", sciFi.roomPreset.presetKey)
        assertEquals("starship_bridge_hum", sciFi.ambienceTag)
        nowMs += 20_000L // advance past cooldown (fixture time only)
    }

    @Test
    fun resumeRewindMathAppliesOnlyAfterLongPause() {
        assertEquals(10_000L, ResumeRewind.resumePositionMs(10_000L, pausedForMs = 9_000L))
        assertEquals(8_500L, ResumeRewind.resumePositionMs(10_000L, pausedForMs = 11_000L))
        assertEquals(0L, ResumeRewind.resumePositionMs(1_000L, pausedForMs = 20_000L))
        assertEquals(10_000L, ResumeRewind.resumePositionMs(10_000L, pausedForMs = 10_000L))
    }

    @Test
    fun ambienceGeneratorsAreBoundedAndAudible() {
        fun rmsOf(samples: FloatArray): Float =
            sqrt(samples.map { it * it }.sum() / samples.size).toFloat()

        val rain = FloatArray(4800).also { RainBedGenerator().renderInto(it, 0, it.size, 0) }
        assertTrue("rain rms=${rmsOf(rain)}", rmsOf(rain) > 0.01f)
        assertTrue(rain.all { abs(it) <= 1f })

        val hum = FloatArray(4800).also { StarshipHumGenerator().renderInto(it, 0, it.size, 0) }
        assertTrue("hum rms=${rmsOf(hum)}", rmsOf(hum) > 0.05f)

        val hearth = FloatArray(9600).also { HearthCrackleGenerator().renderInto(it, 0, it.size, 0) }
        assertTrue("hearth max=${hearth.maxOf { abs(it) }}", hearth.maxOf { abs(it) } > 0.15f)
        assertTrue(hearth.all { abs(it) <= 1.5f })
    }

    @Test
    fun pcm16RoundTripAndResample() {
        val samples = floatArrayOf(-1f, -0.5f, 0f, 0.25f, 1f)
        val roundTrip = Pcm16.toFloatArray(Pcm16.toBytes(samples))
        samples.zip(roundTrip).forEach { (a, b) -> assertEquals(a.toDouble(), b.toDouble(), 1e-4) }

        val upsampled = Pcm16.resampleLinear(FloatArray(220) { 0.5f }, 22050, 24000)
        assertTrue(upsampled.size in 238..240)
        assertTrue(upsampled.all { abs(it - 0.5f) < 1e-6f })
    }
}
