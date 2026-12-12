package com.sovereign.storyweaver.audio

import com.sovereign.storyweaver.domain.NARRATOR_VOICE_PROFILE_ID
import org.json.JSONObject

/** One provider-agnostic voice from manifests/voice_profiles.json. */
data class VoiceProfile(
    val id: String,
    val displayName: String,
    val role: String
)

/**
 * Parses the bundled voice manifest for the cast picker. Unknown or malformed
 * input degrades to the built-in narrator/cast fallback - never a crash.
 */
object VoiceProfileCatalog {

    val FALLBACK: List<VoiceProfile> = listOf(
        VoiceProfile(NARRATOR_VOICE_PROFILE_ID, "Hearth (Warm Baritone)", "narrator"),
        VoiceProfile("narrator_clear_alto", "Quill (Clear Alto)", "narrator"),
        VoiceProfile("cast_expressive_tenor", "Ember (Expressive Tenor)", "character"),
        VoiceProfile("cast_crisp_soprano", "Lark (Crisp Soprano)", "character")
    )

    fun parse(json: String): List<VoiceProfile> {
        val parsed = runCatching {
            val profiles = JSONObject(json).optJSONArray("profiles") ?: return@runCatching emptyList()
            (0 until profiles.length()).mapNotNull { index ->
                val item = profiles.optJSONObject(index) ?: return@mapNotNull null
                val id = item.optString("voice_profile_id")
                    .takeIf { it.isNotBlank() } ?: return@mapNotNull null
                VoiceProfile(
                    id = id,
                    displayName = item.optString("display_name").takeIf { it.isNotBlank() } ?: id,
                    role = item.optString("role").takeIf { it.isNotBlank() } ?: "narrator"
                )
            }
        }.getOrDefault(emptyList())
        return parsed.ifEmpty { FALLBACK }
    }
}
