package com.sovereign.storyweaver.domain

enum class BookFormat { EPUB, PDF_TEXT, PDF_COMIC, CBZ, CBR, TXT }

enum class ReadingDirection { LTR, RTL }

enum class DeliveryStyle { CALM, TENSE, WHISPER, EXCITED, SOMBER, SARCASM, URGENT }

enum class EntitlementTier { FREE_READER, TRIAL_ACTIVE, PREMIUM_ACTIVE, GRACE_PERIOD }

enum class CompanionVisualState { IDLE, NARRATING, LISTENING, THINKING }

data class CanonicalSentence(
    val bookId: String,
    val globalOrder: Int,
    val chapterIdx: Int,
    val paragraphIdx: Int,
    val sentenceId: String,
    val text: String,
    val speakerKey: String = "narrator",
    val styleHint: DeliveryStyle = DeliveryStyle.CALM,
    val pageIdx: Int? = null,
    val bboxNormJson: String? = null
)

data class DirectedSentence(
    val sentenceId: String,
    val speakerKey: String,
    val voiceProfileId: String,
    val text: String,
    val style: DeliveryStyle = DeliveryStyle.CALM,
    val paceMultiplier: Float = 1.0f,
    val pauseBeforeMs: Int = 0,
    val pauseAfterMs: Int = 220
)

data class RoomPreset(
    val presetKey: String,
    val lightHex: String,
    val energy: Float = 1.0f,
    val weather: String = "clear"
)

data class SfxCue(
    val sentenceId: String,
    val wordOffset: Int,
    val tag: String,
    val gainDb: Float = -6.0f
)

data class DirectorCue(
    val sceneId: String,
    val mood: String,
    val ambienceTag: String,
    val roomPreset: RoomPreset,
    val sfxCues: List<SfxCue> = emptyList()
)

data class RagChunkHit(
    val chunkId: String,
    val chapterIdx: Int,
    val startOrder: Int,
    val endOrder: Int,
    val text: String,
    val score: Double
)

data class LibraryBook(
    val bookId: String,
    val title: String,
    val author: String,
    val format: BookFormat,
    val totalSentences: Int,
    val totalPages: Int,
    val importedAtEpochMs: Long,
    val progressOrder: Int = 0,
    // ComicInfo.xml metadata (copy-A A3), null when the book has none.
    // summary is stored in comic_metadata but never surfaced here: it is
    // spoiler-bearing and waits for a spoiler-gated surface.
    val comicSeries: String? = null,
    val comicNumber: String? = null,
    val comicWriter: String? = null,
    val comicGenre: String? = null,
    val comicYear: Int? = null,
) {
    val isComic: Boolean
        get() = format == BookFormat.CBZ || format == BookFormat.CBR || format == BookFormat.PDF_COMIC
}

data class ChapterRange(
    val chapterIdx: Int,
    val title: String,
    val startOrder: Int,
    val endOrder: Int
)

data class ReadingProgress(
    val bookId: String,
    val currentGlobalOrder: Int,
    val currentSentenceId: String,
    val playbackOffsetMs: Long = 0L,
    // Copy-C C3: word-cursor position (FBReader BookState shape) + progress
    // numerator/denominator (FBReader BookReadingProgress shape). Primitives
    // here so the domain layer never imports data; the shared object form
    // is data.WordCursor / data.ReadingPosition (see EpubParser.kt).
    val paragraphIdx: Int = 0,
    val wordIdx: Int = 0,
    val charIdx: Int = 0,
    val progressNumerator: Int = 0,
    val progressDenominator: Int = 0
)
