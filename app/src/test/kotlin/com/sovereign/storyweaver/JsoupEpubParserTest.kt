package com.sovereign.storyweaver

import com.sovereign.storyweaver.data.EpubParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * REA pass-2 copy (jsoup, MIT): EPUB OPF parsing through jsoup's XML
 * parser. Pins the behaviours the regex parse could not express:
 * attribute order / quoting / self-closing forms, namespaced dc:*
 * metadata, and entity-decoded text values. The WO-003 fixture test
 * (Wo003ImportTest.epubParserReadsOpfSpineInOrder) still covers the
 * plain-OPF happy path; these tests cover the jsoup-specific shapes.
 */
class JsoupEpubParserTest {

    private fun tempZip(entries: Map<String, ByteArray>): File {
        val file = File.createTempFile("jsoup-epub-fixture-", ".zip")
        ZipOutputStream(file.outputStream()).use { out ->
            entries.forEach { (name, bytes) ->
                out.putNextEntry(java.util.zip.ZipEntry(name))
                out.write(bytes)
                out.closeEntry()
            }
        }
        file.deleteOnExit()
        return file
    }

    @Test
    fun opfWithReorderedAttributesAndPairedItemsParsesInSpineOrder() {
        val container = """<?xml version="1.0"?>
            <container><rootfiles>
            <rootfile media-type="application/oebps-package+xml" full-path="OEBPS/content.opf"/>
            </rootfiles></container>"""
        // href before id, paired (non-self-closing) <item>, extra attributes,
        // and a linear="no" itemref that must be skipped.
        val opf = """<?xml version="1.0"?>
            <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:title>Reordered</dc:title>
                <dc:creator>A. U. Thor</dc:creator>
                <dc:language>ar-EG</dc:language>
              </metadata>
              <manifest>
                <item href="ch2.xhtml" media-type="application/xhtml+xml" id="ch2"></item>
                <item href="ch1.xhtml" media-type="application/xhtml+xml" id="ch1"></item>
                <item href="cover.jpg" media-type="image/jpeg" id="cover"/>
              </manifest>
              <spine page-progression-direction="rtl">
                <itemref idref="ch1"></itemref>
                <itemref idref="cover" linear="no"/>
                <itemref idref="ch2"/>
              </spine>
            </package>"""
        val ch1 = "<html><body><h1>One</h1><p>First chapter text.</p></body></html>"
        val ch2 = "<html><body><h1>Two</h1><p>Second chapter text.</p></body></html>"
        val parsed = ZipFile(
            tempZip(
                linkedMapOf(
                    "META-INF/container.xml" to container.toByteArray(Charsets.UTF_8),
                    "OEBPS/content.opf" to opf.toByteArray(Charsets.UTF_8),
                    "OEBPS/ch1.xhtml" to ch1.toByteArray(Charsets.UTF_8),
                    "OEBPS/ch2.xhtml" to ch2.toByteArray(Charsets.UTF_8)
                )
            )
        ).use { EpubParser.parse(it) }
        assertEquals("Reordered", parsed.title)
        assertEquals("A. U. Thor", parsed.author)
        assertEquals("ar", parsed.languageTag)
        assertEquals("RTL", parsed.readingDirection)
        assertEquals(2, parsed.chapters.size)
        assertEquals("One", parsed.chapters[0].title)
        assertEquals("Two", parsed.chapters[1].title)
        assertTrue(parsed.chapters[0].paragraphs.flatten().contains("First chapter text."))
    }

    @Test
    fun opfEntityEncodedTitleIsDecoded() {
        val container = """<?xml version="1.0"?>
            <container><rootfiles><rootfile full-path="content.opf"/></rootfiles></container>"""
        val opf = """<?xml version="1.0"?>
            <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:title>Salt &amp; Smoke</dc:title>
                <dc:creator>Test</dc:creator>
              </metadata>
              <manifest>
                <item id="ch1" href="ch1.xhtml" media-type="application/xhtml+xml"/>
              </manifest>
              <spine><itemref idref="ch1"/></spine>
            </package>"""
        val ch1 = "<html><body><h1>Only</h1><p>Body text here.</p></body></html>"
        val parsed = ZipFile(
            tempZip(
                linkedMapOf(
                    "META-INF/container.xml" to container.toByteArray(Charsets.UTF_8),
                    "content.opf" to opf.toByteArray(Charsets.UTF_8),
                    "ch1.xhtml" to ch1.toByteArray(Charsets.UTF_8)
                )
            )
        ).use { EpubParser.parse(it) }
        // Behaviour change vs the WO-003 regex parse (which returned the raw
        // entity): jsoup decodes OPF text values.
        assertEquals("Salt & Smoke", parsed.title)
        assertEquals(1, parsed.chapters.size)
    }
}
