package com.sovereign.storyweaver

import com.sovereign.storyweaver.domain.RoomPreset
import com.sovereign.storyweaver.godot.ComposeFallbackRoomBridge
import com.sovereign.storyweaver.godot.RoomMode
import com.sovereign.storyweaver.godot.RoomModeSelector
import com.sovereign.storyweaver.godot.RoomPresets
import com.sovereign.storyweaver.godot.ThermalPolicy
import com.sovereign.storyweaver.godot.VoiceRmsThrottle
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** WO-002 exit criteria #1: preset JSON, 20 Hz throttle, thermal, low-RAM selection, manifest. */
class GodotRoomBridgeTest {

    @Test
    fun presetJsonSerializationMatchesGdScriptContract() {
        val cozy = RoomPresets.byKey("cozy_hearth")!!
        val json = JSONObject(RoomPresets.toJson(cozy))
        assertEquals("cozy_hearth", json.getString("preset_key"))
        assertEquals("#ffcf87", json.getString("light_hex"))
        assertEquals(1.15, json.getDouble("energy"), 0.001)
        assertEquals("clear", json.getString("weather"))

        val storm = RoomPresets.byKey("storm_candle")!!
        assertEquals("rain", JSONObject(RoomPresets.toJson(storm)).getString("weather"))

        val deck = RoomPresets.byKey("sci_fi_deck")!!
        assertEquals("#67e8f9", JSONObject(RoomPresets.toJson(deck)).getString("light_hex"))
        assertEquals(0.95, JSONObject(RoomPresets.toJson(deck)).getDouble("energy"), 0.001)
    }

    @Test
    fun rmsThrottleEnforces20Hz() {
        val throttle = VoiceRmsThrottle()
        assertTrue(throttle.shouldEmit(nowMs = 1_000))
        assertFalse("49 ms later must be dropped", throttle.shouldEmit(nowMs = 1_049))
        assertTrue("50 ms later must pass", throttle.shouldEmit(nowMs = 1_050))
        assertFalse(throttle.shouldEmit(nowMs = 1_099))
        assertTrue(throttle.shouldEmit(nowMs = 1_100))
    }

    @Test
    fun thermalPolicyStepsDownAtModerate() {
        assertEquals(ThermalPolicy.Decision(30, false), ThermalPolicy.evaluate(0))
        assertEquals(ThermalPolicy.Decision(30, false), ThermalPolicy.evaluate(1))
        assertEquals(ThermalPolicy.Decision(15, true), ThermalPolicy.evaluate(2))
        assertEquals(ThermalPolicy.Decision(15, true), ThermalPolicy.evaluate(3))
        assertEquals(ThermalPolicy.Decision(15, true), ThermalPolicy.evaluate(6))
    }

    @Test
    fun roomModeSelectorFallsBackBelow3GiBOrOnMinimalOrInitFailure() {
        val giB = 1024L * 1024 * 1024
        assertEquals(
            RoomMode.GODOT,
            RoomModeSelector.select(totalMemBytes = 4 * giB, minimalMode = false, godotInitFailed = false)
        )
        assertEquals(
            RoomMode.GODOT,
            RoomModeSelector.select(totalMemBytes = 3 * giB, minimalMode = false, godotInitFailed = false)
        )
        assertEquals(
            RoomMode.COMPOSE_FALLBACK,
            RoomModeSelector.select(totalMemBytes = 2 * giB, minimalMode = false, godotInitFailed = false)
        )
        assertEquals(
            RoomMode.COMPOSE_FALLBACK,
            RoomModeSelector.select(totalMemBytes = 3 * giB - 1, minimalMode = false, godotInitFailed = false)
        )
        assertEquals(
            RoomMode.COMPOSE_FALLBACK,
            RoomModeSelector.select(totalMemBytes = 8 * giB, minimalMode = true, godotInitFailed = false)
        )
        assertEquals(
            RoomMode.COMPOSE_FALLBACK,
            RoomModeSelector.select(totalMemBytes = 8 * giB, minimalMode = false, godotInitFailed = true)
        )
    }

    @Test
    fun manifestPresetsResolveAgainstGodotRoomFiles() {
        val manifestJson = RepoPaths.repoFile("manifests/assets_manifest.json").readText()
        val errors = RoomPresets.validateManifest(manifestJson) { sceneRel ->
            File(RepoPaths.root, "godot_room").resolve(sceneRel).exists()
        }
        assertTrue("manifest must validate cleanly: $errors", errors.isEmpty())

        // Negative control: unresolvable scenes must be reported per preset.
        val broken = RoomPresets.validateManifest(manifestJson) { false }
        assertEquals(3, broken.size)
    }

    @Test
    fun exportedRoomPackExistsWithinSizeBudgetAndManifestParityHolds() {
        val pck = RepoPaths.assetFile("sovereign_room.pck")
        assertTrue("sovereign_room.pck must be exported into APK assets", pck.exists())
        assertTrue("pack ${pck.length()}B must be <= 6 MB", pck.length() in 1..6_000_000)

        assertEquals(
            RepoPaths.repoFile("manifests/assets_manifest.json").readText(),
            RepoPaths.assetFile("manifests/assets_manifest.json").readText()
        )
    }

    @Test
    fun composeFallbackBridgeRemainsIntact() {
        val bridge = ComposeFallbackRoomBridge()
        assertFalse(bridge.isGodotActive)
        bridge.applyRoomPreset(RoomPreset("storm_candle", "#8ecae6", 0.85f, "rain"))
        assertEquals("storm_candle", bridge.activePreset.value.presetKey)
        bridge.updateVoiceAmplitude(2.0f)
        assertEquals(1.0f, bridge.amplitude.value, 0.001f)
    }
}
