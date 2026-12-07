package com.sovereign.storyweaver.godot

import com.sovereign.storyweaver.domain.RoomPreset
import org.json.JSONObject

/**
 * WO-002 §1.3: the 3 free static room presets from manifests/assets_manifest.json.
 * [toJson] is the exact payload sent over the `on_mood_changed` signal;
 * `room_controller.gd` reads `light_hex` / `energy` / `weather` from it.
 */
object RoomPresets {
    val catalog: List<RoomPreset> = listOf(
        RoomPreset(presetKey = "cozy_hearth", lightHex = "#ffcf87", energy = 1.15f, weather = "clear"),
        RoomPreset(presetKey = "storm_candle", lightHex = "#8ecae6", energy = 0.85f, weather = "rain"),
        RoomPreset(presetKey = "sci_fi_deck", lightHex = "#67e8f9", energy = 0.95f, weather = "stars")
    )

    fun byKey(presetKey: String): RoomPreset? = catalog.firstOrNull { it.presetKey == presetKey }

    fun toJson(preset: RoomPreset): String =
        JSONObject()
            .put("preset_key", preset.presetKey)
            .put("light_hex", preset.lightHex)
            .put("energy", preset.energy.toDouble())
            .put("weather", preset.weather)
            .toString()

    /**
     * Deterministic startup check (WO-002 §1.3): every catalog preset must
     * resolve in the manifest — correct scene path that exists, parseable
     * light hex, positive energy. Returns human-readable errors; empty = OK.
     * [sceneExists] receives the manifest-relative scene path (e.g.
     * "rooms/cozy_study_2d.tscn").
     */
    fun validateManifest(manifestJson: String, sceneExists: (String) -> Boolean): List<String> {
        val errors = mutableListOf<String>()
        val presets = try {
            JSONObject(manifestJson).getJSONObject("room_presets")
        } catch (t: Throwable) {
            return listOf("assets_manifest.json: missing/invalid room_presets object (${t.message})")
        }
        catalog.forEach { preset ->
            val entry = presets.optJSONObject(preset.presetKey)
            if (entry == null) {
                errors += "preset '${preset.presetKey}' missing from manifest room_presets"
                return@forEach
            }
            val scene = entry.optString("scene", "")
            val sceneRel = scene.removePrefix("res://")
            if (sceneRel.isEmpty() || !sceneExists(sceneRel)) {
                errors += "preset '${preset.presetKey}': scene '$scene' does not resolve"
            }
            val lightHex = entry.optString("light_hex", "")
            if (!HEX_COLOR.matches(lightHex)) {
                errors += "preset '${preset.presetKey}': invalid light_hex '$lightHex'"
            }
            val energy = entry.optDouble("energy", Double.NaN)
            if (energy.isNaN() || energy <= 0.0) {
                errors += "preset '${preset.presetKey}': invalid energy $energy"
            }
            if (entry.optString("weather", "").isEmpty()) {
                errors += "preset '${preset.presetKey}': missing weather"
            }
        }
        return errors
    }

    private val HEX_COLOR = Regex("^#[0-9a-fA-F]{6}$")
}
