package com.sovereign.storyweaver.network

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
                userStateDb.setPreference(KEY_TIER, snapshot.tier.name)
                // M-04: persist the offline expiry alongside the tier, so a
                // snapshot can never grant premium forever while offline.
                val nowMs = clockMs()
                when (snapshot.tier) {
                    EntitlementTier.PREMIUM_ACTIVE ->
                        userStateDb.setPreference(
                            KEY_PREMIUM_UNTIL_MS, (nowMs + OFFLINE_PREMIUM_WINDOW_MS).toString()
                        )
                    EntitlementTier.GRACE_PERIOD ->
                        userStateDb.setPreference(
                            KEY_GRACE_UNTIL_MS, (nowMs + GRACE_WINDOW_MS).toString()
                        )
                    else -> Unit
                }
                if (userStateDb.preference(KEY_TRIAL_STARTED_AT) == null) {
                    userStateDb.setPreference(KEY_TRIAL_STARTED_AT, clockMs().toString())
                }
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
        val persistedTier = runCatching {
            EntitlementTier.valueOf(
                userStateDb.preference(KEY_TIER) ?: EntitlementTier.FREE_READER.name
            )
        }.getOrDefault(EntitlementTier.FREE_READER)
        when (persistedTier) {
            EntitlementTier.PREMIUM_ACTIVE -> {
                // M-04: persisted PREMIUM is trusted offline only until its
                // deadline. No deadline (pre-fix build) or an expired one
                // demotes to FREE_READER; the next online fetch re-grants.
                val untilMs = userStateDb.preference(KEY_PREMIUM_UNTIL_MS)?.toLongOrNull()
                if (untilMs != null && clockMs() < untilMs) {
                    _tier.value = EntitlementTier.PREMIUM_ACTIVE
                    _trialDaysRemaining.value = 0
                } else {
                    _tier.value = EntitlementTier.FREE_READER
                    _trialDaysRemaining.value = 0
                }
            }
            EntitlementTier.GRACE_PERIOD -> {
                val untilMs = userStateDb.preference(KEY_GRACE_UNTIL_MS)?.toLongOrNull()
                if (untilMs != null && clockMs() < untilMs) {
                    _tier.value = EntitlementTier.GRACE_PERIOD
                    _trialDaysRemaining.value = 0
                } else {
                    _tier.value = EntitlementTier.FREE_READER
                    _trialDaysRemaining.value = 0
                }
            }
            else -> {
                val startMs = persistedTrialStart()
                if (startMs != null && clockMs() < startMs + TRIAL_WINDOW_MS) {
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

    private fun persistedTrialStart(): Long? =
        userStateDb.preference(KEY_TRIAL_STARTED_AT)?.toLongOrNull()

    private fun persistTrialStart(atMs: Long) {
        userStateDb.setPreference(KEY_TRIAL_STARTED_AT, atMs.toString())
    }

    companion object {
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
