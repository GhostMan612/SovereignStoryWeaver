package com.sovereign.storyweaver.audio

/**
 * U8: the lock-screen / notification second line - author plus chapter and
 * sentence position, so the media card shows where playback is without
 * opening the app.
 */
object MediaPositionLabel {
    fun format(
        author: String,
        chapterIdx: Int,
        sentenceIndex: Int,
        totalSentences: Int
    ): String {
        val chapter = "Ch. ${(chapterIdx + 1).coerceAtLeast(1)}"
        val sentence = if (totalSentences > 0) {
            "Sentence ${(sentenceIndex + 1).coerceIn(1, totalSentences)}/$totalSentences"
        } else {
            "Sentence ${sentenceIndex + 1}"
        }
        return listOf(author.trim().takeIf { it.isNotEmpty() }, chapter, sentence)
            .filterNotNull()
            .joinToString(" · ")
    }
}
