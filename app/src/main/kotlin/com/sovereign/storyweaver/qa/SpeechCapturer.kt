package com.sovereign.storyweaver.qa

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Push-to-talk speech capture for voice Q&A (WO-006 §1.3): one-shot
 * [SpeechRecognizer] session per question — no always-on listening, no
 * Bluetooth SCO downgrade. Returns null on any failure/unavailability so
 * callers fall back to the typed Ask bar.
 *
 * Permission precondition (M-01): the caller must hold
 * `android.permission.RECORD_AUDIO` (declared in AndroidManifest.xml and
 * requested at runtime by MainActivity before [captureOnce] is called).
 * Without it [SpeechRecognizer.createSpeechRecognizer] / `startListening`
 * throws SecurityException, which is swallowed here into a null result —
 * so a missing permission used to fail silently as a typed fallback.
 */
class SpeechCapturer(private val context: Context) {

    fun isAvailable(): Boolean = runCatching {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        @Suppress("DEPRECATION")
        context.packageManager.queryIntentActivities(intent, 0).isNotEmpty()
    }.getOrDefault(false)

    suspend fun captureOnce(timeoutMs: Long = 8_000L): String? {
        if (!isAvailable()) return null
        return withTimeoutOrNull(timeoutMs) {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine { continuation ->
                    val recognizer = SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
                    continuation.invokeOnCancellation {
                        runCatching { recognizer.destroy() }
                    }
                    recognizer.setRecognitionListener(object : RecognitionListener {
                        override fun onReadyForSpeech(params: Bundle?) = Unit
                        override fun onBeginningOfSpeech() = Unit
                        override fun onRmsChanged(rmsdB: Float) = Unit
                        override fun onBufferReceived(buffer: ByteArray?) = Unit
                        override fun onEndOfSpeech() = Unit
                        override fun onError(error: Int) {
                            if (continuation.isActive) continuation.resume(null)
                            runCatching { recognizer.destroy() }
                        }
                        override fun onResults(results: Bundle?) {
                            val text = results
                                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                ?.firstOrNull()
                            if (continuation.isActive) continuation.resume(text)
                            runCatching { recognizer.destroy() }
                        }
                        override fun onPartialResults(partialResults: Bundle?) = Unit
                        override fun onEvent(eventType: Int, params: Bundle?) = Unit
                    })
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(
                            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                        )
                        putExtra(RecognizerIntent.EXTRA_PROMPT, "Ask about what you've read so far")
                    }
                    runCatching { recognizer.startListening(intent) }
                        .onFailure {
                            if (continuation.isActive) continuation.resume(null)
                            runCatching { recognizer.destroy() }
                        }
                }
            }
        }
    }
}
