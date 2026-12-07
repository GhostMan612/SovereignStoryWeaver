package com.sovereign.storyweaver.godot

/**
 * WO-002 §2 thermal auto-stepdown. Mirrors android.os.PowerManager
 * thermal status constants (API 29+): NONE=0, LIGHT=1, MODERATE=2,
 * SEVERE=3, CRITICAL=4, EMERGENCY=5, SHUTDOWN=6.
 * At MODERATE or higher: cap Godot to 15 FPS and disable weather particles.
 * Otherwise: room default 30 FPS (project.godot run/max_fps), particles on.
 */
object ThermalPolicy {
    data class Decision(val fpsCap: Int, val disableParticles: Boolean)

    const val STATUS_MODERATE = 2
    const val DEFAULT_FPS_CAP = 30
    const val THROTTLED_FPS_CAP = 15

    fun evaluate(thermalStatus: Int): Decision =
        if (thermalStatus >= STATUS_MODERATE) {
            Decision(fpsCap = THROTTLED_FPS_CAP, disableParticles = true)
        } else {
            Decision(fpsCap = DEFAULT_FPS_CAP, disableParticles = false)
        }
}
