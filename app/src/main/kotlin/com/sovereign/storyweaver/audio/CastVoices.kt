package com.sovereign.storyweaver.audio

import com.sovereign.storyweaver.domain.NARRATOR_VOICE_PROFILE_ID

/**
 * m-03 mechanical resolution point: the voice profile for one sentence is the
 * user's per-character override when set, else the narrator default.
 *
 * Overrides come only from `book_cast_overrides` (user-configured rows) — no
 * character is auto-detected into a voice here. The cast-picker UI stays
 * gated on G-06 (dialogue voices may only be offered for characters already
 * introduced in unlocked text, otherwise the UI itself leaks existence).
 */
object CastVoices {

    fun voiceFor(speakerKey: String?, overrides: Map<String, String>): String {
        val key = speakerKey?.trim().orEmpty()
        if (key.isEmpty()) return NARRATOR_VOICE_PROFILE_ID
        return overrides[key]?.takeIf { it.isNotBlank() } ?: NARRATOR_VOICE_PROFILE_ID
    }
}
