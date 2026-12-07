package com.sovereign.storyweaver

import com.sovereign.storyweaver.data.UserStateDatabase
import com.sovereign.storyweaver.domain.CanonicalSentence
import com.sovereign.storyweaver.domain.DirectedSentence
import com.sovereign.storyweaver.domain.EntitlementProvider
import com.sovereign.storyweaver.domain.EntitlementTier
import com.sovereign.storyweaver.domain.RagChunkHit
import com.sovereign.storyweaver.domain.VoiceEvent
import com.sovereign.storyweaver.network.EntitlementSnapshot
import com.sovereign.storyweaver.network.GroundedReply
import com.sovereign.storyweaver.network.ProxyEntitlementProvider
import com.sovereign.storyweaver.network.ProxyNarrationEngine
import com.sovereign.storyweaver.network.QaExcerpt
import com.sovereign.storyweaver.network.StreamOutcome
import com.sovereign.storyweaver.qa.QaContextSource
import com.sovereign.storyweaver.qa.QaOutcome
import com.sovereign.storyweaver.qa.SpoilerVerifier
import com.sovereign.storyweaver.qa.VoiceQaCoordinator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.sql.Connection

/** WO-006 gates: spoiler trap, session limits, zero-evidence refusal, FREE zero-network. */
class Wo006QaTest {

    private lateinit var userConn: Connection
    private lateinit var userDb: UserStateDatabase

    @Before
    fun setUp() {
        val (uc, ue) = TestDb.openInMemory()
        userConn = uc
        userDb = UserStateDatabase(ue, TestDb.schemaStatements("user_state_v1.sql"))
        userDb.ensureSchema()
    }

    @After
    fun tearDown() {
        userConn.close()
    }

    private class FakeEntitlementProvider(
        initialTier: EntitlementTier = EntitlementTier.TRIAL_ACTIVE
    ) : EntitlementProvider {
        override val tier = kotlinx.coroutines.flow.MutableStateFlow(initialTier)
        override val trialDaysRemaining = kotlinx.coroutines.flow.MutableStateFlow(10)
        var refreshCalls = 0
        var tierAfterRefresh: EntitlementTier = initialTier

        override suspend fun refreshEntitlement() {
            refreshCalls++
            tier.value = tierAfterRefresh
        }
    }

    private class FakeContexts(
        var hits: List<RagChunkHit> = emptyList(),
        var context: List<CanonicalSentence> = emptyList()
    ) : QaContextSource {
        override suspend fun searchUpToCursor(
            bookId: String, query: String, currentGlobalOrder: Int, limit: Int
        ): List<RagChunkHit> = hits.filter { it.endOrder <= currentGlobalOrder }

        override suspend fun immediateContext(
            bookId: String, currentGlobalOrder: Int, limit: Int
        ): List<CanonicalSentence> = context
    }

    private fun sentence(order: Int, text: String): CanonicalSentence = CanonicalSentence(
        bookId = "book-1",
        globalOrder = order,
        chapterIdx = 0,
        paragraphIdx = order,
        sentenceId = "ch00:%03d:000".format(order),
        text = text
    )

    private fun hit(endOrder: Int, text: String): RagChunkHit = RagChunkHit(
        chunkId = "c$endOrder",
        chapterIdx = 0,
        startOrder = endOrder - 3,
        endOrder = endOrder,
        text = text,
        score = 1.0
    )

    @Test
    fun verifierTrapsFutureCitationsAndUnseenEntities() {
        val cursor = 19 // end of chapter 1 in the WO-001 seed fixture

        val futureCitation = SpoilerVerifier.verifyNoSpoilerLeak(
            reply = GroundedReply("The emberglass key opens the vault.", listOf(59)),
            cursor = cursor,
            unseenFutureEntities = emptySet()
        )
        assertEquals(
            "That hasn't come up yet in what we've read so far.",
            futureCitation.spokenText
        )
        assertTrue(futureCitation.citedOrders.isEmpty())

        val entityLeak = SpoilerVerifier.verifyNoSpoilerLeak(
            reply = GroundedReply("Clementine Hale is waiting below.", listOf(10)),
            cursor = cursor,
            unseenFutureEntities = setOf("Clementine", "emberglass")
        )
        assertEquals(
            "That hasn't come up yet in what we've read so far.",
            entityLeak.spokenText
        )

        val clean = SpoilerVerifier.verifyNoSpoilerLeak(
            reply = GroundedReply("Elena lit the desk lamp at dusk.", listOf(3)),
            cursor = cursor,
            unseenFutureEntities = setOf("Clementine", "emberglass")
        )
        assertEquals("Elena lit the desk lamp at dusk.", clean.spokenText)
        assertEquals(listOf(3), clean.citedOrders)
    }

    @Test
    fun zeroEvidenceRefusesLocallyWithoutNetworkCall() = runBlocking {
        var backendCalls = 0
        val coordinator = VoiceQaCoordinator(
            contexts = FakeContexts(hits = emptyList()),
            qaClient = object : com.sovereign.storyweaver.network.QaClient {
                override suspend fun askQa(
                    uid: String, question: String, excerpts: List<QaExcerpt>, cursorOrder: Int
                ): GroundedReply? {
                    backendCalls++
                    return GroundedReply("should never be returned", listOf(0))
                }
            },
            entitlement = FakeEntitlementProvider(),
            uidProvider = { "test-uid" }
        )
        val outcome = coordinator.ask("book-1", "What is emberglass?", cursor = 19)
        assertTrue(outcome is QaOutcome.Refused)
        assertEquals(0, backendCalls)
    }

    @Test
    fun answeredTurnUsesCursorGatedExcerptsAndVerifies() = runBlocking {
        var capturedExcerpts: List<QaExcerpt> = emptyList()
        val coordinator = VoiceQaCoordinator(
            contexts = FakeContexts(
                hits = listOf(
                    hit(endOrder = 3, text = "Elena lit the desk lamp before touching a book."),
                    hit(endOrder = 24, text = "A future spoiler chunk about Clementine.")
                )
            ),
            qaClient = object : com.sovereign.storyweaver.network.QaClient {
                override suspend fun askQa(
                    uid: String, question: String, excerpts: List<QaExcerpt>, cursorOrder: Int
                ): GroundedReply {
                    capturedExcerpts = excerpts
                    return GroundedReply("Elena lit the desk lamp.", listOf(3))
                }
            },
            entitlement = FakeEntitlementProvider(),
            uidProvider = { "test-uid" },
            futureEntities = { _, _ -> setOf("Clementine", "emberglass") }
        )
        val outcome = coordinator.ask("book-1", "Who lit the desk lamp?", cursor = 19)
        assertTrue(outcome is QaOutcome.Answered)
        // The Ch.3 chunk (end 24 > cursor 19) must never reach the proxy.
        assertTrue(capturedExcerpts.all { it.endOrder <= 19 })
        assertEquals(1, capturedExcerpts.size)
    }

    @Test
    fun sessionResetsWhenCursorAdvancesBeyond20() {
        val coordinator = VoiceQaCoordinator(
            contexts = FakeContexts(),
            qaClient = object : com.sovereign.storyweaver.network.QaClient {
                override suspend fun askQa(
                    uid: String, question: String, excerpts: List<QaExcerpt>, cursorOrder: Int
                ): GroundedReply? = null
            },
            entitlement = FakeEntitlementProvider(),
            uidProvider = { "test-uid" }
        )
        val session = coordinator.sessionFor("book-1", cursor = 10)
        session.turns += com.sovereign.storyweaver.qa.QaTurn("q", "a")
        assertEquals(1, coordinator.sessionFor("book-1", cursor = 30).turns.size)
        val reset = coordinator.sessionFor("book-1", cursor = 31)
        assertEquals(0, reset.turns.size)
        assertEquals(31, reset.cursorAtStart)
    }

    @Test
    fun sessionCapsAtFourTurns() = runBlocking {
        val coordinator = VoiceQaCoordinator(
            contexts = FakeContexts(
                hits = listOf(hit(endOrder = 3, text = "Elena lit the desk lamp."))
            ),
            qaClient = object : com.sovereign.storyweaver.network.QaClient {
                override suspend fun askQa(
                    uid: String, question: String, excerpts: List<QaExcerpt>, cursorOrder: Int
                ): GroundedReply? = GroundedReply("Elena lit the desk lamp.", listOf(3))
            },
            entitlement = FakeEntitlementProvider(),
            uidProvider = { "test-uid" }
        )
        repeat(4) { turn ->
            val outcome = coordinator.ask("book-1", "Who lit the lamp $turn?", cursor = 19)
            assertTrue("turn $turn should answer", outcome is QaOutcome.Answered)
        }
        val fifth = coordinator.ask("book-1", "Who lit the lamp again?", cursor = 19)
        assertTrue(fifth is QaOutcome.Refused)
    }

    @Test
    fun freeReaderNarrationMakesZeroNetworkCalls() = runBlocking {
        var streamCalls = 0
        val countingClient = object : com.sovereign.storyweaver.network.NarrationStreamClient {
            override suspend fun streamNarration(
                uid: String, text: String, voiceProfileId: String, style: String,
                sink: (ByteArray) -> Unit
            ): StreamOutcome {
                streamCalls++
                sink(byteArrayOf(1, 2, 3, 4))
                return StreamOutcome.Success(cacheHit = false, bytesReceived = 4)
            }
        }
        val fallback = object : com.sovereign.storyweaver.domain.NarrationEngine {
            override val providerId = "test-fallback"
            override fun synthesizeStream(cue: DirectedSentence): Flow<VoiceEvent> =
                flowOf(VoiceEvent.PcmChunk(cue.sentenceId, byteArrayOf(9, 9), intArrayOf(0), 24_000)) // WO-005 rebase: PcmChunk now carries sampleRateHz
            override suspend fun cancelActive() = Unit
        }
        val engine = ProxyNarrationEngine(
            client = countingClient,
            entitlement = FakeEntitlementProvider(EntitlementTier.FREE_READER),
            uidProvider = { "test-uid" },
            fallback = fallback
        )
        val events = engine.synthesizeStream(
            DirectedSentence("s1", "narrator", "narrator_warm_baritone", "Hello world narration.")
        ).toList()
        assertEquals(0, streamCalls)
        assertTrue(events.any { it is VoiceEvent.PcmChunk })
    }

    @Test
    fun proxyQuotaExceededFallsBackToLocalEngine() = runBlocking {
        val quotaClient = object : com.sovereign.storyweaver.network.NarrationStreamClient {
            override suspend fun streamNarration(
                uid: String, text: String, voiceProfileId: String, style: String,
                sink: (ByteArray) -> Unit
            ): StreamOutcome = StreamOutcome.QuotaExceeded
        }
        var fallbackUsed = false
        val fallback = object : com.sovereign.storyweaver.domain.NarrationEngine {
            override val providerId = "test-fallback"
            override fun synthesizeStream(cue: DirectedSentence): Flow<VoiceEvent> {
                fallbackUsed = true
                return flowOf(VoiceEvent.PcmChunk(cue.sentenceId, byteArrayOf(7), intArrayOf(0), 24_000)) // WO-005 rebase: PcmChunk now carries sampleRateHz
            }
            override suspend fun cancelActive() = Unit
        }
        val engine = ProxyNarrationEngine(
            client = quotaClient,
            entitlement = FakeEntitlementProvider(EntitlementTier.TRIAL_ACTIVE),
            uidProvider = { "test-uid" },
            fallback = fallback
        )
        val events = engine.synthesizeStream(
            DirectedSentence("s1", "narrator", "narrator_warm_baritone", "A sentence to speak aloud.")
        ).toList()
        assertTrue(fallbackUsed)
        assertTrue(events.any { it is VoiceEvent.PcmChunk })
    }

    @Test
    fun entitlementOfflineTrialMathExpiresAfterTenDays() = runBlocking {
        val dayMs = 86_400_000L
        var now = 1_700_000_000_000L
        val offlineClient = object : com.sovereign.storyweaver.network.EntitlementClient {
            override suspend fun fetchEntitlement(uid: String): EntitlementSnapshot? = null
        }
        val provider = ProxyEntitlementProvider(
            client = offlineClient,
            userStateDb = userDb,
            uidProvider = { "test-uid" },
            clockMs = { now }
        )
        // Persist a trial that started 2 days ago → 8 days remain.
        userDb.setPreference(
            ProxyEntitlementProvider.KEY_TRIAL_STARTED_AT,
            (now - 2 * dayMs).toString()
        )
        userDb.setPreference(ProxyEntitlementProvider.KEY_TIER, EntitlementTier.TRIAL_ACTIVE.name)
        provider.refreshEntitlement()
        assertEquals(EntitlementTier.TRIAL_ACTIVE, provider.tier.value)
        assertEquals(8, provider.trialDaysRemaining.value)

        now += 9 * dayMs // 11 days after start → expired
        provider.refreshEntitlement()
        assertEquals(EntitlementTier.FREE_READER, provider.tier.value)
        assertEquals(0, provider.trialDaysRemaining.value)
    }

    @Test
    fun offlinePremiumExpiresAfterPersistedDeadline() = runBlocking {
        val dayMs = 86_400_000L
        var now = 1_700_000_000_000L
        val offlineClient = object : com.sovereign.storyweaver.network.EntitlementClient {
            override suspend fun fetchEntitlement(uid: String): EntitlementSnapshot? = null
        }
        val provider = ProxyEntitlementProvider(
            client = offlineClient,
            userStateDb = userDb,
            uidProvider = { "test-uid" },
            clockMs = { now }
        )
        // M-04: persisted PREMIUM with a live deadline stays premium offline…
        userDb.setPreference(ProxyEntitlementProvider.KEY_TIER, EntitlementTier.PREMIUM_ACTIVE.name)
        userDb.setPreference(
            ProxyEntitlementProvider.KEY_PREMIUM_UNTIL_MS, (now + 5 * dayMs).toString()
        )
        provider.refreshEntitlement()
        assertEquals(EntitlementTier.PREMIUM_ACTIVE, provider.tier.value)

        // …but once the deadline passes it demotes to FREE_READER.
        now += 6 * dayMs
        provider.refreshEntitlement()
        assertEquals(EntitlementTier.FREE_READER, provider.tier.value)
    }

    @Test
    fun offlineGraceExpiresAfterThreeDayWindow() = runBlocking {
        val dayMs = 86_400_000L
        var now = 1_700_000_000_000L
        val offlineClient = object : com.sovereign.storyweaver.network.EntitlementClient {
            override suspend fun fetchEntitlement(uid: String): EntitlementSnapshot? = null
        }
        val provider = ProxyEntitlementProvider(
            client = offlineClient,
            userStateDb = userDb,
            uidProvider = { "test-uid" },
            clockMs = { now }
        )
        userDb.setPreference(ProxyEntitlementProvider.KEY_TIER, EntitlementTier.GRACE_PERIOD.name)
        userDb.setPreference(
            ProxyEntitlementProvider.KEY_GRACE_UNTIL_MS, (now + 3 * dayMs).toString()
        )
        provider.refreshEntitlement()
        assertEquals(EntitlementTier.GRACE_PERIOD, provider.tier.value)

        now += 4 * dayMs
        provider.refreshEntitlement()
        assertEquals(EntitlementTier.FREE_READER, provider.tier.value)
    }

    @Test
    fun offlinePremiumWithoutDeadlineDemotes() = runBlocking {
        // M-04: a tier persisted by a pre-fix build wrote no deadline — it
        // must not grant premium forever while offline.
        var now = 1_700_000_000_000L
        val offlineClient = object : com.sovereign.storyweaver.network.EntitlementClient {
            override suspend fun fetchEntitlement(uid: String): EntitlementSnapshot? = null
        }
        val provider = ProxyEntitlementProvider(
            client = offlineClient,
            userStateDb = userDb,
            uidProvider = { "test-uid" },
            clockMs = { now }
        )
        userDb.setPreference(ProxyEntitlementProvider.KEY_TIER, EntitlementTier.PREMIUM_ACTIVE.name)
        provider.refreshEntitlement()
        assertEquals(EntitlementTier.FREE_READER, provider.tier.value)
    }

    @Test
    fun refreshPersistsPremiumDeadlineForOfflineUse() = runBlocking {
        val dayMs = 86_400_000L
        var now = 1_700_000_000_000L
        val onlineClient = object : com.sovereign.storyweaver.network.EntitlementClient {
            override suspend fun fetchEntitlement(uid: String): EntitlementSnapshot? =
                EntitlementSnapshot(
                    tier = EntitlementTier.PREMIUM_ACTIVE,
                    trialDaysRemaining = 0,
                    narrationQuotaState = "OK",
                    qaQuotaState = "OK",
                    narrationSecondsUsedToday = 0.0,
                    qaTurnsUsedToday = 0
                )
        }
        val provider = ProxyEntitlementProvider(
            client = onlineClient,
            userStateDb = userDb,
            uidProvider = { "test-uid" },
            clockMs = { now }
        )
        provider.refreshEntitlement()
        assertEquals(EntitlementTier.PREMIUM_ACTIVE, provider.tier.value)
        // M-09: the deadline now lives in the trial_state table, not KV.
        val until = userDb.trialState()?.premiumUntilMs
        assertEquals(now + 10 * dayMs, until)
    }

    @Test
    fun offlineFirstLaunchStartsTrialClock() = runBlocking {
        // M-09: a first launch with no reachable server and no persisted
        // state at all must start the trial now — not report FREE_READER.
        val dayMs = 86_400_000L
        val now = 1_700_000_000_000L
        val offlineClient = object : com.sovereign.storyweaver.network.EntitlementClient {
            override suspend fun fetchEntitlement(uid: String): EntitlementSnapshot? = null
        }
        val provider = ProxyEntitlementProvider(
            client = offlineClient,
            userStateDb = userDb,
            uidProvider = { "test-uid" },
            clockMs = { now }
        )
        provider.refreshEntitlement()
        assertEquals(EntitlementTier.TRIAL_ACTIVE, provider.tier.value)
        assertEquals(10, provider.trialDaysRemaining.value)
        assertEquals(now, userDb.trialState()?.trialStartedAtMs)
    }

    @Test
    fun legacyKvMigratesToTrialStateTable() = runBlocking {
        // M-09: rows written by a pre-M-09 build (KV) are copied into
        // trial_state on first read and the KV rows are deleted.
        val dayMs = 86_400_000L
        val now = 1_700_000_000_000L
        val offlineClient = object : com.sovereign.storyweaver.network.EntitlementClient {
            override suspend fun fetchEntitlement(uid: String): EntitlementSnapshot? = null
        }
        val provider = ProxyEntitlementProvider(
            client = offlineClient,
            userStateDb = userDb,
            uidProvider = { "test-uid" },
            clockMs = { now }
        )
        userDb.setPreference(ProxyEntitlementProvider.KEY_TIER, EntitlementTier.PREMIUM_ACTIVE.name)
        userDb.setPreference(
            ProxyEntitlementProvider.KEY_PREMIUM_UNTIL_MS, (now + 5 * dayMs).toString()
        )
        userDb.setPreference(
            ProxyEntitlementProvider.KEY_TRIAL_STARTED_AT, (now - dayMs).toString()
        )
        provider.refreshEntitlement()
        assertEquals(EntitlementTier.PREMIUM_ACTIVE, provider.tier.value)
        val state = userDb.trialState()
        assertEquals(EntitlementTier.PREMIUM_ACTIVE.name, state?.tier)
        assertEquals(now + 5 * dayMs, state?.premiumUntilMs)
        assertEquals(now - dayMs, state?.trialStartedAtMs)
        assertEquals(null, userDb.preference(ProxyEntitlementProvider.KEY_TIER))
        assertEquals(null, userDb.preference(ProxyEntitlementProvider.KEY_PREMIUM_UNTIL_MS))
        assertEquals(null, userDb.preference(ProxyEntitlementProvider.KEY_TRIAL_STARTED_AT))
    }

    @Test
    fun onlineFetchPersistsSnapshotAndSurvivesNewProviderInstance() = runBlocking {
        // M-09: a fetched snapshot lives in trial_state, so a fresh provider
        // instance (new process) still sees PREMIUM offline.
        val dayMs = 86_400_000L
        val now = 1_700_000_000_000L
        val onlineClient = object : com.sovereign.storyweaver.network.EntitlementClient {
            override suspend fun fetchEntitlement(uid: String): EntitlementSnapshot? =
                EntitlementSnapshot(
                    tier = EntitlementTier.PREMIUM_ACTIVE,
                    trialDaysRemaining = 0,
                    narrationQuotaState = "OK",
                    qaQuotaState = "OK",
                    narrationSecondsUsedToday = 0.0,
                    qaTurnsUsedToday = 0
                )
        }
        val provider = ProxyEntitlementProvider(
            client = onlineClient,
            userStateDb = userDb,
            uidProvider = { "test-uid" },
            clockMs = { now }
        )
        provider.refreshEntitlement()
        val state = userDb.trialState()
        assertEquals(now, state?.serverSnapshotAtMs)
        assertEquals(0, state?.serverTrialDaysRemaining)
        assertEquals(now + 10 * dayMs, state?.premiumUntilMs)

        val offlineClient = object : com.sovereign.storyweaver.network.EntitlementClient {
            override suspend fun fetchEntitlement(uid: String): EntitlementSnapshot? = null
        }
        val fresh = ProxyEntitlementProvider(
            client = offlineClient,
            userStateDb = userDb,
            uidProvider = { "test-uid" },
            clockMs = { now }
        )
        fresh.refreshEntitlement()
        assertEquals(EntitlementTier.PREMIUM_ACTIVE, fresh.tier.value)
    }
}
