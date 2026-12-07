package com.sovereign.storyweaver.data

import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * Pure CBZ page listing (WO-003): image entries in natural reading order.
 * Junk entries (__MACOSX, dotfiles, Thumbs.db) are ignored. Callers stream
 * each entry to storage — page bytes are never all held in memory at once
 * beyond a single page during copy.
 */
object CbzParser {
    val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "avif")

    fun pageEntries(zip: ZipFile): List<ZipEntry> =
        zip.entries().toList()
            .filter { entry -> isPage(entry.name, entry.isDirectory) }
            .sortedWith(compareBy(NaturalOrder) { it.name })

    /**
     * Archive-reader overload (copy-A A2): same page listing, but over the
     * [ArchiveReader] interface, so RAR/7z/CB7 archives read through the
     * libarchive engine list pages exactly like CBZ does through ZipFile.
     */
    fun pageEntries(reader: ArchiveReader): List<ArchivePage> =
        ArchivePageLoader.getPages(reader)

    fun isPage(entryName: String, isDirectory: Boolean): Boolean {
        if (isDirectory) return false
        if (entryName.startsWith("__MACOSX/")) return false
        val baseName = entryName.substringAfterLast('/')
        if (baseName.startsWith(".")) return false
        if (baseName.equals("Thumbs.db", ignoreCase = true)) return false
        val ext = baseName.substringAfterLast('.', "").lowercase()
        return ext in IMAGE_EXTENSIONS
    }
}
