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
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.sovereign.storyweaver.audio.VoiceProfile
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
/** One cast-picker row: an introduced character and its chosen voice (null = narrator). */
data class CastVoiceRow(
    val characterKey: String,
    val displayName: String,
    val voiceProfileId: String?
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RoomSettingsSheet(
    visible: Boolean,
    minimalMode: Boolean,
    selectedPresetKey: String,
    onMinimalModeChange: (Boolean) -> Unit,
    onPresetSelected: (RoomPreset) -> Unit,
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
    onSimulatedTrialChange: (Boolean) -> Unit = {},
    storageState: StorageOnboardingState = StorageOnboardingState(),
    onPickLibraryFolder: () -> Unit = {},
    onPickGgufFolder: () -> Unit = {},
    onOpenModels: () -> Unit = {},
    themeProfileKey: String = "day",
    typography: TypographySettings = TypographySettings(),
    footerSettings: FooterSettings = FooterSettings(),
    onThemeProfileSelected: (ReadingThemeProfile) -> Unit = {},
    onTypographyChange: (TypographySettings) -> Unit = {},
    onFooterSettingsChange: (FooterSettings) -> Unit = {},
    // WO-010: optional Google Sign-In. The free reader never sees a prompt;
    // the row only appears when sign-in is configured (client id present).
    signedInEmail: String? = null,
    signInAvailable: Boolean = false,
    onSignIn: () -> Unit = {},
    onSignOut: () -> Unit = {},
    // Play Billing: upgrade entry point (hidden unless signed in and configured).
    billingAvailable: Boolean = false,
    onPurchasePlan: (String) -> Unit = {},
    // Cast picker: only characters already introduced in unlocked text (G-06).
    castRows: List<CastVoiceRow> = emptyList(),
    castVoiceProfiles: List<VoiceProfile> = emptyList(),
    onCastVoiceChange: (characterKey: String, voiceProfileId: String?) -> Unit = { _, _ -> },
    // Listen mode (Copy-B3): sleep timer, stops at a sentence boundary.
    sleepTimerLabel: String? = null,
    onSleepTimerSelected: (Int) -> Unit = {},
    onSleepTimerOff: () -> Unit = {},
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

            Text("Reading theme", style = MaterialTheme.typography.titleSmall)
            ReadingThemeProfiles.ALL.forEach { profile ->
                val selected = profile.key == themeProfileKey
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onThemeProfileSelected(profile) }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    RadioButton(selected = selected, onClick = { onThemeProfileSelected(profile) })
                    Box(
                        Modifier
                            .size(18.dp)
                            .background(
                                color = Color(profile.colors.background),
                                shape = CircleShape
                            )
                    )
                    Text(profile.displayName, style = MaterialTheme.typography.bodyLarge)
                }
            }

            Text("Typography", style = MaterialTheme.typography.titleSmall)
            StepperRow(
                label = "Line spacing",
                valueText = "${typography.coercedLineSpacingPercent}%",
                onDecrease = {
                    onTypographyChange(
                        typography.copy(lineSpacingPercent = typography.lineSpacingPercent - 10)
                    )
                },
                onIncrease = {
                    onTypographyChange(
                        typography.copy(lineSpacingPercent = typography.lineSpacingPercent + 10)
                    )
                },
            )
            StepperRow(
                label = "Font size",
                valueText = "${typography.coercedFontSizeSp.toInt()} sp",
                onDecrease = {
                    onTypographyChange(
                        typography.copy(fontSizeSp = typography.fontSizeSp - 1f)
                    )
                },
                onIncrease = {
                    onTypographyChange(
                        typography.copy(fontSizeSp = typography.fontSizeSp + 1f)
                    )
                },
            )
            SettingToggleRow(
                label = "Hyphenation",
                checked = typography.hyphenation,
                onCheckedChange = { onTypographyChange(typography.copy(hyphenation = it)) },
            )
            Text("Publisher styling (CSS)", style = MaterialTheme.typography.titleSmall)
            SettingToggleRow(
                label = "Obey publisher font",
                checked = typography.cssObedience.obeyFont,
                onCheckedChange = {
                    onTypographyChange(
                        typography.copy(cssObedience = typography.cssObedience.copy(obeyFont = it))
                    )
                },
            )
            SettingToggleRow(
                label = "Obey publisher font size",
                checked = typography.cssObedience.obeyFontSize,
                onCheckedChange = {
                    onTypographyChange(
                        typography.copy(cssObedience = typography.cssObedience.copy(obeyFontSize = it))
                    )
                },
            )
            SettingToggleRow(
                label = "Obey publisher line height",
                checked = typography.cssObedience.obeyLineHeight,
                onCheckedChange = {
                    onTypographyChange(
                        typography.copy(cssObedience = typography.cssObedience.copy(obeyLineHeight = it))
                    )
                },
            )
            SettingToggleRow(
                label = "Obey publisher margins",
                checked = typography.cssObedience.obeyMargins,
                onCheckedChange = {
                    onTypographyChange(
                        typography.copy(cssObedience = typography.cssObedience.copy(obeyMargins = it))
                    )
                },
            )

            Text("Footer", style = MaterialTheme.typography.titleSmall)
            FooterProgressMode.entries.forEach { mode ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onFooterSettingsChange(footerSettings.copy(progressMode = mode)) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    RadioButton(
                        selected = footerSettings.progressMode == mode,
                        onClick = { onFooterSettingsChange(footerSettings.copy(progressMode = mode)) }
                    )
                    Text(
                        when (mode) {
                            FooterProgressMode.PAGES -> "Pages"
                            FooterProgressMode.PERCENT -> "Percent"
                            FooterProgressMode.BOTH -> "Pages + percent"
                        },
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            }
            SettingToggleRow(
                label = "Show clock in footer",
                checked = footerSettings.showClock,
                onCheckedChange = { onFooterSettingsChange(footerSettings.copy(showClock = it)) },
            )
            SettingToggleRow(
                label = "Show battery in footer",
                checked = footerSettings.showBattery,
                onCheckedChange = { onFooterSettingsChange(footerSettings.copy(showBattery = it)) },
            )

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
            if (signedInEmail != null) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Signed in", style = MaterialTheme.typography.titleSmall)
                        Text(signedInEmail, style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = onSignOut) { Text("Sign out") }
                }
            } else if (signInAvailable) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Google account", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Optional: only needed for the 10-day trial and cloud voice/Q&A. Reading stays free and prompt-free.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    TextButton(onClick = onSignIn) { Text("Sign in") }
                }
            }
            if (signedInEmail != null && billingAvailable) {
                Text(
                    "Premium (verified by the proxy, never by the app):",
                    style = MaterialTheme.typography.bodySmall
                )
                Row {
                    TextButton(onClick = { onPurchasePlan("standard") }) {
                        Text("Upgrade Standard")
                    }
                    TextButton(onClick = { onPurchasePlan("ultra") }) {
                        Text("Upgrade Ultra")
                    }
                }
            }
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

            if (castRows.isNotEmpty()) {
                HorizontalDivider()
                Text("Character voices", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Only characters already met in the text you have read are listed.",
                    style = MaterialTheme.typography.bodySmall
                )
                castRows.forEach { row ->
                    val currentName = row.voiceProfileId?.let { id ->
                        castVoiceProfiles.firstOrNull { it.id == id }?.displayName ?: id
                    } ?: "Narrator"
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(row.displayName, style = MaterialTheme.typography.bodyLarge)
                            Text(currentName, style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = {
                            val currentIdx = castVoiceProfiles.indexOfFirst {
                                it.id == row.voiceProfileId
                            }
                            val next = if (currentIdx >= castVoiceProfiles.lastIndex) {
                                null
                            } else {
                                castVoiceProfiles.getOrNull(currentIdx + 1)
                            }
                            onCastVoiceChange(row.characterKey, next?.id)
                        }) { Text("Change") }
                    }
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

            Column(Modifier.fillMaxWidth()) {
                Text("Sleep timer", style = MaterialTheme.typography.titleSmall)
                Text(
                    sleepTimerLabel ?: "Off - stops at a sentence boundary, never mid-sentence.",
                    style = MaterialTheme.typography.bodySmall
                )
                Row {
                    listOf(15, 30, 60).forEach { minutes ->
                        TextButton(onClick = { onSleepTimerSelected(minutes) }) {
                            Text("${minutes}m")
                        }
                    }
                    if (sleepTimerLabel != null) {
                        TextButton(onClick = onSleepTimerOff) { Text("Off") }
                    }
                }
            }

            HorizontalDivider()

            Text("Storage folders", style = MaterialTheme.typography.titleSmall)
            StorageOnboardingStep(
                state = storageState,
                onPickLibraryFolder = onPickLibraryFolder,
                onPickGgufFolder = onPickGgufFolder,
            )
            TextButton(onClick = onOpenModels) { Text("Models — shared folder, downloads, loaded model") }

            HorizontalDivider()

            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SettingToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun StepperRow(
    label: String,
    valueText: String,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        TextButton(onClick = onDecrease) { Text("−") }
        Text(valueText, style = MaterialTheme.typography.bodyLarge)
        TextButton(onClick = onIncrease) { Text("+") }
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
