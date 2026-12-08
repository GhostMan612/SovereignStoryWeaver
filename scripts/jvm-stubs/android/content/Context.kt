package android.content

import android.database.Cursor
import android.net.Uri
import java.io.File

/** Minimal JVM stub for android.content.Context/ContentResolver (test-compile only). */
open class Context {
    open val applicationContext: Context get() = this
    open val contentResolver: ContentResolver get() = ContentResolver()
    open val cacheDir: File get() = File(System.getProperty("java.io.tmpdir"))
    open val filesDir: File get() = File(System.getProperty("java.io.tmpdir"))
    open val packageName: String get() = "com.sovereign.storyweaver"
}

open class ContentResolver {
    open fun openInputStream(uri: Uri): java.io.InputStream? = null
    open fun query(
        uri: Uri,
        projection: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?
    ): Cursor? = null
}
