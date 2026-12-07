package com.sovereign.storyweaver.ai

/**
 * The llama.cpp runtime boundary (spec D5): the fd-path loader hands a
 * `/proc/self/fd/<n>` path to [load]; the native side loads it with
 * `llama_model_load_from_file` and never sees a real filesystem path.
 *
 * Ported from HuntingDog core/ai/LlamaRuntimeBridge.kt (main 3602a6e), with
 * the Hound-specific tokenizer supertype dropped — StoryWeaver needs only
 * load/complete/unload for narration direction, not token-level prefix work.
 */
data class LlamaReply(val text: String, val prefillMs: Long, val prefixReused: Boolean)

interface LlamaRuntimeBridge {
    val available: Boolean
    val loaded: Boolean
    suspend fun load(modelPath: String, contextTokens: Int)
    suspend fun complete(prompt: String, maxOutputTokens: Int): LlamaReply
    suspend fun unload()
}

/** The runtime when the native library is absent: every call fails honestly. */
class UnavailableLlamaRuntime : LlamaRuntimeBridge {
    override val available = false
    override val loaded = false
    override suspend fun load(modelPath: String, contextTokens: Int): Unit =
        error("Native llama.cpp library is unavailable; on-device narration stays TTS-only.")
    override suspend fun complete(prompt: String, maxOutputTokens: Int): LlamaReply =
        error("Native runtime unavailable")
    override suspend fun unload() = Unit
}
