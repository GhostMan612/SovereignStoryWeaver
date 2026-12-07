package com.sovereign.storyweaver

import com.sovereign.storyweaver.audio.AtomicPagePublish
import com.sovereign.storyweaver.audio.PageAudioDestination
import com.sovereign.storyweaver.audio.PartResult
import com.sovereign.storyweaver.audio.RiffWav
import com.sovereign.storyweaver.audio.SentenceChunker
import com.sovereign.storyweaver.audio.TtsFileRecorder
import com.sovereign.storyweaver.audio.TtsFileSynthesizer
import com.sovereign.storyweaver.domain.CanonicalSentence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream

/**
 * Copy-B1 gates: sentence-boundary chunking, hand-rolled RIFF join (never
 * trusting engine header sizes), atomic publish, and the recorder's
 * spoiler gate / stop-live / failure behaviour. Pure JVM; the Android
 * synthesizer shell is exercised through [FakeSynthesizer].
 */
class TtsFileRecorderTest {

    // ---------- SentenceChunker ----------

    @Test
    fun chunkerSplitsOnSentenceBoundaries() {
        val chunks = SentenceChunker.chunk("First sentence. Second one! Is this third? Yes… Done.", 4000)
        assertEquals(listOf("First sentence.", "Second one!", "Is this third?", "Yes…", "Done."), chunks)
    }

    @Test
    fun chunkerKeepsClosingQuotesWithSentence() {
        val chunks = SentenceChunker.chunk("He said \"hello.\" She left.", 4000)
        assertEquals(listOf("He said \"hello.\"", "She left."), chunks)
    }

    @Test
    fun chunkerSplitsLongSentenceAtClausesUnderLimit() {
        val text = "The road wound on, through pine and birch; the travellers, tired " +
            "and footsore, pressed ahead: night was coming, and the inn was far."
        val chunks = SentenceChunker.chunk(text, 60)
        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.length <= 60 })
        assertEquals(text, chunks.joinToString(" "))
    }

    @Test
    fun chunkerHardSplitsWordRunWithNoBreaks() {
        val text = "x".repeat(250)
        val chunks = SentenceChunker.chunk(text, 100)
        assertTrue(chunks.size >= 3)
        assertTrue(chunks.all { it.length <= 100 })
        assertEquals(text, chunks.joinToString(""))
    }

    @Test
    fun chunkerBlankInputYieldsNoChunks() {
        assertEquals(emptyList<String>(), SentenceChunker.chunk("   \n ", 4000))
        assertEquals(emptyList<String>(), SentenceChunker.chunk("", 4000))
    }

    // ---------- RiffWav ----------

    private fun pcmBytes(samples: Int, value: Short = 1000): ByteArray {
        val fmt = RiffWav.WavFormat(1, 1, 8000, 16)
        val pcm = ByteArray(samples * 2)
        for (i in 0 until samples) {
            pcm[i * 2] = (value.toInt() and 0xFF).toByte()
            pcm[i * 2 + 1] = ((value.toInt() shr 8) and 0xFF).toByte()
        }
        return RiffWav.writeWav(fmt, pcm)
    }

    @Test
    fun riffRoundTrip() {
        val wav = pcmBytes(100)
        val parsed = RiffWav.parse(wav)
        assertNotNull(parsed)
        assertEquals(8000, parsed!!.format.sampleRate)
        assertEquals(200, parsed.pcmData.size)
    }

    @Test
    fun riffJoinCorrectsHeaderSizes() {
        val joined = RiffWav.join(listOf(pcmBytes(100), pcmBytes(50), pcmBytes(25)))
        assertNotNull(joined)
        val parsed = RiffWav.parse(joined!!)
        assertNotNull(parsed)
        assertEquals(350, parsed!!.pcmData.size)
        // Fresh header: RIFF size field must equal 36 + data size.
        val riffSize = (joined[4].toInt() and 0xFF) or
            ((joined[5].toInt() and 0xFF) shl 8) or
            ((joined[6].toInt() and 0xFF) shl 16) or
            ((joined[7].toInt() and 0xFF) shl 24)
        assertEquals(36 + 350, riffSize)
    }

    @Test
    fun riffIgnoresLyingHeaderSizesAndUnknownChunks() {
        // Hand-build a WAV whose declared data size is far larger than the
        // bytes present, with an odd-sized JUNK chunk before the data.
        val out = ByteArrayOutputStream()
        fun leInt(v: Int) = byteArrayOf(
            (v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte(),
            ((v shr 16) and 0xFF).toByte(), ((v shr 24) and 0xFF).toByte()
        )
        fun leShort(v: Int) = byteArrayOf((v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte())
        out.write("RIFF".toByteArray(Charsets.US_ASCII))
        out.write(leInt(999_999)) // lying RIFF size
        out.write("WAVE".toByteArray(Charsets.US_ASCII))
        out.write("fmt ".toByteArray(Charsets.US_ASCII))
        out.write(leInt(16))
        out.write(leShort(1)); out.write(leShort(1)); out.write(leInt(8000))
        out.write(leInt(16000)); out.write(leShort(2)); out.write(leShort(16))
        out.write("JUNK".toByteArray(Charsets.US_ASCII))
        out.write(leInt(3)) // odd size: 3 body bytes + 1 pad byte
        out.write(byteArrayOf(9, 9, 9, 0))
        val pcm = ByteArray(40) { 7 }
        out.write("data".toByteArray(Charsets.US_ASCII))
        out.write(leInt(10_000)) // lying data size
        out.write(pcm)
        val parsed = RiffWav.parse(out.toByteArray())
        assertNotNull(parsed)
        assertEquals(40, parsed!!.pcmData.size)
        assertTrue(parsed.pcmData.all { it == 7.toByte() })
    }

    @Test
    fun riffRejectsMismatchedFormatsAndGarbage() {
        val mono8k = pcmBytes(10)
        val stereo = RiffWav.writeWav(RiffWav.WavFormat(1, 2, 8000, 16), ByteArray(40))
        assertNull(RiffWav.join(listOf(mono8k, stereo)))
        assertNull(RiffWav.join(emptyList()))
        assertNull(RiffWav.parse("not a wav at all".toByteArray(Charsets.US_ASCII)))
        assertNull(RiffWav.parse(ByteArray(20)))
        // A file cut short mid-data clamps to the bytes present (never
        // reads past the buffer); the recorder treats a short part as a
        // failure upstream via the part-size check, not here.
        val truncated = pcmBytes(100).copyOf(60)
        val truncatedParsed = RiffWav.parse(truncated)
        assertNotNull(truncatedParsed)
        assertEquals(16, truncatedParsed!!.pcmData.size)
    }

    // ---------- AtomicPagePublish ----------

    @Test
    fun atomicPublishReplacesAndKeepsOldOnFailure() {
        val dir = createTempDir("publish")
        val dest = File(dir, "page-0001.wav")
        dest.writeText("old")
        val tmp = File(dir, "page-0001.wav.tmp")
        tmp.writeText("new")
        assertTrue(AtomicPagePublish.publish(tmp, dest))
        assertEquals("new", dest.readText())
        assertFalse(tmp.exists())
        // Failure: destination is an existing directory, rename cannot land.
        val destDir = File(dir, "page-0002.wav").apply { mkdir() }
        val tmp2 = File(dir, "page-0002.wav.tmp").apply { writeText("new2") }
        assertFalse(AtomicPagePublish.publish(tmp2, destDir))
        assertTrue(destDir.isDirectory)
        assertTrue(tmp2.exists())
        // Missing staging file never touches the destination.
        assertFalse(AtomicPagePublish.publish(File(dir, "nope.tmp"), dest))
        assertEquals("new", dest.readText())
    }

    // ---------- TtsFileRecorder ----------

    private inner class FakeSynthesizer(
        override val maxSpeechInputLength: Int = 4000,
        private val failAtPart: Int = -1,
        private val timeoutAtPart: Int = -1,
        private val garbageAtPart: Int = -1
    ) : TtsFileSynthesizer {
        val calls = ArrayList<String>()
        val order = ArrayList<String>()
        private var partIndex = 0

        override fun synthesizePart(text: String, utteranceId: String, outFile: File, timeoutMs: Long): PartResult {
            calls += text
            order += "synthesize:$partIndex"
            val index = partIndex++
            if (index == failAtPart) return PartResult.Failed("boom")
            if (index == timeoutAtPart) return PartResult.TimedOut
            if (index == garbageAtPart) {
                outFile.writeBytes("garbage".toByteArray(Charsets.US_ASCII))
                return PartResult.Ok
            }
            outFile.writeBytes(pcmBytes(10, (100 + index).toShort()))
            return PartResult.Ok
        }
    }

    private class FakeDestination(private val dir: File) : PageAudioDestination {
        init { dir.mkdirs() }

        override fun openTempOutput(tmpName: String): OutputStream? =
            File(dir, tmpName).outputStream()

        override fun commitTemp(tmpName: String, finalName: String): Boolean {
            val tmp = File(dir, tmpName)
            if (!tmp.isFile) return false
            File(dir, finalName).delete()
            return tmp.renameTo(File(dir, finalName))
        }

        override fun deleteTemp(tmpName: String) {
            File(dir, tmpName).delete()
        }

        override fun exists(finalName: String): Boolean = File(dir, finalName).isFile
    }

    private fun sentences(vararg pairs: Pair<Int, String>): List<CanonicalSentence> =
        pairs.mapIndexed { index, (order, text) ->
            CanonicalSentence(
                bookId = "book-1",
                globalOrder = order,
                chapterIdx = 0,
                paragraphIdx = index,
                sentenceId = "s$index",
                text = text
            )
        }

    @Test
    fun recorderHappyPathPublishesJoinedWav() {
        val work = createTempDir("rec-work")
        val store = createTempDir("rec-store")
        val synth = FakeSynthesizer()
        val order = ArrayList<String>()
        val recorder = TtsFileRecorder(
            synthesizer = synth,
            workDir = work,
            stopLiveReading = { order += "stop-live" }
        )
        val page = TtsFileRecorder.RecordPage(
            bookId = "book-1",
            pageIndex = 0,
            sentences = sentences(0 to "First sentence.", 1 to "Second sentence.", 2 to "Third."),
            cursorGlobalOrder = 2
        )
        val outcome = recorder.recordPage(page, FakeDestination(store))
        val recorded = outcome as TtsFileRecorder.RecordOutcome.Recorded
        assertEquals("page-0001.wav", recorded.result.fileName)
        assertEquals(3, recorded.result.sentenceCount)
        assertEquals(3, recorded.result.partCount) // one chunk per sentence
        assertEquals(listOf("stop-live"), order)
        val published = File(store, "page-0001.wav")
        assertTrue(published.isFile)
        val parsed = RiffWav.parse(published.readBytes())
        assertNotNull(parsed)
        assertEquals(60, parsed!!.pcmData.size) // 3 parts x 10 samples
        assertTrue(work.listFiles()!!.none { it.name.contains("part") || it.name.endsWith(".tmp") })
    }

    @Test
    fun recorderRefusesSentenceAheadOfCursorWithoutSynthesizing() {
        val work = createTempDir("rec-work")
        val store = createTempDir("rec-store")
        val synth = FakeSynthesizer()
        var stopCalled = false
        val recorder = TtsFileRecorder(synth, work, { stopCalled = true })
        val page = TtsFileRecorder.RecordPage(
            bookId = "book-1",
            pageIndex = 0,
            sentences = sentences(0 to "Read this.", 5 to "Not yet read."),
            cursorGlobalOrder = 2
        )
        val outcome = recorder.recordPage(page, FakeDestination(store))
        assertTrue(outcome is TtsFileRecorder.RecordOutcome.Refused)
        assertTrue(synth.calls.isEmpty())
        assertFalse(stopCalled)
        assertFalse(File(store, "page-0001.wav").exists())
    }

    @Test
    fun recorderKeepsOldFileWhenSynthesisFails() {
        val work = createTempDir("rec-work")
        val store = createTempDir("rec-store")
        File(store, "page-0001.wav").writeText("old-recording")
        val synth = FakeSynthesizer(failAtPart = 0)
        val recorder = TtsFileRecorder(synth, work, {})
        val page = TtsFileRecorder.RecordPage(
            bookId = "book-1",
            pageIndex = 0,
            sentences = sentences(0 to "First sentence."),
            cursorGlobalOrder = 0
        )
        val outcome = recorder.recordPage(page, FakeDestination(store))
        assertTrue(outcome is TtsFileRecorder.RecordOutcome.Failed)
        assertEquals("old-recording", File(store, "page-0001.wav").readText())
        assertTrue(work.listFiles()!!.none { it.name.contains("part") })
    }

    @Test
    fun recorderFailsOnTimeoutAndOnUnjoinableParts() {
        val work = createTempDir("rec-work")
        val store = createTempDir("rec-store")
        val timeoutRecorder = TtsFileRecorder(FakeSynthesizer(timeoutAtPart = 0), work, {})
        val page = TtsFileRecorder.RecordPage(
            bookId = "book-1", pageIndex = 0,
            sentences = sentences(0 to "First sentence."), cursorGlobalOrder = 0
        )
        assertTrue(timeoutRecorder.recordPage(page, FakeDestination(store)) is TtsFileRecorder.RecordOutcome.Failed)
        assertFalse(File(store, "page-0001.wav").exists())

        val garbageRecorder = TtsFileRecorder(FakeSynthesizer(garbageAtPart = 0), work, {})
        assertTrue(garbageRecorder.recordPage(page, FakeDestination(store)) is TtsFileRecorder.RecordOutcome.Failed)
        assertFalse(File(store, "page-0001.wav").exists())
    }

    @Test
    fun recorderChunksLongPageIntoMultipleJoinedParts() {
        val work = createTempDir("rec-work")
        val store = createTempDir("rec-store")
        val longText = (1..12).joinToString(" ") { "Sentence number $it marches onward." }
        val synth = FakeSynthesizer(maxSpeechInputLength = 100)
        val recorder = TtsFileRecorder(synth, work, {})
        val page = TtsFileRecorder.RecordPage(
            bookId = "book-1", pageIndex = 3,
            sentences = sentences(0 to longText), cursorGlobalOrder = 0
        )
        val outcome = recorder.recordPage(page, FakeDestination(store))
        val recorded = outcome as TtsFileRecorder.RecordOutcome.Recorded
        assertEquals("page-0004.wav", recorded.result.fileName)
        assertTrue(recorded.result.partCount > 1)
        assertTrue(synth.calls.all { it.length <= 100 })
        val parsed = RiffWav.parse(File(store, "page-0004.wav").readBytes())
        assertNotNull(parsed)
        assertEquals(20 * recorded.result.partCount, parsed!!.pcmData.size)
    }

    @Test
    fun recorderStopsLiveReadingBeforeFirstSynthesis() {
        val work = createTempDir("rec-work")
        val store = createTempDir("rec-store")
        val events = ArrayList<String>()
        val synth = object : TtsFileSynthesizer {
            override val maxSpeechInputLength: Int = 4000
            override fun synthesizePart(text: String, utteranceId: String, outFile: File, timeoutMs: Long): PartResult {
                events += "synthesize"
                outFile.writeBytes(pcmBytes(10))
                return PartResult.Ok
            }
        }
        val recorder = TtsFileRecorder(synth, work, { events += "stop-live" })
        recorder.recordPage(
            TtsFileRecorder.RecordPage(
                bookId = "book-1", pageIndex = 0,
                sentences = sentences(0 to "Hello."), cursorGlobalOrder = 0
            ),
            FakeDestination(store)
        )
        assertEquals(listOf("stop-live", "synthesize"), events)
    }
}
