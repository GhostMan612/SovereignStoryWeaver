/*
 * Copyright 2026 GhostMan612 (SovereignStoryWeaver)
 *
 * Archive allowlist adapted from Mihon (https://github.com/mihonapp/mihon),
 * source-local/src/main/kotlin/tachiyomi/source/local/io/Archive.kt
 * (main 3ba8b8d8), licensed under the Apache License, Version 2.0.
 * See NOTICE for the full attribution. Adaptations: Mihon's UniFile
 * argument became a file name (StoryWeaver routes by SAF display name /
 * content sniffing, never by raw path); the allowlist is split by engine
 * (below) because only the zip family runs without native code.
 */

package com.sovereign.storyweaver.data

/**
 * Archive formats StoryWeaver accepts for comics (Mihon's
 * SUPPORTED_ARCHIVE_TYPES, verbatim).
 */
object Archive {

    val SUPPORTED_ARCHIVE_TYPES = listOf("zip", "cbz", "rar", "cbr", "7z", "cb7", "tar", "cbt")

    /** Readable with java.util.zip — no native code, JVM-testable. */
    val ZIP_FAMILY = setOf("zip", "cbz")

    /**
     * Need the libarchive engine ([LibArchiveReader]): RAR, 7z, tar and
     * their comic aliases. The wrapper (me.zhanghai.android.libarchive) is
     * Apache-2.0 and the native libarchive is BSD-2-Clause (both verified,
     * see NOTICE), but the bundled libarchive-jni.so 16 KB ELF alignment is
     * a laptop/CI leg — unverified on this VM.
     */
    val LIBARCHIVE_ONLY = setOf("rar", "cbr", "7z", "cb7", "tar", "cbt")

    enum class ArchiveEngine { ZIP, LIBARCHIVE }

    fun isSupported(fileName: String): Boolean =
        fileName.substringAfterLast('.', "").lowercase() in SUPPORTED_ARCHIVE_TYPES

    /** Which engine reads this file, by extension; null when unsupported. */
    fun engineFor(fileName: String): ArchiveEngine? {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when (ext) {
            in ZIP_FAMILY -> ArchiveEngine.ZIP
            in LIBARCHIVE_ONLY -> ArchiveEngine.LIBARCHIVE
            else -> null
        }
    }

    private val ZIP_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04) // "PK\x03\x04"
    private val RAR_MAGIC_V4 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00) // "Rar!\x1a\x07\x00"
    private val RAR_MAGIC_V5 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01) // "Rar!\x1a\x07\x01"
    private val SEVEN_Z_MAGIC = byteArrayOf(0x37, 0x7A, 0xBC.toByte(), 0xAF.toByte(), 0x27, 0x1C) // "7z..."

    /**
     * Sniffs the archive engine from leading magic bytes (content, never
     * the extension — the importer sniffs format). Tar has no magic
     * (its "ustar" marker sits at offset 257), so tar/cbt are NOT
     * sniffable here and fall through to the extension route; that leg is
     * intentionally left out of this PR.
     */
    fun sniffFormat(prefix: ByteArray): ArchiveEngine? = when {
        prefix.startsWith(ZIP_MAGIC) -> ArchiveEngine.ZIP
        prefix.startsWith(RAR_MAGIC_V4) -> ArchiveEngine.LIBARCHIVE
        prefix.startsWith(RAR_MAGIC_V5) -> ArchiveEngine.LIBARCHIVE
        prefix.startsWith(SEVEN_Z_MAGIC) -> ArchiveEngine.LIBARCHIVE
        else -> null
    }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean {
        if (size < prefix.size) return false
        return prefix.indices.all { this[it] == prefix[it] }
    }
}
