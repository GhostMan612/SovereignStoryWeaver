package android.database

import java.io.Closeable

/** Minimal JVM stub for android.database.Cursor (test-compile only; never shipped). */
interface Cursor : Closeable {
    fun moveToFirst(): Boolean
    fun getString(columnIndex: Int): String?
}
