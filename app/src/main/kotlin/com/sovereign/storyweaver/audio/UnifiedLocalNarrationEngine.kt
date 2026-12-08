package com.sovereign.storyweaver.audio

import com.sovereign.storyweaver.domain.DirectedSentence
import com.sovereign.storyweaver.domain.NarrationEngine
import com.sovereign.storyweaver.domain.VoiceEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * L-06 TTS unification: the single local narration path behind
 * [NarrationEngine]. Per sentence, exactly one underlying engine speaks:
 * the GGUF-directed engine (the `GgufModelManager`'s
 * `LocalNarrationEngine`) while a model is loaded, otherwise the WO-004
 * engine (`AndroidLocalTtsNarrationEngine`) — which keeps its FakeSine
 * fallback and read-along behaviour exactly. The choice is resolved per
 * sentence, so a model loaded mid-book takes effect on the next sentence
 * and an unload never yanks an in-flight render.
 *
 * Two invariants the unification itself owns:
 * - Sample rate: the GGUF engine emits the speaker's native rate
 *   (Android TTS WAV header, typically 22050 Hz), but
 *   [PrefetchNarrationQueue] assumes [ThreeBusMixerCore.SAMPLE_RATE]
 *   (24 kHz) for durations. Every GGUF chunk is resampled to 24 kHz
 *   here, before the queue ever sees it; routing the native rate
 *   straight through would play at the wrong speed and mis-measure
 *   every duration. Chunks already at 24 kHz pass through unchanged.
 *   Word offsets are milliseconds (a time base, not samples), so
 *   resampling leaves them valid.
 * - Fallback rule (mirrors `ProxyNarrationEngine`): a GGUF
 *   [VoiceEvent.Error] before any PCM was emitted falls back to the
 *   plain engine for that sentence; after PCM was emitted the sentence
 *   finishes cleanly and the error is swallowed — the queue throws on
 *   Error mid-stream, so the sentence must end with SentenceDone
 *   either way.
 *
 * The manager publishes its engine through
 * `GgufModelManager.sharedNarrationEngine()` — non-null only while a
 * model is loaded — so "no model" always degrades to exactly WO-004
 * behaviour, whichever unload path ran.
 */
class UnifiedLocalNarrationEngine(
    private val ggufEngineProvider: () -> NarrationEngine?,
    private val plainEngine: NarrationEngine
) : NarrationEngine {
    override val providerId: String = "local-unified"

    override fun synthesizeStream(cue: DirectedSentence): Flow<VoiceEvent> = flow {
        val gguf = ggufEngineProvider()
        if (gguf == null) {
            plainEngine.synthesizeStream(cue).collect { emit(it) }
            return@flow
        }
        var emittedPcm = false
        var failed: VoiceEvent.Error? = null
        gguf.synthesizeStream(cue).collect { event ->
            when (event) {
                is VoiceEvent.PcmChunk -> {
                    emittedPcm = true
                    emit(resampleChunk(event))
                }
                is VoiceEvent.Error -> failed = event
                is VoiceEvent.SentenceDone -> { /* emitted below, exactly once */ }
            }
        }
        if (failed != null && !emittedPcm) {
            // GGUF failed before speaking: fall back to the plain engine
            // for this sentence (its own SentenceDone terminates it).
            plainEngine.synthesizeStream(cue).collect { emit(it) }
        } else {
            emit(VoiceEvent.SentenceDone(cue.sentenceId))
        }
    }

    override suspend fun cancelActive() {
        ggufEngineProvider()?.cancelActive()
        plainEngine.cancelActive()
    }

    private fun resampleChunk(chunk: VoiceEvent.PcmChunk): VoiceEvent.PcmChunk {
        if (chunk.sampleRateHz == ThreeBusMixerCore.SAMPLE_RATE || chunk.sampleRateHz <= 0) {
            return chunk
        }
        val resampled = Pcm16.toBytes(
            Pcm16.resampleLinear(
                Pcm16.toFloatArray(chunk.pcm),
                chunk.sampleRateHz,
                ThreeBusMixerCore.SAMPLE_RATE
            )
        )
        return chunk.copy(pcm = resampled, sampleRateHz = ThreeBusMixerCore.SAMPLE_RATE)
    }
}
