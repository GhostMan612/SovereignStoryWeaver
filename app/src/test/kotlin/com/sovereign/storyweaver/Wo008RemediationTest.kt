/*
 * Copyright 2026 GhostMan612 (SovereignStoryWeaver)
 *
 * WO-008 hostile-audit regression tests (M1/M2/L2): CBZ entry extensions are
 * attacker-controlled, so FileComicPageStore whitelists them; extraction is
 * capped (pages / per-page / total bytes); page writes are atomic
 * (.tmp -> rename) with no residue on failure.
 */

package com.sovereign.storyweaver

import com.sovereign.storyweaver.data.BookContentDatabase
import com.sovereign.storyweaver.data.CbzBookImporter
import com.sovereign.storyweaver.data.FileComicPageStore
import com.sovereign.storyweaver.data.MAX_COMIC_PAGES
import com.sovereign.storyweaver.data.ZipArchiveReader
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.sql.Connection
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class Wo008RemediationTest {

    private lateinit var bookConn: Connection
    private lateinit var bookDb: BookContentDatabase

    @Before
    fun setUp() {
        val (bc, be) = TestDb.openInMemory()
        bookConn = bc
        bookDb = BookContentDatabase(be, TestDb.schemaStatements("book_content_v1.sql"))
        bookDb.ensureSchema()
    }

    @After
    fun tearDown() {
        bookConn.close()
    }

    private fun expectIllegalArgument(block: () -> Unit): IllegalArgumentException {
        try {
            block()
        } catch (e: IllegalArgumentException) {
            return e
        }
        fail("Expected IllegalArgumentException")
        throw AssertionError("unreachable")
    }

    @Test
    fun storePageRejectsTraversalAndNonImageExtensions() {
        val root = createTempDir("wo008-store")
        val store = FileComicPageStore(root)
        for (ext in listOf("../../evil", "png/../../evil", "exe", "jpg/../x", "")) {
            expectIllegalArgument {
                store.storePage("book-1", 0, ext, ByteArrayInputStream(byteArrayOf(1, 2, 3)))
            }
        }
        // Nothing was written anywhere under the store root.
        assertTrue(root.walkTopDown().filter { it.isFile }.toList().isEmpty())
    }

    @Test
    fun storePagePublishesAtomicallyAndEnforcesByteCap() {
        val root = createTempDir("wo008-atomic")
        val store = FileComicPageStore(root)
        val payload = byteArrayOf(10, 20, 30, 40, 50)
        val stored = store.storePage("book-1", 0, "JPG", ByteArrayInputStream(payload))
        assertEquals("p0000.jpg", stored.name)
        assertTrue(stored.readBytes().contentEquals(payload))
        // No staging residue after a successful publish.
        assertFalse(File(stored.parentFile, "${stored.name}.tmp").exists())

        // Over-cap stream: rejected, and neither final nor staging file remains.
        expectIllegalArgument {
            store.storePage("book-1", 1, "png", ByteArrayInputStream(ByteArray(64)), maxBytes = 8)
        }
        assertFalse(File(File(root, "book-1"), "p0001.png").exists())
        assertFalse(File(File(root, "book-1"), "p0001.png.tmp").exists())
    }

    @Test
    fun comicPageCountCapRejectsOversizedArchive() {
        val zipFile = File.createTempFile("wo008-many-pages-", ".cbz")
        ZipOutputStream(zipFile.outputStream()).use { out ->
            for (i in 0..MAX_COMIC_PAGES) {
                out.putNextEntry(java.util.zip.ZipEntry("page%05d.png".format(i)))
                out.write(byteArrayOf(1, 2, 3))
                out.closeEntry()
            }
        }
        zipFile.deleteOnExit()
        val root = createTempDir("wo008-big")
        val store = FileComicPageStore(root)
        val importer = CbzBookImporter(bookDb, store)
        val error = ZipFile(zipFile).use { zip ->
            ZipArchiveReader(zip).use { reader ->
                expectIllegalArgument {
                    importer.importFromArchive(reader, "big-book", "content://test.cbz", "Big", "CBZ")
                }
            }
        }
        assertTrue(error.message!!.contains("pages"))
        // Rejected before extraction: no page files were stored.
        assertTrue(root.walkTopDown().filter { it.isFile }.toList().isEmpty())
    }
}
