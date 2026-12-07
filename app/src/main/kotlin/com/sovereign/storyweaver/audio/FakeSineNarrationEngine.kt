package com.sovereign.storyweaver.audio

import com.sovereign.storyweaver.domain.DirectedSentence
import com.sovereign.storyweaver.domain.NarrationEngine
import com.sovereign.storyweaver.domain.VoiceEvent
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/**
 * Deterministic offline narration engine (WO-004 §1.2): speech-envelope
 * modulated sine/harmonic PCM at 24 kHz mono with per-word timings.
 * Zero Android dependencies — this is the JVM-testable engine and the
 * fallback when no platform TTS voice is available on device.
 */
class FakeSineNarrationEngine : NarrationEngine {

    override val providerId: String = "fake-sine"

    override fun synthesizeStream(cue: DirectedSentence): Flow<VoiceEvent> = flow {
        val words = cue.text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val wordCount = maxOf(1, words.size)
        val totalMs = (wordCount * WORD_MS / cue.paceMultiplier.coerceAtLeast(0.25f)).toInt()
            .coerceAtLeast(MIN_MS)
        val wordOffsets = IntArray(wordCount)
        var acc = 0
        words.forEachIndexed { index, word ->
            wordOffsets[index] = acc
            acc += (totalMs * word.length).toInt().coerceAtLeast(1) / maxOf(1, words.sumOf { it.length })
        }
        val totalSamples = totalMs * SAMPLE_RATE / 1000
        var emitted = 0
        var firstChunk = true
        while (emitted < totalSamples) {
            currentCoroutineContext().ensureActive()
            val block = minOf(BLOCK_SAMPLES, totalSamples - emitted)
            val samples = FloatArray(block)
            for (i in 0 until block) {
                val t = (emitted + i).toDouble() / SAMPLE_RATE
                val progress = (emitted + i).toFloat() / totalSamples.toFloat()
                val syllable = kotlin.math.abs(sin(2.0 * PI * 2.2 * t)).pow(0.7)
                val fade = minOf(1.0, minOf(progress / 0.04, (1.0 - progress) / 0.06))
                    .coerceIn(0.0, 1.0)
                val carrier = sin(2.0 * PI * 150.0 * t) * 0.62 +
                    sin(2.0 * PI * 300.0 * t + 0.7) * 0.22 +
                    sin(2.0 * PI * 450.0 * t + 1.9) * 0.08
                samples[i] = (carrier * syllable * fade * 0.85).toFloat()
            }
            emit(
                VoiceEvent.PcmChunk(
                    sentenceId = cue.sentenceId,
                    pcm = Pcm16.toBytes(samples),
                    wordOffsetsMs = if (firstChunk) wordOffsets else IntArray(0),
                    sampleRateHz = SAMPLE_RATE // WO-005 rebase: PcmChunk now carries its rate (24 kHz mono, see header)
                )
            )
            firstChunk = false
            emitted += block
        }
        emit(VoiceEvent.SentenceDone(cue.sentenceId))
    }

    override suspend fun cancelActive() {
        // Cooperative: flow collection cancellation stops emission between blocks.
    }

    companion object {
        const val SAMPLE_RATE = 24_000
        const val BLOCK_SAMPLES = 480
        const val WORD_MS = 380
        const val MIN_MS = 600
    }
}
