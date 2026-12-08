package android.system

import java.io.FileDescriptor

/** Minimal JVM stubs for android.system.Os/OsConstants (test-compile only; never shipped). */
object Os {
    fun mmap(address: Long, length: Long, prot: Int, flags: Int, fd: FileDescriptor, offset: Long): Long = 0L
    fun munmap(address: Long, length: Long) {}
}

object OsConstants {
    const val PROT_READ: Int = 1
    const val MAP_PRIVATE: Int = 2
}
