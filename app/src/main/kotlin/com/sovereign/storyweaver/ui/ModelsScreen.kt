package com.sovereign.storyweaver.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sovereign.storyweaver.ai.DownloadState
import com.sovereign.storyweaver.ai.GrantState
import com.sovereign.storyweaver.ai.MissingReason
import com.sovereign.storyweaver.ai.ModelsUiState
import com.sovereign.storyweaver.ai.SharedCatalogEntry
import com.sovereign.storyweaver.ai.SharedModelCatalog
import com.sovereign.storyweaver.ai.SharedModelInfo

/**
 * WO-005 Models screen (Settings → Models): the shared GGUF store at
 * `/storage/emulated/0/Documents/.Sovereign_GGUFs`, scanned models +
 * verified state, the device-fit suggestion, download, Change folder,
 * Rescan.
 *
 * SAF onboarding, stated plainly on the screen: the user picks the
 * `.Sovereign_GGUFs` folder itself, inside Documents. If the folder does
 * not exist yet, the screen tells the user to create it with the Files app
 * inside Documents first, then come back and pick it. The app never
 * creates a folder elsewhere and never falls back to any other parent.
 *
 * An unverified model loads only after a dialog naming the file and its
 * SHA-256 (spec §11); the confirmation is resolved here, before the load
 * call — the loader never prompts by itself.
 */
@Composable
fun ModelsScreen(
    state: ModelsUiState,
    catalog: List<SharedCatalogEntry> = SharedModelCatalog.entries,
    onPickFolderClick: () -> Unit,
    onChangeFolderClick: () -> Unit,
    onRescanClick: () -> Unit,
    onLoadModelClick: (SharedModelInfo, confirmUnknownHash: Boolean) -> Unit,
    onUnloadModelClick: () -> Unit,
    onDownloadClick: (SharedCatalogEntry) -> Unit,
    onCancelDownloadClick: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var pendingConfirm by remember { mutableStateOf<SharedModelInfo?>(null) }

    fun requestLoad(info: SharedModelInfo) {
        if (info.verified) {
            onLoadModelClick(info, false)
        } else {
            pendingConfirm = info
        }
    }

    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Models", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "On-device narration models",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                TextButton(onClick = onBack) { Text("Back") }
            }
            HorizontalDivider()

            LazyColumn(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // --- Folder / grant ---
                item {
                    when (state.grantState) {
                        GrantState.NONE -> {
                            Text(
                                "Your Sovereign apps share one model folder so you download " +
                                    "each model once. The folder is the hidden folder " +
                                    ".Sovereign_GGUFs inside Documents — " +
                                    "Documents/.Sovereign_GGUFs. Pick that exact folder so " +
                                    "all your Sovereign apps use the same models.",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Text(
                                "Pick the .Sovereign_GGUFs folder itself, inside Documents. " +
                                    "If it does not exist yet, create it with your Files app " +
                                    "inside Documents first, then come back and pick it.",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Button(
                                onClick = onPickFolderClick,
                                modifier = Modifier.padding(top = 8.dp)
                            ) { Text("Choose model folder") }
                        }
                        GrantState.LOST -> {
                            Text(
                                "Permission to the model folder was lost (revoked, or app " +
                                    "data was cleared). The app already checked for a saved " +
                                    "permission and found none. Pick the folder again — " +
                                    "nothing was downloaded privately.",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Button(
                                onClick = onPickFolderClick,
                                modifier = Modifier.padding(top = 8.dp)
                            ) { Text("Choose model folder again") }
                        }
                        GrantState.MISSING -> {
                            Text(
                                "The model folder could not be found. It may have been " +
                                    "renamed, moved, or deleted in the Files app. Your " +
                                    "models are still on the device if the folder was only " +
                                    "renamed — rename it back to .Sovereign_GGUFs inside " +
                                    "Documents, then pick it again. The app never creates " +
                                    "a second folder on its own.",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Button(
                                onClick = onPickFolderClick,
                                modifier = Modifier.padding(top = 8.dp)
                            ) { Text("Choose model folder again") }
                        }
                        GrantState.OK -> {
                            Text(
                                state.folderLabel ?: ".Sovereign_GGUFs",
                                style = MaterialTheme.typography.titleMedium
                            )
                            if (!state.inDocuments) {
                                Text(
                                    "This folder is not inside Documents, so other " +
                                        "Sovereign apps will not see these models. Pick the " +
                                        ".Sovereign_GGUFs folder inside Documents to share " +
                                        "models between apps.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(top = 8.dp)
                            ) {
                                OutlinedButton(onClick = onChangeFolderClick) { Text("Change folder") }
                                OutlinedButton(onClick = onRescanClick, enabled = !state.busy) { Text("Rescan") }
                            }
                            Text(
                                if (state.runtimeAvailable) {
                                    "Native runtime: available."
                                } else {
                                    "Native runtime: unavailable on this build — narration " +
                                        "stays on device TTS until the native library ships."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                            if (state.loadedFile != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(top = 4.dp)
                                ) {
                                    Text(
                                        "Loaded for narration: ${state.loadedFile}",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = onUnloadModelClick) { Text("Unload") }
                                }
                            }
                        }
                    }
                }

                // --- Status ---
                if (state.busy) {
                    item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                }
                if (state.error != null) {
                    item {
                        Text(
                            state.error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
                if (state.info != null) {
                    item {
                        Text(state.info, style = MaterialTheme.typography.bodySmall)
                    }
                }
                state.download?.let { download ->
                    if (download is DownloadState.Downloading) {
                        item {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    "Downloading ${download.file}… " +
                                        formatBytes(download.downloadedBytes) +
                                        if (download.totalBytes > 0) " of ${formatBytes(download.totalBytes)}" else "",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                if (download.totalBytes > 0) {
                                    LinearProgressIndicator(
                                        progress = download.downloadedBytes.toFloat() / download.totalBytes,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                } else {
                                    LinearProgressIndicator(Modifier.fillMaxWidth())
                                }
                                OutlinedButton(onClick = onCancelDownloadClick) { Text("Cancel download") }
                            }
                        }
                    }
                }

                // --- Suggestion ---
                if (state.grantState == GrantState.OK) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Suggestion", style = MaterialTheme.typography.titleMedium)
                            val suggestion = state.suggestion
                            if (suggestion == null) {
                                Text("No suggestion yet.", style = MaterialTheme.typography.bodySmall)
                            } else {
                                Text(suggestion.reason, style = MaterialTheme.typography.bodySmall)
                                val toDownload = suggestion.catalog
                                if (toDownload != null) {
                                    if (toDownload.sourceUrl.isNotBlank() && toDownload.expectedSha256 != null) {
                                        Button(
                                            onClick = { onDownloadClick(toDownload) },
                                            enabled = state.download == null && !state.busy
                                        ) { Text("Download ${toDownload.name} (${formatBytes(toDownload.approxBytes)})") }
                                    } else {
                                        Text(
                                            "No verified download is pinned for ${toDownload.name} yet — " +
                                                "a publisher build must be chosen first. The model " +
                                                "can still be placed in the folder by hand.",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // --- Missing models (SPEC D14) ---
                    if (state.missingModels.isNotEmpty()) {
                        item { Text("Missing models", style = MaterialTheme.typography.titleMedium) }
                        items(state.missingModels, key = { it.entry.file }) { missing ->
                            val entry = missing.entry
                            val downloadable = entry.sourceUrl.isNotBlank() && entry.expectedSha256 != null
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        entry.name + if (missing.recommended) " — Recommended" else "",
                                        style = MaterialTheme.typography.titleSmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (downloadable && missing.fits) {
                                        Button(
                                            onClick = { onDownloadClick(entry) },
                                            enabled = state.download == null && !state.busy
                                        ) { Text("Download") }
                                    }
                                }
                                Text(
                                    "${formatBytes(entry.approxBytes)} · estimated " +
                                        "${formatBytes(missing.expectedRamBytes)} RAM · " +
                                        if (missing.fits) "fits this device" else "does not fit this device",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    if (missing.reason == MissingReason.ABSENT) {
                                        "Not in the shared folder."
                                    } else {
                                        "In the folder but wrong size or hash — re-download to replace it."
                                    },
                                    style = MaterialTheme.typography.bodySmall
                                )
                                if (!downloadable) {
                                    Text(
                                        "No verified download is pinned for ${entry.name} yet — " +
                                            "a publisher build must be chosen first. The model " +
                                            "can still be placed in the folder by hand.",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                } else if (!missing.fits) {
                                    Text(
                                        "Download is disabled: this model does not fit this device.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                            HorizontalDivider()
                        }
                    }

                    // --- Models in the folder ---
                    item { Text("In the shared folder", style = MaterialTheme.typography.titleMedium) }
                    if (state.models.isEmpty() && state.unrecognized.isEmpty()) {
                        item {
                            Text(
                                "No model files yet. Download the suggested model above, or " +
                                    "copy a .gguf file into the folder with your Files app.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    } else {
                        items(state.models, key = { it.file }) { info ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(info.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                    val isLoaded = state.loadedFile == info.file
                                    if (isLoaded) {
                                        Text("Loaded", style = MaterialTheme.typography.bodySmall)
                                    } else {
                                        TextButton(
                                            onClick = { requestLoad(info) },
                                            enabled = !state.busy && state.download == null
                                        ) { Text("Load") }
                                    }
                                }
                                Text(
                                    "${info.file} · ${info.quant} · ${info.paramsB}B params · ${formatBytes(info.bytes)}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    if (info.verified) "Verified (SHA-256 matches the index or catalog)." else "Not verified — loading asks for confirmation first.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (info.verified) MaterialTheme.colorScheme.onSurfaceVariant
                                    else MaterialTheme.colorScheme.error
                                )
                            }
                            HorizontalDivider()
                        }
                        if (state.unrecognized.isNotEmpty()) {
                            item {
                                Text(
                                    "Unrecognized files (listed, never loaded): " +
                                        state.unrecognized.joinToString(", "),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }

                    // --- Catalog note ---
                    item {
                        Text(
                            "Catalog: Qwen3.5-0.8B and LFM3-1.7B are the only models this " +
                                "app recommends on a 4 GB phone. Larger models are never " +
                                "suggested here — they do not fit.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }

    // Unknown-hash confirmation (spec §11): names the file and its hash.
    val confirm = pendingConfirm
    if (confirm != null) {
        AlertDialog(
            onDismissRequest = { pendingConfirm = null },
            title = { Text("Load an unverified model?") },
            text = {
                Text(
                    "“${confirm.file}” is not in the model index or catalog, so it has " +
                        "no trusted hash to check against.\n\n" +
                        "SHA-256: ${confirm.sha256.ifBlank { "unknown" }}\n\n" +
                        "Only load it if you put this file in the folder yourself and " +
                        "trust where it came from."
                )
            },
            confirmButton = {
                Button(onClick = {
                    pendingConfirm = null
                    onLoadModelClick(confirm, true)
                }) { Text("Load anyway") }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirm = null }) { Text("Cancel") }
            }
        )
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return "%.1f KB".format(kb)
    val mb = kb / 1024.0
    if (mb < 1024) return "%.1f MB".format(mb)
    return "%.2f GB".format(mb / 1024.0)
}
