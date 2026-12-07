/*
 * Copyright 2026 GhostMan612 (SovereignStoryWeaver)
 *
 * Zip-family reader for the ArchiveReader interface (copy-A A2): pure
 * java.util.zip, no native code, JVM-testable. The libarchive engine for
 * RAR/7z lives in LibArchiveReader.kt.
 */

package com.sovereign.storyweaver.data

import java.io.InputStream
import java.util.zip.ZipFile

/** Zip-family reader (zip/cbz, incl. zip-based .cbr). */
class ZipArchiveReader(private val zip: ZipFile) : ArchiveReader {
    override fun <T> useEntries(block: (Sequence<ArchiveEntryInfo>) -> T): T {
        val entries = zip.entries().toList()
            .map { ArchiveEntryInfo(it.name, !it.isDirectory) }
            .asSequence()
        return block(entries)
    }

    override fun getInputStream(entryName: String): InputStream? {
        val entry = zip.getEntry(entryName) ?: return null
        return zip.getInputStream(entry)
    }

    override fun close() = zip.close()
}
