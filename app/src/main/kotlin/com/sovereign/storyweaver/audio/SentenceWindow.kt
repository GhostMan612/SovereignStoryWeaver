package com.sovereign.storyweaver.audio

import com.sovereign.storyweaver.domain.CanonicalSentence
import com.sovereign.storyweaver.domain.DirectedSentence

/**
 * m-11 (L-07 remainder): bounded random-access window over a book's
 * sentences. The service used to load every sentence and cue of a book into
 * memory up front; this view keeps at most [capacity] sentences resident and
 * loads the window around whatever index is touched, so a 100k-sentence book
 * costs the same memory as a 100-sentence one.
 *
 * Backed by the `sentencesWindowed` query (`LIMIT ? OFFSET ?`). Access is
 * synchronized because the prefetch producer and the playback consumer run
 * on different coroutines. The loader is a plain function (the caller wraps
 * the synchronous DB call), so this class is pure and JVM-testable.
 */
class WindowedSentenceList(
    override val size: Int,
    private val capacity: Int = DEFAULT_CAPACITY,
    private val loader: (offset: Int, limit: Int) -> List<CanonicalSentence>
) : AbstractList<CanonicalSentence>() {

    private val lock = Any()
    private var base = -1
    private var rows: List<CanonicalSentence> = emptyList()

    /** Largest number of sentences held at once (test instrumentation). */
    @Volatile
    var peakLoaded: Int = 0
        private set

    /** Window loads performed so far (test instrumentation). */
    @Volatile
    var loadCount: Int = 0
        private set

    init {
        require(capacity > 0) { "capacity must be positive" }
    }

    override fun get(index: Int): CanonicalSentence {
        if (index !in 0 until size) throw IndexOutOfBoundsException("$index not in 0 until $size")
        synchronized(lock) {
            val local = index - base
            if (base >= 0 && local in rows.indices) return rows[local]
            val newBase = (index - capacity / 2).coerceIn(0, maxOf(0, size - capacity))
            val loaded = loader(newBase, capacity)
            check(loaded.isNotEmpty()) { "Window loader returned no rows for book offset $newBase" }
            base = newBase
            rows = loaded
            loadCount++
            peakLoaded = maxOf(peakLoaded, loaded.size)
            val resolved = index - base
            check(resolved in rows.indices) {
                "Window loader returned ${rows.size} rows from $newBase; index $index missing"
            }
            return rows[resolved]
        }
    }

    companion object {
        const val DEFAULT_CAPACITY = 128
    }
}

/**
 * Cue view over a [WindowedSentenceList]: builds a [DirectedSentence] per
 * sentence on demand and keeps a bounded LRU of built cues. The
 * voice-profile resolver is injected (m-03: cast overrides with narrator
 * fallback), so this stays pure and testable.
 */
class WindowedCueList(
    private val sentences: List<CanonicalSentence>,
    cacheCapacity: Int = DEFAULT_CUE_CACHE,
    private val voiceFor: (CanonicalSentence) -> String
) : AbstractList<DirectedSentence>() {

    private val cache = object : LinkedHashMap<Int, DirectedSentence>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, DirectedSentence>?): Boolean =
            size > cacheCapacity
    }

    /** Cached cue count (test instrumentation; never exceeds [cacheCapacity]). */
    val cachedCount: Int get() = synchronized(cache) { cache.size }

    override val size: Int get() = sentences.size

    override fun get(index: Int): DirectedSentence = synchronized(cache) {
        cache.getOrPut(index) {
            val s = sentences[index]
            DirectedSentence(
                sentenceId = s.sentenceId,
                speakerKey = s.speakerKey,
                voiceProfileId = voiceFor(s),
                text = s.text,
                style = s.styleHint,
                paceMultiplier = 1.0f
            )
        }
    }

    companion object {
        const val DEFAULT_CUE_CACHE = 256
    }
}

/**
 * Bounded duration estimates for the sentence window (m-11): one Long per
 * sentence in an LRU, so position math never retains the whole book. Actual
 * rendered durations override estimates as the queue reports them.
 */
class DurationIndex(
    private val sentences: List<CanonicalSentence>,
    cacheCapacity: Int = DEFAULT_CACHE
) {
    private val durations = object : LinkedHashMap<Int, Long>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, Long>?): Boolean =
            size > cacheCapacity
    }

    /** Cached estimate count (test instrumentation; never exceeds the LRU cap). */
    val cachedCount: Int get() = synchronized(durations) { durations.size }

    fun putActual(index: Int, durationMs: Long) {
        if (durationMs <= 0L) return
        synchronized(durations) { durations[index] = durationMs }
    }

    fun durationAt(index: Int): Long = synchronized(durations) {
        durations.getOrPut(index) { estimate(sentences[index].text) }
    }

    /** Sum of durations strictly before [index] (clamped to the book). */
    fun cumulativeBefore(index: Int): Long {
        var sum = 0L
        val end = index.coerceIn(0, sentences.size)
        for (i in 0 until end) sum += durationAt(i)
        return sum
    }

    fun totalMs(): Long = cumulativeBefore(sentences.size)

    /** Index whose cumulative span contains [positionMs] (clamped to last). */
    fun indexForPosition(positionMs: Long): Int {
        if (sentences.isEmpty()) return 0
        var acc = 0L
        for (i in 0 until sentences.size) {
            acc += durationAt(i)
            if (positionMs < acc) return i
        }
        return sentences.lastIndex
    }

    companion object {
        const val DEFAULT_CACHE = 4096
        const val WORD_MS = 380L
        const val MIN_SENTENCE_MS = 600L

        fun estimate(text: String): Long {
            val words = text.split(Regex("\\s+")).count { it.isNotEmpty() }
            return (maxOf(1, words) * WORD_MS).coerceAtLeast(MIN_SENTENCE_MS)
        }
    }
}
