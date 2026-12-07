/*
 * Copyright 2026 GhostMan612 (SovereignStoryWeaver)
 *
 * ComicInfo.xml metadata adapted from Mihon (https://github.com/mihonapp/mihon),
 * main 3ba8b8d8, licensed under the Apache License, Version 2.0.
 * See NOTICE for the full attribution. Sources:
 * source-local/src/main/kotlin/tachiyomi/source/local/LocalSource.kt
 * (ComicInfo fill incl. .noxml sentinel, cover from first page) and
 * core-metadata/src/main/java/tachiyomi/core/metadata/comicinfo/ComicInfo.kt
 * (the ComicInfo model + copyFromComicInfo mapping, per the ComicInfo
 * schema v2.0 — https://anansi-project.github.io/docs/comicinfo/schemas/v2.0).
 * Adaptations: Mihon's kotlinx.serialization XML binding became a JDK
 * DocumentBuilder parse (no new serialization dep in this repo); the
 * .noxml sentinel is NOT carried over — Mihon scans a watched directory
 * and must remember fruitless scans, while StoryWeaver imports one file
 * once, so a missing ComicInfo.xml simply stores no row. Cover-from-first-
 * page is already how the comic page store works (p0000 is the first page).
 */

package com.sovereign.storyweaver.data

import java.io.InputStream
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

/** ComicInfo.xml file name, as in Mihon (COMIC_INFO_FILE). */
const val COMIC_INFO_FILE = "ComicInfo.xml"

/**
 * ComicInfo.xml metadata for one comic book (subset of the v2.0 schema —
 * the fields Mihon's copyFromComicInfo reads, plus the chapter fields
 * LocalSource.setChapterDetailsFromComicInfoFile reads).
 */
data class ComicInfo(
    val title: String? = null,
    val series: String? = null,
    val number: String? = null,
    val summary: String? = null,
    val writer: String? = null,
    val penciller: String? = null,
    val inker: String? = null,
    val colorist: String? = null,
    val letterer: String? = null,
    val coverArtist: String? = null,
    val translator: String? = null,
    val genre: String? = null,
    val tags: String? = null,
    val web: String? = null,
    val year: Int? = null,
    val month: Int? = null,
    val day: Int? = null,
    val publishingStatus: String? = null,
)

/**
 * What lands in the book_content.db comic_metadata table: Mihon's
 * copyFromComicInfo mapping, applied (series → title, writer → author,
 * genre + tags joined, penciller/inker/colorist/letterer/coverArtist
 * joined into artist). [summary] is stored but NEVER rendered in the
 * library — a synopsis is spoiler-bearing (REA §11), so it waits for a
 * spoiler-gated surface. [hasComicInfo] is false when the row comes only
 * from a recognized chapter number (no ComicInfo.xml in the archive).
 */
data class ComicBookMetadata(
    val series: String? = null,
    val number: String? = null,
    val summary: String? = null,
    val writer: String? = null,
    val artist: String? = null,
    val genre: String? = null,
    val year: Int? = null,
    val month: Int? = null,
    val day: Int? = null,
    val publishingStatus: String? = null,
    val hasComicInfo: Boolean = false,
)

/** Mihon's copyFromComicInfo, as a pure mapping. */
fun ComicInfo.toBookMetadata(): ComicBookMetadata {
    val genre = listOfNotNull(genre, tags)
        .distinct()
        .joinToString(", ") { it.trim() }
        .takeIf { it.isNotEmpty() }
    val artist = listOfNotNull(penciller, inker, colorist, letterer, coverArtist)
        .flatMap { it.split(", ") }
        .distinct()
        .joinToString(", ") { it.trim() }
        .takeIf { it.isNotEmpty() }
    return ComicBookMetadata(
        series = series,
        number = number,
        summary = summary,
        writer = writer,
        artist = artist,
        genre = genre,
        year = year?.takeIf { it > 0 },
        month = month?.takeIf { it > 0 },
        day = day?.takeIf { it > 0 },
        publishingStatus = publishingStatus,
        hasComicInfo = true,
    )
}

/** Finds the ComicInfo.xml entry in a CBZ, if any (name match is case-insensitive). */
fun readComicInfo(zip: ZipFile): ComicInfo? {
    val entry = zip.entries().toList().firstOrNull {
        !it.isDirectory && it.name.substringAfterLast('/').equals(COMIC_INFO_FILE, ignoreCase = true)
    } ?: return null
    return zip.getInputStream(entry)?.use { parseComicInfo(it) }
}

/**
 * Finds the ComicInfo.xml entry through an [ArchiveReader] (copy-A A2
 * engines), if any (name match is case-insensitive). Same lookup as the
 * ZipFile overload, for the shared importFromArchive path.
 */
fun readComicInfo(reader: ArchiveReader): ComicInfo? {
    val name = reader.useEntries { entries ->
        entries.firstOrNull {
            it.isFile && it.name.substringAfterLast('/').equals(COMIC_INFO_FILE, ignoreCase = true)
        }?.name
    } ?: return null
    return reader.getInputStream(name)?.use { parseComicInfo(it) }
}

/**
 * Parses ComicInfo.xml. Returns null (never throws) when the XML is
 * absent or malformed — bad metadata must never fail an import, exactly
 * as Mihon's getMangaDetails catches and logs instead of failing.
 */
fun parseComicInfo(stream: InputStream): ComicInfo? {
    return runCatching {
        val factory = DocumentBuilderFactory.newInstance()
        // No external entities: ComicInfo.xml is untrusted archive content.
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        factory.isExpandEntityReferences = false
        val doc = factory.newDocumentBuilder().parse(stream)
        val root = doc.documentElement ?: return null
        if (root.tagName != "ComicInfo") return null
        fun text(tag: String): String? {
            val nodes = root.getElementsByTagName(tag)
            if (nodes.length > 0) {
                return nodes.item(0).textContent?.trim()?.takeIf { it.isNotEmpty() }
            }
            // Prefixed form (e.g. ty:PublishingStatusTachiyomi) with a
            // non-namespace-aware parse: match on the local part.
            val all = root.getElementsByTagName("*")
            for (i in 0 until all.length) {
                val node = all.item(i)
                if (node.nodeName.substringAfter(':') == tag) {
                    return node.textContent?.trim()?.takeIf { it.isNotEmpty() }
                }
            }
            return null
        }
        fun int(tag: String): Int? = text(tag)?.toIntOrNull()
        ComicInfo(
            title = text("Title"),
            series = text("Series"),
            number = text("Number"),
            summary = text("Summary"),
            writer = text("Writer"),
            penciller = text("Penciller"),
            inker = text("Inker"),
            colorist = text("Colorist"),
            letterer = text("Letterer"),
            coverArtist = text("CoverArtist"),
            translator = text("Translator"),
            genre = text("Genre"),
            tags = text("Tags"),
            web = text("Web"),
            year = int("Year"),
            month = int("Month"),
            day = int("Day"),
            // Mihon stores this under its namespaced extension element
            // (PublishingStatusTachiyomi); the plain v2.0 name is checked first.
            publishingStatus = text("PublishingStatus") ?: text("PublishingStatusTachiyomi"),
        )
    }.getOrNull()
}
