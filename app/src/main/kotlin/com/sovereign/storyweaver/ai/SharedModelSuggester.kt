package com.sovereign.storyweaver.ai

import java.util.Locale

/**
 * Device-fit suggester (spec §6). Pure logic; the SAF store, loader, and UI
 * live with the other builders. It never downloads anything — it only says
 * which model fits and why.
 *
 * Ported from HuntingDog core/ai/SharedModelSuggester.kt (main 3602a6e).
 *
 * Fit math: estimated RAM = paramsB × 0.58 GiB + 256 MiB flat KV reserve.
 * The 0.58 GiB-per-1B-params rule of thumb is spec §6 (Q4_K_M ≈ 0.58 GB per
 * 1B params). The KV reserve is flat because per-model layer/hidden catalog
 * values are not available in v1, so the true per-model KV term
 * (n_ctx × layers × hidden × 2 bytes) cannot be computed — 256 MiB covers a
 * 1K–2K context on the catalog models with margin, and is documented here
 * rather than hidden.
 *
 * The tier cap comes from [HardwareTierAdvisor]: LITE_1B_Q4 caps at 2.0B
 * params, STANDARD_3B_Q4 at 3.5B. A model fits when estimated RAM is at most
 * half of total RAM AND paramsB is at most the tier cap. The cap is what
 * keeps a 3B model off a 4 GB phone: 3.0B × 0.58 GiB + 256 MiB ≈ 1.99 GiB
 * would squeak under the half-RAM limit, but 3.0B exceeds the 2.0B LITE cap.
 *
 * Preference order: smallest fitting VERIFIED present model, else smallest
 * fitting catalog entry, else fits=false with a plain reason naming the
 * blocker. Unrecognized or unverified present models are never suggested.
 * A verified present model whose paramsB is unknown (<= 0) is never
 * suggested either — fit cannot be proven for it.
 */
object SharedModelSuggester {
    /** Q4_K_M bytes per 1B params (spec §6 rule of thumb). */
    const val BYTES_PER_BILLION_PARAMS = 622_770_258L // 0.58 GiB, rounded
    const val KV_RESERVE_BYTES = 256L * 1024 * 1024
    const val LITE_MAX_PARAMS_B = 2.0
    const val STANDARD_MAX_PARAMS_B = 3.5

    /** Estimated runtime RAM for a model of [paramsB] billion params. */
    fun estimatedRamBytes(paramsB: Double): Long =
        (paramsB * BYTES_PER_BILLION_PARAMS + KV_RESERVE_BYTES).toLong()

    /**
     * Whether a model of [paramsB] billion params fits [hardware] (SPEC §6):
     * paramsB is positive, at most the tier cap, and estimated RAM is at most
     * half of total RAM. The tier cap is what keeps a 3B model off a 4 GB
     * phone. Also used per-model for the missing-model list (SPEC D14).
     */
    fun fitsModel(hardware: StoryWeaverHardware, paramsB: Double): Boolean {
        val tier = HardwareTierAdvisor.advise(hardware).tier ?: return false
        val cap = when (tier) {
            StoryWeaverModelTier.LITE_1B_Q4 -> LITE_MAX_PARAMS_B
            StoryWeaverModelTier.STANDARD_3B_Q4 -> STANDARD_MAX_PARAMS_B
        }
        return paramsB > 0 && paramsB <= cap && estimatedRamBytes(paramsB) <= hardware.totalRamBytes / 2
    }

    fun suggest(
        hardware: StoryWeaverHardware,
        present: List<SharedModelInfo>,
        catalog: List<SharedCatalogEntry> = SharedModelCatalog.entries
    ): SharedSuggestion {
        val advice = HardwareTierAdvisor.advise(hardware)
        val tier = advice.tier
            ?: return SharedSuggestion(info = null, catalog = null, expectedRamBytes = 0, reason = advice.reason, fits = false)
        val cap = when (tier) {
            StoryWeaverModelTier.LITE_1B_Q4 -> LITE_MAX_PARAMS_B
            StoryWeaverModelTier.STANDARD_3B_Q4 -> STANDARD_MAX_PARAMS_B
        }
        val ramLimit = hardware.totalRamBytes / 2
        fun fits(paramsB: Double): Boolean = fitsModel(hardware, paramsB)

        val fittingPresent = present
            .filter { it.recognized && it.verified && fits(it.paramsB) }
            .minWithOrNull(compareBy({ it.paramsB }, { it.name }))
        if (fittingPresent != null) {
            return SharedSuggestion(
                info = fittingPresent,
                catalog = null,
                expectedRamBytes = estimatedRamBytes(fittingPresent.paramsB),
                reason = "${fittingPresent.name} is already in the shared folder and verified; " +
                    "estimated ${formatGiB(estimatedRamBytes(fittingPresent.paramsB))} RAM on this device.",
                fits = true
            )
        }

        val fittingCatalog = catalog
            .filter { fits(it.paramsB) }
            .minWithOrNull(compareBy({ it.paramsB }, { it.name }))
        if (fittingCatalog != null) {
            return SharedSuggestion(
                info = null,
                catalog = fittingCatalog,
                expectedRamBytes = estimatedRamBytes(fittingCatalog.paramsB),
                reason = "${fittingCatalog.name} fits this device " +
                    "(estimated ${formatGiB(estimatedRamBytes(fittingCatalog.paramsB))} RAM); " +
                    "not present in the shared folder — download it.",
                fits = true
            )
        }

        val candidates = present
            .filter { it.recognized && it.verified && it.paramsB > 0 }
            .map { it.name to it.paramsB } + catalog.map { it.name to it.paramsB }
        val smallest = candidates.minByOrNull { it.second }
        val reason = if (smallest == null) {
            "No model is available to suggest on this device."
        } else {
            val blockers = buildList {
                if (smallest.second > cap) add("its ${smallest.second}B params exceed the ${tier.name} tier cap of ${cap}B")
                if (estimatedRamBytes(smallest.second) > ramLimit) {
                    add("it needs about ${formatGiB(estimatedRamBytes(smallest.second))} RAM, over the ${formatGiB(ramLimit)} limit")
                }
            }
            "No model fits this device: the smallest available model, ${smallest.first}, " +
                blockers.joinToString(" and ") + "."
        }
        return SharedSuggestion(info = null, catalog = null, expectedRamBytes = 0, reason = reason, fits = false)
    }

    private fun formatGiB(bytes: Long): String =
        String.format(Locale.US, "%.1f GiB", bytes.toDouble() / HardwareTierAdvisor.GIB)
}
