/*
 * Copyright 2026 GhostMan612 (SovereignStoryWeaver)
 *
 * Page loading adapted from Mihon (https://github.com/mihonapp/mihon),
 * app/src/main/java/eu/kanade/tachiyomi/ui/reader/loader/ArchivePageLoader.kt
 * (main 3ba8b8d8), licensed under the Apache License, Version 2.0.
 * See NOTICE for the full attribution. Adaptations: Mihon's ReaderPage /
 * PageLoader / ImageUtil.isImage (content-sniffed) became a plain
 * ArchivePage with a lazy stream supplier and StoryWeaver's own
 * CbzParser.isPage extension check; the natural-order sort reuses the
 * existing NaturalOrder comparator instead of Mihon's
 * compareToCaseInsensitiveNaturalOrder.
 */

package com.sovereign.storyweaver.data

import java.io.InputStream

/** One comic page in an archive: its index, entry name, and a lazy stream. */
data class ArchivePage(
    val index: Int,
    val name: String,
    /** Opens the entry's bytes on demand — pages are never all decoded up front. */
    val stream: () -> InputStream,
)

/**
 * Loader used to load a chapter from an archive file (Mihon's
 * ArchivePageLoader.getPages shape): image entries only, natural-order
 * sort, one lazy stream per page.
 */
object ArchivePageLoader {
    fun getPages(reader: ArchiveReader): List<ArchivePage> = reader.useEntries { entries ->
        entries
            .filter { it.isFile && CbzParser.isPage(it.name, false) }
            .sortedWith(compareBy(NaturalOrder) { it.name })
            .mapIndexed { i, entry ->
                ArchivePage(i, entry.name) { reader.getInputStream(entry.name)!! }
            }
            .toList()
    }
}
