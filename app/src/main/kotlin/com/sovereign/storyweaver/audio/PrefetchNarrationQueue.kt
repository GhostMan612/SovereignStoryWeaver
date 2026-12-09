package com.sovereign.storyweaver.audio

import com.sovereign.storyweaver.domain.DirectedSentence
import com.sovereign.storyweaver.domain.NarrationEngine
import com.sovereign.storyweaver.domain.VoiceEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

data class PrefetchedSentence(
    val generation: Int,
    val index: Int,
    val cue: DirectedSentence,
    val pcm: ByteArray,
    val wordOffsetsMs: IntArray
) {
    val durationMs: Long
        get() = Pcm16.durationMs(pcm.size / 2, ThreeBusMixerCore.SAMPLE_RATE)

    // ByteArray/IntArray need content equality for tests and debugging.
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PrefetchedSentence) return false
        return generation == other.generation && index == other.index && cue == other.cue &&
            pcm.contentEquals(other.pcm) && wordOffsetsMs.contentEquals(other.wordOffsetsMs)
    }

    override fun hashCode(): Int {
        var result = generation
        result = 31 * result + index
        result = 31 * result + cue.hashCode()
        result = 31 * result + pcm.contentHashCode()
        result = 31 * result + wordOffsetsMs.contentHashCode()
        return result
    }
}

/**
 * WO-004 §1.2 look-ahead queue: a bounded (2) coroutine [Channel] pre-rendering
 * sentences ahead of playback. [start]/[seek] bump a generation counter and
 * cancel the producer, so stale renders can never be delivered after a seek
 * or pause-flush — the zero-double-voice-overlap invariant. Pure coroutines
 * over any [NarrationEngine]; JVM-testable with [FakeSineNarrationEngine].
 */
class PrefetchNarrationQueue(
    private val engine: NarrationEngine,
    private val scope: CoroutineScope,
    /** Look-ahead depth: 1 for metered cloud voices (m-01), 2 for local. */
    depth: Int = PREFETCH_DEPTH
) {
    private val channel = Channel<PrefetchedSentence>(capacity = depth.coerceAtLeast(1))

    /** Effective look-ahead capacity (test instrumentation). */
    val prefetchCapacity: Int = depth.coerceAtLeast(1)

    @Volatile
    private var generation = 0

    private var producerJob: Job? = null

    val currentGeneration: Int get() = generation

    /** (Re)starts production from [startIndex], cancelling any prior producer. */
    fun start(cues: List<DirectedSentence>, startIndex: Int) {
        generation++
        val gen = generation
        producerJob?.cancel()
        drainChannel()
        producerJob = scope.launch {
            var index = startIndex.coerceIn(0, cues.size)
            while (index < cues.size && gen == generation) {
                val rendered = render(cues[index])
                if (gen != generation) break
                channel.send(
                    PrefetchedSentence(
                        generation = gen,
                        index = index,
                        cue = cues[index],
                        pcm = rendered.first,
                        wordOffsetsMs = rendered.second
                    )
                )
                index++
            }
        }
    }

    /** Seek: cancel in-flight synthesis immediately, flush buffered audio, restart at [index]. */
    suspend fun seek(cues: List<DirectedSentence>, index: Int) {
        engine.cancelActive()
        producerJob?.cancelAndJoin()
        start(cues, index)
    }

    /** Pause flush: cancel producer + synthesis and drop every buffered sentence. */
    suspend fun pauseFlush() {
        generation++
        producerJob?.cancelAndJoin()
        producerJob = null
        engine.cancelActive()
        drainChannel()
    }

    /** Next sentence in generation order; stale-generation items are discarded. */
    suspend fun next(): PrefetchedSentence {
        while (true) {
            val item = channel.receive()
            if (item.generation == generation) return item
        }
    }

    fun tryNextOrNull(): PrefetchedSentence? {
        while (true) {
            val item = channel.tryReceive().getOrNull() ?: return null
            if (item.generation == generation) return item
        }
    }

    private fun drainChannel() {
        while (channel.tryReceive().isSuccess) {
            // drop stale buffered sentence
        }
    }

    private suspend fun render(cue: DirectedSentence): Pair<ByteArray, IntArray> {
        val chunks = mutableListOf<ByteArray>()
        var offsets = IntArray(0)
        var first = true
        engine.synthesizeStream(cue).collect { event ->
            currentCoroutineContext().ensureActive()
            when (event) {
                is VoiceEvent.PcmChunk -> {
                    if (first) {
                        offsets = event.wordOffsetsMs
                        first = false
                    }
                    chunks += event.pcm
                }
                is VoiceEvent.SentenceDone -> Unit
                is VoiceEvent.Error -> throw IllegalStateException(
                    "Narration failed (${event.code}, retryable=${event.retryable})"
                )
            }
        }
        val total = chunks.sumOf { it.size }
        val merged = ByteArray(total)
        var pos = 0
        for (chunk in chunks) {
            chunk.copyInto(merged, pos)
            pos += chunk.size
        }
        return merged to offsets
    }

    companion object {
        const val PREFETCH_DEPTH = 2
    }
}
