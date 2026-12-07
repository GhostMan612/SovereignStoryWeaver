package com.sovereign.storyweaver.ai

import com.sovereign.storyweaver.domain.DeliveryStyle
import com.sovereign.storyweaver.domain.DirectedSentence
import com.sovereign.storyweaver.domain.NarrationEngine
import com.sovereign.storyweaver.domain.VoiceEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * PCM audio produced by a [TtsSpeaker]: raw 16-bit little-endian samples
 * (no WAV header — the header is stripped by the speaker), [sampleRateHz]
 * from the WAV header (never assumed), [channels] 1 or 2.
 */
data class PcmAudio(val pcm: ByteArray, val sampleRateHz: Int, val channels: Int = 1)

/**
 * The thing that actually speaks. A GGUF LLM generates text, not speech —
 * it can never be a [TtsSpeaker]. The speaker is Android's text-to-speech
 * engine (see [AndroidTtsSpeaker]), which renders directed text to PCM.
 */
interface TtsSpeaker {
    /**
     * True unless the speaker is already known to be unavailable (no TTS
     * engine, init failed). This is "not known-failed", not a guarantee:
     * [synthesize] is the authority and throws when speech is impossible.
     */
    val available: Boolean

    /** Renders [text] to PCM at [rate] (0.5–2.0) and [pitch] (0.5–2.0). */
    suspend fun synthesize(text: String, rate: Float, pitch: Float): PcmAudio

    fun shutdown()
}

/** TTS rate/pitch for one delivery style (approximate mapping, not calibrated prosody). */
data class TtsParams(val rate: Float, val pitch: Float)

/** One speakable piece of a directed sentence, with the pause before it. */
data class DirectedSegment(val text: String, val pauseBeforeMs: Int)

/**
 * Pure narration-direction logic (spec: on-device narration, WO-005 §4).
 *
 * The local LLM's job in the narration path is DIRECTION ONLY: given the
 * single sentence being narrated, it returns the same sentence with
 * expressive phrasing (punctuation) and `[pause N]` markers. It never
 * invents new content — the prompt forbids it — and the engine distrusts
 * any completion whose length is wildly off the input. The direction prompt
 * contains ONLY the current sentence, never future text: the spoiler barrier
 * (blueprint §1.2) holds for the local model exactly as it holds for the
 * proxy — the model only ever sees text the reader has already reached.
 *
 * What actually speaks is the [TtsSpeaker] (Android TTS). When no model is
 * loaded or the runtime is unavailable, the direction step is skipped and
 * the sentence text is spoken directly with the [DirectedSentence] style
 * and pace applied — narration degrades, it never goes silent, and it never
 * emits fake PCM.
 */
object NarrationDirection {
    const val MAX_DIRECTION_TOKENS = 128
    const val MAX_PAUSE_MS = 600
    private val PAUSE_MARKER = Regex("""\[pause\s+(\d{1,4})\]""")

    /**
     * The direction prompt for [cue]. Contains exactly one sentence — the
     * one being narrated — and instructs the model to change punctuation
     * and pauses only, never words or meaning.
     */
    fun buildDirectionPrompt(cue: DirectedSentence): String {
        val styleName = cue.style.name.lowercase()
        return "You direct audiobook narration. Rewrite the sentence below " +
            "for expressive spoken delivery in the $styleName style, at a natural pace. " +
            "Keep every word and the meaning; you may only change punctuation and " +
            "insert [pause N] markers (N = milliseconds, 100-600) where a dramatic " +
            "pause belongs. Output ONLY the directed sentence, nothing else.\n\n" +
            "Sentence: ${cue.text}"
    }

    /**
     * Splits directed text into speakable segments on `[pause N]` markers.
     * A marker's pause applies before the FOLLOWING segment; [defaultPauseBeforeMs]
     * (the cue's `pauseBeforeMs`) applies before the first segment. Markers
     * are clamped to [MAX_PAUSE_MS]. Blank pieces produce no segment.
     * Unknown bracketed text is left as-is and spoken literally — only the
     * exact `[pause N]` shape is a direction.
     */
    fun parseDirectedText(text: String, defaultPauseBeforeMs: Int = 0): List<DirectedSegment> {
        val segments = mutableListOf<DirectedSegment>()
        var cursor = 0
        var pendingPause = defaultPauseBeforeMs.coerceIn(0, MAX_PAUSE_MS)
        for (match in PAUSE_MARKER.findAll(text)) {
            val piece = text.substring(cursor, match.range.first).trim()
            if (piece.isNotEmpty()) {
                segments += DirectedSegment(piece, pendingPause)
                pendingPause = 0
            }
            pendingPause = match.groupValues[1].toIntOrNull()?.coerceIn(0, MAX_PAUSE_MS) ?: pendingPause
            cursor = match.range.last + 1
        }
        val tail = text.substring(cursor).trim()
        if (tail.isNotEmpty()) segments += DirectedSegment(tail, pendingPause)
        return segments
    }

    /**
     * TTS rate/pitch for a delivery style at [paceMultiplier]. The mapping
     * is an approximation, not calibrated prosody: WHISPER is slower and
     * lower-pitched, not a true whisper — Android TTS cannot whisper.
     * Rate is clamped to 0.5–2.0, pitch to 0.5–2.0.
     */
    fun ttsParams(style: DeliveryStyle, paceMultiplier: Float): TtsParams {
        val (baseRate, pitch) = when (style) {
            DeliveryStyle.CALM -> 0.95f to 1.00f
            DeliveryStyle.TENSE -> 1.05f to 1.10f
            DeliveryStyle.WHISPER -> 0.90f to 0.80f
            DeliveryStyle.EXCITED -> 1.15f to 1.15f
            DeliveryStyle.SOMBER -> 0.85f to 0.90f
            DeliveryStyle.SARCASM -> 1.00f to 0.95f
            DeliveryStyle.URGENT -> 1.20f to 1.10f
        }
        return TtsParams(
            rate = (baseRate * paceMultiplier).coerceIn(0.5f, 2.0f),
            pitch = pitch.coerceIn(0.5f, 2.0f)
        )
    }

    /**
     * Whether an LLM completion is plausible as a direction of [original]:
     * non-blank and within 4× / 1⁄4 of the original length. A runaway
     * completion is distrusted and the original sentence is spoken instead.
     */
    fun isPlausibleDirection(original: String, directed: String): Boolean {
        if (directed.isBlank()) return false
        if (original.isEmpty()) return directed.isNotBlank()
        return directed.length in (original.length / 4)..(original.length * 4)
    }
}

/**
 * On-device narration behind [NarrationEngine] (WO-005, providerId
 * `local-gguf`).
 *
 * Per sentence, in order:
 * 1. DIRECTION (local LLM, best effort): when the runtime is available and a
 *    model is loaded, the model rewrites the sentence with expressive
 *    phrasing and `[pause N]` markers ([NarrationDirection]). A failed,
 *    empty, or implausible completion falls back to the sentence text —
 *    direction never blocks speech.
 * 2. SPEECH (Android TTS, the thing that actually speaks): each directed
 *    segment is rendered to PCM by the [TtsSpeaker] with the cue's style
 *    and pace, and emitted as [VoiceEvent.PcmChunk]. No model is loaded /
 *    runtime unavailable ⇒ step 1 is skipped, the sentence is still spoken.
 *
 * Word-level timing is not available from `synthesizeToFile`, so
 * [VoiceEvent.PcmChunk.wordOffsetsMs] is empty on this path — documented,
 * not faked. A speaker failure emits [VoiceEvent.Error] (retryable) and no
 * PCM; the engine never emits fake PCM. [cancelActive] cancels the
 * in-flight sentence.
 */
class LocalNarrationEngine(
    private val runtime: LlamaRuntimeBridge,
    private val speaker: TtsSpeaker,
    private val maxDirectionTokens: Int = NarrationDirection.MAX_DIRECTION_TOKENS
) : NarrationEngine {

    override val providerId: String = "local-gguf"

    private val activeLock = Any()

    @Volatile
    private var activeJob: Job? = null

    override fun synthesizeStream(cue: DirectedSentence): Flow<VoiceEvent> = flow {
        val job = currentCoroutineContext()[Job]
        synchronized(activeLock) { activeJob = job }
        try {
            if (!speaker.available) {
                emit(VoiceEvent.Error(retryable = false, code = "tts-unavailable"))
                return@flow
            }
            // Step 1 — direction (LLM text, best effort, never blocks speech).
            val directedText = directOrNull(cue) ?: cue.text
            val segments = NarrationDirection.parseDirectedText(directedText, cue.pauseBeforeMs)
            val params = NarrationDirection.ttsParams(cue.style, cue.paceMultiplier)
            // Step 2 — speech (TTS PCM, the thing that actually speaks).
            for (segment in segments) {
                currentCoroutineContext().ensureActive()
                if (segment.pauseBeforeMs > 0) delay(segment.pauseBeforeMs.toLong())
                val audio = speaker.synthesize(segment.text, params.rate, params.pitch)
                currentCoroutineContext().ensureActive()
                emit(
                    VoiceEvent.PcmChunk(
                        sentenceId = cue.sentenceId,
                        pcm = audio.pcm,
                        wordOffsetsMs = IntArray(0),
                        sampleRateHz = audio.sampleRateHz,
                        channels = audio.channels
                    )
                )
            }
            if (cue.pauseAfterMs > 0) delay(cue.pauseAfterMs.toLong())
            emit(VoiceEvent.SentenceDone(cue.sentenceId))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emit(VoiceEvent.Error(retryable = true, code = "local-narration-failed"))
        } finally {
            synchronized(activeLock) { if (activeJob == job) activeJob = null }
        }
    }

    /**
     * Asks the loaded model to direct [cue], or null when there is no model
     * / the runtime is unavailable / the completion fails or is implausible.
     * The prompt contains only this sentence (spoiler barrier, blueprint §1.2).
     */
    private suspend fun directOrNull(cue: DirectedSentence): String? {
        if (!runtime.available || !runtime.loaded) return null
        return runCatching {
            val prompt = NarrationDirection.buildDirectionPrompt(cue)
            val reply = runtime.complete(prompt, maxDirectionTokens)
            val text = reply.text.trim()
            if (!NarrationDirection.isPlausibleDirection(cue.text, text)) null else text
        }.getOrNull()
    }

    override suspend fun cancelActive() {
        synchronized(activeLock) { activeJob }?.cancel()
    }
}
