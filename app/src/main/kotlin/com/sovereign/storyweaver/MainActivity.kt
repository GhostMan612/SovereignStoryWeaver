package com.sovereign.storyweaver

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.sovereign.storyweaver.data.StoryWeaverDatabases
import com.sovereign.storyweaver.domain.CanonicalSentence
import com.sovereign.storyweaver.domain.ChapterRange
import com.sovereign.storyweaver.domain.ReadingProgress
import com.sovereign.storyweaver.godot.ComposeFallbackRoomBridge
import com.sovereign.storyweaver.ui.ReaderScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * WO-001 entry point: opens the two databases, imports the bundled seed book
 * on first launch (idempotent by SHA-256 book_id), restores reading progress
 * from user_state.db, and persists cursor moves + onPause.
 */
class MainActivity : ComponentActivity() {
    private val roomBridge = ComposeFallbackRoomBridge()
    private lateinit var databases: StoryWeaverDatabases

    @Volatile private var currentProgress: ReadingProgress? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        databases = StoryWeaverDatabases(applicationContext)

        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    var loading by remember { mutableStateOf(true) }
                    var title by remember { mutableStateOf("SovereignStoryWeaver") }
                    var chapters by remember { mutableStateOf<List<ChapterRange>>(emptyList()) }
                    var sentences by remember { mutableStateOf<List<CanonicalSentence>>(emptyList()) }
                    var cursorOrder by remember { mutableStateOf(0) }
                    var loadedBookId by remember { mutableStateOf("") }

                    LaunchedEffect(Unit) {
                        try {
                            val loaded = withContext(Dispatchers.IO) {
                                databases.bookContentDatabase.ensureSchema()
                                databases.userStateDatabase.ensureSchema()
                                val seedBytes = assets.open("seed/seed_book.json").use { it.readBytes() }
                                val id = databases.bookContentRepository.importSeedIfNeeded(seedBytes)
                                val chs = databases.bookContentRepository.chapters(id)
                                val sents = databases.bookContentRepository.sentences(id)
                                val saved = databases.userStateRepository.load(id)
                                Loaded(id, databases.bookContentRepository.title(id), chs, sents, saved)
                            }
                            loadedBookId = loaded.bookId
                            chapters = loaded.chapters
                            sentences = loaded.sentences
                            val progress = loaded.progress ?: ReadingProgress(
                                bookId = loaded.bookId,
                                currentGlobalOrder = 0,
                                currentSentenceId = loaded.sentences.firstOrNull()?.sentenceId ?: "ch00:000:000"
                            )
                            currentProgress = progress
                            cursorOrder = progress.currentGlobalOrder
                            title = loaded.bookTitle
                            loading = false
                        } catch (t: Throwable) {
                            Log.e(TAG, "Seed load failed", t)
                            loading = false
                        }
                    }

                    if (loading) {
                        Text(
                            "Loading seed book…",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(24.dp)
                        )
                    } else if (sentences.isEmpty()) {
                        Text(
                            "Seed book failed to load. See logcat (StoryWeaver tag).",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(24.dp)
                        )
                    } else {
                        ReaderScreen(
                            title = title,
                            chapters = chapters,
                            sentences = sentences,
                            cursorOrder = cursorOrder,
                            bookId = loadedBookId,
                            ragEngine = databases.ragEngine,
                            roomBridge = roomBridge,
                            onCursorChange = { sentence ->
                                cursorOrder = sentence.globalOrder
                                val progress = ReadingProgress(
                                    bookId = sentence.bookId,
                                    currentGlobalOrder = sentence.globalOrder,
                                    currentSentenceId = sentence.sentenceId
                                )
                                currentProgress = progress
                                lifecycleScope.launch {
                                    databases.userStateRepository.save(progress)
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        val progress = currentProgress ?: return
        if (!::databases.isInitialized) return
        // WO-001 §1.4: persist reading_progress onPause (cursor moves save eagerly too).
        lifecycleScope.launch {
            runCatching {
                databases.userStateRepository.save(progress)
            }.onFailure { Log.e(TAG, "Failed to persist progress onPause", it) }
        }
    }

    private data class Loaded(
        val bookId: String,
        val bookTitle: String,
        val chapters: List<ChapterRange>,
        val sentences: List<CanonicalSentence>,
        val progress: ReadingProgress?
    )

    private companion object {
        const val TAG = "StoryWeaver"
    }
}
