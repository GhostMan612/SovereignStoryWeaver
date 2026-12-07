package com.sovereign.storyweaver.network

import com.sovereign.storyweaver.data.TrialState
import com.sovereign.storyweaver.data.UserStateDatabase
import com.sovereign.storyweaver.domain.EntitlementProvider
import com.sovereign.storyweaver.domain.EntitlementTier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * WO-006 entitlement provider: server-authoritative tier via [EntitlementClient]
 * when reachable, with the persisted trial window as the offline fallback so a
 * FREE_READER state (or expired trial) still leaves the free reader fully usable.
 * `debugSimulatedTrial` (Settings, debug builds only) forces TRIAL_ACTIVE/FREE
 * locally without network for gate testing.
 *
 * M-04: a persisted PREMIUM/GRACE tier is trusted offline only until its
 * persisted deadline ([KEY_PREMIUM_UNTIL_MS] / [KEY_GRACE_UNTIL_MS], written on
 * every successful fetch). A PREMIUM snapshot is trusted offline for at most
 * one trial window ([OFFLINE_PREMIUM_WINDOW_MS] = [TRIAL_WINDOW_MS], WO-006);
 * a GRACE snapshot for [GRACE_WINDOW_MS] (3 days, the server GRACE_DAYS).
 * A persisted tier with no (or an expired) deadline demotes to FREE_READER
 * offline — including tiers persisted by builds before this fix, which wrote
 * no deadline. The next online fetch re-grants the live tier.
 *
 * M-09: trial state lives in the dedicated `trial_state` table
 * ([TrialState]), not the generic `audio_preferences` KV rows — the first
 * read migrates legacy KV rows into the table and deletes them. The trial
 * clock also starts offline now: a first launch with no reachable server
 * and no persisted start persists start = now and grants TRIAL_ACTIVE
 * instead of FREE_READER.
 */
class ProxyEntitlementProvider(
    private val client: EntitlementClient,
    private val userStateDb: UserStateDatabase,
    private val uidProvider: () -> String,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) : EntitlementProvider {

    private val _tier = MutableStateFlow(EntitlementTier.FREE_READER)
    override val tier: StateFlow<EntitlementTier> = _tier.asStateFlow()

    private val _trialDaysRemaining = MutableStateFlow(0)
    override val trialDaysRemaining: StateFlow<Int> = _trialDaysRemaining.asStateFlow()

    @Volatile
    var debugSimulatedTrial: Boolean? = null
        set(value) {
            field = value
            applyDebugSimulation()
        }

    override suspend fun refreshEntitlement() {
        if (debugSimulatedTrial != null) {
            applyDebugSimulation()
            return
        }
        val snapshot = withContext(Dispatchers.IO) {
            runCatching { client.fetchEntitlement(uidProvider()) }.getOrNull()
        }
        if (snapshot != null) {
            _tier.value = snapshot.tier
            _trialDaysRemaining.value = snapshot.trialDaysRemaining
            withContext(Dispatchers.IO) {
                // M-09: persist the snapshot in the dedicated trial_state
                // table (M-04 deadlines included). The trial start is kept
                // from the existing row, or stamped now on first fetch.
                // Only the deadline matching the snapshot tier is kept; a
                // stale deadline from an earlier tier is cleared.
                val nowMs = clockMs()
                val existing = userStateDb.trialState()
                userStateDb.saveTrialState(
                    TrialState(
                        trialStartedAtMs = existing?.trialStartedAtMs ?: nowMs,
                        tier = snapshot.tier.name,
                        premiumUntilMs = if (snapshot.tier == EntitlementTier.PREMIUM_ACTIVE)
                            nowMs + OFFLINE_PREMIUM_WINDOW_MS else null,
                        graceUntilMs = if (snapshot.tier == EntitlementTier.GRACE_PERIOD)
                            nowMs + GRACE_WINDOW_MS else null,
                        serverSnapshotAtMs = nowMs,
                        serverTrialDaysRemaining = snapshot.trialDaysRemaining
                    )
                )
            }
        } else {
            applyLocalTrialMath()
        }
    }

    private fun applyDebugSimulation() {
        val simulated = debugSimulatedTrial ?: return
        if (simulated) {
            val startMs = persistedTrialStart() ?: clockMs().also { persistTrialStart(it) }
            _tier.value = EntitlementTier.TRIAL_ACTIVE
            _trialDaysRemaining.value = trialDaysRemaining(startMs)
        } else {
            _tier.value = EntitlementTier.FREE_READER
            _trialDaysRemaining.value = 0
        }
    }

    private fun applyLocalTrialMath() {
        // M-09: the trial_state table is the only source (first read migrates
        // legacy KV rows). The else-branch also starts the trial clock
        // offline: no persisted start anywhere means first launch.
        val state = userStateDb.trialState()
        val persistedTier = runCatching {
            EntitlementTier.valueOf(state?.tier ?: EntitlementTier.FREE_READER.name)
        }.getOrDefault(EntitlementTier.FREE_READER)
        when (persistedTier) {
            EntitlementTier.PREMIUM_ACTIVE -> {
                // M-04: persisted PREMIUM is trusted offline only until its
                // deadline. No deadline (pre-fix build) or an expired one
                // demotes to FREE_READER; the next online fetch re-grants.
                val untilMs = state?.premiumUntilMs
                if (untilMs != null && clockMs() < untilMs) {
                    _tier.value = EntitlementTier.PREMIUM_ACTIVE
                    _trialDaysRemaining.value = 0
                } else {
                    _tier.value = EntitlementTier.FREE_READER
                    _trialDaysRemaining.value = 0
                }
            }
            EntitlementTier.GRACE_PERIOD -> {
                val untilMs = state?.graceUntilMs
                if (untilMs != null && clockMs() < untilMs) {
                    _tier.value = EntitlementTier.GRACE_PERIOD
                    _trialDaysRemaining.value = 0
                } else {
                    _tier.value = EntitlementTier.FREE_READER
                    _trialDaysRemaining.value = 0
                }
            }
            else -> {
                val startMs = state?.trialStartedAtMs
                if (startMs == null) {
                    // M-09: first launch offline — start the trial clock now
                    // instead of reporting FREE_READER with a never-started
                    // trial. The 10-day window runs from this launch.
                    val now = clockMs()
                    persistTrialStart(now)
                    _tier.value = EntitlementTier.TRIAL_ACTIVE
                    _trialDaysRemaining.value = trialDaysRemaining(now)
                } else if (clockMs() < startMs + TRIAL_WINDOW_MS) {
                    _tier.value = EntitlementTier.TRIAL_ACTIVE
                    _trialDaysRemaining.value = trialDaysRemaining(startMs)
                } else {
                    _tier.value = EntitlementTier.FREE_READER
                    _trialDaysRemaining.value = 0
                }
            }
        }
    }

    private fun trialDaysRemaining(startMs: Long): Int {
        val remainingMs = startMs + TRIAL_WINDOW_MS - clockMs()
        if (remainingMs <= 0) return 0
        return ((remainingMs + DAY_MS - 1) / DAY_MS).toInt().coerceIn(0, TRIAL_DAYS)
    }

    private fun persistedTrialStart(): Long? = userStateDb.trialState()?.trialStartedAtMs

    private fun persistTrialStart(atMs: Long) {
        val existing = userStateDb.trialState()
        userStateDb.saveTrialState(
            (existing ?: TrialState(null, null, null, null, null, null))
                .copy(trialStartedAtMs = atMs)
        )
    }

    companion object {
        /**
         * Legacy KV keys (pre-M-09 storage in audio_preferences). The provider
         * no longer reads or writes them; they are read once by the
         * [com.sovereign.storyweaver.data.UserStateDatabase] migration and
         * kept here so tests can seed legacy rows. Values must match
         * UserStateDatabase's LEGACY_KEY_* constants.
         */
        const val KEY_TIER = "entitlement_tier"
        const val KEY_TRIAL_STARTED_AT = "trial_started_at_ms"
        /** M-04: offline expiry of a persisted PREMIUM snapshot (ms epoch). */
        const val KEY_PREMIUM_UNTIL_MS = "premium_until_ms"
        /** M-04: offline expiry of a persisted GRACE snapshot (ms epoch). */
        const val KEY_GRACE_UNTIL_MS = "grace_until_ms"
        const val TRIAL_DAYS = 10
        const val DAY_MS = 86_400_000L
        const val TRIAL_WINDOW_MS = TRIAL_DAYS * DAY_MS
        /** M-04: server grace window (WO-006: GRACE_DAYS = 3 on the proxy). */
        const val GRACE_DAYS = 3
        const val GRACE_WINDOW_MS = GRACE_DAYS * DAY_MS
        /**
         * M-04: how long a server PREMIUM snapshot is trusted while offline.
         * No WO-006 value names a premium offline window, so the existing
         * WO-006 trial window is reused as the bound — a subscription is
         * server-authoritative and must be re-fetched within 10 days.
         */
        const val OFFLINE_PREMIUM_WINDOW_MS = TRIAL_WINDOW_MS
    }
}
