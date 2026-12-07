/*
 * Copyright 2026 GhostMan612 (SovereignStoryWeaver)
 *
 * Strip geometry adapted from Mihon (https://github.com/mihonapp/mihon),
 * app/src/main/java/eu/kanade/tachiyomi/data/coil/ImageDecoder.kt
 * (main 3ba8b8d8), licensed under the Apache License, Version 2.0.
 * See NOTICE for the full attribution. The strip-splitting algorithm is
 * Mihon's: strips of about STRIP_BYTES each, a MAX_PAGE_BYTES page budget,
 * a MAX_STRIP_WIDTH texture cap, and power-of-two in-decode downsampling.
 * The native ca.mpreg.imagedecoder frame path was NOT adopted (its license
 * is unverified); strips here are cut with BitmapRegionDecoder instead, so
 * a page never exists as one whole bitmap and only on-screen strips are
 * decoded and uploaded. The Semaphore(1) bound on concurrent strip
 * decodes is kept (Mihon's stripDecodes), even though region decoding
 * holds no shared native frame — it still bounds native decoder instances.
 */

package com.sovereign.storyweaver.data

import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * Pure strip geometry for the comic viewport (Mihon ImageDecoder.kt port).
 *
 * A page is cut into horizontal strips of about [STRIP_BYTES] each. The
 * renderer decodes and uploads only the strips on screen instead of the
 * whole page as one texture, which is what attacks the 24 MB LRU pressure
 * in [com.sovereign.storyweaver.ui.ComicViewport].
 *
 * All dimensions in [Plan] are in decoded pixels (after [Plan.sampleSize]),
 * except [Plan.stripWidth] / [Strip.displayHeight], which are the size the
 * strip is drawn at: strips are scaled down to [Plan.stripWidth] exactly
 * like Mihon's matrix scale, so zooming in still shows the page's detail
 * unless that would make the page take more than [MAX_PAGE_BYTES].
 */
object StripPlan {

    /** Target size of one strip in bytes (~4 MB, Mihon's STRIP_BYTES). */
    const val STRIP_BYTES = 4 * 1024 * 1024

    /** A page may take at most this many bytes after sampling (128 MB). */
    const val MAX_PAGE_BYTES = 128 * 1024 * 1024

    /** Older GPUs can't draw a texture wider than this (4096 px). */
    const val MAX_STRIP_WIDTH = 4096

    /** Max concurrent strip decodes (Mihon's stripDecodes Semaphore(1)). */
    const val STRIP_DECODE_PERMITS = 1

    data class Strip(
        /** Index of this strip within the page, top to bottom. */
        val index: Int,
        /** First decoded row of this strip. */
        val top: Int,
        /** Height of this strip in decoded rows. */
        val height: Int,
        /** Height the strip is drawn at (scaled by stripWidth / decodedWidth). */
        val displayHeight: Int,
    )

    data class Plan(
        val sourceWidth: Int,
        val sourceHeight: Int,
        val sampleSize: Int,
        val decodedWidth: Int,
        val decodedHeight: Int,
        /** Width every strip is drawn at; never narrower than the view. */
        val stripWidth: Int,
        /** Rows per strip in display pixels. */
        val stripRows: Int,
        /** Rows per strip in decoded pixels. */
        val bandRows: Int,
        val strips: List<Strip>,
    )

    /**
     * Computes the strip plan for a page of [pageWidth] x [pageHeight]
     * source pixels shown at [viewWidthPx] wide ([reqHeightPx] is the height
     * the sampler targets; the viewport passes viewWidth * 3, as before).
     * [bytesPerPixel] is 4 for ARGB_8888, 8 for RGBA_F16 HDR.
     */
    fun compute(
        pageWidth: Int,
        pageHeight: Int,
        viewWidthPx: Int,
        reqHeightPx: Int,
        bytesPerPixel: Int = 4,
    ): Plan {
        require(pageWidth > 0 && pageHeight > 0) { "Page dimensions must be positive" }
        require(viewWidthPx > 0 && reqHeightPx > 0) { "Target dimensions must be positive" }
        require(bytesPerPixel > 0) { "bytesPerPixel must be positive" }

        // In-decode power-of-two downsampling, as in Mihon (Coil's
        // calculateInSampleSize); here via the existing WO-003 helper.
        val sampleSize = ImageDownsampling.calculateInSampleSize(
            pageWidth, pageHeight, viewWidthPx, reqHeightPx,
        )
        val decodedWidth = ceil(pageWidth / sampleSize.toDouble()).toInt().coerceAtLeast(1)
        val decodedHeight = ceil(pageHeight / sampleSize.toDouble()).toInt().coerceAtLeast(1)

        // Largest whole width still inside the page budget (Mihon's formula).
        val budgetWidth = sqrt(
            MAX_PAGE_BYTES.toDouble() / bytesPerPixel * decodedWidth / decodedHeight,
        ).toInt().coerceAtLeast(1)
        // Strips are never narrower than the view, so the page stays sharp
        // unzoomed; never wider than the GPU texture cap.
        val stripWidth = maxOf(viewWidthPx, minOf(decodedWidth, budgetWidth))
            .coerceAtMost(MAX_STRIP_WIDTH)
            .coerceIn(1, decodedWidth)
        val scale = stripWidth.toFloat() / decodedWidth

        // Strips of about the same size in bytes, so each takes about as
        // long to upload (Mihon's stripRows / bandRows).
        val stripRows = (STRIP_BYTES / (stripWidth * bytesPerPixel)).coerceAtLeast(1)
        val bandRows = (stripRows / scale).toInt().coerceIn(1, decodedHeight)

        val strips = (0 until decodedHeight step bandRows).mapIndexed { index, top ->
            val rows = minOf(bandRows, decodedHeight - top)
            Strip(
                index = index,
                top = top,
                height = rows,
                displayHeight = (rows * scale).toInt().coerceAtLeast(1),
            )
        }
        return Plan(
            sourceWidth = pageWidth,
            sourceHeight = pageHeight,
            sampleSize = sampleSize,
            decodedWidth = decodedWidth,
            decodedHeight = decodedHeight,
            stripWidth = stripWidth,
            stripRows = stripRows,
            bandRows = bandRows,
            strips = strips,
        )
    }
}
