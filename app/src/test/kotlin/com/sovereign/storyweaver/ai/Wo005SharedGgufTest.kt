package com.sovereign.storyweaver.ai

import com.sovereign.storyweaver.domain.DeliveryStyle
import com.sovereign.storyweaver.domain.DirectedSentence
import com.sovereign.storyweaver.domain.VoiceEvent
import com.sovereign.storyweaver.audio.Pcm16
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** WO-005 gates: header parse, index merge, Documents adoption, fit math, loader gate, narration direction/degradation. */
class Wo005SharedGgufTest {

    // ---------- GGUF header parser ----------

    private fun ggufBytes(
        name: String = "Qwen3.5-0.8B",
        arch: String = "qwen3",
        fileType: Int = 15,
        tensorDims: List<LongArray> = listOf(longArrayOf(1000, 2000)),
        version: Long = 3
    ): ByteArray {
        val out = ByteArrayOutputStream()
        fun u32(v: Long) {
            repeat(4) { out.write(((v shr (8 * it)) and 0xFF).toInt()) }
        }
        fun u64(v: Long) {
            repeat(8) { out.write(((v shr (8 * it)) and 0xFF).toInt()) }
        }
        fun str(s: String) {
            val b = s.toByteArray(Charsets.UTF_8)
            u64(b.size.toLong())
            out.write(b)
        }
        out.write("GGUF".toByteArray(Charsets.US_ASCII))
        u32(version)
        u64(tensorDims.size.toLong())
        u64(3)
        str("general.name"); u32(8); str(name)
        str("general.architecture"); u32(8); str(arch)
        str("general.file_type"); u32(4); u32(fileType.toLong())
        tensorDims.forEachIndexed { idx, dims ->
            str("tensor$idx"); u32(dims.size.toLong())
            dims.forEach { u64(it) }
            u32(0); u64(0)
        }
        return out.toByteArray()
    }

    @Test
    fun headerParsesNameArchQuantAndParams() {
        val header = GgufHeaderParser.parse(ByteArrayInputStream(ggufBytes()))
        assertEquals("Qwen3.5-0.8B", header.name)
        assertEquals("qwen3", header.arch)
        assertEquals("Q4_K", header.quant)
        assertEquals(0.002, header.paramsB, 1e-9)
        assertEquals(1L, header.tensorCount)
    }

    @Test
    fun headerFileTypeNeverReturnsQ4KM() {
        // The header carries only the coarse family (spec §5).
        assertEquals("Q4_K", GgufHeaderParser.fileTypeName(15))
        assertEquals("unknown", GgufHeaderParser.fileTypeName(999))
    }

    @Test(expected = IllegalArgumentException::class)
    fun headerRejectsBadMagic() {
        GgufHeaderParser.parse(ByteArrayInputStream("NOPE".toByteArray(Charsets.US_ASCII)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun headerRejectsVersion4() {
        GgufHeaderParser.parse(ByteArrayInputStream(ggufBytes(version = 4)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun headerRejectsTruncatedInput() {
        val bytes = ggufBytes()
        GgufHeaderParser.parse(ByteArrayInputStream(bytes.copyOf(bytes.size / 2)))
    }

    // ---------- models.json (ModelsJson + SharedGgufIndex) ----------

    @Test
    fun indexRoundTripPreservesEntries() {
        val index = SharedModelsIndex(
            version = 1, updatedAt = "2026-12-06T12:00:00Z", updatedBy = "com.sovereign.storyweaver",
            models = listOf(
                SharedModelEntry(
                    file = "lfm3-1.7b-q4_k_m.gguf", name = "LFM3-1.7B",
                    sourceUrl = "https://example.invalid/model.gguf",
                    sha256 = "a".repeat(64), paramsB = 1.7, quant = "Q4_K_M",
                    bytes = 1099627808, addedBy = "com.sovereign.storyweaver",
                    addedAt = "2026-12-06T12:00:00Z", verifiedAt = "2026-12-06T12:00:00Z"
                )
            )
        )
        val parsed = SharedGgufIndex.parse(SharedGgufIndex.encode(index))
        assertEquals(index, parsed)
    }

    @Test
    fun indexIgnoresUnknownFieldsAndMalformedJsonBecomesEmpty() {
        val withUnknown = """{"version":1,"future_field":{"nested":true},"models":[
            {"file":"m.gguf","sha256":"${"b".repeat(64)}","surprise":"yes"}]}"""
        val parsed = SharedGgufIndex.parse(withUnknown)
        assertEquals(1, parsed.models.size)
        assertEquals("m.gguf", parsed.models[0].file)
        assertEquals(SharedModelsIndex(), SharedGgufIndex.parse("{not json"))
        assertEquals(SharedModelsIndex(), SharedGgufIndex.parse(""))
    }

    @Test
    fun indexMergeKeysByShaAndDropsHashlessEntries() {
        val hashA = "a".repeat(64)
        val hashB = "b".repeat(64)
        val base = SharedModelsIndex(
            models = listOf(
                SharedModelEntry(file = "old.gguf", sha256 = hashA, name = "Old"),
                SharedModelEntry(file = "nohash.gguf", sha256 = "", name = "NoHash")
            )
        )
        val incoming = SharedModelsIndex(
            updatedAt = "2026-12-06T13:00:00Z",
            models = listOf(
                SharedModelEntry(file = "new.gguf", sha256 = hashA, name = "New"),
                SharedModelEntry(file = "b.gguf", sha256 = hashB, name = "B")
            )
        )
        val merged = SharedGgufIndex.mergeOnRead(base, incoming)
        assertEquals(2, merged.models.size)
        assertEquals("New", merged.models[0].name) // incoming wins in place
        assertEquals("B", merged.models[1].name)
        assertEquals("2026-12-06T13:00:00Z", merged.updatedAt)
        assertTrue(SharedGgufIndex.isValidSha256(hashA))
        assertFalse(SharedGgufIndex.isValidSha256("xyz"))
        assertFalse(SharedGgufIndex.isValidSha256("a".repeat(63)))
    }

    @Test
    fun verifiedEntriesDropPathTraversalAndHashless() {
        val index = SharedModelsIndex(
            models = listOf(
                SharedModelEntry(file = "../evil.gguf", sha256 = "a".repeat(64)),
                SharedModelEntry(file = "sub/x.gguf", sha256 = "b".repeat(64)),
                SharedModelEntry(file = "ok.gguf", sha256 = "c".repeat(64)),
                SharedModelEntry(file = "nohash.gguf", sha256 = "")
            )
        )
        with(SharedGgufIndex) {
            val verified = index.verifiedEntries()
            assertEquals(listOf("ok.gguf"), verified.map { it.file })
        }
    }

    // ---------- Store logic: filenames, Documents adoption, scan ----------

    private class FakeNode(
        override val name: String?,
        override val isDirectory: Boolean = false,
        override val length: Long = 0L,
        val bytes: ByteArray? = null,
        val children: List<FakeNode> = emptyList()
    ) : SharedGgufNode {
        override fun findChild(name: String): SharedGgufNode? =
            children.firstOrNull { it.name == name }
        override fun createDirectory(name: String): SharedGgufNode? = null
        override fun listChildren(): List<SharedGgufNode> = children
    }

    @Test
    fun ggufFilenameRules() {
        assertTrue(SharedGgufStoreLogic.isGgufFilename("model.gguf"))
        assertTrue(SharedGgufStoreLogic.isGgufFilename("MODEL.GGUF"))
        assertFalse(SharedGgufStoreLogic.isGgufFilename(".gguf"))
        assertFalse(SharedGgufStoreLogic.isGgufFilename("model.gguf.bak"))
        assertFalse(SharedGgufStoreLogic.isGgufFilename("sub/model.gguf"))
        assertFalse(SharedGgufStoreLogic.isGgufFilename(null))
    }

    @Test
    fun documentsAdoptionAcceptsOnlyExactFolderName() {
        val folder = FakeNode(name = ".Sovereign_GGUFs", isDirectory = true)
        val validInDocuments = SharedGgufStoreLogic.validatePickedFolder(folder, "primary:Documents/.Sovereign_GGUFs")
        assertEquals(PickedFolderValidation.Valid(inDocuments = true), validInDocuments)

        // Same folder name outside Documents is adopted but flagged: other
        // Sovereign apps look in Documents and will not see these models.
        val validElsewhere = SharedGgufStoreLogic.validatePickedFolder(folder, "primary:.Sovereign_GGUFs")
        assertEquals(PickedFolderValidation.Valid(inDocuments = false), validElsewhere)

        val wrongName = SharedGgufStoreLogic.validatePickedFolder(FakeNode(name = "Models", isDirectory = true), null)
        assertTrue(wrongName is PickedFolderValidation.Rejected)
        assertTrue((wrongName as PickedFolderValidation.Rejected).reason.contains("Models"))

        val fileNode = SharedGgufStoreLogic.validatePickedFolder(FakeNode(name = ".Sovereign_GGUFs", isDirectory = false), null)
        assertTrue(fileNode is PickedFolderValidation.Rejected)

        assertTrue(SharedGgufStoreLogic.isDocumentsTreeDocumentId("primary:Documents/.Sovereign_GGUFs"))
        assertFalse(SharedGgufStoreLogic.isDocumentsTreeDocumentId("primary:.Sovereign_GGUFs"))
        assertFalse(SharedGgufStoreLogic.isDocumentsTreeDocumentId(null))
    }

    @Test
    fun grantLostMeansStoredButNotPersisted() {
        assertTrue(SharedGgufStoreLogic.isGrantLost("content://x", listOf("content://y")))
        assertFalse(SharedGgufStoreLogic.isGrantLost("content://x", listOf("content://x")))
        assertFalse(SharedGgufStoreLogic.isGrantLost(null, emptyList()))
        assertTrue(SharedGgufStoreLogic.hasGrant("content://x", listOf("content://x")))
    }

    @Test
    fun scanListsVerifiedAndUnrecognized() {
        val hash = "d".repeat(64)
        val goodNode = FakeNode(name = "good.gguf", length = 1234, bytes = ggufBytes())
        val badNode = FakeNode(name = "bad.gguf", length = 99, bytes = "not a gguf".toByteArray(Charsets.UTF_8))
        val junkNode = FakeNode(name = "notes.txt", length = 10, bytes = "hi".toByteArray(Charsets.UTF_8))
        val index = SharedModelsIndex(
            models = listOf(
                SharedModelEntry(file = "good.gguf", name = "Good", sha256 = hash, verifiedAt = "2026-12-06T12:00:00Z")
            )
        )
        val scanned = SharedGgufStoreLogic.scan(
            children = listOf(goodNode, badNode, junkNode),
            index = index,
            openStream = { node -> (node as FakeNode).bytes?.let { ByteArrayInputStream(it) } },
            hashFile = { null }
        )
        assertEquals(2, scanned.size) // the .txt is not a model file
        val good = scanned.first { it.file == "good.gguf" }
        assertTrue(good.recognized)
        assertTrue(good.verified)
        assertEquals(hash, good.sha256)
        assertEquals(SharedModelSource.BOTH, good.source)
        val bad = scanned.first { it.file == "bad.gguf" }
        assertFalse(bad.recognized)
        assertFalse(bad.verified)
    }

    // ---------- Grant store ----------

    @Test
    fun grantStoreRoundTripAndRejectsGarbage() {
        val dir = Files.createTempDirectory("wo005-grant").toFile()
        try {
            assertNull(SharedGgufGrantStore.load(dir))
            SharedGgufGrantStore.save(dir, "content://com.example/tree/primary%3A.Sovereign_GGUFs")
            assertEquals(
                "content://com.example/tree/primary%3A.Sovereign_GGUFs",
                SharedGgufGrantStore.load(dir)
            )
            assertNull(SharedGgufGrantStore.decode("https://example.invalid/x"))
            assertNull(SharedGgufGrantStore.decode(""))
            assertNull(SharedGgufGrantStore.decode("garbage\ncontent://x"))
            SharedGgufGrantStore.clear(dir)
            assertNull(SharedGgufGrantStore.load(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    // ---------- Loader gate + orchestration ----------

    private fun modelInfo(
        file: String,
        verified: Boolean = false,
        recognized: Boolean = true,
        sha256: String = ""
    ) = SharedModelInfo(
        file = file, name = file, arch = "qwen3", quant = "Q4_K_M", paramsB = 0.8,
        paramsSource = "header", bytes = 1000, sha256 = sha256,
        verified = verified, source = SharedModelSource.HEADER, recognized = recognized
    )

    private class FakeRuntime : LlamaRuntimeBridge {
        var availableFlag = true
        var loadedFlag = false
        var lastLoadPath: String? = null
        var loads = 0
        var unloads = 0
        var completeText: String? = null
        var completeFails = false
        override val available get() = availableFlag
        override val loaded get() = loadedFlag
        override suspend fun load(modelPath: String, contextTokens: Int) {
            loads++
            lastLoadPath = modelPath
            loadedFlag = true
        }
        override suspend fun complete(prompt: String, maxOutputTokens: Int): LlamaReply {
            if (completeFails) throw IllegalStateException("native boom")
            return LlamaReply(completeText ?: "", 0, false)
        }
        override suspend fun unload() {
            unloads++
            loadedFlag = false
        }
    }

    private class FakeFd(override val fdPath: String = "/proc/self/fd/7") : SharedModelFd {
        var closed = false
        override fun close() {
            closed = true
        }
    }

    private fun makeLoader(
        runtime: FakeRuntime,
        hashByUri: (String) -> String? = { "e".repeat(64) },
        index: SharedModelsIndex = SharedModelsIndex(),
        catalog: List<SharedCatalogEntry> = SharedModelCatalog.entries
    ): Pair<SharedGgufLoader, FakeFd> {
        val fd = FakeFd()
        val loader = SharedGgufLoader(
            resolveUri = { info -> "content://fake/${info.file}" },
            openFd = { fd },
            hashUri = hashByUri,
            readIndex = { index },
            markVerified = { _, _ -> },
            catalog = catalog,
            runtime = runtime
        )
        return loader to fd
    }

    @Test
    fun loaderGateVerifiedLoadsWithoutRehash() {
        val hash = "f".repeat(64)
        val info = modelInfo("m.gguf", verified = true, sha256 = hash)
        var hashCalls = 0
        val gate = SharedGgufLoaderLogic.decide(info, hash, { hashCalls++; null }, { _, _ -> false })
        assertEquals(SharedLoadGate.Allow(hash, needsIndexUpdate = false), gate)
        assertEquals(0, hashCalls)
    }

    @Test
    fun loaderGateRefusesMismatchUnrecognizedAndUnconfirmed() {
        val expected = "a".repeat(64)
        val actual = "b".repeat(64)
        val mismatch = SharedGgufLoaderLogic.decide(
            modelInfo("m.gguf"), expected, { actual }, { _, _ -> false }
        )
        assertTrue(mismatch is SharedLoadGate.Refuse)
        assertEquals(SharedLoadRefusal.HASH_MISMATCH, (mismatch as SharedLoadGate.Refuse).reason)
        assertTrue(mismatch.message.contains("model failed verification: m.gguf"))

        val unrecognized = SharedGgufLoaderLogic.decide(
            modelInfo("x.gguf", recognized = false), null, { actual }, { _, _ -> true }
        )
        assertEquals(SharedLoadRefusal.UNRECOGNIZED, (unrecognized as SharedLoadGate.Refuse).reason)

        val unconfirmed = SharedGgufLoaderLogic.decide(
            modelInfo("u.gguf"), null, { actual }, { _, _ -> false }
        )
        assertEquals(SharedLoadRefusal.UNKNOWN_HASH_NOT_CONFIRMED, (unconfirmed as SharedLoadGate.Refuse).reason)

        val confirmed = SharedGgufLoaderLogic.decide(
            modelInfo("u.gguf"), null, { actual }, { _, _ -> true }
        )
        assertEquals(SharedLoadGate.Allow(actual, needsIndexUpdate = true), confirmed)
    }

    @Test
    fun loaderLoadsViaFdAndClosesOnUnload() = runBlocking {
        val runtime = FakeRuntime()
        val (loader, fd) = makeLoader(runtime)
        val info = modelInfo("m.gguf", verified = true, sha256 = "e".repeat(64))
        val loaded = loader.loadSharedModel(info, 1024) { _, _ -> false }
        assertEquals("/proc/self/fd/7", loaded.fdPath)
        assertEquals("/proc/self/fd/7", runtime.lastLoadPath)
        assertTrue(loader.loaded)
        loader.unload()
        assertFalse(loader.loaded)
        assertTrue(fd.closed)
        assertEquals(1, runtime.unloads)
    }

    @Test
    fun loaderRefusalNeverReachesNative() = runBlocking {
        val runtime = FakeRuntime()
        val (loader, fd) = makeLoader(runtime, hashByUri = { "b".repeat(64) })
        // Catalog knows m.gguf under a different hash (LFM3 entry file name
        // reused here via a test catalog), so the gate must refuse.
        val catalog = listOf(
            SharedCatalogEntry("M", "m.gguf", 0.8, "Q4_K_M", 1000, "https://example.invalid/m.gguf", "a".repeat(64))
        )
        val (loader2, _) = makeLoader(runtime, hashByUri = { "b".repeat(64) }, catalog = catalog)
        val result = runCatching { loader2.loadSharedModel(modelInfo("m.gguf"), 1024) { _, _ -> false } }
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("model failed verification: m.gguf"))
        assertEquals(0, runtime.loads)
        assertFalse(fd.closed)
        assertFalse(loader.loaded)
    }

    @Test
    fun loaderWithVerifiedEntryRecordsVerifiedAt() {
        val hash = "a".repeat(64)
        val updated = SharedGgufLoaderLogic.withVerifiedEntry(
            SharedModelsIndex(), modelInfo("m.gguf"), hash, "2026-12-06T12:00:00Z", "com.sovereign.storyweaver"
        )
        assertEquals(1, updated.models.size)
        assertEquals(hash, updated.models[0].sha256)
        assertEquals("2026-12-06T12:00:00Z", updated.models[0].verifiedAt)
    }

    @Test
    fun sha256StreamMatchesKnownVector() {
        val actual = SharedGgufLoader.sha256OfStream(ByteArrayInputStream("abc".toByteArray(Charsets.UTF_8)))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", actual)
    }

    // ---------- Fit math + suggester ----------

    private val motoG = StoryWeaverHardware(
        totalRamBytes = 4L * 1024 * 1024 * 1024,
        freeDataBytes = 8L * 1024 * 1024 * 1024,
        abis = listOf("arm64-v8a")
    )

    @Test
    fun suggesterOnMotoGPicksSmallestFittingCatalogModel() {
        val suggestion = SharedModelSuggester.suggest(motoG, emptyList())
        assertTrue(suggestion.fits)
        // WO-010 (D-01): the unpinned Qwen3.5-0.8B entry was replaced by the
        // verified Qwen2.5-1.5B-Instruct pin (still the smallest catalog model).
        assertEquals("Qwen2.5-1.5B-Instruct", suggestion.catalog?.name)
        assertNull(suggestion.info)
    }

    @Test
    fun suggesterPrefersVerifiedPresentModel() {
        val present = listOf(
            modelInfo("lfm3-1.7b-q4_k_m.gguf", verified = true, sha256 = "c".repeat(64))
                .copy(name = "LFM3-1.7B", paramsB = 1.7)
        )
        val suggestion = SharedModelSuggester.suggest(motoG, present)
        assertTrue(suggestion.fits)
        assertEquals("LFM3-1.7B", suggestion.info?.name)
        assertNull(suggestion.catalog)
    }

    @Test
    fun suggesterNeverSuggests3BOnMotoG() {
        val catalog3b = SharedModelCatalog.entries + SharedCatalogEntry(
            "Qwen2.5-3B", "qwen2.5-3b-q4_k_m.gguf", 3.0, "Q4_K_M", 1_900_000_000,
            "https://example.invalid/3b.gguf", "d".repeat(64)
        )
        val suggestion = SharedModelSuggester.suggest(motoG, emptyList(), catalog3b)
        assertTrue(suggestion.fits)
        assertTrue((suggestion.catalog?.paramsB ?: 99.0) < 3.0)
    }

    @Test
    fun suggesterRefusesWhenNothingFits() {
        val tiny = StoryWeaverHardware(
            totalRamBytes = 1L * 1024 * 1024 * 1024,
            freeDataBytes = 8L * 1024 * 1024 * 1024,
            abis = listOf("arm64-v8a")
        )
        val suggestion = SharedModelSuggester.suggest(tiny, emptyList())
        assertFalse(suggestion.fits)
        assertTrue(suggestion.reason.isNotBlank())
    }

    @Test
    fun hardwareTierAdvisorGates() {
        assertEquals(StoryWeaverModelTier.LITE_1B_Q4, HardwareTierAdvisor.advise(motoG).tier)
        val x86 = motoG.copy(abis = listOf("x86_64"))
        assertNull(HardwareTierAdvisor.advise(x86).tier)
        val lowRam = motoG.copy(totalRamBytes = 1L * 1024 * 1024 * 1024)
        assertNull(HardwareTierAdvisor.advise(lowRam).tier)
        assertTrue(HardwareTierAdvisor.hasHeadroom(4_000_000_000L, 1_000_000_000L))
        assertFalse(HardwareTierAdvisor.hasHeadroom(1_500_000_000L, 1_000_000_000L))
    }

    @Test
    fun fitMathMatchesSpecRuleOfThumb() {
        // 0.8B Q4_K_M ≈ 0.8 × 0.58 GiB + 256 MiB.
        val estimated = SharedModelSuggester.estimatedRamBytes(0.8)
        val expected = (0.8 * 622_770_258L + 256L * 1024 * 1024).toLong()
        assertEquals(expected, estimated)
    }

    // ---------- Downloader logic ----------

    @Test
    fun downloaderHashReject() {
        assertEquals("model.gguf.tmp", SharedGgufDownloaderLogic.tempFileName("model.gguf"))
        assertTrue(SharedGgufDownloaderLogic.isTempFile("model.gguf.tmp"))
        assertFalse(SharedGgufDownloaderLogic.isTempFile("model.gguf"))
        val expected = "a".repeat(64)
        assertTrue(
            SharedGgufDownloaderLogic.verify(expected, expected) is DownloadVerification.Verified
        )
        val mismatch = SharedGgufDownloaderLogic.verify("b".repeat(64), expected)
        assertTrue(mismatch is DownloadVerification.Mismatch)
        assertTrue(SharedGgufDownloaderLogic.verify(null, expected) is DownloadVerification.Unavailable)
        assertTrue(SharedGgufDownloaderLogic.verify("not-a-hash", expected) is DownloadVerification.Unavailable)
    }

    // ---------- WAV parsing + RMS ----------

    private fun wavBytes(
        sampleRate: Int = 8000,
        channels: Int = 1,
        bits: Int = 16,
        samples: ByteArray = byteArrayOf(0, 0),
        extraChunk: Boolean = false
    ): ByteArray {
        val out = ByteArrayOutputStream()
        fun u16(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
        }
        fun u32(v: Long) {
            repeat(4) { out.write(((v shr (8 * it)) and 0xFF).toInt()) }
        }
        fun tag(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
        val fmtSize = 16
        val extraSize = if (extraChunk) 12 else 0
        val riffSize = 4 + (8 + fmtSize) + extraSize + (8 + samples.size)
        tag("RIFF"); u32(riffSize.toLong()); tag("WAVE")
        tag("fmt "); u32(fmtSize.toLong())
        u16(1); u16(channels); u32(sampleRate.toLong())
        u32((sampleRate * channels * bits / 8).toLong()); u16(channels * bits / 8); u16(bits)
        if (extraChunk) {
            tag("JUNK"); u32(4); out.write(byteArrayOf(1, 2, 3, 4))
        }
        tag("data"); u32(samples.size.toLong()); out.write(samples)
        return out.toByteArray()
    }

    @Test
    fun wavParseReadsRateChannelsAndPcm() {
        val samples = byteArrayOf(0x00, 0x40, 0x00, 0xC0.toByte()) // 16384, -16384
        val audio = WavPcm.parse(wavBytes(samples = samples))
        assertEquals(8000, audio.sampleRateHz)
        assertEquals(1, audio.channels)
        assertEquals(4, audio.pcm.size)
        assertEquals(0.5f, Pcm16.computeRms(audio.pcm), 0.001f)
    }

    @Test
    fun wavParseSkipsExtraChunksAndConverts8Bit() {
        val audio = WavPcm.parse(wavBytes(bits = 8, samples = byteArrayOf(128.toByte(), 255.toByte()), extraChunk = true))
        assertEquals(8000, audio.sampleRateHz)
        assertEquals(4, audio.pcm.size) // 2 samples expanded to 16-bit
        assertEquals(0.toByte(), audio.pcm[0])
        assertEquals(0.toByte(), audio.pcm[1])
    }

    @Test(expected = IllegalArgumentException::class)
    fun wavParseRejectsNonWav() {
        WavPcm.parse("hello world!".toByteArray(Charsets.UTF_8))
    }

    @Test
    fun rmsIsZeroForSilenceAndNearOneForFullScale() {
        assertEquals(0f, Pcm16.computeRms(ByteArray(8)), 0f)
        val fullScale = ByteArray(8) { if (it % 2 == 0) 0xFF.toByte() else 0x7F.toByte() }
        assertTrue(Pcm16.computeRms(fullScale) > 0.99f)
        assertEquals(0f, Pcm16.computeRms(ByteArray(0)), 0f)
    }

    // ---------- Narration direction + degradation ----------

    private class FakeSpeaker(
        var availableFlag: Boolean = true,
        var fail: Boolean = false
    ) : TtsSpeaker {
        val seen = mutableListOf<Triple<String, Float, Float>>()
        override val available get() = availableFlag
        override suspend fun synthesize(text: String, rate: Float, pitch: Float): PcmAudio {
            if (fail) throw IllegalStateException("no tts")
            seen += Triple(text, rate, pitch)
            return PcmAudio(byteArrayOf(0, 0, 0, 1), 22050, 1)
        }
        override fun shutdown() = Unit
    }

    private fun cue(text: String, style: DeliveryStyle = DeliveryStyle.CALM) =
        DirectedSentence(
            sentenceId = "ch00:000:001", speakerKey = "narrator",
            voiceProfileId = "narrator_warm_baritone", text = text, style = style,
            paceMultiplier = 1.0f, pauseBeforeMs = 0, pauseAfterMs = 0
        )

    @Test
    fun directionPromptContainsOnlyTheCurrentSentence() {
        val prompt = NarrationDirection.buildDirectionPrompt(cue("The ember burned low."))
        assertTrue(prompt.contains("The ember burned low."))
        assertFalse(prompt.contains("Clementine"))
        assertFalse(prompt.contains("chapter"))
    }

    @Test
    fun directionParseSplitsOnPauseMarkersAndClamps() {
        val segments = NarrationDirection.parseDirectedText("Hello there. [pause 300] Listen well. [pause 9999] Go.")
        assertEquals(3, segments.size)
        assertEquals("Hello there.", segments[0].text)
        assertEquals(0, segments[0].pauseBeforeMs)
        assertEquals(300, segments[1].pauseBeforeMs)
        assertEquals(600, segments[2].pauseBeforeMs) // clamped to MAX_PAUSE_MS
        val withDefault = NarrationDirection.parseDirectedText("One sentence.", defaultPauseBeforeMs = 120)
        assertEquals(120, withDefault[0].pauseBeforeMs)
        assertTrue(NarrationDirection.parseDirectedText("").isEmpty())
        assertTrue(NarrationDirection.parseDirectedText("[pause 200]").isEmpty())
    }

    @Test
    fun directionTtsParamsMapStyles() {
        val whisper = NarrationDirection.ttsParams(DeliveryStyle.WHISPER, 1.0f)
        assertEquals(0.90f, whisper.rate, 0.001f)
        assertEquals(0.80f, whisper.pitch, 0.001f)
        val urgentFast = NarrationDirection.ttsParams(DeliveryStyle.URGENT, 2.0f)
        assertEquals(2.0f, urgentFast.rate, 0.001f) // clamped, not 2.4
        assertFalse(NarrationDirection.isPlausibleDirection("short.", ""))
        assertFalse(NarrationDirection.isPlausibleDirection("short.", "x".repeat(100)))
        assertTrue(NarrationDirection.isPlausibleDirection("The ember burned low.", "The ember burned low."))
    }

    @Test
    fun narrationUsesLlmDirectionWhenModelLoaded() = runBlocking {
        val runtime = FakeRuntime().apply {
            availableFlag = true
            loadedFlag = true
            completeText = "The ember burned low. [pause 150] Listen."
        }
        val speaker = FakeSpeaker()
        val engine = LocalNarrationEngine(runtime, speaker)
        val events = engine.synthesizeStream(cue("The ember burned low.")).toList()
        assertEquals("local-gguf", engine.providerId)
        assertEquals(2, speaker.seen.size)
        assertEquals("The ember burned low.", speaker.seen[0].first)
        assertEquals("Listen.", speaker.seen[1].first)
        assertEquals(2, events.filterIsInstance<VoiceEvent.PcmChunk>().size)
        assertEquals(22050, events.filterIsInstance<VoiceEvent.PcmChunk>()[0].sampleRateHz)
        assertEquals(1, events.filterIsInstance<VoiceEvent.SentenceDone>().size)
    }

    @Test
    fun narrationDegradesToTtsOnlyWithoutModel() = runBlocking {
        val runtime = FakeRuntime().apply { loadedFlag = false }
        val speaker = FakeSpeaker()
        val engine = LocalNarrationEngine(runtime, speaker)
        val events = engine.synthesizeStream(cue("Plain sentence.")).toList()
        assertEquals(listOf("Plain sentence."), speaker.seen.map { it.first })
        assertEquals(1, events.filterIsInstance<VoiceEvent.PcmChunk>().size)
        assertEquals(1, events.filterIsInstance<VoiceEvent.SentenceDone>().size)
    }

    @Test
    fun narrationDegradesWhenDirectionFails() = runBlocking {
        val runtime = FakeRuntime().apply {
            loadedFlag = true
            completeFails = true
        }
        val speaker = FakeSpeaker()
        val engine = LocalNarrationEngine(runtime, speaker)
        val events = engine.synthesizeStream(cue("Fallback sentence.")).toList()
        // The LLM threw; the sentence is still spoken via TTS.
        assertEquals(listOf("Fallback sentence."), speaker.seen.map { it.first })
        assertEquals(1, events.filterIsInstance<VoiceEvent.SentenceDone>().size)
    }

    @Test
    fun narrationDegradesWhenDirectionIsImplausible() = runBlocking {
        val runtime = FakeRuntime().apply {
            loadedFlag = true
            completeText = "x".repeat(500) // runaway completion
        }
        val speaker = FakeSpeaker()
        val engine = LocalNarrationEngine(runtime, speaker)
        engine.synthesizeStream(cue("Short.")).toList()
        assertEquals(listOf("Short."), speaker.seen.map { it.first })
    }

    @Test
    fun narrationErrorsWhenTtsUnavailable() = runBlocking {
        val runtime = FakeRuntime()
        val speaker = FakeSpeaker(availableFlag = false)
        val engine = LocalNarrationEngine(runtime, speaker)
        val events = engine.synthesizeStream(cue("Silent.")).toList()
        assertTrue(speaker.seen.isEmpty())
        val error = events.filterIsInstance<VoiceEvent.Error>().single()
        assertEquals("tts-unavailable", error.code)
        assertFalse(error.retryable)
        assertTrue(events.filterIsInstance<VoiceEvent.PcmChunk>().isEmpty())
    }

    @Test
    fun narrationErrorsWhenTtsFailsMidSentence() = runBlocking {
        val runtime = FakeRuntime()
        val speaker = FakeSpeaker(fail = true)
        val engine = LocalNarrationEngine(runtime, speaker)
        val events = engine.synthesizeStream(cue("Broken.")).toList()
        val error = events.filterIsInstance<VoiceEvent.Error>().single()
        assertEquals("local-narration-failed", error.code)
        assertTrue(error.retryable)
        assertTrue(events.filterIsInstance<VoiceEvent.PcmChunk>().isEmpty())
        assertTrue(events.filterIsInstance<VoiceEvent.SentenceDone>().isEmpty())
    }

    // ---------- Migration no-op ----------

    @Test
    fun migrationIsARecordedNoOp() {
        assertFalse(SharedGgufMigration.hasLegacyModels())
        assertTrue(SharedGgufMigration.pendingPlan().candidates.isEmpty())
        assertTrue(SharedGgufMigration.NOT_APPLICABLE_REASON.contains("no legacy"))
    }
}
