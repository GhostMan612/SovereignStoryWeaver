/*
 * Copyright 2026 GhostMan612 (SovereignStoryWeaver)
 *
 * Strip rendering adapted from Mihon (https://github.com/mihonapp/mihon),
 * app/src/main/java/eu/kanade/tachiyomi/data/coil/ImageDecoder.kt
 * (main 3ba8b8d8), licensed under the Apache License, Version 2.0.
 * See NOTICE for the full attribution. Mihon's native
 * ca.mpreg.imagedecoder frame path was NOT adopted (license unverified);
 * strips are cut with BitmapRegionDecoder instead — see
 * data/StripPlan.kt for the ported geometry. Only on-screen strips are
 * decoded and uploaded to the GPU; a page never exists as one bitmap.
 */

package com.sovereign.storyweaver.ui

import android.graphics.Bitmap
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.sovereign.storyweaver.data.StripPlan
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

/** Bounded strip cache (WO-003 zero-OOM, now per strip): ~24 MB, LRU-evicted. */
private val pageCache: android.util.LruCache<String, Bitmap> =
    object : android.util.LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

/** Mihon's stripDecodes Semaphore(1): at most one strip decode at a time. */
private val stripDecodes = Semaphore(StripPlan.STRIP_DECODE_PERMITS)

/**
 * WO-003 comic viewport, strip-decoded (copy-A A1): virtualized page list
 * behind translucent chrome. Each page is cut into strips of about 4 MB
 * ([StripPlan]); only the strips on screen are region-decoded (bounds-only
 * first pass + power-of-two inSampleSize + scale to the strip width) on
 * Dispatchers.IO. A full-res page bitmap is never held, and the LruCache
 * caps retained strips at ~24 MB.
 *
 * Copy-D D1: tap zones (Mihon ViewerNavigation, Apache-2.0). When
 * [tapZoneSettings] is enabled (any mode other than DISABLED), taps on the
 * page area resolve through [TapZoneMap] instead of the per-page tap:
 * FORWARD/BACKWARD turn one page (clamped), MENU toggles the header chrome.
 * DISABLED (the default) preserves the WO-003 behaviour: tapping a page
 * persists it as the cursor. [isRightToLeft] mirrors LEFT/RIGHT for RTL
 * manga. detectTapGestures only fires for taps, so scrolling is unaffected.
 *
 * Copy-D D2: fit modes + dual-page (Mihon ScaleType / dual-page prefs,
 * Apache-2.0). [scaleType] selects the layout fit; [dualPageSettings]
 * pairs pages into spreads (ALWAYS, or WIDE in landscape). Known limit:
 * the decode path stays width-targeted for the zero-OOM invariant, so
 * FIT_HEIGHT and ORIGINAL_SIZE are honoured at layout level (ContentScale
 * on each strip) rather than by re-decoding per mode.
 */
@Composable
fun ComicViewport(
    title: String,
    pages: List<File>,
    cursorPage: Int,
    fillBackground: Boolean,
    onPageTap: (Int) -> Unit,
    onOpenLibrary: () -> Unit,
    modifier: Modifier = Modifier,
    tapZoneSettings: TapZoneSettings = TapZoneSettings.DISABLED,
    isRightToLeft: Boolean = false,
    scaleType: ComicScaleType = ComicScaleType.FIT_SCREEN,
    dualPageSettings: DualPageSettings = DualPageSettings(),
) {
    val listState = rememberLazyListState()
    var showChrome by remember { mutableStateOf(true) }
    val zonesEnabled = tapZoneSettings.mode != TapNavigationMode.DISABLED
    Column(
        modifier
            .fillMaxSize()
            .then(
                if (fillBackground) Modifier.background(MaterialTheme.colorScheme.background)
                else Modifier
            )
    ) {
        if (showChrome || !zonesEnabled) {
            Surface(color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (pages.isEmpty()) "No pages"
                            else "Page ${cursorPage.coerceIn(0, pages.lastIndex) + 1} of ${pages.size}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    TextButton(onClick = onOpenLibrary) { Text("Library") }
                }
            }
        }

        if (pages.isEmpty()) {
            Text(
                "No pages imported for this comic.",
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(24.dp)
            )
        } else {
            // Tap zones resolve against the viewport size, so the list sits
            // inside a BoxWithConstraints. With zones off this is a plain list
            // with the WO-003 per-page tap; with zones on, taps resolve via
            // TapZoneMap and the per-page clickable is dropped so a tap is
            // handled exactly once. Dual-page spreads also need the viewport
            // shape (WIDE spreads only pair in landscape), so the grouping
            // is computed here too; scroll position is a group index.
            BoxWithConstraints(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .then(
                        if (zonesEnabled) {
                            Modifier.pointerInput(tapZoneSettings, isRightToLeft, pages.size, cursorPage) {
                                detectTapGestures { offset ->
                                    val x = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                    val y = (offset.y / size.height.toFloat()).coerceIn(0f, 1f)
                                    when (TapZoneMap.actionAt(tapZoneSettings, isRightToLeft, x, y)) {
                                        TapAction.MENU -> showChrome = !showChrome
                                        TapAction.FORWARD -> {
                                            val next = (cursorPage + 1).coerceAtMost(pages.lastIndex)
                                            if (next != cursorPage) onPageTap(next)
                                        }
                                        TapAction.BACKWARD -> {
                                            val prev = (cursorPage - 1).coerceAtLeast(0)
                                            if (prev != cursorPage) onPageTap(prev)
                                        }
                                    }
                                }
                            }
                        } else {
                            Modifier
                        }
                    )
            ) {
                val isLandscape = maxWidth > maxHeight
                val groups = remember(pages.size, dualPageSettings, isLandscape) {
                    ComicFit.pageGroups(pages.size, dualPageSettings, isLandscape, false)
                }
                val contentScale = contentScaleFor(scaleType)
                val groupIndex = remember(groups, cursorPage) {
                    groups.indexOfFirst { cursorPage in it }.coerceAtLeast(0)
                }
                LaunchedEffect(groups) {
                    if (groups.isNotEmpty()) {
                        listState.scrollToItem(groupIndex)
                    }
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(groups, key = { it.joinToString(",") }) { group ->
                        if (group.size == 1) {
                            ComicPageStrips(
                                file = pages[group[0]],
                                highlighted = group[0] == cursorPage,
                                contentScale = contentScale,
                                modifier = if (zonesEnabled) Modifier
                                else Modifier.clickable { onPageTap(group[0]) }
                            )
                        } else {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                group.forEach { index ->
                                    ComicPageStrips(
                                        file = pages[index],
                                        highlighted = index == cursorPage,
                                        contentScale = contentScale,
                                        modifier = Modifier
                                            .weight(1f)
                                            .then(
                                                if (zonesEnabled) Modifier
                                                else Modifier.clickable { onPageTap(index) }
                                            )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Compose ContentScale for a Mihon-derived fit mode. */
private fun contentScaleFor(scaleType: ComicScaleType): ContentScale = when (scaleType) {
    ComicScaleType.FIT_SCREEN -> ContentScale.Fit
    ComicScaleType.STRETCH -> ContentScale.FillBounds
    ComicScaleType.FIT_WIDTH -> ContentScale.FillWidth
    ComicScaleType.FIT_HEIGHT -> ContentScale.FillHeight
    ComicScaleType.ORIGINAL_SIZE -> ContentScale.None
    ComicScaleType.SMART_FIT -> ContentScale.Fit
}

@Composable
private fun ComicPageStrips(
    file: File,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.FillWidth,
) {
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .then(
                if (highlighted) Modifier.border(
                    3.dp,
                    MaterialTheme.colorScheme.primary,
                    MaterialTheme.shapes.medium
                )
                else Modifier
            )
    ) {
        val density = LocalDensity.current
        val targetWidthPx = with(density) { maxWidth.toPx() }.toInt().coerceAtLeast(1)
        // Bounds pass only: plan the strips, then decode each on demand.
        val plan by produceState<StripPlan.Plan?>(initialValue = null, file, targetWidthPx) {
            value = withContext(Dispatchers.IO) { planFor(file, targetWidthPx) }
        }
        val currentPlan = plan
        if (currentPlan == null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.7f)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Text("Loading page…", style = MaterialTheme.typography.bodySmall)
            }
        } else {
            Column(Modifier.fillMaxWidth()) {
                currentPlan.strips.forEach { strip ->
                    ComicStripImage(
                        file = file,
                        plan = currentPlan,
                        strip = strip,
                        contentScale = contentScale,
                    )
                }
            }
        }
    }
}

@Composable
private fun ComicStripImage(
    file: File,
    plan: StripPlan.Plan,
    strip: StripPlan.Strip,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.FillWidth,
) {
    var aspect by remember(file, strip.index) {
        mutableStateOf(plan.stripWidth.toFloat() / strip.displayHeight.coerceAtLeast(1))
    }
    val bitmap by produceState<ImageBitmap?>(initialValue = null, file, plan, strip.index) {
        value = withContext(Dispatchers.IO) { decodeStrip(file, plan, strip) }
            ?.also { decoded ->
                aspect = if (decoded.height > 0) decoded.width.toFloat() / decoded.height else aspect
            }
            ?.asImageBitmap()
    }
    val current = bitmap
    if (current != null) {
        Image(
            bitmap = current,
            contentDescription = "Comic page strip ${strip.index + 1} of ${plan.strips.size}",
            contentScale = contentScale,
            modifier = modifier
                .fillMaxWidth()
                .aspectRatio(aspect)
        )
    } else {
        Box(
            modifier
                .fillMaxWidth()
                .aspectRatio(aspect)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Text("Loading strip…", style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Bounds-only pass: page dimensions without decoding any pixels. */
private fun planFor(file: File, targetWidthPx: Int): StripPlan.Plan? {
    val decoder = runCatching { BitmapRegionDecoder.newInstance(file.absolutePath, false) }
        .getOrNull() ?: return null
    return decoder.use {
        if (it.width <= 0 || it.height <= 0) return null
        val reqHeight = (targetWidthPx * 3).coerceAtLeast(1)
        StripPlan.compute(it.width, it.height, targetWidthPx, reqHeight)
    }
}

/**
 * Region-decodes one strip: the strip's rows in *source* coordinates
 * (decodeRegion takes the rect in full-res pixels and applies
 * inSampleSize itself), then scales the band to the strip width —
 * Mihon's matrix scale, via createScaledBitmap. Cached by path+width+
 * strip index. Guarded by [stripDecodes], as in Mihon.
 */
private suspend fun decodeStrip(
    file: File,
    plan: StripPlan.Plan,
    strip: StripPlan.Strip,
): Bitmap? {
    val cacheKey = "${file.absolutePath}@${plan.stripWidth}#${strip.index}"
    pageCache.get(cacheKey)?.let { return it }
    val topSrc = strip.top * plan.sampleSize
    val bottomSrc = minOf((strip.top + strip.height) * plan.sampleSize, plan.sourceHeight)
    if (bottomSrc <= topSrc) return null
    val band = stripDecodes.withPermit {
        withContext(Dispatchers.IO) {
            val decoder = runCatching {
                BitmapRegionDecoder.newInstance(file.absolutePath, false)
            }.getOrNull() ?: return@withContext null
            decoder.use {
                val options = BitmapFactoryOptions(plan.sampleSize)
                it.decodeRegion(
                    Rect(0, topSrc, plan.sourceWidth, bottomSrc),
                    options,
                )
            }
        }
    } ?: return null
    // Scale the band to the strip width (never narrower than the view, never
    // wider than MAX_STRIP_WIDTH); skip the copy when already exact.
    val result = if (band.width != plan.stripWidth) {
        val targetHeight = (band.height * plan.stripWidth / band.width).coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(band, plan.stripWidth, targetHeight, true)
        if (scaled !== band) band.recycle()
        scaled
    } else {
        band
    }
    pageCache.put(cacheKey, result)
    return result
}

private fun BitmapFactoryOptions(sampleSize: Int) =
    android.graphics.BitmapFactory.Options().apply { inSampleSize = sampleSize }
