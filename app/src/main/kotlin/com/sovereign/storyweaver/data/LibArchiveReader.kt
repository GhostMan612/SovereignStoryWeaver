/*
 * Copyright 2026 GhostMan612 (SovereignStoryWeaver)
 *
 * LibArchiveReader + ArchiveInputStream adapted from Mihon
 * (https://github.com/mihonapp/mihon), main 3ba8b8d8, licensed under the
 * Apache License, Version 2.0. See NOTICE for the full attribution.
 * Sources: core/archive/src/main/kotlin/mihon/core/archive/ArchiveReader.kt
 * (mmap over a ParcelFileDescriptor + ArchiveInputStream) and
 * core/archive/src/main/kotlin/mihon/core/archive/ArchiveInputStream.kt
 * (Mihon's own InputStream over me.zhanghai.android.libarchive's static
 * JNI API). Android-only: ParcelFileDescriptor + Os.mmap + the native
 * libarchive-jni.so, whose 16 KB ELF alignment is a laptop/CI leg.
 */

package com.sovereign.storyweaver.data

import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry
import me.zhanghai.android.libarchive.ArchiveException
import java.io.InputStream
import java.nio.ByteBuffer
import kotlin.concurrent.Volatile

/**
 * Libarchive reader (rar/cbr, 7z/cb7, tar/cbt): direct port of Mihon's
 * ArchiveReader — the file is mmap'd read-only and the native reader
 * walks the mapping.
 */
class LibArchiveReader(pfd: ParcelFileDescriptor) : ArchiveReader {
    private val size = pfd.statSize
    private val address = Os.mmap(0, size, OsConstants.PROT_READ, OsConstants.MAP_PRIVATE, pfd.fileDescriptor, 0)

    override fun <T> useEntries(block: (Sequence<ArchiveEntryInfo>) -> T): T =
        ArchiveInputStream(address, size).use {
            block(generateSequence { it.getNextEntry() })
        }

    override fun getInputStream(entryName: String): InputStream? {
        val archive = ArchiveInputStream(address, size)
        try {
            while (true) {
                val entry = archive.getNextEntry() ?: break
                if (entry.name == entryName) {
                    return archive
                }
            }
        } catch (e: ArchiveException) {
            archive.close()
            throw e
        }
        archive.close()
        return null
    }

    override fun close() {
        Os.munmap(address, size)
    }
}

/**
 * Mihon's ArchiveInputStream, ported verbatim apart from the package and
 * the entry type: an InputStream over one libarchive handle opened on a
 * memory-mapped buffer. [getNextEntry] advances the read head; the stream
 * then yields that entry's bytes.
 */
internal class ArchiveInputStream(buffer: Long, size: Long) : InputStream() {
    private val lock = Any()

    @Volatile
    private var isClosed = false

    private val archive = Archive.readNew()

    init {
        try {
            Archive.setCharset(archive, Charsets.UTF_8.name().toByteArray())
            Archive.readSupportFilterAll(archive)
            Archive.readSupportFormatAll(archive)
            Archive.readOpenMemoryUnsafe(archive, buffer, size)
        } catch (e: ArchiveException) {
            close()
            throw e
        }
    }

    private val oneByteBuffer = ByteBuffer.allocateDirect(1)

    override fun read(): Int {
        read(oneByteBuffer)
        return if (oneByteBuffer.hasRemaining()) oneByteBuffer.get().toUByte().toInt() else -1
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        val buffer = ByteBuffer.wrap(b, off, len)
        read(buffer)
        return if (buffer.hasRemaining()) buffer.remaining() else -1
    }

    private fun read(buffer: ByteBuffer) {
        buffer.clear()
        Archive.readData(archive, buffer)
        buffer.flip()
    }

    override fun close() {
        synchronized(lock) {
            if (isClosed) return
            isClosed = true
        }

        Archive.readFree(archive)
    }

    fun getNextEntry(): ArchiveEntryInfo? {
        return Archive.readNextHeader(archive).takeUnless { it == 0L }?.let { entry ->
            val name = ArchiveEntry.pathnameUtf8(entry)
                ?: ArchiveEntry.pathname(entry)?.decodeToString() ?: return null
            val isFile = ArchiveEntry.filetype(entry) == ArchiveEntry.AE_IFREG
            ArchiveEntryInfo(name, isFile)
        }
    }
}
