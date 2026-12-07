package com.sovereign.storyweaver.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.sovereign.storyweaver.domain.RoomPreset
import com.sovereign.storyweaver.godot.RoomPresets

private fun presetDisplayName(presetKey: String): String = when (presetKey) {
    "cozy_hearth" -> "Cozy Hearth"
    "storm_candle" -> "Storm Candle"
    "sci_fi_deck" -> "Sci-Fi Deck"
    else -> presetKey
}

/**
 * WO-002 §1.4: Virtual Room / Minimal Mode toggle + 3 free static presets,
 * kept out of the top bar in a compact bottom sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoomSettingsSheet(
    visible: Boolean,
    minimalMode: Boolean,
    selectedPresetKey: String,
    onMinimalModeChange: (Boolean) -> Unit,
    onPresetSelected: (RoomPreset) -> Unit,
    onOpenModels: () -> Unit = {},
    onDismiss: () -> Unit,
    voiceGain: Float = 1.0f,
    ambienceGain: Float = 0.8f,
    sfxGain: Float = 1.0f,
    voiceOnly: Boolean = false,
    nightMode: Boolean = false,
    onVoiceGainChange: (Float) -> Unit = {},
    onAmbienceGainChange: (Float) -> Unit = {},
    onSfxGainChange: (Float) -> Unit = {},
    onVoiceOnlyChange: (Boolean) -> Unit = {},
    onNightModeChange: (Boolean) -> Unit = {},
    trialTierLabel: String = "Free Reader",
    trialDaysRemaining: Int = 0,
    showDebugTrialToggle: Boolean = false,
    simulatedTrialActive: Boolean = false,
    onSimulatedTrialChange: (Boolean) -> Unit = {}
) {
    if (!visible) return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Virtual Room", style = MaterialTheme.typography.headlineSmall)

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Godot 4 virtual room", style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (minimalMode) {
                            "Minimal Mode on: static Compose backdrop, no Godot rendering."
                        } else {
                            "Reactive room renders behind the translucent reader."
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Switch(
                    checked = !minimalMode,
                    onCheckedChange = { onMinimalModeChange(!it) }
                )
            }

            HorizontalDivider()

            Text("Room preset", style = MaterialTheme.typography.titleSmall)
            RoomPresets.catalog.forEach { preset ->
                val selected = preset.presetKey == selectedPresetKey
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onPresetSelected(preset) }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    RadioButton(selected = selected, onClick = { onPresetSelected(preset) })
                    Box(
                        Modifier
                            .size(18.dp)
                            .background(
                                color = runCatching {
                                    Color(android.graphics.Color.parseColor(preset.lightHex))
                                }.getOrDefault(Color(0xFFFFCF87)),
                                shape = CircleShape
                            )
                    )
                    Column {
                        Text(presetDisplayName(preset.presetKey), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "${preset.weather} · light ${preset.lightHex}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
            HorizontalDivider()

            Text("Account / Trial", style = MaterialTheme.typography.titleSmall)
            Text(
                when {
                    trialTierLabel == "TRIAL_ACTIVE" ->
                        "10-Day Trial — $trialDaysRemaining days left"
                    trialTierLabel == "PREMIUM_ACTIVE" -> "Premium"
                    trialTierLabel == "GRACE_PERIOD" -> "Premium (grace period)"
                    else -> "Free Reader"
                },
                style = MaterialTheme.typography.bodyLarge
            )
            Text(
                "On Free Reader the onscreen reader, bookmarks, notes and room stay fully unlocked.",
                style = MaterialTheme.typography.bodySmall
            )
            if (showDebugTrialToggle) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Simulate trial (debug)", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "On = Trial Active, off = Expired revert to Free.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(
                        checked = simulatedTrialActive,
                        onCheckedChange = onSimulatedTrialChange
                    )
                }
            }

            HorizontalDivider()

            Text("Audio mixer", style = MaterialTheme.typography.titleSmall)
            GainSlider("Voice", voiceGain, onVoiceGainChange)
            GainSlider("Ambience", ambienceGain, onAmbienceGainChange)
            GainSlider("SFX", sfxGain, onSfxGainChange)

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Voice only", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Mute ambience bed and spot SFX.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Switch(checked = voiceOnly, onCheckedChange = onVoiceOnlyChange)
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Night Mode", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Clamp startle-class SFX (e.g. distant thunder).",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Switch(checked = nightMode, onCheckedChange = onNightModeChange)
            }

            HorizontalDivider()

            Text("Models", style = MaterialTheme.typography.titleSmall)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onOpenModels() }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column {
                    Text("On-device narration models", style = MaterialTheme.typography.bodyLarge)
                    Text(
                        "Shared .Sovereign_GGUFs folder, scanned models, download.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun GainSlider(label: String, value: Float, onValueChange: (Float) -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text("${(value * 100).toInt()}%", style = MaterialTheme.typography.bodySmall)
        }
        Slider(
            value = value.coerceIn(0f, 1f),
            onValueChange = onValueChange,
            valueRange = 0f..1f
        )
    }
}
