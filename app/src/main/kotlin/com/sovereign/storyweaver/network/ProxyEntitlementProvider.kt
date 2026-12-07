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
            EntitlementTier.PREMIUM_ACTIVE,
            EntitlementTier.GRACE_PERIOD -> {
                _tier.value = persistedTier
                _trialDaysRemaining.value = 0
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
        const val TRIAL_DAYS = 10
        const val DAY_MS = 86_400_000L
        const val TRIAL_WINDOW_MS = TRIAL_DAYS * DAY_MS
    }
}
