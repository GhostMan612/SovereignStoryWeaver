package com.sovereign.storyweaver.godot

/**
 * WO-002 §2: 20 Hz RMS throttle. Voice amplitude updates arriving faster
 * than [minIntervalMs] (default 50 ms) are dropped so the JNI signal never
 * floods the Godot render thread. Pure logic — clock is injected by caller
 * (bridge passes SystemClock.uptimeMillis()) for deterministic JVM tests.
 */
class VoiceRmsThrottle(private val minIntervalMs: Long = DEFAULT_MIN_INTERVAL_MS) {
    private var lastEmitMs: Long = Long.MIN_VALUE / 2

    @Synchronized
    fun shouldEmit(nowMs: Long): Boolean {
        if (nowMs - lastEmitMs >= minIntervalMs) {
            lastEmitMs = nowMs
            return true
        }
        return false
    }

    fun reset() {
        synchronized(this) { lastEmitMs = Long.MIN_VALUE / 2 }
    }

    companion object {
        const val DEFAULT_MIN_INTERVAL_MS = 50L
    }
}
