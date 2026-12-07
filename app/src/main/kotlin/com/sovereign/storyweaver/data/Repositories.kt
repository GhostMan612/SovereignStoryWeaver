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

    companion object {
        const val KEY_ROOM_PRESET = "room_preset"
        const val KEY_MINIMAL_MODE = "minimal_mode"
    }
}
