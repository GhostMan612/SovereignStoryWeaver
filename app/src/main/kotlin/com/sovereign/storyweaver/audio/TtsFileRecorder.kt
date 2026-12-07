package com.sovereign.storyweaver.audio

import android.content.ContentResolver
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.documentfile.provider.DocumentFile
import com.sovereign.storyweaver.domain.CanonicalSentence
import java.io.File
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Copy-B1 (clean-room from the Librera TTS-to-file pattern, GPLv3 —
 * IDEAS-ONLY, no Librera code): record one page of unlocked narration to
 * a WAV file in the StoryWeaver SAF store.
 *
 * Pipeline, from the pattern description only:
 * - Record from a private snapshot copy of the page's sentences — never
 *   from the live reader's list — so the reader can keep moving while a
 *   recording runs.
 * - Stop live reading before recording starts (the caller supplies
 *   [stopLiveReading], which flushes the prefetch queue and stops the
 *   live engine), so a recording can never double up with live speech.
 * - Chunk the page text at sentence boundaries under the engine's
 *   [TtsFileSynthesizer.maxSpeechInputLength].
 * - Synthesize one part WAV per chunk with a per-part
 *   [UtteranceProgressListener] + [CountDownLatch] + timeout, then join
 *   the parts with the hand-rolled RIFF parser ([RiffWav]) — never trust
 *   engine header sizes.
 * - Publish atomically: stage to `.tmp`, then commit; on any failure the
 *   previously published file is kept.
 * - Output is WAV only. No MP3 step: the LAME encoder in the reference
 *   app is LGPL with an unverified in-repo COPYING, so it is not copied
 *   and no MP3 path is built here.
 * - Output goes through SAF ([PageAudioDestination]) into the
 *   StoryWeaver store. Raw `Downloads/` paths are never used.
 *
 * SPOILER GATE (hard invariant): synthesis only ever runs over sentences
 * whose `globalOrder <= cursorGlobalOrder`. A page containing any sentence
 * ahead of the reader's cursor is REFUSED whole — never synthesized ahead
 * of the cursor, never partially recorded. The caller must already have
 * fetched the sentences through the FTS5-unlocked window; this check is
 * the second, fail-closed barrier at the point of synthesis.
 */
class TtsFileRecorder(
    private val synthesizer: TtsFileSynthesizer,
    private val workDir: File,
    private val stopLiveReading: () -> Unit = {},
    private val partTimeoutMs: Long = DEFAULT_PART_TIMEOUT_MS
) {

    /** One page's worth of unlocked sentences, as a private snapshot. */
    data class RecordPage(
        val bookId: String,
        val pageIndex: Int, // 0-based; file names are 1-based (page-0001.wav).
        val sentences: List<CanonicalSentence>,
        val cursorGlobalOrder: Int
    )

    data class RecordResult(
        val fileName: String,
        val sentenceCount: Int,
        val partCount: Int,
        val bytes: Long
    )

    sealed interface RecordOutcome {
        data class Recorded(val result: RecordResult) : RecordOutcome
        /** Refused before any synthesis (spoiler gate / empty page). */
        data class Refused(val reason: String) : RecordOutcome
        /** Failed mid-pipeline; no partial file published, old file kept. */
        data class Failed(val reason: String) : RecordOutcome
    }

    fun recordPage(page: RecordPage, destination: PageAudioDestination): RecordOutcome {
        // 1. Private snapshot copy — the live reader's list is never read.
        val sentences = page.sentences.toList()
        // 2. Spoiler gate FIRST, before live reading is disturbed.
        if (sentences.isEmpty()) {
            return RecordOutcome.Refused("page ${page.pageIndex} has no unlocked sentences")
        }
        val ahead = sentences.firstOrNull { it.globalOrder > page.cursorGlobalOrder }
        if (ahead != null) {
            return RecordOutcome.Refused(
                "sentence ${ahead.sentenceId} (order ${ahead.globalOrder}) is ahead of " +
                    "cursor ${page.cursorGlobalOrder}; refusing to synthesize ahead of the reader"
            )
        }
        // 3. Stop live reading before recording (never double voice).
        runCatching { stopLiveReading() }
        workDir.mkdirs()

        val fileName = fileNameFor(page.pageIndex)
        val text = sentences.joinToString(" ") { it.text }
        val chunks = SentenceChunker.chunk(text, synthesizer.maxSpeechInputLength)
        if (chunks.isEmpty()) {
            return RecordOutcome.Refused("page ${page.pageIndex} has no speakable text")
        }
        val partFiles = ArrayList<File>()
        try {
            // 4. One part WAV per chunk, each with its own latch + timeout.
            chunks.forEachIndexed { index, chunkText ->
                val part = File(workDir, "page-%04d.part-%02d.wav".format(page.pageIndex + 1, index))
                partFiles += part
                when (val partResult = synthesizer.synthesizePart(chunkText, partUtteranceId(page, index), part, partTimeoutMs)) {
                    is PartResult.Ok -> Unit
                    is PartResult.Failed -> return RecordOutcome.Failed(
                        "part $index failed: ${partResult.reason}"
                    )
                    is PartResult.TimedOut -> return RecordOutcome.Failed(
                        "part $index timed out after ${partTimeoutMs}ms"
                    )
                }
            }
            // 5. Join parts with corrected header sizes.
            val joined = RiffWav.join(partFiles.map { it.readBytes() })
                ?: return RecordOutcome.Failed("could not join ${partFiles.size} part WAVs")
            // 6. Stage to .tmp in the work dir, then publish via SAF by
            // streaming the staged file (never a half-built byte array).
            val staged = File(workDir, AtomicPagePublish.tmpNameFor(fileName))
            staged.writeBytes(joined)
            val tmpName = AtomicPagePublish.tmpNameFor(fileName)
            val out: OutputStream = destination.openTempOutput(tmpName)
                ?: run {
                    staged.delete()
                    return RecordOutcome.Failed("could not open SAF temp output for $tmpName")
                }
            try {
                staged.inputStream().use { it.copyTo(out) }
                out.flush()
            } catch (e: Exception) {
                runCatching { out.close() }
                runCatching { destination.deleteTemp(tmpName) }
                staged.delete()
                return RecordOutcome.Failed("SAF write failed: ${e.message}")
            }
            runCatching { out.close() }
            if (!destination.commitTemp(tmpName, fileName)) {
                runCatching { destination.deleteTemp(tmpName) }
                staged.delete()
                return RecordOutcome.Failed("SAF commit failed for $fileName; previous file kept")
            }
            staged.delete()
            return RecordOutcome.Recorded(
                RecordResult(
                    fileName = fileName,
                    sentenceCount = sentences.size,
                    partCount = chunks.size,
                    bytes = joined.size.toLong()
                )
            )
        } finally {
            partFiles.forEach { runCatching { it.delete() } }
        }
    }

    companion object {
        const val DEFAULT_PART_TIMEOUT_MS = 120_000L

        /** `page-0001.wav` — 1-based, zero-padded, WAV only. */
        fun fileNameFor(pageIndex: Int): String = "page-%04d.wav".format(pageIndex + 1)

        fun partUtteranceId(page: RecordPage, partIndex: Int): String =
            "sw-record:${page.bookId}:p${page.pageIndex}:$partIndex"
    }
}

/** Per-part synthesis result. */
sealed interface PartResult {
    object Ok : PartResult
    data class Failed(val reason: String) : PartResult
    object TimedOut : PartResult
}

/**
 * Narrow seam over the platform TTS engine for file synthesis. The
 * recorder drives this; the Android implementation owns the listener /
 * latch / timeout, so the recorder stays JVM-testable with a fake.
 */
interface TtsFileSynthesizer {
    val maxSpeechInputLength: Int
    fun synthesizePart(text: String, utteranceId: String, outFile: File, timeoutMs: Long): PartResult
}

/**
 * Android [TextToSpeech] implementation of [TtsFileSynthesizer]: one
 * `synthesizeToFile` call per part with a per-part
 * [UtteranceProgressListener] + [CountDownLatch] + timeout and a unique
 * utterance ID. A late callback after the timeout is ignored — the latch
 * is already released and the part has failed, so a stale `onDone` can
 * never resurrect it.
 */
class AndroidTtsFileSynthesizer(private val tts: TextToSpeech) : TtsFileSynthesizer {

    override val maxSpeechInputLength: Int
        get() = runCatching { TextToSpeech.getMaxSpeechInputLength() }
            .getOrDefault(DEFAULT_MAX_INPUT).coerceAtLeast(1)

    override fun synthesizePart(text: String, utteranceId: String, outFile: File, timeoutMs: Long): PartResult {
        val expectedId = utteranceId
        val latch = CountDownLatch(1)
        var failure: String? = null
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) {
                if (utteranceId == expectedId) latch.countDown()
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (utteranceId == expectedId) {
                    failure = "TTS error"
                    latch.countDown()
                }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                if (utteranceId == expectedId) {
                    failure = "TTS error code=$errorCode"
                    latch.countDown()
                }
            }
        })
        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
        }
        val result = tts.synthesizeToFile(text, params, outFile, utteranceId)
        if (result != TextToSpeech.SUCCESS) {
            return PartResult.Failed("synthesizeToFile returned $result")
        }
        val finished = latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        if (!finished) {
            runCatching { tts.stop() }
            return PartResult.TimedOut
        }
        failure?.let { return PartResult.Failed(it) }
        if (!outFile.isFile || outFile.length() < 44) {
            return PartResult.Failed("no WAV produced for $utteranceId")
        }
        return PartResult.Ok
    }

    companion object {
        const val DEFAULT_MAX_INPUT = 4000
    }
}

/**
 * SAF destination for page recordings. The recorder stages the finished
 * WAV, streams it into a `.tmp` document, and only then commits it over
 * the previous recording: create-temp → stream → commit (delete old,
 * rename temp to final). Any failure deletes the temp document and keeps
 * the old recording.
 */
interface PageAudioDestination {
    fun openTempOutput(tmpName: String): OutputStream?
    fun commitTemp(tmpName: String, finalName: String): Boolean
    fun deleteTemp(tmpName: String)
    fun exists(finalName: String): Boolean
}

/** [PageAudioDestination] over a SAF tree ([DocumentFile]). */
class SafPageAudioDestination(
    private val treeRoot: DocumentFile,
    private val contentResolver: ContentResolver
) : PageAudioDestination {

    override fun openTempOutput(tmpName: String): OutputStream? {
        val doc = treeRoot.createFile("audio/x-wav", tmpName) ?: return null
        return runCatching { contentResolver.openOutputStream(doc.uri) }.getOrNull()
    }

    override fun commitTemp(tmpName: String, finalName: String): Boolean {
        val tmp = treeRoot.findFile(tmpName) ?: return false
        val existing = treeRoot.findFile(finalName)
        if (existing != null && !existing.delete()) return false
        return tmp.renameTo(finalName)
    }

    override fun deleteTemp(tmpName: String) {
        runCatching { treeRoot.findFile(tmpName)?.delete() }
    }

    override fun exists(finalName: String): Boolean = treeRoot.findFile(finalName) != null
}
