/*
 * Copyright 2026 GhostMan612 (SovereignStoryWeaver)
 *
 * G-06 cast-picker gate + U8 media position label + bundled voice catalog.
 */

package com.sovereign.storyweaver

import com.sovereign.storyweaver.audio.MediaPositionLabel
import com.sovereign.storyweaver.audio.VoiceProfileCatalog
import com.sovereign.storyweaver.data.BookContentDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.sql.Connection

class CastPickerTest {

    private lateinit var conn: Connection
    private lateinit var exec: JdbcSqlExecutor
    private lateinit var db: BookContentDatabase

    @Before
    fun setUp() {
        val (c, e) = TestDb.openInMemory()
        conn = c
        exec = e
        db = BookContentDatabase(e, TestDb.schemaStatements("book_content_v1.sql"))
        db.ensureSchema()
        exec.execute(
            "INSERT INTO books (book_id, title, author, format, reading_direction, language_tag, " +
                "total_sentences, total_pages, source_uri, imported_at_epoch_ms) " +
                "VALUES ('book-1', 'T', 'A', 'TXT', 'LTR', 'en', 0, 0, 'u', 0)"
        )
        fact("clementine", "Clementine", 10)
        fact("bram", "Bram", 50)
    }

    private fun fact(key: String, name: String, order: Int) = exec.execute(
        "INSERT INTO entity_facts (book_id, entity_key, display_name, fact_text, source_order) " +
            "VALUES (?, ?, ?, ?, ?)",
        listOf("book-1", key, name, "a fact", order)
    )

    @After
    fun tearDown() {
        conn.close()
    }

    @Test
    fun introducedEntitiesGateHidesFutureCharacters() {
        // G-06: a character is offered only once the cursor has reached its
        // FIRST mention - never before.
        assertTrue(db.introducedEntities("book-1", 9).isEmpty())
        assertEquals(
            listOf("clementine"),
            db.introducedEntities("book-1", 10).map { it.entityKey }
        )
        assertEquals(
            listOf("clementine"),
            db.introducedEntities("book-1", 49).map { it.entityKey }
        )
        assertEquals(
            listOf("clementine", "bram"),
            db.introducedEntities("book-1", 50).map { it.entityKey }
        )
        assertEquals("Clementine", db.introducedEntities("book-1", 10).first().displayName)
    }

    @Test
    fun voiceCatalogParsesManifestAndDegradesToFallback() {
        val parsed = VoiceProfileCatalog.parse(
            """{"profiles":[
                {"voice_profile_id":"v1","display_name":"One","role":"narrator"},
                {"voice_profile_id":"v2"}
            ]}"""
        )
        assertEquals(listOf("v1", "v2"), parsed.map { it.id })
        assertEquals("One", parsed[0].displayName)
        assertEquals("v2", parsed[1].displayName) // id doubles as a missing name
        assertEquals(VoiceProfileCatalog.FALLBACK, VoiceProfileCatalog.parse("not json"))
        assertEquals(VoiceProfileCatalog.FALLBACK, VoiceProfileCatalog.parse("""{"profiles":[]}"""))
    }

    @Test
    fun bundledVoiceManifestMatchesRepoCopy() {
        val appCopy = File("src/main/assets/manifests/voice_profiles.json")
        val repoCopy = File("../manifests/voice_profiles.json")
        // The proxy reads the repo copy, the app reads the bundled one: they
        // must not drift.
        if (appCopy.exists() && repoCopy.exists()) {
            assertEquals(repoCopy.readText().trim(), appCopy.readText().trim())
        }
    }

    @Test
    fun mediaPositionLabelShowsChapterAndSentence() {
        assertEquals("Ch. 1 · Sentence 1/60", MediaPositionLabel.format("", 0, 0, 60))
        assertEquals(
            "Ghost · Ch. 3 · Sentence 12/60",
            MediaPositionLabel.format("Ghost", 2, 11, 60)
        )
        // Clamped to the book bounds.
        assertEquals(
            "Ghost · Ch. 3 · Sentence 60/60",
            MediaPositionLabel.format("Ghost", 2, 99, 60)
        )
        assertEquals("A · Ch. 1 · Sentence 5", MediaPositionLabel.format("A", 0, 4, 0))
    }
}
