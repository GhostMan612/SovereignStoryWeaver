package com.sovereign.storyweaver.ai

/**
 * One-time legacy migration (spec §9, D8) — RECORDED NO-OP for StoryWeaver.
 *
 * StoryWeaver has no legacy private-dir GGUF location: the app never shipped
 * a local model before WO-005, so there is no `GgufModelStore` dir, no
 * `ModelStorageManager` dir, and no model file to move. There is nothing to
 * migrate, and faking a migration (an empty plan presented as a completed
 * move, or a marker file claiming a move happened) would be a lie in the
 * record. This stub exists so the call site is explicit and the WO-005
 * acceptance row "migration" has a truthful answer: not applicable.
 *
 * If a future WO introduces a private-dir model location, that WO replaces
 * this stub with the real copy-verify-delete flow (port
 * HuntingDog core/ai/SharedGgufMigration.kt: copy, verify the copy, *then*
 * delete the original, *then* write the index entry — never in another
 * order). Until then, [pendingPlan] always returns an empty plan and
 * [NOT_APPLICABLE_REASON] names why.
 */
object SharedGgufMigration {

    const val NOT_APPLICABLE_REASON =
        "StoryWeaver shipped no local GGUF model before WO-005, so there is " +
            "no legacy private-dir model to migrate (spec §9 does not apply)."

    /** The plan the UI should prompt for: always empty — nothing to migrate. */
    fun pendingPlan(): MigrationPlan = MigrationPlan(candidates = emptyList())

    /** True when there is anything to migrate: always false in this app. */
    fun hasLegacyModels(): Boolean = false
}

/** The one-time migration prompt, as pure data (spec §9). Empty in this app. */
data class MigrationPlan(
    val candidates: List<LegacyMigrationCandidate>,
    val headers: Map<String, GgufHeader> = emptyMap()
)
