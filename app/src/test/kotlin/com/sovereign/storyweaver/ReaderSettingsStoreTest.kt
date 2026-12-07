/*
 * Copyright 2026 GhostMan612 (SovereignStoryWeaver)
 *
 * JVM tests for the per-book reader settings store (copy-A A4): the
 * in-memory store directly, and the SQL store over the real user_state
 * schema via sqlite-jdbc, like Wo003ImportTest.
 */

package com.sovereign.storyweaver

import com.sovereign.storyweaver.data.InMemoryReaderSettingsStore
import com.sovereign.storyweaver.data.ReaderFlags
import com.sovereign.storyweaver.data.ReaderOrientation
import com.sovereign.storyweaver.data.ReadingMode
import com.sovereign.storyweaver.data.SqlReaderSettingsStore
import com.sovereign.storyweaver.data.UserStateDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.sql.Connection

class ReaderSettingsStoreTest {

    @Test
    fun `in-memory store defaults to zero flags and DEFAULT mode`() {
        val store = InMemoryReaderSettingsStore()
        assertEquals(0L, store.getViewerFlags("book-1"))
        assertEquals(0L, store.getChapterFlags("book-1"))
        assertEquals(ReadingMode.DEFAULT, store.getReadingMode("book-1"))
        assertEquals(ReaderOrientation.DEFAULT, store.getOrientation("book-1"))
    }

    @Test
    fun `in-memory store round-trips mode and orientation independently`() {
        val store = InMemoryReaderSettingsStore()
        store.setReadingMode("book-1", ReadingMode.RIGHT_TO_LEFT)
        store.setOrientation("book-1", ReaderOrientation.LANDSCAPE)
        assertEquals(ReadingMode.RIGHT_TO_LEFT, store.getReadingMode("book-1"))
        assertEquals(ReaderOrientation.LANDSCAPE, store.getOrientation("book-1"))
        store.setReadingMode("book-1", ReadingMode.WEBTOON)
        assertEquals(ReaderOrientation.LANDSCAPE, store.getOrientation("book-1"))
        store.clear("book-1")
        assertEquals(ReadingMode.DEFAULT, store.getReadingMode("book-1"))
        assertEquals(0L, store.getViewerFlags("book-1"))
    }

    @Test
    fun `in-memory store keeps books independent`() {
        val store = InMemoryReaderSettingsStore()
        store.setReadingMode("book-1", ReadingMode.CONTINUOUS_VERTICAL)
        store.setChapterFlags("book-1", ReaderFlags.CHAPTER_SORTING_NUMBER)
        assertEquals(ReadingMode.DEFAULT, store.getReadingMode("book-2"))
        assertEquals(0L, store.getChapterFlags("book-2"))
    }

    private lateinit var userConn: Connection
    private lateinit var userExec: JdbcSqlExecutor
    private lateinit var userDb: UserStateDatabase

    @Before
    fun setUp() {
        val (uc, ue) = TestDb.openInMemory()
        userConn = uc; userExec = ue
        userDb = UserStateDatabase(ue, TestDb.schemaStatements("user_state_v1.sql"))
        userDb.ensureSchema()
    }

    @After
    fun tearDown() {
        userConn.close()
    }

    @Test
    fun `sql store round-trips flags through user_state schema`() {
        val store = SqlReaderSettingsStore(userExec)
        assertEquals(0L, store.getViewerFlags("book-1"))
        store.setReadingMode("book-1", ReadingMode.RIGHT_TO_LEFT)
        store.setOrientation("book-1", ReaderOrientation.LOCKED_PORTRAIT)
        store.setChapterFlags("book-1", ReaderFlags.CHAPTER_SORTING_NUMBER)
        assertEquals(ReadingMode.RIGHT_TO_LEFT, store.getReadingMode("book-1"))
        assertEquals(ReaderOrientation.LOCKED_PORTRAIT, store.getOrientation("book-1"))
        assertEquals(ReaderFlags.CHAPTER_SORTING_NUMBER, store.getChapterFlags("book-1"))
        // A fresh store over the same executor sees the same rows.
        val reopened = SqlReaderSettingsStore(userExec)
        assertEquals(ReadingMode.RIGHT_TO_LEFT, reopened.getReadingMode("book-1"))
        reopened.clear("book-1")
        assertEquals(ReadingMode.DEFAULT, store.getReadingMode("book-1"))
    }

    @Test
    fun `sql store is reachable through UserStateDatabase`() {
        val store = userDb.readerSettingsStore
        store.setViewerFlags("book-9", 0x02L)
        assertEquals(ReadingMode.RIGHT_TO_LEFT, store.getReadingMode("book-9"))
    }

    @Test
    fun `sql store upsert preserves the untouched flag word`() {
        val store = SqlReaderSettingsStore(userExec)
        store.setViewerFlags("book-1", 0x02L)
        store.setChapterFlags("book-1", 0x100L)
        // Setting viewer flags again must not wipe chapter flags.
        store.setViewerFlags("book-1", 0x04L)
        assertEquals(0x100L, store.getChapterFlags("book-1"))
        assertEquals(ReadingMode.WEBTOON, store.getReadingMode("book-1"))
    }
}
