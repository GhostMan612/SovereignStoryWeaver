/*
 * Copyright 2026 GhostMan612 (SovereignStoryWeaver)
 *
 * JVM tests for the Mihon archive-reading port (copy-A A2). Pure parts
 * only: the libarchive engine is Android-only and is NOT exercised here
 * (laptop/CI + device leg).
 */

package com.sovereign.storyweaver

import com.sovereign.storyweaver.data.Archive
import com.sovereign.storyweaver.data.ArchivePageLoader
import com.sovereign.storyweaver.data.CbzParser
import com.sovereign.storyweaver.data.ZipArchiveReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class ArchiveTest {

    @Test
    fun `allowlist matches Mihon Archive`() {
        assertEquals(
            listOf("zip", "cbz", "rar", "cbr", "7z", "cb7", "tar", "cbt"),
            Archive.SUPPORTED_ARCHIVE_TYPES,
        )
        assertTrue(Archive.isSupported("book.cbz"))
        assertTrue(Archive.isSupported("book.CBR"))
        assertTrue(Archive.isSupported("book.cb7"))
        assertFalse(Archive.isSupported("book.epub"))
        assertFalse(Archive.isSupported("book.pdf"))
    }

    @Test
    fun `engine routing splits zip family from libarchive-only`() {
        assertEquals(Archive.ArchiveEngine.ZIP, Archive.engineFor("book.zip"))
        assertEquals(Archive.ArchiveEngine.ZIP, Archive.engineFor("book.cbz"))
        assertEquals(Archive.ArchiveEngine.LIBARCHIVE, Archive.engineFor("book.rar"))
        assertEquals(Archive.ArchiveEngine.LIBARCHIVE, Archive.engineFor("book.cbr"))
        assertEquals(Archive.ArchiveEngine.LIBARCHIVE, Archive.engineFor("book.7z"))
        assertEquals(Archive.ArchiveEngine.LIBARCHIVE, Archive.engineFor("book.cb7"))
        assertEquals(Archive.ArchiveEngine.LIBARCHIVE, Archive.engineFor("book.tar"))
        assertEquals(Archive.ArchiveEngine.LIBARCHIVE, Archive.engineFor("book.cbt"))
        assertNull(Archive.engineFor("book.epub"))
    }

    @Test
    fun `magic sniff identifies rar and 7z, zip, and nothing else`() {
        assertEquals(
            Archive.ArchiveEngine.LIBARCHIVE,
            Archive.sniffFormat(byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00)),
        )
        assertEquals(
            Archive.ArchiveEngine.LIBARCHIVE,
            Archive.sniffFormat(byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01)),
        )
        assertEquals(
            Archive.ArchiveEngine.LIBARCHIVE,
            Archive.sniffFormat(byteArrayOf(0x37, 0x7A, 0xBC.toByte(), 0xAF.toByte(), 0x27, 0x1C)),
        )
        assertEquals(
            Archive.ArchiveEngine.ZIP,
            Archive.sniffFormat(byteArrayOf(0x50, 0x4B, 0x03, 0x04)),
        )
        assertNull(Archive.sniffFormat("Hello world".toByteArray()))
        assertNull(Archive.sniffFormat(byteArrayOf(0x52, 0x61)))
    }

    @Test
    fun `zip reader lists image pages in natural order, lazily`() {
        val zipFile = buildZip(
            "10.png" to "ten",
            "2.png" to "two",
            "notes.txt" to "not a page",
            "1.png" to "one",
            "sub/3.png" to "three",
            "__MACOSX/._1.png" to "junk",
        )
        ZipArchiveReader(ZipFile(zipFile)).use { reader ->
            val pages = ArchivePageLoader.getPages(reader)
            // Natural order over full entry paths: "10.png" < "sub/3.png"
            // ('1' < 's'); subdirectories sort by their full path.
            assertEquals(listOf("1.png", "2.png", "10.png", "sub/3.png"), pages.map { it.name })
            assertEquals(listOf(0, 1, 2, 3), pages.map { it.index })
            // Lazy: content is only read when the stream supplier is invoked.
            assertEquals("one", pages[0].stream().readBytes().decodeToString())
            assertEquals("ten", pages[2].stream().readBytes().decodeToString())
            assertEquals("three", pages[3].stream().readBytes().decodeToString())
            // Same listing through the CbzParser overload.
            assertEquals(pages.map { it.name }, CbzParser.pageEntries(reader).map { it.name })
        }
    }

    @Test
    fun `zip reader returns null for a missing entry`() {
        val zipFile = buildZip("1.png" to "one")
        ZipArchiveReader(ZipFile(zipFile)).use { reader ->
            assertNull(reader.getInputStream("nope.png"))
        }
    }

    private fun buildZip(vararg entries: Pair<String, String>): File {
        val file = File.createTempFile("archive-test-", ".zip")
        ZipOutputStream(file.outputStream()).use { out ->
            entries.forEach { (name, content) ->
                out.putNextEntry(ZipEntry(name))
                out.write(content.toByteArray())
                out.closeEntry()
            }
        }
        return file
    }
}
