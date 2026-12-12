/*
 * Copyright 2026 GhostMan612 (SovereignStoryWeaver)
 *
 * WO-010 JVM gates: the Qwen2.5-1.5B-Instruct pin is a real verified entry,
 * metered cloud narration prefetches one sentence (local keeps two), and the
 * optional sign-in flow can never be prompted by plain reading.
 */

package com.sovereign.storyweaver

import com.sovereign.storyweaver.ai.SharedModelCatalog
import com.sovereign.storyweaver.audio.FakeSineNarrationEngine
import com.sovereign.storyweaver.audio.PrefetchNarrationQueue
import com.sovereign.storyweaver.auth.SessionStore
import com.sovereign.storyweaver.auth.SignInPolicy
import com.sovereign.storyweaver.billing.BillingPlanConfig
import com.sovereign.storyweaver.domain.EntitlementProvider
import com.sovereign.storyweaver.domain.EntitlementTier
import com.sovereign.storyweaver.network.NarrationStreamClient
import com.sovereign.storyweaver.network.ProxyClient
import com.sovereign.storyweaver.network.ProxyNarrationEngine
import com.sovereign.storyweaver.network.StreamOutcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.cancel

class Wo010Test {

    @Test
    fun qwenCatalogEntryIsPinnedAndWellFormed() {
        val qwen = SharedModelCatalog.entries.first { it.name == "Qwen2.5-1.5B-Instruct" }
        assertEquals("qwen2.5-1.5b-instruct-q4_k_m.gguf", qwen.file)
        assertEquals("Q4_K_M", qwen.quant)
        assertEquals(986_048_768L, qwen.approxBytes)
        assertTrue(
            qwen.sourceUrl.startsWith(
                "https://huggingface.co/bartowski/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/"
            )
        )
        assertTrue(qwen.sourceUrl.endsWith("Qwen2.5-1.5B-Instruct-Q4_K_M.gguf"))
        val sha = qwen.expectedSha256
        assertTrue("SHA-256 must be pinned", sha != null && sha.matches(Regex("[0-9a-f]{64}")))
        // No unpinned entry may remain in the recommended catalog.
        assertTrue(
            SharedModelCatalog.entries.all {
                it.sourceUrl.isNotBlank() && !it.expectedSha256.isNullOrBlank()
            }
        )
    }

    @Test
    fun meteredCloudNarrationPrefetchesOneLocalKeepsTwo() {
        val proxyEngine = ProxyNarrationEngine(
            client = object : NarrationStreamClient {
                override suspend fun streamNarration(
                    uid: String,
                    text: String,
                    voiceProfileId: String,
                    style: String,
                    sink: (ByteArray) -> Unit
                ): StreamOutcome = StreamOutcome.Success(cacheHit = false, bytesReceived = 0)
            },
            entitlement = object : EntitlementProvider {
                override val tier = MutableStateFlow(EntitlementTier.TRIAL_ACTIVE)
                override val trialDaysRemaining = MutableStateFlow(10)
                override suspend fun refreshEntitlement() {}
            },
            uidProvider = { "test-uid" },
            fallback = FakeSineNarrationEngine()
        )
        assertEquals(1, proxyEngine.prefetchDepth)
        assertEquals(2, FakeSineNarrationEngine().prefetchDepth)

        // The queue honours the depth it is handed (bounded look-ahead).
        val scope = CoroutineScope(Dispatchers.IO)
        try {
            assertEquals(1, PrefetchNarrationQueue(proxyEngine, scope, depth = 1).prefetchCapacity)
            assertEquals(2, PrefetchNarrationQueue(proxyEngine, scope, depth = 2).prefetchCapacity)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun proxyEndpointIsNeverTheInvalidPlaceholder() {
        assertFalse(BuildConfig.PROXY_BASE_URL.contains(".invalid"))
        assertTrue(ProxyClient.isSecureOrLoopback(BuildConfig.PROXY_BASE_URL))
    }

    @Test
    fun billingPlansAreHiddenWhenUnconfigured() {
        assertTrue(BillingPlanConfig.plans("", "").isEmpty())
        assertTrue(BillingPlanConfig.plans("  ", "").isEmpty())
        assertEquals(
            mapOf("standard" to "sub_std", "ultra" to "sub_ultra"),
            BillingPlanConfig.plans("sub_std", " sub_ultra ")
        )
    }

    @Test
    fun freeReaderNeverPromptsForSignIn() {
        assertFalse(SignInPolicy.shouldPrompt(startTrialRequested = false, cloudFeaturesRequested = false))
        assertTrue(SignInPolicy.shouldPrompt(startTrialRequested = true, cloudFeaturesRequested = false))
        assertTrue(SignInPolicy.shouldPrompt(startTrialRequested = false, cloudFeaturesRequested = true))
    }

    @Test
    fun sessionSubjectIsReadFromIdTokenPayloadOnly() {
        // header.payload.signature with {"sub":"1234567890","email":"a@b.c"}
        val payload = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
            """{"sub":"1234567890","email":"a@b.c"}""".toByteArray()
        )
        val token = "eyJhbGciOiJub25lIn0.$payload.sig"
        assertEquals("1234567890", SessionStore.subjectFromIdToken(token))
        assertNull(SessionStore.subjectFromIdToken("not-a-jwt"))
        assertNull(SessionStore.subjectFromIdToken(""))
    }
}
