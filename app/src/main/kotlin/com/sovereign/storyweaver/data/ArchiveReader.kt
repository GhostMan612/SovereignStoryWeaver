/*
 * Copyright 2026 GhostMan612 (SovereignStoryWeaver)
 *
 * Archive-reader interface adapted from Mihon (https://github.com/mihonapp/mihon),
 * core/archive/src/main/kotlin/mihon/core/archive/ArchiveReader.kt
 * (main 3ba8b8d8), licensed under the Apache License, Version 2.0.
 * See NOTICE for the full attribution. The mmap/libarchive engine lives in
 * LibArchiveReader.kt (Android-only); the zip-family engine in
 * ZipArchiveReader.kt (pure java.util.zip, JVM-testable).
 */

package com.sovereign.storyweaver.data

import java.io.Closeable
import java.io.InputStream

/** One entry in an archive, as the page loader sees it. */
data class ArchiveEntryInfo(val name: String, val isFile: Boolean)

/**
 * Archive access behind one interface: mmap + lazy per-entry streams for
 * the libarchive engine, ZipFile for the zip family. Callers never hold
 * all pages decoded up front — [getInputStream] opens one entry at a time.
 */
interface ArchiveReader : Closeable {
    fun <T> useEntries(block: (Sequence<ArchiveEntryInfo>) -> T): T
    fun getInputStream(entryName: String): InputStream?
}
