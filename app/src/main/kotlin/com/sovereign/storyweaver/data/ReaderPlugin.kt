package com.sovereign.storyweaver.data

/**
 * Copy-C C3: internal plugin seam for narration/OCR (clean-room from
 * FBReader's external-plugin API, `fbreader/api/` + `PluginApi.java`,
 * GPL-2.0-or-later — IDEAS-ONLY).
 *
 * What was taken is the *shape* — a narrow interface between the reader
 * core and out-of-core capabilities, with position-in / position-out and
 * text-span-out — not FBReader's AIDL service or its plugin protocol.
 * The point of the seam is the same as FBReader's: GGUF narration and
 * panel OCR live *outside* the reader core and can never leak spoiler
 * text through it. The core hands a plugin a [ReadingPosition] and gets
 * back a [PluginSpan] (or the next position); the plugin never sees the
 * book, the FTS5 index, or any text past the position it was given.
 *
 * Spoiler contract (callers must enforce; the seam cannot fetch text):
 * a plugin may only span text at or before the position it receives.
 * Narration advances one speakable span at a time from that position;
 * OCR spans only the rect it was asked about. Nothing here reads the
 * content DB.
 *
 * No concrete narration/OCR plugin ships in this PR — the GGUF narration
 * plugin belongs to WO-005's narration split and the panel-OCR plugin to
 * WO-007. This file is the interface they will implement and the registry
 * the reader will look them up in.
 */

/** One text span a plugin produced, anchored to reading positions. */
data class PluginSpan(
    val start: ReadingPosition,
    val end: ReadingPosition,
    val text: String,
    /** global_order of the sentence the span comes from (spoiler-gate anchor). */
    val sentenceOrder: Int
)

/**
 * A narration/OCR capability outside the reader core.
 * [spanAt] returns the speakable/recognised span at [position], or null
 * when there is nothing speakable/recognisable there. [advance] returns
 * the position the plugin moved to (the next speakable span start, or the
 * same position when it cannot advance); the default implementation does
 * not advance.
 */
interface ReaderPlugin {
    val pluginId: String
    fun spanAt(position: ReadingPosition): PluginSpan?
    fun advance(position: ReadingPosition): ReadingPosition = position
}

/** Small lookup table for [ReaderPlugin]s, keyed by [ReaderPlugin.pluginId]. */
class ReaderPluginRegistry {
    private val plugins = mutableMapOf<String, ReaderPlugin>()

    fun register(plugin: ReaderPlugin) {
        plugins[plugin.pluginId] = plugin
    }

    fun unregister(pluginId: String): Boolean = plugins.remove(pluginId) != null

    fun plugin(pluginId: String): ReaderPlugin? = plugins[pluginId]

    fun plugins(): List<ReaderPlugin> = plugins.values.sortedBy { it.pluginId }
}
