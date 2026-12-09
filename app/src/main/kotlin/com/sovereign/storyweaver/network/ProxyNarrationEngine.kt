package com.sovereign.storyweaver.network

import com.sovereign.storyweaver.domain.DirectedSentence
import com.sovereign.storyweaver.domain.EntitlementProvider
import com.sovereign.storyweaver.domain.EntitlementTier
import com.sovereign.storyweaver.domain.NarrationEngine
import com.sovereign.storyweaver.domain.VoiceEvent
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch

/**
 * WO-006 cloud narration via the thin proxy, with graceful degradation:
 * FREE_READER (or expired trial), quota exhaustion, offline, or upstream
 * failure before first byte all fall back to the injected local engine
 * (AndroidLocalTtsNarrationEngine) — the free reader never blocks on network.
 * Mid-stream failures finish the current sentence cleanly.
 */
class ProxyNarrationEngine(
    private val client: NarrationStreamClient,
    private val entitlement: EntitlementProvider,
    private val uidProvider: () -> String,
    private val fallback: NarrationEngine
) : NarrationEngine {

    override val providerId: String = "proxy-stream"

    // m-01/WO-010: metered cloud TTS renders only one sentence ahead; local
    // engines keep the two-sentence look-ahead.
    override val prefetchDepth: Int = 1

    override fun synthesizeStream(cue: DirectedSentence): Flow<VoiceEvent> = channelFlow {
        if (entitlement.tier.value == EntitlementTier.FREE_READER) {
            fallback.synthesizeStream(cue).collect { event -> send(event) }
            return@channelFlow
        }

        val chunks = Channel<ByteArray>(capacity = 64)
        var outcome: StreamOutcome? = null
        val producer = launch {
            outcome = client.streamNarration(
                uid = uidProvider(),
                text = cue.text,
                voiceProfileId = cue.voiceProfileId,
                style = cue.style.name
            ) { bytes ->
                chunks.trySend(bytes)
            }
            chunks.close()
        }

        val words = cue.text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val estimatedOffsets = wordOffsets(words, estimateDurationMs(cue))
        var first = true
        var emittedAny = false
        try {
            for (bytes in chunks) {
                coroutineContext.ensureActive()
                emittedAny = true
                send(
                    VoiceEvent.PcmChunk(
                        sentenceId = cue.sentenceId,
                        pcm = bytes,
                        wordOffsetsMs = if (first) estimatedOffsets else IntArray(0),
                        sampleRateHz = STREAM_SAMPLE_RATE_HZ // WO-005 rebase: proxy contract, 24 kHz (see companion)
                    )
                )
                first = false
            }
        } finally {
            producer.cancel()
        }

        val result = outcome
        when (result) {
            is StreamOutcome.Success -> send(VoiceEvent.SentenceDone(cue.sentenceId))
            StreamOutcome.QuotaExceeded -> {
                // Quota exhausted: finish with the local engine (no Log here:
                // this class runs on the JVM in unit tests).
                if (!emittedAny) {
                    fallback.synthesizeStream(cue).collect { event -> send(event) }
                } else {
                    send(VoiceEvent.SentenceDone(cue.sentenceId))
                }
            }
            is StreamOutcome.Failure, null -> {
                // Upstream failure before/during stream: local fallback below.
                if (!emittedAny) {
                    fallback.synthesizeStream(cue).collect { event -> send(event) }
                } else {
                    send(VoiceEvent.SentenceDone(cue.sentenceId))
                }
            }
        }
    }

    override suspend fun cancelActive() {
        fallback.cancelActive()
    }

    private fun estimateDurationMs(cue: DirectedSentence): Long {
        val words = cue.text.split(Regex("\\s+")).count { it.isNotEmpty() }
        return ((maxOf(1, words) * WORD_MS) / cue.paceMultiplier.coerceAtLeast(0.5f)).toLong()
            .coerceAtLeast(600L)
    }

    private fun wordOffsets(words: List<String>, totalMs: Long): IntArray {
        if (words.isEmpty()) return IntArray(0)
        val offsets = IntArray(words.size)
        val totalChars = words.sumOf { it.length }.coerceAtLeast(1)
        var acc = 0
        words.forEachIndexed { index, word ->
            offsets[index] = acc
            acc += (totalMs * word.length / totalChars).toInt()
        }
        return offsets
    }

    companion object {
        private const val WORD_MS = 380
        // WO-005 rebase: PcmChunk now carries its rate. The proxy streams
        // 24 kHz mono PCM16LE (proxy/app/main.py SAMPLE_RATE, X-Audio-Rate
        // header); NarrationStreamClient carries bytes only, so the rate is
        // the proxy contract — if upstream changes rate, wire X-Audio-Rate
        // through the client instead of assuming it here.
        private const val STREAM_SAMPLE_RATE_HZ = 24_000
    }
}
