package com.sovereign.storyweaver.godot

import com.sovereign.storyweaver.domain.CompanionVisualState
import com.sovereign.storyweaver.domain.RoomPreset
import com.sovereign.storyweaver.domain.VirtualRoomBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Pure-Compose fallback implementation of VirtualRoomBridge.
 * Used during Phase 1 vertical slice, in Minimal Mode, or on low-RAM (<3 GB) devices.
 * Replaced/wrapped by StoryWeaverGodotPlugin once GodotFragment is mounted.
 */
class ComposeFallbackRoomBridge : VirtualRoomBridge {
    override val isGodotActive: Boolean = false

    private val _preset = MutableStateFlow(RoomPreset("cozy_hearth", "#ffcf87", 1.15f, "clear"))
    val activePreset: StateFlow<RoomPreset> = _preset.asStateFlow()

    private val _companionState = MutableStateFlow(CompanionVisualState.IDLE)
    val companionState: StateFlow<CompanionVisualState> = _companionState.asStateFlow()

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    override fun applyRoomPreset(preset: RoomPreset) { _preset.value = preset }
    override fun updateVoiceAmplitude(rms: Float) { _amplitude.value = rms.coerceIn(0f, 1f) }
    override fun setCompanionState(state: CompanionVisualState) { _companionState.value = state }
    override fun pauseRendering() { /* no-op in Compose fallback */ }
    override fun resumeRendering() { /* no-op in Compose fallback */ }
}
