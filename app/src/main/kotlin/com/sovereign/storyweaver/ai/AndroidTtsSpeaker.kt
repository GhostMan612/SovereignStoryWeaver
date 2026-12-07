package com.sovereign.storyweaver.ai

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The thing that actually speaks: Android's text-to-speech engine.
 *
 * Each [synthesize] call renders one directed segment with
 * `TextToSpeech.synthesizeToFile` into a temp WAV in the app cache dir,
 * parses it with [WavPcm] (header stripped, sample rate from the file —
 * never assumed), and deletes the temp file. No audio is ever written to
 * shared storage, and no PCM is ever fabricated: if the engine is missing,
 * init fails, the language is unavailable, or synthesis errors, [synthesize]
 * throws and the caller ([LocalNarrationEngine]) emits `VoiceEvent.Error`.
 *
 * Init is asynchronous (the system TTS service binds on first use):
 * [available] is "not known-failed" until init completes; [synthesize]
 * awaits init (10 s timeout) and is the authority on whether speech works.
 * Language is the device default, falling back to US English; the TTS
 * engine's own voice is used — there is no local TTS voice model in WO-005.
 */
class AndroidTtsSpeaker(context: Context) : TtsSpeaker {

    private val appContext = context.applicationContext
    private val cacheDir: File = appContext.cacheDir
    private val initDeferred = CompletableDeferred<Int>()
    private val initFailed = AtomicBoolean(false)
    private val shutdown = AtomicBoolean(false)

    @Volatile
    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                initDeferred.complete(status)
            } else {
                initFailed.set(true)
                initDeferred.complete(status)
            }
        }
    }

    override val available: Boolean get() = !initFailed.get() && !shutdown.get()

    override suspend fun synthesize(text: String, rate: Float, pitch: Float): PcmAudio {
        require(text.isNotBlank()) { "Cannot synthesize blank text" }
        check(!shutdown.get()) { "TTS speaker is shut down" }
        val engine = tts ?: throw IllegalStateException("TTS engine is unavailable on this device")
        val initStatus = withTimeoutOrNull(10_000) { initDeferred.await() }
            ?: throw IllegalStateException("TTS engine did not initialize within 10 s")
        check(initStatus == TextToSpeech.SUCCESS) { "TTS engine failed to initialize (status $initStatus)" }
        return withContext(Dispatchers.IO) {
            val languageStatus = engine.setLanguage(Locale.getDefault())
                .takeIf { it == TextToSpeech.LANG_AVAILABLE || it == TextToSpeech.LANG_COUNTRY_AVAILABLE || it == TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE }
                ?: engine.setLanguage(Locale.US)
            check(
                languageStatus == TextToSpeech.LANG_AVAILABLE ||
                    languageStatus == TextToSpeech.LANG_COUNTRY_AVAILABLE ||
                    languageStatus == TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE
            ) { "No usable TTS language on this device (status $languageStatus)" }
            engine.setSpeechRate(rate.coerceIn(0.5f, 2.0f))
            engine.setPitch(pitch.coerceIn(0.5f, 2.0f))
            val id = UUID.randomUUID().toString()
            val done = CompletableDeferred<Unit>()
            val error = CompletableDeferred<Throwable>()
            engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String) = Unit
                override fun onDone(utteranceId: String) {
                    if (utteranceId == id) done.complete(Unit)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String) {
                    if (utteranceId == id) {
                        error.complete(IllegalStateException("TTS synthesis failed for utterance $utteranceId"))
                    }
                }

                override fun onError(utteranceId: String, errorCode: Int) {
                    if (utteranceId == id) {
                        error.complete(IllegalStateException("TTS synthesis failed (code $errorCode)"))
                    }
                }
            })
            val wavFile = File.createTempFile("tts-", ".wav", cacheDir)
            try {
                val synthStatus = engine.synthesizeToFile(text, Bundle(), wavFile, id)
                check(synthStatus == TextToSpeech.SUCCESS) {
                    "TTS synthesizeToFile rejected the request (status $synthStatus)"
                }
                withTimeoutOrNull(30_000) {
                    // Await whichever completes first: done or error.
                    select<Unit> {
                        done.onAwait { it }
                        error.onAwait { throw it }
                    }
                } ?: throw IllegalStateException("TTS synthesis timed out after 30 s")
                check(wavFile.isFile && wavFile.length() > 0) { "TTS produced no audio file" }
                WavPcm.parse(wavFile.readBytes())
            } finally {
                runCatching { wavFile.delete() }
            }
        }
    }

    override fun shutdown() {
        if (!shutdown.compareAndSet(false, true)) return
        runCatching { tts?.shutdown() }
        tts = null
    }
}
