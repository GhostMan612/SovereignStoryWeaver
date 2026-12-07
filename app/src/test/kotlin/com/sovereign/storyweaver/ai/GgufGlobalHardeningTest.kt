package com.sovereign.storyweaver.ai

import java.io.File
import java.nio.file.Files
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Hardened status quo (global shared GGUF path, adopted 7 Dec 2026):
 * D9 convergence hint, D10 rename-resilient resolution, D11 grant recovery
 * (pure parts — the Android shell paths are device-tested, T2), D12 index
 * hardening + rescan-rebuild, D13 deletion-guard leases.
 */
class GgufGlobalHardeningTest {

    private val now = Instant.parse("2026-12-07T12:00:00Z")
    private fun at(daysAgo: Long): Instant = now.minusSeconds(daysAgo * 86_400L)
    private fun atIso(daysAgo: Long): String = at(daysAgo).toString()

    // ---------- D9: convergence hint ----------

    @Test
    fun canonicalFolderUriStringPointsAtDocumentsFolder() {
        assertEquals(
            "content://com.android.externalstorage.documents/document/primary%3ADocuments%2F.Sovereign_GGUFs",
            SharedGgufStoreLogic.canonicalFolderUriString()
        )
        assertEquals(
            "primary:Documents/.Sovereign_GGUFs",
            SHARED_GGUF_CANONICAL_DOCUMENT_ID
        )
        assertTrue(SharedGgufStoreLogic.isDocumentsTreeDocumentId(SHARED_GGUF_CANONICAL_DOCUMENT_ID))
    }

    // ---------- D10: rename-resilient resolution (pure parts) ----------

    @Test
    fun treeDocumentIdFromUriDecodesTreeUris() {
        assertEquals(
            "primary:Documents/.Sovereign_GGUFs",
            SharedGgufStoreLogic.treeDocumentIdFromUri(
                "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2F.Sovereign_GGUFs"
            )
        )
        assertEquals(
            "primary:Documents",
            SharedGgufStoreLogic.treeDocumentIdFromUri(
                "content://com.android.externalstorage.documents/tree/primary%3ADocuments"
            )
        )
        // Not a tree URI: no document ID to recover.
        assertNull(
            SharedGgufStoreLogic.treeDocumentIdFromUri(
                "content://com.android.externalstorage.documents/document/primary%3ADocuments%2F.Sovereign_GGUFs"
            )
        )
        assertNull(SharedGgufStoreLogic.treeDocumentIdFromUri(null))
        assertNull(SharedGgufStoreLogic.treeDocumentIdFromUri("garbage"))
    }

    @Test
    fun percentDecodeHandlesEscapesAndLeavesMalformedAsIs() {
        assertEquals("primary:Documents/.Sovereign_GGUFs", SharedGgufStoreLogic.percentDecode("primary%3ADocuments%2F.Sovereign_GGUFs"))
        assertEquals("plain", SharedGgufStoreLogic.percentDecode("plain"))
        assertEquals("100% sure", SharedGgufStoreLogic.percentDecode("100% sure"))
        assertEquals("%zz", SharedGgufStoreLogic.percentDecode("%zz"))
    }

    @Test
    fun ancestorDocumentIdRules() {
        val canonical = SHARED_GGUF_CANONICAL_DOCUMENT_ID
        assertTrue(SharedGgufStoreLogic.isAncestorDocumentId("primary:Documents", canonical))
        assertTrue(SharedGgufStoreLogic.isAncestorDocumentId("primary:", canonical))
        assertFalse(SharedGgufStoreLogic.isAncestorDocumentId(canonical, canonical))
        assertFalse(SharedGgufStoreLogic.isAncestorDocumentId("primary:Download", canonical))
        assertFalse(SharedGgufStoreLogic.isAncestorDocumentId("primary:Documents2", canonical))
        assertFalse(SharedGgufStoreLogic.isAncestorDocumentId(null, canonical))
    }

    @Test
    fun grantRecordRoundTripAndLegacyOneLineFile() {
        val dir = Files.createTempDirectory("gguf-grant-record").toFile()
        try {
            val record = SharedGgufGrantStore.GrantRecord(
                "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2F.Sovereign_GGUFs",
                "primary:Documents/.Sovereign_GGUFs"
            )
            SharedGgufGrantStore.saveRecord(dir, record)
            assertEquals(record, SharedGgufGrantStore.loadRecord(dir))
            assertEquals(record.treeUri, SharedGgufGrantStore.load(dir))

            // One-line file written before D10: loads with a null document ID.
            File(dir, SharedGgufGrantStore.FILE_NAME).writeText(
                "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2F.Sovereign_GGUFs",
                Charsets.UTF_8
            )
            val legacy = SharedGgufGrantStore.loadRecord(dir)
            assertEquals(record.treeUri, legacy?.treeUri)
            assertNull(legacy?.folderDocumentId)

            // Garbage second line is ignored, not fatal.
            assertEquals(
                SharedGgufGrantStore.GrantRecord(record.treeUri, null),
                SharedGgufGrantStore.decodeRecord(record.treeUri + "\nnot a document id")
            )
            assertNull(SharedGgufGrantStore.decodeRecord("https://example.invalid/x"))
            assertNull(SharedGgufGrantStore.decodeRecord(""))
            assertTrue(SharedGgufGrantStore.isDocumentId("primary:Documents/.Sovereign_GGUFs"))
            assertFalse(SharedGgufGrantStore.isDocumentId("no-colon"))
            assertFalse(SharedGgufGrantStore.isDocumentId("has space: x"))
        } finally {
            dir.deleteRecursively()
        }
    }

    // ---------- D12: index hardening + rescan-rebuild ----------

    private fun entry(file: String, sha: String, name: String = file, verifiedAt: String = "") =
        SharedModelEntry(file = file, name = name, sha256 = sha, verifiedAt = verifiedAt)

    private fun info(file: String, sha: String, verified: Boolean = true) =
        SharedModelInfo(
            file = file, name = file, arch = "qwen3", quant = "Q4_K_M", paramsB = 0.8,
            paramsSource = "header", bytes = 1000, sha256 = sha,
            verified = verified, source = SharedModelSource.BOTH, recognized = true
        )

    @Test
    fun rebuildFromScanKeepsMetadataDropsGoneFilesAndLosesStaleVerification() {
        val hashA = "a".repeat(64)
        val hashB = "b".repeat(64)
        val hashChanged = "c".repeat(64)
        val existing = SharedModelsIndex(
            updatedAt = "2026-12-06T12:00:00Z",
            models = listOf(
                entry("kept.gguf", hashA, "Kept", verifiedAt = "2026-12-06T12:00:00Z")
                    .copy(addedBy = "com.huntingdog", addedAt = "2026-12-06T11:00:00Z"),
                entry("gone.gguf", hashB, "Gone", verifiedAt = "2026-12-06T12:00:00Z"),
                entry("changed.gguf", hashB, "Changed", verifiedAt = "2026-12-06T12:00:00Z")
            ),
            leases = listOf(
                SharedModelLease("com.huntingdog", "kept.gguf", atIso(1)),
                SharedModelLease("com.huntingdog", "gone.gguf", atIso(1))
            )
        )
        val rebuilt = SharedGgufIndex.rebuildFromScan(
            existing,
            // Production scan marks a file verified only when its hash matches
            // a trusted index/catalog entry: a hash-changed file is scanned
            // unverified (its bytes match nothing trusted), so it loses
            // verified_at; a new file whose bytes match a trusted entry is
            // scanned verified and keeps verified_at = now.
            listOf(info("kept.gguf", hashA), info("changed.gguf", hashChanged, verified = false), info("new.gguf", hashA)),
            "2026-12-07T12:00:00Z",
            "com.sovereign.storyweaver"
        )
        assertEquals(listOf("kept.gguf", "changed.gguf", "new.gguf"), rebuilt.models.map { it.file })
        val kept = rebuilt.models[0]
        assertEquals("Kept", kept.name) // metadata preserved
        assertEquals("com.huntingdog", kept.addedBy)
        assertEquals("2026-12-06T12:00:00Z", kept.verifiedAt)
        val changed = rebuilt.models[1]
        assertEquals("", changed.verifiedAt) // same name, different bytes: verification lost
        assertEquals(hashChanged, changed.sha256)
        val new = rebuilt.models[2]
        assertEquals("2026-12-07T12:00:00Z", new.verifiedAt) // scanned verified
        assertEquals("2026-12-07T12:00:00Z", rebuilt.updatedAt)
        assertEquals("com.sovereign.storyweaver", rebuilt.updatedBy)
        // Leases survive for surviving files only.
        assertEquals(listOf("kept.gguf"), rebuilt.leases.map { it.file })
    }

    @Test
    fun mergeOnReadUnionsLeasesWithLaterLastOpenWinning() {
        val base = SharedModelsIndex(
            leases = listOf(
                SharedModelLease("com.a", "m.gguf", atIso(5)),
                SharedModelLease("com.b", "m.gguf", atIso(2))
            )
        )
        val incoming = SharedModelsIndex(
            leases = listOf(
                SharedModelLease("com.a", "m.gguf", atIso(1)), // newer: wins
                SharedModelLease("com.c", "m.gguf", atIso(3))
            )
        )
        val merged = SharedGgufIndex.mergeOnRead(base, incoming)
        assertEquals(3, merged.leases.size)
        assertEquals(atIso(1), merged.leases.first { it.packageName == "com.a" }.lastOpen)
        assertEquals(atIso(2), merged.leases.first { it.packageName == "com.b" }.lastOpen)
        assertEquals(atIso(3), merged.leases.first { it.packageName == "com.c" }.lastOpen)
    }

    // ---------- D13: deletion-guard leases ----------

    @Test
    fun leaseRoundTripAndMissingOrCorruptLeasesMeansNoGuard() {
        val index = SharedModelsIndex(
            models = listOf(entry("m.gguf", "a".repeat(64))),
            leases = listOf(SharedModelLease("com.sovereign.storyweaver", "m.gguf", atIso(0)))
        )
        val parsed = SharedGgufIndex.parse(SharedGgufIndex.encode(index))
        assertEquals(index, parsed)

        // No "leases" key at all: empty, models still parse.
        val noLeases = SharedGgufIndex.parse("""{"version":1,"models":[{"file":"m.gguf","sha256":"${"a".repeat(64)}"}]}""")
        assertEquals(emptyList<SharedModelLease>(), noLeases.leases)
        assertEquals(1, noLeases.models.size)

        // "leases" is not an array: no guard, models still parse.
        val corrupt = SharedGgufIndex.parse("""{"version":1,"leases":"nope","models":[{"file":"m.gguf","sha256":"${"a".repeat(64)}"}]}""")
        assertEquals(emptyList<SharedModelLease>(), corrupt.leases)
        assertEquals(1, corrupt.models.size)

        // Malformed lease entries are dropped individually.
        val partial = SharedGgufIndex.parse(
            """{"version":1,"leases":[{"package":"com.a","file":"m.gguf","last_open":"${atIso(0)}"},{"package":"","file":"x.gguf","last_open":"${atIso(0)}"}],"models":[]}"""
        )
        assertEquals(1, partial.leases.size)
        assertEquals("com.a", partial.leases[0].packageName)
    }

    @Test
    fun leaseLivenessBoundaries() {
        val fresh = SharedModelLease("com.a", "m.gguf", atIso(0))
        assertTrue(SharedGgufLeases.isLive(fresh, now))
        assertTrue(SharedGgufLeases.isLive(SharedModelLease("com.a", "m.gguf", atIso(29)), now))
        assertFalse(SharedGgufLeases.isLive(SharedModelLease("com.a", "m.gguf", atIso(30)), now))
        assertFalse(SharedGgufLeases.isLive(SharedModelLease("com.a", "m.gguf", atIso(90)), now))
        // Unparseable timestamp: stale, never blocks forever.
        assertFalse(SharedGgufLeases.isLive(SharedModelLease("com.a", "m.gguf", "not-a-time"), now))
        // Future timestamp (clock skew): live.
        assertTrue(
            SharedGgufLeases.isLive(
                SharedModelLease("com.a", "m.gguf", now.plusSeconds(3600).toString()), now
            )
        )
        assertEquals(30L, SharedGgufLeases.STALE_AFTER_DAYS)
    }

    @Test
    fun refreshLeaseUpsertsOnePerPackageAndFile() {
        val base = SharedModelsIndex(
            leases = listOf(SharedModelLease("com.a", "m.gguf", atIso(10)))
        )
        val refreshed = SharedGgufLeases.refreshLease(base, "com.a", "m.gguf", atIso(0))
        assertEquals(1, refreshed.leases.size)
        assertEquals(atIso(0), refreshed.leases[0].lastOpen)
        val added = SharedGgufLeases.refreshLease(refreshed, "com.b", "m.gguf", atIso(0))
        assertEquals(2, added.leases.size)
        val removed = SharedGgufLeases.removeLeasesFor(added, "m.gguf")
        assertTrue(removed.leases.isEmpty())
    }

    @Test
    fun deletionCheckBlocksOnLiveLease() {
        val index = SharedModelsIndex(
            models = listOf(entry("m.gguf", "a".repeat(64), "M")),
            leases = listOf(
                SharedModelLease("com.huntingdog", "m.gguf", atIso(2)),
                SharedModelLease("com.sovereign.storyweaver", "m.gguf", atIso(40)) // stale
            )
        )
        val decision = SharedGgufLeases.deletionCheck(index, "m.gguf", listOf("m.gguf"), now)
        assertTrue(decision is SharedGgufLeases.DeletionDecision.BlockedByLease)
        assertEquals(
            listOf("com.huntingdog"),
            (decision as SharedGgufLeases.DeletionDecision.BlockedByLease).packages
        )
    }

    @Test
    fun deletionCheckStaleLeaseDoesNotBlockButOnlyCopyStillNeedsConfirmation() {
        val index = SharedModelsIndex(
            models = listOf(entry("m.gguf", "a".repeat(64), "M")),
            leases = listOf(SharedModelLease("com.huntingdog", "m.gguf", atIso(40)))
        )
        val decision = SharedGgufLeases.deletionCheck(index, "m.gguf", listOf("m.gguf"), now)
        assertTrue(decision is SharedGgufLeases.DeletionDecision.NeedsOnlyCopyConfirmation)
    }

    @Test
    fun deletionCheckAllowsWhenAnotherCopyExists() {
        val hash = "a".repeat(64)
        val index = SharedModelsIndex(
            models = listOf(
                entry("m.gguf", hash, "M"),
                entry("m-copy.gguf", hash, "M")
            )
        )
        val decision = SharedGgufLeases.deletionCheck(index, "m.gguf", listOf("m.gguf", "m-copy.gguf"), now)
        assertTrue(decision is SharedGgufLeases.DeletionDecision.Allowed)
    }

    @Test
    fun deletionCheckSameNameCountsAsSameEntryAndUnknownFileNeedsConfirmation() {
        val index = SharedModelsIndex(
            models = listOf(
                entry("m.gguf", "a".repeat(64), "M"),
                entry("m2.gguf", "b".repeat(64), "M") // same name, different bytes
            )
        )
        val sameName = SharedGgufLeases.deletionCheck(index, "m.gguf", listOf("m.gguf", "m2.gguf"), now)
        assertTrue(sameName is SharedGgufLeases.DeletionDecision.Allowed)

        // A file with no index entry at all is its own only copy.
        val unknown = SharedGgufLeases.deletionCheck(index, "stray.gguf", listOf("m.gguf", "stray.gguf"), now)
        assertTrue(unknown is SharedGgufLeases.DeletionDecision.NeedsOnlyCopyConfirmation)
    }

    // ---------- D14: missing-model scan ----------

    private fun catalogEntry(
        name: String,
        file: String,
        paramsB: Double = 0.8,
        approxBytes: Long = 596_000_000,
        expectedSha256: String? = null
    ) = SharedCatalogEntry(name, file, paramsB, "Q4_K_M", approxBytes, "https://example.invalid/$file", expectedSha256)

    private fun scannedInfo(
        file: String,
        sha256: String,
        bytes: Long = 1000,
        recognized: Boolean = true,
        verified: Boolean = true
    ) = SharedModelInfo(
        file = file, name = file, arch = "qwen3", quant = "Q4_K_M", paramsB = 0.8,
        paramsSource = "header", bytes = bytes, sha256 = sha256,
        verified = verified, source = SharedModelSource.BOTH, recognized = recognized
    )

    @Test
    fun missingScanFlagsAbsentAndKeepsPresent() {
        val catalog = listOf(
            catalogEntry("Qwen3.5-0.8B", "qwen3.5-0.8b-q4_k_m.gguf"),
            catalogEntry("LFM3-1.7B", "lfm3-1.7b-q4_k_m.gguf", 1.7, 1_099_627_808, "a".repeat(64))
        )
        val scanned = listOf(scannedInfo("lfm3-1.7b-q4_k_m.gguf", "a".repeat(64), bytes = 1_099_627_808))
        val index = SharedModelsIndex(
            models = listOf(
                SharedModelEntry(file = "lfm3-1.7b-q4_k_m.gguf", sha256 = "a".repeat(64), bytes = 1_099_627_808)
            )
        )
        val missing = SharedGgufStoreLogic.missingModels(catalog, scanned, index)
        assertEquals(1, missing.size)
        assertEquals("qwen3.5-0.8b-q4_k_m.gguf", missing[0].first.file)
        assertEquals(MissingReason.ABSENT, missing[0].second)
    }

    @Test
    fun missingScanFlagsWrongHashWrongSizeAndUnrecognized() {
        val catalog = listOf(
            catalogEntry("LFM3-1.7B", "lfm3.gguf", 1.7, 1_099_627_808, "a".repeat(64)),
            catalogEntry("Sized", "sized.gguf", 0.8, 1000, null),
            catalogEntry("Bad", "bad.gguf", 0.8, 1000, null)
        )
        val scanned = listOf(
            scannedInfo("lfm3.gguf", "b".repeat(64)), // pinned hash differs
            scannedInfo("sized.gguf", "c".repeat(64), bytes = 2000), // index says 1000
            scannedInfo("bad.gguf", "", recognized = false) // header does not parse
        )
        val index = SharedModelsIndex(
            models = listOf(
                SharedModelEntry(file = "sized.gguf", sha256 = "c".repeat(64), bytes = 1000)
            )
        )
        val missing = SharedGgufStoreLogic.missingModels(catalog, scanned, index)
        assertEquals(3, missing.size)
        assertTrue(missing.all { it.second == MissingReason.WRONG_SIZE_OR_HASH })
    }

    @Test
    fun missingScanDoesNotFlagUnknownHashOrApproximateCatalogSize() {
        // Qwen has no pinned hash and an approximate catalog size: a present,
        // recognized file with an unknown hash is present, not missing.
        val catalog = listOf(catalogEntry("Qwen3.5-0.8B", "qwen.gguf", 0.8, 596_000_000, null))
        val scanned = listOf(scannedInfo("qwen.gguf", "", bytes = 597_123_456, verified = false))
        val missing = SharedGgufStoreLogic.missingModels(catalog, scanned, SharedModelsIndex())
        assertTrue(missing.isEmpty())
        // Filename matching is case-insensitive.
        val cased = SharedGgufStoreLogic.missingModels(
            catalog, listOf(scannedInfo("QWEN.GGUF", "", bytes = 597_123_456, verified = false)), SharedModelsIndex()
        )
        assertTrue(cased.isEmpty())
    }

    @Test
    fun fitsModelUsesTierCapAndHalfRam() {
        val motoG = StoryWeaverHardware(
            totalRamBytes = 4L * 1024 * 1024 * 1024,
            freeDataBytes = 8L * 1024 * 1024 * 1024,
            abis = listOf("arm64-v8a")
        )
        assertTrue(SharedModelSuggester.fitsModel(motoG, 0.8))
        assertTrue(SharedModelSuggester.fitsModel(motoG, 1.7))
        assertFalse(SharedModelSuggester.fitsModel(motoG, 3.0)) // over the LITE 2.0B cap
        assertFalse(SharedModelSuggester.fitsModel(motoG, 0.0))
        val tiny = motoG.copy(totalRamBytes = 1L * 1024 * 1024 * 1024)
        assertFalse(SharedModelSuggester.fitsModel(tiny, 0.8)) // no tier under 2 GiB
    }

    // ---------- D6: free-space gate (2x, spec value) ----------

    @Test
    fun freeSpaceGateBoundary() {
        assertEquals(2L, SharedGgufDownloaderLogic.FREE_SPACE_MULTIPLIER)
        val model = 600_000_000L
        val allowed = SharedGgufDownloaderLogic.freeSpaceGate(2 * model, model)
        assertTrue(allowed is SharedGgufDownloaderLogic.FreeSpaceGate.Allowed)
        assertEquals(2 * model, (allowed as SharedGgufDownloaderLogic.FreeSpaceGate.Allowed).neededBytes)
        val blocked = SharedGgufDownloaderLogic.freeSpaceGate(2 * model - 1, model)
        assertTrue(blocked is SharedGgufDownloaderLogic.FreeSpaceGate.Blocked)
        assertEquals(2 * model, (blocked as SharedGgufDownloaderLogic.FreeSpaceGate.Blocked).neededBytes)
        assertEquals(2 * model - 1, blocked.availableBytes)
        // A zero/negative model size never passes the gate.
        assertTrue(
            SharedGgufDownloaderLogic.freeSpaceGate(Long.MAX_VALUE, 0) is SharedGgufDownloaderLogic.FreeSpaceGate.Blocked
        )
        assertEquals("572.2 MB", SharedGgufDownloaderLogic.formatBytes(600_000_000L))
        assertEquals("1.12 GB", SharedGgufDownloaderLogic.formatBytes(1_200_000_000L))
    }

    // ---------- D13: lease refresh happens on load, never on refusal ----------

    private class FakeRuntime : LlamaRuntimeBridge {
        var loads = 0
        override val available get() = true
        override val loaded get() = loads > 0
        override suspend fun load(modelPath: String, contextTokens: Int) {
            loads++
        }
        override suspend fun complete(prompt: String, maxOutputTokens: Int): LlamaReply =
            LlamaReply("", 0, false)
        override suspend fun unload() {}
    }

    private class FakeFd(override val fdPath: String = "/proc/self/fd/7") : SharedModelFd {
        override fun close() = Unit
    }

    @Test
    fun loaderRefreshesLeaseOnSuccessfulLoadOnly() = runBlocking {
        val runtime = FakeRuntime()
        val opened = mutableListOf<String>()
        val hash = "e".repeat(64)
        val info = SharedModelInfo(
            file = "m.gguf", name = "M", arch = "qwen3", quant = "Q4_K_M", paramsB = 0.8,
            paramsSource = "header", bytes = 1000, sha256 = hash,
            verified = true, source = SharedModelSource.HEADER, recognized = true
        )
        val loader = SharedGgufLoader(
            resolveUri = { "content://fake/m.gguf" },
            openFd = { FakeFd() },
            hashUri = { hash },
            readIndex = { SharedModelsIndex() },
            markVerified = { _, _ -> },
            catalog = SharedModelCatalog.entries,
            runtime = runtime,
            onModelOpened = { opened += it.file }
        )
        loader.loadSharedModel(info, 1024) { _, _ -> false }
        assertEquals(listOf("m.gguf"), opened)

        // A refused load never opens, so it never refreshes a lease.
        val refusing = SharedGgufLoader(
            resolveUri = { "content://fake/u.gguf" },
            openFd = { FakeFd() },
            hashUri = { "b".repeat(64) },
            readIndex = { SharedModelsIndex() },
            markVerified = { _, _ -> },
            catalog = listOf(
                SharedCatalogEntry("M", "u.gguf", 0.8, "Q4_K_M", 1000, "https://example.invalid/u.gguf", "a".repeat(64))
            ),
            runtime = FakeRuntime(),
            onModelOpened = { opened += it.file }
        )
        val result = runCatching {
            refusing.loadSharedModel(
                info.copy(file = "u.gguf", verified = false, sha256 = ""), 1024
            ) { _, _ -> false }
        }
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()!!.message!!.contains("model failed verification: u.gguf"))
        assertEquals(listOf("m.gguf"), opened) // unchanged
    }
}
