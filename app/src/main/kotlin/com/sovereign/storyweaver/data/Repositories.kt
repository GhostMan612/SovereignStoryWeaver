package com.sovereign.storyweaver.data

import com.sovereign.storyweaver.domain.CanonicalSentence
import com.sovereign.storyweaver.domain.ChapterRange
import com.sovereign.storyweaver.domain.ReadingProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * WO-001 §1.4: repositories bind the reader UI to the two databases via
 * StateFlow. All SQLite work runs on Dispatchers.IO (WO-001 §2 concurrency).
 */
class BookContentRepository(
    private val bookContentDb: BookContentDatabase,
    val ragEngine: SqliteFts5RagEngine
) {
    /**
     * Hashes [seedJsonBytes] (SHA-256 = book_id), parses and imports on first
     * launch. Re-import of the same bytes is a no-op (WO-001 §2 idempotency).
     */
    suspend fun importSeedIfNeeded(seedJsonBytes: ByteArray, sourceUri: String = "assets/seed/seed_book.json"): String =
        withContext(Dispatchers.IO) {
            val bookId = sha256Hex(seedJsonBytes)
            if (!bookContentDb.bookExists(bookId)) {
                val seed = SeedBookParser.parse(seedJsonBytes.decodeToString())
                bookContentDb.importSeed(seed, bookId, sourceUri)
            }
            bookId
        }

    suspend fun sentences(bookId: String): List<CanonicalSentence> =
        withContext(Dispatchers.IO) { bookContentDb.sentences(bookId) }

    /** m-11 DB half: one page of a book's sentences, in global_order. */
    suspend fun sentencesWindowed(bookId: String, offset: Int, limit: Int): List<CanonicalSentence> =
        withContext(Dispatchers.IO) { bookContentDb.sentencesWindowed(bookId, offset, limit) }

    /** m-11: sentence count without loading the book (windowed size). */
    suspend fun sentenceCount(bookId: String): Int =
        withContext(Dispatchers.IO) { bookContentDb.sentenceCount(bookId) }

    /** m-11: list index of the first sentence at/after [globalOrder]. */
    suspend fun sentenceIndexAtOrAfterOrder(bookId: String, globalOrder: Int): Int =
        withContext(Dispatchers.IO) { bookContentDb.sentenceIndexAtOrAfterOrder(bookId, globalOrder) }

    suspend fun chapters(bookId: String): List<ChapterRange> =
        withContext(Dispatchers.IO) { bookContentDb.chapters(bookId) }

    suspend fun title(bookId: String): String =
        withContext(Dispatchers.IO) { bookContentDb.bookTitle(bookId) }

    /** WO-003 library listing (progress merged by the caller from UserStateRepository). */
    suspend fun libraryBooks(): List<com.sovereign.storyweaver.domain.LibraryBook> =
        withContext(Dispatchers.IO) { bookContentDb.libraryBooks() }
}

class UserStateRepository(private val userStateDb: UserStateDatabase) {
    private val _progress = MutableStateFlow<ReadingProgress?>(null)
    val progress: StateFlow<ReadingProgress?> = _progress.asStateFlow()

    suspend fun load(bookId: String): ReadingProgress? =
        withContext(Dispatchers.IO) {
            userStateDb.readingProgress(bookId).also { _progress.value = it }
        }

    suspend fun save(progress: ReadingProgress) {
        withContext(Dispatchers.IO) { userStateDb.saveProgress(progress) }
        _progress.value = progress
    }

    suspend fun allProgress(): List<ReadingProgress> =
        withContext(Dispatchers.IO) { userStateDb.allProgress() }

    /** WO-002 §1.4: room preset + Minimal Mode preference persisted in user_state.db. */
    data class RoomPrefs(val presetKey: String = "cozy_hearth", val minimalMode: Boolean = false)

    private val _roomPrefs = MutableStateFlow(RoomPrefs())
    val roomPrefs: StateFlow<RoomPrefs> = _roomPrefs.asStateFlow()

    suspend fun loadRoomPrefs(): RoomPrefs =
        withContext(Dispatchers.IO) {
            val loaded = RoomPrefs(
                presetKey = userStateDb.preference(KEY_ROOM_PRESET) ?: "cozy_hearth",
                minimalMode = userStateDb.preference(KEY_MINIMAL_MODE) == "true"
            )
            _roomPrefs.value = loaded
            loaded
        }

    suspend fun saveRoomPrefs(prefs: RoomPrefs) {
        withContext(Dispatchers.IO) {
            userStateDb.setPreference(KEY_ROOM_PRESET, prefs.presetKey)
            userStateDb.setPreference(KEY_MINIMAL_MODE, prefs.minimalMode.toString())
        }
        _roomPrefs.value = prefs
    }

    /** WO-004 mixer preferences persisted in audio_preferences. */
    data class AudioPrefs(
        val voiceGain: Float = 1.0f,
        val ambienceGain: Float = 0.8f,
        val sfxGain: Float = 1.0f,
        val voiceOnly: Boolean = false,
        val nightMode: Boolean = false
    )

    private val _audioPrefs = MutableStateFlow(AudioPrefs())
    val audioPrefs: StateFlow<AudioPrefs> = _audioPrefs.asStateFlow()

    suspend fun loadAudioPrefs(): AudioPrefs =
        withContext(Dispatchers.IO) {
            val loaded = AudioPrefs(
                voiceGain = userStateDb.preference(KEY_GAIN_VOICE)?.toFloatOrNull() ?: 1.0f,
                ambienceGain = userStateDb.preference(KEY_GAIN_AMBIENCE)?.toFloatOrNull() ?: 0.8f,
                sfxGain = userStateDb.preference(KEY_GAIN_SFX)?.toFloatOrNull() ?: 1.0f,
                voiceOnly = userStateDb.preference(KEY_VOICE_ONLY) == "true",
                nightMode = userStateDb.preference(KEY_NIGHT_MODE) == "true"
            )
            _audioPrefs.value = loaded
            loaded
        }

    suspend fun saveAudioPrefs(prefs: AudioPrefs) {
        withContext(Dispatchers.IO) {
            userStateDb.setPreference(KEY_GAIN_VOICE, prefs.voiceGain.toString())
            userStateDb.setPreference(KEY_GAIN_AMBIENCE, prefs.ambienceGain.toString())
            userStateDb.setPreference(KEY_GAIN_SFX, prefs.sfxGain.toString())
            userStateDb.setPreference(KEY_VOICE_ONLY, prefs.voiceOnly.toString())
            userStateDb.setPreference(KEY_NIGHT_MODE, prefs.nightMode.toString())
        }
        _audioPrefs.value = prefs
    }

    /** Copy-D D4: SAF folder grants persisted in user_state.db (no schema change). */
    data class StoragePrefs(
        val libraryFolderUri: String? = null,
        val ggufFolderUri: String? = null,
    ) {
        val isComplete: Boolean
            get() = !libraryFolderUri.isNullOrBlank() && !ggufFolderUri.isNullOrBlank()
    }

    private val _storagePrefs = MutableStateFlow(StoragePrefs())
    val storagePrefs: StateFlow<StoragePrefs> = _storagePrefs.asStateFlow()

    suspend fun loadStoragePrefs(): StoragePrefs =
        withContext(Dispatchers.IO) {
            val loaded = StoragePrefs(
                libraryFolderUri = userStateDb.preference(KEY_STORAGE_LIBRARY_FOLDER),
                ggufFolderUri = userStateDb.preference(KEY_STORAGE_GGUF_FOLDER)
            )
            _storagePrefs.value = loaded
            loaded
        }

    suspend fun saveStoragePrefs(prefs: StoragePrefs) {
        withContext(Dispatchers.IO) {
            prefs.libraryFolderUri?.let { userStateDb.setPreference(KEY_STORAGE_LIBRARY_FOLDER, it) }
            prefs.ggufFolderUri?.let { userStateDb.setPreference(KEY_STORAGE_GGUF_FOLDER, it) }
        }
        _storagePrefs.value = prefs
    }

    companion object {
        const val KEY_ROOM_PRESET = "room_preset"
        const val KEY_MINIMAL_MODE = "minimal_mode"
        const val KEY_GAIN_VOICE = "gain_voice"
        const val KEY_GAIN_AMBIENCE = "gain_ambience"
        const val KEY_GAIN_SFX = "gain_sfx"
        const val KEY_VOICE_ONLY = "voice_only"
        const val KEY_NIGHT_MODE = "night_mode"
        const val KEY_STORAGE_LIBRARY_FOLDER = "storage_library_folder"
        const val KEY_STORAGE_GGUF_FOLDER = "storage_gguf_folder"
    }
}
