// Portions of this file are adapted from Mihon (https://github.com/mihonapp/mihon,
// main 3ba8b8d8), licensed under the Apache License, Version 2.0
// (https://www.apache.org/licenses/LICENSE-2.0). Adapted with attribution;
// see NOTICE at the repository root.
//
// Original source:
// - app/src/main/java/eu/kanade/presentation/more/onboarding/StorageStep.kt
//   (storage info text + full-width SAF picker button + help text + help
//   URL; completion observed from the storage preference)
// The Mihon source file carries no per-file license header; the
// repository-level Apache-2.0 license governs (verified 7 Dec 2026).
//
// Adaptations for StoryWeaver:
// - Pure Kotlin, no Compose/Android dependency: the completion rule is
//   unit-testable on the JVM. The composable step lives in SafOnboardingStep.kt.
// - Mihon onboards ONE storage folder; StoryWeaver onboards TWO — the
//   library folder and the shared model folder Documents/.Sovereign_GGUFs
//   (canonical shared GGUF store, Documents-based). Completion requires both.
// - The GGUF folder is picked directly (not its parent): a deliberate
//   minimal-grant choice — the grant covers only the model folder, not all
//   of Documents. The store adopts an existing folder; it never creates one.

package com.sovereign.storyweaver.ui

/** Which folder the onboarding still needs. */
enum class StoragePickStep {
    LIBRARY_FOLDER,
    GGUF_FOLDER,
}

/**
 * SAF onboarding completion, ported from Mihon's StorageStep shape: the step
 * is complete when the storage preference is set — here, when both folder
 * grants are recorded.
 */
data class StorageOnboardingState(
    val libraryFolderPicked: Boolean = false,
    val ggufFolderPicked: Boolean = false,
) {
    /** Complete only when both folders are picked. */
    val isComplete: Boolean
        get() = libraryFolderPicked && ggufFolderPicked

    /** The next folder the user still has to pick, in prompt order. */
    fun nextIncompleteStep(): StoragePickStep? = when {
        !libraryFolderPicked -> StoragePickStep.LIBRARY_FOLDER
        !ggufFolderPicked -> StoragePickStep.GGUF_FOLDER
        else -> null
    }

    companion object {
        /** Canonical shared GGUF store, as shown to the user. */
        const val GGUF_STORE_DISPLAY_PATH = "Documents/.Sovereign_GGUFs"
    }
}
