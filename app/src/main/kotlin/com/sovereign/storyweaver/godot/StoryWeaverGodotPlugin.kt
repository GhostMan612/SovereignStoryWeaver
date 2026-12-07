package com.sovereign.storyweaver.godot

import org.godotengine.godot.Godot
import org.godotengine.godot.plugin.GodotPlugin
import org.godotengine.godot.plugin.SignalInfo
import org.godotengine.godot.plugin.UsedByGodot

/**
 * WO-002 §1.2: Kotlin ↔ Godot bridge registered as `"StoryWeaverBridge"`.
 * Outbound signals are consumed by godot_room/scripts/room_controller.gd.
 * The inbound [requestVoiceTurn] is invoked from GDScript when the in-room
 * companion orb is tapped.
 */
class StoryWeaverGodotPlugin(godot: Godot) : GodotPlugin(godot) {

    /** Set by the bridge wrapper; invoked from the Godot thread via [requestVoiceTurn]. */
    @Volatile
    var onVoiceTurnRequested: (() -> Unit)? = null

    override fun getPluginName(): String = PLUGIN_NAME

    override fun getPluginSignals(): MutableSet<SignalInfo> = mutableSetOf(
        SignalInfo("on_mood_changed", String::class.java),
        SignalInfo("on_voice_amplitude", Float::class.java),
        SignalInfo("on_companion_state_changed", String::class.java),
        SignalInfo("on_thermal_mode", Integer::class.java, Boolean::class.java)
    )

    fun emitMoodChanged(presetJson: String) {
        emitSignal("on_mood_changed", presetJson)
    }

    fun emitVoiceAmplitude(rms: Float) {
        emitSignal("on_voice_amplitude", rms)
    }

    fun emitCompanionStateChanged(state: String) {
        emitSignal("on_companion_state_changed", state)
    }

    fun emitThermalMode(fpsCap: Int, disableParticles: Boolean) {
        emitSignal("on_thermal_mode", fpsCap, disableParticles)
    }

    /** Called from GDScript (room_controller orb tap). Runs on the Godot thread. */
    @UsedByGodot
    fun requestVoiceTurn() {
        onVoiceTurnRequested?.invoke()
    }

    companion object {
        const val PLUGIN_NAME = "StoryWeaverBridge"
    }
}
