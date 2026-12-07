package com.sovereign.storyweaver.audio

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.sovereign.storyweaver.domain.DirectedSentence
import com.sovereign.storyweaver.domain.NarrationEngine
import com.sovereign.storyweaver.domain.VoiceEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeoutOrNull
import java.io.Closeable
import java.io.File
import java.util.Locale

/**
 * WO-004 §1.2 offline platform TTS: `synthesizeToFile()` per sentence into a
 * temp WAV, decode + resample to the mixer's 24 kHz PCM16, delete the temp
 * file immediately (bounded temp usage, cleaned again on service startup).
 * Falls back to [FakeSineNarrationEngine] per-sentence when no usable TTS
 * voice/engine exists on the device — playback never hard-fails offline.
 */
class AndroidLocalTtsNarrationEngine(
    context: Context,
    private val tempDir: File,
    /**
     * Copy-B2: read-along hook. Invoked on utterance start with the
     * sentence ID, so the service can advance the highlight through
     * [ReadAlongSession] without any `onRangeStart` dependency. Null by
     * default; the engine's audio behaviour is unchanged without it.
     * The Compose rendering of the highlight is laptop/CI-only.
     */
    private val onSentenceStarted: ((String) -> Unit)? = null
) : NarrationEngine, Closeable {

    override val providerId: String = "android-local-tts"

    /**
     * Copy-B1: the engine's per-call input limit, for sentence-boundary
     * chunking by [TtsFileRecorder]. Falls back to 4000 (the platform
     * default) when TTS is unavailable. Read on every access so a
     * late-initialized engine reports its real limit.
     */
    val maxSpeechInputLength: Int
        get() {
            if (tts == null) return DEFAULT_MAX_SPEECH_INPUT_LENGTH
            // Platform API is static (TextToSpeech.getMaxSpeechInputLength()).
            return runCatching { TextToSpeech.getMaxSpeechInputLength() }
                .getOrNull()?.takeIf { it > 0 } ?: DEFAULT_MAX_SPEECH_INPUT_LENGTH
        }

    /**
     * m-04: the language of the book being narrated (BCP 47 primary subtag,
     * e.g. "ar", "en"). Set by the caller when a book loads
     * (`StoryPlaybackService.loadBook` sets it from the book's stored
     * `language_tag`); defaults to "en" so existing call sites are
     * unaffected. `prepareLanguage` uses it instead of the old hardcoded
     * `Locale.US`.
     */
    var bookLanguageTag: String = "en"

    private val fallback = FakeSineNarrationEngine()
    private val initResult = CompletableDeferred<Boolean>()
    private var tts: TextToSpeech? = null
    private var initSucceeded = false

    init {
        tempDir.mkdirs()
        tts = TextToSpeech(context.applicationContext) { status ->
            val ok = status == TextToSpeech.SUCCESS && prepareLanguage()
            initSucceeded = ok
            if (!ok) Log.w(TAG, "Android TTS unavailable (status=$status); FakeSine fallback armed")
            initResult.complete(ok)
        }
    }

    private fun prepareLanguage(): Boolean {
        val engine = tts ?: return false
        // m-04: try the book's language first, then fall back to English.
        // A malformed tag can never crash init — it degrades to ENGLISH.
        val bookLocale = runCatching { Locale.forLanguageTag(bookLanguageTag) }
            .getOrDefault(Locale.ENGLISH)
        return runCatching {
            val availability = engine.isLanguageAvailable(bookLocale)
            if (availability == TextToSpeech.LANG_MISSING_DATA ||
                availability == TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                val fallbackAvail = engine.isLanguageAvailable(Locale.ENGLISH)
                fallbackAvail != TextToSpeech.LANG_MISSING_DATA &&
                    fallbackAvail != TextToSpeech.LANG_NOT_SUPPORTED
            } else {
                engine.setLanguage(bookLocale) != TextToSpeech.LANG_MISSING_DATA &&
                    engine.setLanguage(bookLocale) != TextToSpeech.LANG_NOT_SUPPORTED
            }
        }.getOrDefault(false)
    }

    override fun synthesizeStream(cue: DirectedSentence): Flow<VoiceEvent> = flow {
        val ready = withTimeoutOrNull(INIT_TIMEOUT_MS) { initResult.await() } ?: false
        if (!ready || !initSucceeded) {
            fallback.synthesizeStream(cue).collect { emit(it) }
            return@flow
        }
        val engine = tts ?: run {
            fallback.synthesizeStream(cue).collect { emit(it) }
            return@flow
        }
        val wavFile = File(tempDir, "tts-${cue.sentenceId.hashCode()}.wav")
        try {
            val completion = CompletableDeferred<Unit>()
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    if (utteranceId == cue.sentenceId) onSentenceStarted?.invoke(cue.sentenceId)
                }
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == cue.sentenceId) completion.complete(Unit)
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == cue.sentenceId) {
                        completion.completeExceptionally(IllegalStateException("TTS error"))
                    }
                }
                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId == cue.sentenceId) {
                        completion.completeExceptionally(
                            IllegalStateException("TTS error code=$errorCode")
                        )
                    }
                }
            })
            engine.setSpeechRate(cue.paceMultiplier.coerceIn(0.5f, 2f))
            val params = Bundle().apply {
                putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, cue.sentenceId)
            }
            val result = engine.synthesizeToFile(cue.text, params, wavFile, cue.sentenceId)
            if (result != TextToSpeech.SUCCESS) {
                fallback.synthesizeStream(cue).collect { emit(it) }
                return@flow
            }
            try {
                completion.await()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                engine.stop()
                throw cancelled
            } catch (failure: Throwable) {
                Log.w(TAG, "TTS synthesis failed for ${cue.sentenceId}: ${failure.message}")
                fallback.synthesizeStream(cue).collect { emit(it) }
                return@flow
            }
            val decoded = decodeWav(wavFile)
            if (decoded == null) {
                fallback.synthesizeStream(cue).collect { emit(it) }
                return@flow
            }
            val (pcmBytes, sampleRate) = decoded
            val resampled = if (sampleRate != ThreeBusMixerCore.SAMPLE_RATE) {
                Pcm16.toBytes(
                    Pcm16.resampleLinear(
                        Pcm16.toFloatArray(pcmBytes),
                        sampleRate,
                        ThreeBusMixerCore.SAMPLE_RATE
                    )
                )
            } else {
                pcmBytes
            }
            val words = cue.text.split(Regex("\\s+")).filter { it.isNotEmpty() }
            val totalMs = Pcm16.durationMs(resampled.size / 2, ThreeBusMixerCore.SAMPLE_RATE)
            val offsets = wordOffsets(words, totalMs)
            var emitted = 0
            var first = true
            while (emitted < resampled.size) {
                currentCoroutineContext().ensureActive()
                val end = minOf(emitted + BLOCK_BYTES, resampled.size)
                emit(
                    VoiceEvent.PcmChunk(
                        sentenceId = cue.sentenceId,
                        pcm = resampled.copyOfRange(emitted, end),
                        wordOffsetsMs = if (first) offsets else IntArray(0),
                        sampleRateHz = ThreeBusMixerCore.SAMPLE_RATE // WO-005 rebase: PCM is resampled to the mixer rate above
                    )
                )
                first = false
                emitted = end
            }
            emit(VoiceEvent.SentenceDone(cue.sentenceId))
        } finally {
            wavFile.delete()
        }
    }

    override suspend fun cancelActive() {
        tts?.stop()
    }

    override fun close() {
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
    }

    private fun wordOffsets(words: List<String>, totalMs: Long): IntArray {
        if (words.isEmpty() || totalMs <= 0) return IntArray(0)
        val offsets = IntArray(words.size)
        val totalChars = words.sumOf { it.length }.coerceAtLeast(1)
        var acc = 0
        words.forEachIndexed { index, word ->
            offsets[index] = acc
            acc += (totalMs * word.length / totalChars).toInt()
        }
        return offsets
    }

    /** Minimal RIFF/WAVE PCM16 reader: returns (pcm bytes, sample rate) or null. */
    private fun decodeWav(file: File): Pair<ByteArray, Int>? {
        if (!file.exists() || file.length() < 44) return null
        val bytes = file.readBytes()
        var sampleRate = 0
        var chunkPos = 12
        while (chunkPos + 8 <= bytes.size) {
            val id = String(bytes, chunkPos, 4, Charsets.US_ASCII)
            val size = littleEndianInt(bytes, chunkPos + 4)
            when (id) {
                "fmt " -> sampleRate = littleEndianInt(bytes, chunkPos + 12)
                "data" -> {
                    if (sampleRate <= 0) return null
                    val start = chunkPos + 8
                    return bytes.copyOfRange(start, minOf(start + size, bytes.size)) to sampleRate
                }
            }
            if (size < 0) return null
            chunkPos += 8 + size + (size % 2)
        }
        return null
    }

    private fun littleEndianInt(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    companion object {
        private const val TAG = "StoryWeaver"
        private const val INIT_TIMEOUT_MS = 5_000L
        private const val BLOCK_BYTES = 480 * 2
        const val DEFAULT_MAX_SPEECH_INPUT_LENGTH = 4000
    }
}
