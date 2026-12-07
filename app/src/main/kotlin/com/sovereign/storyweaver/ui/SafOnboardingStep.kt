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
// Adaptation: Mihon's step picks one storage folder; StoryWeaver's picks two
// (library folder + Documents/.Sovereign_GGUFs model folder), each with its
// own full-width picker button and picked-state label. The completion rule
// lives in StorageOnboardingState.kt (pure Kotlin, JVM-tested).

package com.sovereign.storyweaver.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp

/** Fallback help destination: the StoryWeaver repository (no help page exists yet). */
const val STORAGE_HELP_URL = "https://github.com/GhostMan612/SovereignStoryWeaver"

/**
 * SAF onboarding step, ported from Mihon's StorageStep: storage info text,
 * a full-width SAF picker button per folder, help text, and a help URL
 * button. Completion is observed from [state] by the caller — this step
 * never marks itself complete. Pass [onDismiss] to offer a "Later" escape;
 * dismissing without picking re-prompts on the next launch.
 */
@Composable
fun StorageOnboardingStep(
    state: StorageOnboardingState,
    onPickLibraryFolder: () -> Unit,
    onPickGgufFolder: () -> Unit,
    modifier: Modifier = Modifier,
    helpUrl: String = STORAGE_HELP_URL,
    onDismiss: (() -> Unit)? = null,
) {
    val uriHandler = LocalUriHandler.current
    Column(
        modifier = modifier.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "StoryWeaver keeps your books and AI models in folders you choose. " +
                "Pick a library folder for your books, and the shared model folder " +
                "(${StorageOnboardingState.GGUF_STORE_DISPLAY_PATH}) so narration can " +
                "find your on-device models.",
        )

        Button(
            modifier = Modifier.fillMaxWidth(),
            onClick = onPickLibraryFolder,
        ) {
            Text(
                if (state.libraryFolderPicked) "Library folder chosen ✓ — tap to change"
                else "Choose library folder"
            )
        }

        Button(
            modifier = Modifier.fillMaxWidth(),
            onClick = onPickGgufFolder,
        ) {
            Text(
                if (state.ggufFolderPicked) "Model folder chosen ✓ — tap to change"
                else "Choose model folder (.Sovereign_GGUFs)"
            )
        }

        HorizontalDivider(
            modifier = Modifier.padding(vertical = 8.dp),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )

        Text(
            "StoryWeaver only uses the folders you pick — it never scans your " +
                "whole device, and it never moves your books. If the model folder " +
                "does not exist yet, create it inside Documents first (e.g. via " +
                "the Files app), then pick it here."
        )
        Button(
            modifier = Modifier.fillMaxWidth(),
            onClick = { uriHandler.openUri(helpUrl) },
        ) {
            Text("How storage works")
        }

        if (onDismiss != null) {
            TextButton(
                modifier = Modifier.fillMaxWidth(),
                onClick = onDismiss,
            ) {
                Text("Later")
            }
        }
    }
}
