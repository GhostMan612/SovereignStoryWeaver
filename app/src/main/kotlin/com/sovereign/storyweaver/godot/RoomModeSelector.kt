package com.sovereign.storyweaver.godot

enum class RoomMode { GODOT, COMPOSE_FALLBACK }

/**
 * WO-002 §2 low-RAM / Minimal Mode / init-failure fallback selection.
 * Pure decision so JVM tests cover every branch without Android classes:
 * ComposeFallbackRoomBridge wins whenever Minimal Mode is on, Godot init
 * previously failed, or total device RAM is below 3 GiB.
 */
object RoomModeSelector {
    const val LOW_RAM_THRESHOLD_BYTES: Long = 3L * 1024 * 1024 * 1024

    fun select(
        totalMemBytes: Long,
        minimalMode: Boolean,
        godotInitFailed: Boolean
    ): RoomMode =
        if (minimalMode || godotInitFailed || totalMemBytes < LOW_RAM_THRESHOLD_BYTES) {
            RoomMode.COMPOSE_FALLBACK
        } else {
            RoomMode.GODOT
        }
}
