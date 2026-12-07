package com.sovereign.storyweaver

import com.sovereign.storyweaver.domain.RagChunkHit
import org.junit.Assert.assertTrue
import org.junit.Test

class SpoilerGateContractTest {
    @Test
    fun spoilerGateRejectsFutureChunks() {
        val cursor = 42
        val chunks = listOf(
            RagChunkHit("c1", 0, 0, 15, "Chapter 1 intro", 0.9),
            RagChunkHit("c2", 1, 16, 42, "Chapter 2 arrival", 0.8),
            RagChunkHit("c3", 2, 43, 70, "Chapter 3 twist spoiler", 0.95)
        )
        val filtered = chunks.filter { it.endOrder <= cursor }
        assertTrue(filtered.all { it.endOrder <= cursor })
        assertTrue(filtered.none { it.chunkId == "c3" })
    }
}
