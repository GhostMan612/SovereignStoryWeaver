/*
 * Copyright 2026 GhostMan612 (SovereignStoryWeaver)
 *
 * JVM tests for the Mihon ComicInfo.xml port (copy-A A3). Pure JDK XML +
 * java.util.zip: no Android classes involved.
 */

package com.sovereign.storyweaver

import com.sovereign.storyweaver.data.ComicInfo
import com.sovereign.storyweaver.data.parseComicInfo
import com.sovereign.storyweaver.data.readComicInfo
import com.sovereign.storyweaver.data.toBookMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class ComicInfoTest {

    private val fullXml = """
        <?xml version="1.0" encoding="utf-8"?>
        <ComicInfo xmlns:xsd="http://www.w3.org/2001/XMLSchema" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
          <Title>Down With Snowwhite</Title>
          <Series>Bleach</Series>
          <Number>567</Number>
          <Summary>A twist nobody saw coming.</Summary>
          <Writer>Tite Kubo</Writer>
          <Penciller>Tite Kubo</Penciller>
          <Inker>Assistant A, Assistant B</Inker>
          <Colorist>Color Team</Colorist>
          <Letterer>Letterer X</Letterer>
          <CoverArtist>Tite Kubo</CoverArtist>
          <Translator>Scan Group</Translator>
          <Genre>Action, Adventure</Genre>
          <Tags>Shonen</Tags>
          <Web>https://example.invalid/bleach</Web>
          <Year>2013</Year>
          <Month>6</Month>
          <Day>12</Day>
          <PublishingStatus>Ongoing</PublishingStatus>
        </ComicInfo>
    """.trimIndent()

    @Test
    fun `parses every ComicInfo field`() {
        val info = parseComicInfo(fullXml.byteInputStream())!!
        assertEquals("Down With Snowwhite", info.title)
        assertEquals("Bleach", info.series)
        assertEquals("567", info.number)
        assertEquals("A twist nobody saw coming.", info.summary)
        assertEquals("Tite Kubo", info.writer)
        assertEquals("Assistant A, Assistant B", info.inker)
        assertEquals("Scan Group", info.translator)
        assertEquals("https://example.invalid/bleach", info.web)
        assertEquals(2013, info.year)
        assertEquals(6, info.month)
        assertEquals(12, info.day)
        assertEquals("Ongoing", info.publishingStatus)
    }

    @Test
    fun `copyFromComicInfo mapping joins genre and artist like Mihon`() {
        val meta = parseComicInfo(fullXml.byteInputStream())!!.toBookMetadata()
        assertTrue(meta.hasComicInfo)
        assertEquals("Bleach", meta.series)
        assertEquals("567", meta.number)
        assertEquals("Tite Kubo", meta.writer)
        // genre + tags, distinct, joined (Mihon's copyFromComicInfo)
        assertEquals("Action, Adventure, Shonen", meta.genre)
        // penciller/inker/colorist/letterer/coverArtist, split on ", ", distinct
        assertEquals("Tite Kubo, Assistant A, Assistant B, Color Team, Letterer X", meta.artist)
        assertEquals("A twist nobody saw coming.", meta.summary)
    }

    @Test
    fun `minimal ComicInfo parses with nulls elsewhere`() {
        val info = parseComicInfo("<ComicInfo><Series>Solanin</Series></ComicInfo>".byteInputStream())!!
        assertEquals("Solanin", info.series)
        assertNull(info.title)
        assertNull(info.number)
        assertNull(info.year)
        val meta = info.toBookMetadata()
        assertNull(meta.genre)
        assertNull(meta.artist)
    }

    @Test
    fun `malformed xml and wrong root return null, never throw`() {
        assertNull(parseComicInfo("<ComicInfo><Series>oops".byteInputStream()))
        assertNull(parseComicInfo("<NotComicInfo><Series>x</Series></NotComicInfo>".byteInputStream()))
        assertNull(parseComicInfo("not xml at all".byteInputStream()))
    }

    @Test
    fun `namespaced Tachiyomi status element is read`() {
        val xml = """<ComicInfo xmlns:ty="http://www.w3.org/2001/XMLSchema">
            <Series>S</Series><ty:PublishingStatusTachiyomi>Completed</ty:PublishingStatusTachiyomi>
        </ComicInfo>"""
        assertEquals("Completed", parseComicInfo(xml.byteInputStream())!!.publishingStatus)
    }

    @Test
    fun `readComicInfo finds the entry case-insensitively in a zip`() {
        val file = File.createTempFile("comicinfo-test-", ".zip")
        ZipOutputStream(file.outputStream()).use { out ->
            out.putNextEntry(ZipEntry("1.png"))
            out.write(byteArrayOf(1, 2, 3))
            out.closeEntry()
            out.putNextEntry(ZipEntry("comicinfo.xml")) // lowercase on purpose
            out.write(fullXml.toByteArray())
            out.closeEntry()
        }
        ZipFile(file).use { zip ->
            val info = readComicInfo(zip)!!
            assertEquals("Bleach", info.series)
            assertEquals("567", info.number)
        }
    }

    @Test
    fun `missing ComicInfo returns null`() {
        val file = File.createTempFile("comicinfo-missing-", ".zip")
        ZipOutputStream(file.outputStream()).use { out ->
            out.putNextEntry(ZipEntry("1.png"))
            out.write(byteArrayOf(1))
            out.closeEntry()
        }
        ZipFile(file).use { zip ->
            assertNull(readComicInfo(zip))
        }
    }

    @Test
    fun `empty ComicInfo still maps`() {
        val meta = ComicInfo().toBookMetadata()
        assertTrue(meta.hasComicInfo)
        assertNull(meta.series)
        assertFalse(meta.number != null)
    }
}
