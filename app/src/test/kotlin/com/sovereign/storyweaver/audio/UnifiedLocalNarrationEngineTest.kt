package com.sovereign.storyweaver.audio

import com.sovereign.storyweaver.domain.DeliveryStyle
import com.sovereign.storyweaver.domain.DirectedSentence
import com.sovereign.storyweaver.domain.NARRATOR_VOICE_PROFILE_ID
import com.sovereign.storyweaver.domain.NarrationEngine
import com.sovereign.storyweaver.domain.VoiceEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** L-06 TTS unification + m-03 voice-resolution point. */
class UnifiedLocalNarrationEngineTest {

    private class FakeEngine(
        override val providerId: String,
        var chunks: List<VoiceEvent.PcmChunk> = emptyList(),
        var error: VoiceEvent.Error? = null,
    ) : NarrationEngine {
        var synthesizeCalls = 0
        var cancelCalls = 0
        override fun synthesizeStream(cue: DirectedSentence): Flow<VoiceEvent> = flow {
            synthesizeCalls++
            chunks.forEach { emit(it) }
            if (error != null) {
                emit(error!!)
                return@flow
            }
            emit(VoiceEvent.SentenceDone(cue.sentenceId))
        }

        override suspend fun cancelActive() {
            cancelCalls++
        }
    }

    private fun cue() = DirectedSentence(
        sentenceId = "s1",
        speakerKey = "narrator",
        voiceProfileId = NARRATOR_VOICE_PROFILE_ID,
        text = "Hello.",
        style = DeliveryStyle.CALM,
    )

    private fun chunkAt(rate: Int, samples: Int): VoiceEvent.PcmChunk {
        val pcm = Pcm16.toBytes(FloatArray(samples) { (it % 100) / 100f })
        return VoiceEvent.PcmChunk("s1", pcm, intArrayOf(), rate)
    }

    @Test
    fun `no GGUF engine delegates to the plain engine`() = runBlocking {
        val plain = FakeEngine("plain", chunks = listOf(chunkAt(24000, 100)))
        val engine = UnifiedLocalNarrationEngine({ null }, plain)
        val events = engine.synthesizeStream(cue()).toList()
        assertEquals(1, plain.synthesizeCalls)
        assertEquals(2, events.size)
        assertTrue(events[0] is VoiceEvent.PcmChunk)
        assertTrue(events[1] is VoiceEvent.SentenceDone)
    }

    @Test
    fun `GGUF engine present speaks and the plain engine is not called`() = runBlocking {
        val gguf = FakeEngine("local-gguf", chunks = listOf(chunkAt(24000, 100)))
        val plain = FakeEngine("plain", chunks = listOf(chunkAt(24000, 100)))
        val engine = UnifiedLocalNarrationEngine({ gguf }, plain)
        val events = engine.synthesizeStream(cue()).toList()
        assertEquals(1, gguf.synthesizeCalls)
        assertEquals(0, plain.synthesizeCalls)
        assertEquals(2, events.size)
        assertTrue(events[1] is VoiceEvent.SentenceDone)
    }

    @Test
    fun `GGUF PCM at 22050 Hz is resampled to 24 kHz`() = runBlocking {
        val gguf = FakeEngine("local-gguf", chunks = listOf(chunkAt(22050, 22050)))
        val engine = UnifiedLocalNarrationEngine({ gguf }, FakeEngine("plain"))
        val events = engine.synthesizeStream(cue()).toList()
        val out = events[0] as VoiceEvent.PcmChunk
        assertEquals(ThreeBusMixerCore.SAMPLE_RATE, out.sampleRateHz)
        assertEquals(24000 * 2, out.pcm.size)
        assertTrue(events[1] is VoiceEvent.SentenceDone)
    }

    @Test
    fun `GGUF PCM already at 24 kHz passes through unchanged`() = runBlocking {
        val input = chunkAt(24000, 100)
        val gguf = FakeEngine("local-gguf", chunks = listOf(input))
        val engine = UnifiedLocalNarrationEngine({ gguf }, FakeEngine("plain"))
        val events = engine.synthesizeStream(cue()).toList()
        assertSame(input, events[0])
    }

    @Test
    fun `GGUF error before any PCM falls back to the plain engine`() = runBlocking {
        val gguf = FakeEngine(
            "local-gguf",
            error = VoiceEvent.Error(retryable = false, code = "local-narration-failed"),
        )
        val plain = FakeEngine("plain", chunks = listOf(chunkAt(24000, 100)))
        val engine = UnifiedLocalNarrationEngine({ gguf }, plain)
        val events = engine.synthesizeStream(cue()).toList()
        assertEquals(1, plain.synthesizeCalls)
        assertEquals(2, events.size)
        assertTrue(events[0] is VoiceEvent.PcmChunk)
        assertTrue(events[1] is VoiceEvent.SentenceDone)
    }

    @Test
    fun `GGUF error after PCM finishes the sentence and never calls plain`() = runBlocking {
        val gguf = FakeEngine(
            "local-gguf",
            chunks = listOf(chunkAt(24000, 100)),
            error = VoiceEvent.Error(retryable = false, code = "local-narration-failed"),
        )
        val plain = FakeEngine("plain")
        val engine = UnifiedLocalNarrationEngine({ gguf }, plain)
        val events = engine.synthesizeStream(cue()).toList()
        assertEquals(0, plain.synthesizeCalls)
        assertEquals(2, events.size)
        assertTrue(events[0] is VoiceEvent.PcmChunk)
        assertTrue(events[1] is VoiceEvent.SentenceDone)
    }

    @Test
    fun `provider id is local-unified`() {
        assertEquals(
            "local-unified",
            UnifiedLocalNarrationEngine({ null }, FakeEngine("plain")).providerId,
        )
    }

    @Test
    fun `cancelActive cancels both engines`() = runBlocking {
        val gguf = FakeEngine("local-gguf")
        val plain = FakeEngine("plain")
        val engine = UnifiedLocalNarrationEngine({ gguf }, plain)
        engine.cancelActive()
        assertEquals(1, gguf.cancelCalls)
        assertEquals(1, plain.cancelCalls)
    }

    @Test
    fun `m-03 single voice-resolution point names the WO-004 narrator profile`() {
        assertEquals("narrator_warm_baritone", NARRATOR_VOICE_PROFILE_ID)
    }
}
