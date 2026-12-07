package com.sovereign.storyweaver.godot

import org.godotengine.godot.Godot
import org.godotengine.godot.GodotFragment
import org.godotengine.godot.plugin.GodotPlugin

/**
 * WO-002 §1.4 host fragment. Godot 4.3 registers plugins through
 * [GodotHost.getHostPlugins]; this fragment creates the single
 * [StoryWeaverGodotPlugin] and exposes it to the bridge wrapper.
 * [onPluginReady] fires once the main loop starts so the host can push
 * the persisted room preset and thermal mode into the scene.
 */
class StoryWeaverGodotFragment : GodotFragment() {

    companion object {
        /**
         * Process-level guard: the Godot engine can only be initialized once
         * per process. A second init (fragment re-created after Activity
         * recreation or remove/re-add) aborts natively (Scudo SIGABRT,
         * verified on B160V). Hosts must reuse this fragment instance and
         * pause via lifecycle caps instead of remove/re-add.
         */
        @Volatile
        var engineInitAttempted: Boolean = false
    }

    @Volatile
    var plugin: StoryWeaverGodotPlugin? = null
        private set

    @Volatile
    var onPluginReady: (() -> Unit)? = null

    /**
     * Engine pack discovery (core/config/project_settings.cpp _setup): on
     * Android the pack must be named via `--main-pack` with an ACCESS_RESOURCES
     * path inside the APK assets (validated in main.cpp). Without this the
     * engine aborts with "Couldn't load project data ... Is the .pck missing?"
     * even though assets/sovereign_room.pck is present. Filename must match
     * the exported pack in app/src/main/assets (kept STORED/uncompressed via
     * androidResources.noCompress so the engine can mmap it).
     */
    override fun getCommandLine(): MutableList<String> =
        mutableListOf("--main-pack", "res://sovereign_room.pck")

    override fun getHostPlugins(godot: Godot): MutableSet<GodotPlugin> {
        engineInitAttempted = true
        val created = StoryWeaverGodotPlugin(godot)
        plugin = created
        return mutableSetOf(created)
    }

    override fun onGodotMainLoopStarted() {
        super.onGodotMainLoopStarted()
        onPluginReady?.invoke()
    }
}
