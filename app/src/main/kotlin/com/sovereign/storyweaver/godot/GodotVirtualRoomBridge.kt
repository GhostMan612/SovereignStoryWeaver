package com.sovereign.storyweaver.godot

import android.os.SystemClock
import com.sovereign.storyweaver.domain.CompanionVisualState
import com.sovereign.storyweaver.domain.RoomPreset
import com.sovereign.storyweaver.domain.VirtualRoomBridge

/**
 * WO-002 §1.2: [VirtualRoomBridge] backed by Godot via [StoryWeaverGodotPlugin].
 * The plugin instance is created by the fragment when the native Godot
 * instance exists, hence the lazy [pluginProvider]. Rendering pause/resume
 * is owned by the host Activity via Fragment lifecycle caps (WO-002 §2
 * screen-off suspension), so [pauseRendering]/[resumeRendering] are no-ops
 * here by design.
 */
class GodotVirtualRoomBridge(
    private val pluginProvider: () -> StoryWeaverGodotPlugin?
) : VirtualRoomBridge {

    private val rmsThrottle = VoiceRmsThrottle()

    @Volatile
    var onVoiceTurnRequested: (() -> Unit)? = null

    override val isGodotActive: Boolean
        get() = activePlugin() != null

    override fun applyRoomPreset(preset: RoomPreset) {
        // Signals emitted before native registration throw IllegalArgumentException
        // inside GodotPlugin (logged + swallowed there); guard anyway and rely
        // on the host re-pushing state from onGodotMainLoopStarted.
        runCatching { activePlugin()?.emitMoodChanged(RoomPresets.toJson(preset)) }
    }

    override fun updateVoiceAmplitude(rms: Float) {
        if (!rmsThrottle.shouldEmit(SystemClock.uptimeMillis())) return
        runCatching { activePlugin()?.emitVoiceAmplitude(rms.coerceIn(0f, 1f)) }
    }

    override fun setCompanionState(state: CompanionVisualState) {
        runCatching { activePlugin()?.emitCompanionStateChanged(state.name) }
    }

    override fun pauseRendering() {
        // Host-owned: MainActivity caps the fragment lifecycle at CREATED on stop.
    }

    override fun resumeRendering() {
        // Host-owned: MainActivity restores RESUMED cap on start.
    }

    /** WO-002 §2 thermal stepdown, forwarded to GDScript (`Engine.max_fps` + particles). */
    fun setThermalMode(decision: ThermalPolicy.Decision) {
        runCatching { activePlugin()?.emitThermalMode(decision.fpsCap, decision.disableParticles) }
    }

    /** Wires the orb-tap callback into the plugin once it exists. Returns plugin or null. */
    fun activePlugin(): StoryWeaverGodotPlugin? {
        val plugin = pluginProvider() ?: return null
        plugin.onVoiceTurnRequested = { onVoiceTurnRequested?.invoke() }
        return plugin
    }
}
