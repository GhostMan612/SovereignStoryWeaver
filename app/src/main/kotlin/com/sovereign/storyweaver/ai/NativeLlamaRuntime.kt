package com.sovereign.storyweaver.ai

/**
 * JNI boundary for the vendored llama.cpp runtime (`storyweaver_llama`).
 *
 * Ported from HuntingDog core/ai/NativeLlamaRuntime.kt (main 3602a6e),
 * renamed for StoryWeaver. `nativeTokenize` / `nativeReplaceStaticPrefix`
 * are declared (the JNI implements them) but unused by this app today —
 * StoryWeaver's narration direction needs only load/complete/unload; the
 * token-level prefix path is HuntingDog's, kept available for a later WO.
 */
data class NativeReply(val text: String, val prefillMs: Long, val prefixReused: Boolean)

object NativeLlamaJni {
    val isLoaded: Boolean = try {
        System.loadLibrary("storyweaver_llama")
        true
    } catch (_: Throwable) {
        false
    }

    @JvmStatic
    external fun nativeLoad(modelPath: String, contextTokens: Int, threads: Int): Long

    @JvmStatic
    external fun nativeTokenize(handle: Long, text: String): IntArray

    @JvmStatic
    external fun nativeReplaceStaticPrefix(handle: Long, tokens: IntArray): Long

    @JvmStatic
    external fun nativeComplete(handle: Long, prompt: String, maxOutputTokens: Int): NativeReply

    @JvmStatic
    external fun nativeUnload(handle: Long)
}

internal fun clampLlamaThreads(processors: Int): Int = processors.coerceIn(1, 4)

class NativeLlamaRuntime : LlamaRuntimeBridge {
    override val available: Boolean get() = NativeLlamaJni.isLoaded

    @Volatile
    var lastCompletePrefillMs: Long = 0L
        private set

    private val lock = Any()

    @Volatile
    private var handle: Long = 0L

    override val loaded: Boolean get() = handle != 0L

    override suspend fun load(modelPath: String, contextTokens: Int) {
        synchronized(lock) {
            unloadLocked()
            if (!available) throw IllegalStateException("Native llama.cpp library is unavailable on this device")
            val threads = clampLlamaThreads(Runtime.getRuntime().availableProcessors())
            val created = NativeLlamaJni.nativeLoad(modelPath, contextTokens, threads)
            if (created == 0L) throw IllegalStateException("Native model load failed for the supplied GGUF file")
            handle = created
            lastCompletePrefillMs = 0L
        }
    }

    override suspend fun complete(prompt: String, maxOutputTokens: Int): LlamaReply = synchronized(lock) {
        val current = handle
        if (current == 0L) throw IllegalStateException("Native model is not loaded")
        val reply = NativeLlamaJni.nativeComplete(current, prompt, maxOutputTokens)
        lastCompletePrefillMs = reply.prefillMs
        LlamaReply(reply.text, reply.prefillMs, reply.prefixReused)
    }

    override suspend fun unload() {
        synchronized(lock) { unloadLocked() }
    }

    private fun unloadLocked() {
        val current = handle
        if (current != 0L) {
            handle = 0L
            NativeLlamaJni.nativeUnload(current)
            lastCompletePrefillMs = 0L
        }
    }
}
