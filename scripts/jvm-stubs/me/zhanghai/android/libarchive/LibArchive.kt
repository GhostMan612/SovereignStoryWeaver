package me.zhanghai.android.libarchive

import java.nio.ByteBuffer

/** Minimal JVM stubs for me.zhanghai.android.libarchive (test-compile only; never shipped).
 * The native libarchive-jni.so cannot load on this VM; these stubs exist only
 * so the copy-A2 reader code compiles in the JVM harness. No test exercises them. */
class ArchiveException(message: String? = null) : Exception(message)

object Archive {
    fun readNew(): Long = 0L
    fun setCharset(archive: Long, charset: ByteArray) {}
    fun readSupportFilterAll(archive: Long) {}
    fun readSupportFormatAll(archive: Long) {}
    fun readOpenMemoryUnsafe(archive: Long, buffer: Long, size: Long) {}
    fun readData(archive: Long, buffer: ByteBuffer): Long = 0L
    fun readFree(archive: Long) {}
    fun readNextHeader(archive: Long): Long = 0L
}

object ArchiveEntry {
    const val AE_IFREG: Int = 0x8000
    fun pathnameUtf8(entry: Long): String? = null
    fun pathname(entry: Long): ByteArray? = null
    fun filetype(entry: Long): Int = 0
}
