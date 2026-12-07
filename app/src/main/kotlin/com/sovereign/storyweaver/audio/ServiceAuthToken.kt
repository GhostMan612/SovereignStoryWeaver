package com.sovereign.storyweaver.audio

import java.security.SecureRandom

/**
 * m-02: per-process random token proving a playback-service intent came
 * from this app.
 *
 * `StoryPlaybackService` is `exported=true` (required for the
 * `MediaSessionService` intent-filter), but its custom actions
 * (`ACTION_SPEAK_TEXT`, `ACTION_LOAD_BOOK`, `ACTION_SEEK_ORDER`, …) had no
 * caller check — any app on the device could start the service and make
 * StoryWeaver speak arbitrary text or jump narration. `Binder.getCallingUid()`
 * is unreliable in `onStartCommand`, so the check is a token instead:
 * [PlaybackCoordinator.send] attaches [token] to every intent it sends,
 * and the service rejects custom actions whose token does not match.
 *
 * The token is generated once per process from `SecureRandom` (128 bits,
 * hex) and is never written to disk — only ever carried in Intent extras
 * inside this process. Another app would have to guess it. Intents that
 * are not one of the service's custom actions (e.g. the MediaSession
 * surface) are unaffected by the check.
 *
 * Pure Kotlin (no Android dependency) so it is JVM-testable.
 */
object ServiceAuthToken {
    val token: String by lazy {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        bytes.joinToString("") { "%02x".format(it) }
    }

    fun isValid(candidate: String?): Boolean = candidate != null && candidate == token
}
