package com.sovereign.storyweaver.audio

import com.sovereign.storyweaver.data.BookContentDatabase
import com.sovereign.storyweaver.domain.CanonicalSentence
import com.sovereign.storyweaver.domain.DirectorCue
import com.sovereign.storyweaver.domain.DirectorEngine
import com.sovereign.storyweaver.domain.RoomPreset
import com.sovereign.storyweaver.domain.SfxCue
import com.sovereign.storyweaver.godot.RoomPresets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * WO-004 §1.3 offline rule-based director: keyword-scans a look-ahead window,
 * emits a validated [DirectorCue] (room preset + ambience tag from the
 * manifest catalogues + optional spot SFX under an 8 s cooldown), and caches
 * the cue JSON in book_content.db `director_cues_cache` by sentence window.
 */
class RuleBasedMoodDirector(
    private val bookDb: BookContentDatabase,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) : DirectorEngine {

    private val lastSfxAtMs = mutableMapOf<String, Long>()

    override suspend fun directWindow(bookId: String, sentences: List<CanonicalSentence>): DirectorCue =
        withContext(Dispatchers.IO) {
            require(sentences.isNotEmpty()) { "Director window must not be empty" }
            val startOrder = sentences.first().globalOrder
            val endOrder = sentences.last().globalOrder
            bookDb.directorCueJson(bookId, startOrder, endOrder)?.let { cached ->
                return@withContext parseCue(cached)
            }

            val text = sentences.joinToString(" ") { it.text }.lowercase()
            val preset: RoomPreset
            val ambienceTag: String
            val sfxCues = mutableListOf<SfxCue>()
            when {
                STORM_KEYWORDS.any { it in text } -> {
                    preset = RoomPresets.byKey("storm_candle") ?: RoomPresets.catalog[1]
                    ambienceTag = "rain_on_window_night"
                    if (cooldownElapsed(bookId, "distant_thunder_roll")) {
                        sfxCues += SfxCue(
                            sentenceId = sentences.first().sentenceId,
                            wordOffset = 0,
                            tag = "distant_thunder_roll",
                            gainDb = -6f
                        )
                    }
                }
                SCI_FI_KEYWORDS.any { it in text } -> {
                    preset = RoomPresets.byKey("sci_fi_deck") ?: RoomPresets.catalog[2]
                    ambienceTag = "starship_bridge_hum"
                }
                else -> {
                    preset = RoomPresets.byKey("cozy_hearth") ?: RoomPresets.catalog[0]
                    ambienceTag = "cozy_hearth_fireplace"
                }
            }

            val cue = DirectorCue(
                sceneId = "$bookId:$startOrder-$endOrder",
                mood = preset.presetKey,
                ambienceTag = ambienceTag,
                roomPreset = preset,
                sfxCues = sfxCues
            )
            bookDb.putDirectorCueJson(bookId, startOrder, endOrder, cueToJson(cue))
            cue
        }

    @Synchronized
    private fun cooldownElapsed(bookId: String, tag: String): Boolean {
        val key = "$bookId:$tag"
        val now = clockMs()
        val last = lastSfxAtMs[key] ?: Long.MIN_VALUE / 2
        if (now - last >= SFX_COOLDOWN_MS) {
            lastSfxAtMs[key] = now
            return true
        }
        return false
    }

    companion object {
        const val SFX_COOLDOWN_MS = 8_000L
        private val STORM_KEYWORDS = listOf(
            "storm", "thunder", "rain hammered", "rain lashed", "deluge",
            "wind howled", "gale", "tempest", "lightning"
        )
        private val SCI_FI_KEYWORDS = listOf(
            "starship", "orbit", "airlock", "reactor", "thruster", "hull",
            "telemetry", "spaceship", "starboard"
        )

        fun cueToJson(cue: DirectorCue): String {
            val preset = cue.roomPreset
            val sfx = JSONArray()
            cue.sfxCues.forEach { s ->
                sfx.put(
                    JSONObject()
                        .put("sentence_id", s.sentenceId)
                        .put("word_offset", s.wordOffset)
                        .put("tag", s.tag)
                        .put("gain_db", s.gainDb.toDouble())
                )
            }
            return JSONObject()
                .put("scene_id", cue.sceneId)
                .put("mood", cue.mood)
                .put("ambience_tag", cue.ambienceTag)
                .put("room_preset", JSONObject(RoomPresets.toJson(preset)))
                .put("sfx_cues", sfx)
                .toString()
        }

        fun parseCue(json: String): DirectorCue {
            val root = JSONObject(json)
            val presetJson = root.getJSONObject("room_preset")
            val preset = RoomPreset(
                presetKey = presetJson.getString("preset_key"),
                lightHex = presetJson.getString("light_hex"),
                energy = presetJson.getDouble("energy").toFloat(),
                weather = presetJson.getString("weather")
            )
            val sfxArray = root.optJSONArray("sfx_cues") ?: JSONArray()
            val sfx = (0 until sfxArray.length()).map { i ->
                val s = sfxArray.getJSONObject(i)
                SfxCue(
                    sentenceId = s.getString("sentence_id"),
                    wordOffset = s.getInt("word_offset"),
                    tag = s.getString("tag"),
                    gainDb = s.getDouble("gain_db").toFloat()
                )
            }
            return DirectorCue(
                sceneId = root.getString("scene_id"),
                mood = root.getString("mood"),
                ambienceTag = root.getString("ambience_tag"),
                roomPreset = preset,
                sfxCues = sfx
            )
        }
    }
}
