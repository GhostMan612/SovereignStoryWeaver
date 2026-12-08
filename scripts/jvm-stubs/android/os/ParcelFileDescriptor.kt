package android.os

import java.io.Closeable
import java.io.File
import java.io.FileDescriptor

/** Minimal JVM stub for android.os.ParcelFileDescriptor (test-compile only; never shipped). */
class ParcelFileDescriptor private constructor(val fileDescriptor: FileDescriptor) : Closeable {
    val statSize: Long get() = 0L
    override fun close() {}
    companion object {
        const val MODE_READ_ONLY: Int = 0x10000000
        fun open(file: File, mode: Int): ParcelFileDescriptor =
            ParcelFileDescriptor(FileDescriptor())
    }
}
