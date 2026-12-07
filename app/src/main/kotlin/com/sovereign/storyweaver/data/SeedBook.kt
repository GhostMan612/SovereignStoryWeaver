package com.sovereign.storyweaver.data

import org.json.JSONObject
import java.security.MessageDigest

/** Parsed shape of assets/seed/seed_book.json (WO-001 seed fixture). */
data class SeedChapter(
    val chapterIdx: Int,
    val title: String,
    val paragraphs: List<List<String>>
)

data class SeedBook(
    val title: String,
    val author: String,
    val format: String,
    val chapters: List<SeedChapter>
)

object SeedBookParser {
    fun parse(json: String): SeedBook {
        val root = JSONObject(json)
        val chaptersJson = root.getJSONArray("chapters")
        val chapters = (0 until chaptersJson.length()).map { ci ->
            val chapter = chaptersJson.getJSONObject(ci)
            val paragraphsJson = chapter.getJSONArray("paragraphs")
            val paragraphs = (0 until paragraphsJson.length()).map { pi ->
                val sentencesJson = paragraphsJson.getJSONArray(pi)
                (0 until sentencesJson.length()).map { si -> sentencesJson.getString(si) }
            }
            SeedChapter(
                chapterIdx = chapter.getInt("chapter_idx"),
                title = chapter.getString("title"),
                paragraphs = paragraphs
            )
        }
        return SeedBook(
            title = root.getString("title"),
            author = root.optString("author", "Unknown"),
            format = root.optString("format", "TXT"),
            chapters = chapters
        )
    }
}

/** WO-003: seed fixture is just one ParsedBook producer now. */
fun SeedBook.toParsedBook(): ParsedBook = ParsedBook(
    title = title,
    author = author,
    format = format,
    chapters = chapters.map { chapter ->
        ParsedChapter(
            title = chapter.title,
            paragraphs = chapter.paragraphs
        )
    }
)

/** SHA-256 hex — the stable book_id for imported books (WO-001 §2 re-import idempotency). */
fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }
