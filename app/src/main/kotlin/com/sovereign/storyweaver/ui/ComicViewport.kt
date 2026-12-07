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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.sovereign.storyweaver.data.BubbleAdvance
import com.sovereign.storyweaver.data.BubbleRect
import com.sovereign.storyweaver.data.BubbleZoomSession
import com.sovereign.storyweaver.data.ReadingMode
import com.sovereign.storyweaver.data.StripPlan
import com.sovereign.storyweaver.data.ViewerKind
import android.graphics.BitmapFactory
import com.sovereign.storyweaver.comic.PanelBox
import com.sovereign.storyweaver.comic.PanelSegmenter
import com.sovereign.storyweaver.data.BookContentDatabase
import com.sovereign.storyweaver.data.ImageDownsampling
import com.sovereign.storyweaver.domain.ReadingDirection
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
 *
 * Copy-C C1 (Bubble Zoom, clean-room from Play Books): when [bubblesByPage]
 * carries detected bubbles for a page, a long-press enters the ordered
 * bubble-zoom sequence (bubble width ≈ 90% of the viewport, capped 4×,
 * the whole page's strips scaled as a unit — never cropped); tapping
 * advances one bubble, and advancing past the last bubble turns to the
 * next page via [onBubbleSequenceEnd] (default: [onPageTap] on the next
 * page). The zoom gesture attaches only to pages that have bubbles; pages
 * without bubbles keep the WO-003/D1 tap behaviour exactly.
 *
 * Copy-A A4: per-book reading mode (Mihon viewerFlags). [readingMode]
 * selects the viewer kind - RTL paging reverses display order, WEBTOON
 * variants are one continuous strip, and the gap is 0dp seamless /
 * 15dp gapped / 12dp elsewhere. Pages keep their ORIGINAL indices in
 * every callback ([onPageTap], [onBubbleSequenceEnd]); only display order
 * is reversed.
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
    bubblesByPage: Map<Int, List<BubbleRect>> = emptyMap(),
    onBubbleSequenceEnd: (Int) -> Unit = { pageIdx ->
        onPageTap((pageIdx + 1).coerceAtMost(pages.lastIndex))
    },
    // copy-A A4: per-book reading mode (Mihon viewerFlags), persisted by
    // the caller through ReaderSettingsStore.
    readingMode: ReadingMode = ReadingMode.DEFAULT,
    onReadingModeChange: (ReadingMode) -> Unit = {},
    // WO-007 guided panel view (OCR-segmented panels from book_content.db).
    guidedMode: Boolean = false,
    readingDirection: ReadingDirection = ReadingDirection.LTR,
    panels: List<BookContentDatabase.ComicPanel> = emptyList(),
    playingPanelIndex: Int = -1,
    isPlaying: Boolean = false,
    onPlayPause: () -> Unit = {},
    onToggleGuided: () -> Unit = {},
    onToggleDirection: () -> Unit = {},
    onPrefetchPanels: (Int) -> Unit = {},
) {
    val listState = rememberLazyListState()
    var showChrome by remember { mutableStateOf(true) }
    val zonesEnabled = tapZoneSettings.mode != TapNavigationMode.DISABLED
    // copy-A A4: resolve the per-book reading mode to a viewer kind
    // (Mihon viewerFlags -> toViewer). RTL reverses DISPLAY order only -
    // callbacks still carry original page indices.
    val viewerKind = ReadingMode.toViewerKind(readingMode.flagValue)
    val isRtl = viewerKind == ViewerKind.PAGER_RTL
    val orderedPages = remember(pages, isRtl) {
        if (isRtl) pages.reversed() else pages
    }
    val displayCursor = remember(orderedPages, cursorPage, isRtl) {
        if (isRtl) pages.lastIndex - cursorPage else cursorPage
    }
    val flatPanels = remember(panels, readingDirection, pages.size, guidedMode) {
        if (!guidedMode) emptyList()
        else if (panels.isEmpty()) pages.indices.map { FlatPanel(it, 0, PanelBox(0f, 0f, 1f, 1f)) }
        else flattenPanels(panels, readingDirection)
    }
    val pageSpacing = when (viewerKind) {
        ViewerKind.WEBTOON_SEAMLESS -> 0.dp
        ViewerKind.WEBTOON_GAPPED -> 15.dp
        else -> 12.dp
    }
    Column(
        modifier
            .fillMaxSize()
            .then(
                if (fillBackground) Modifier.background(MaterialTheme.colorScheme.background)
                else Modifier
            )
    ) {
        if (showChrome || (!zonesEnabled && !guidedMode)) {
            Surface(color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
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
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = onPlayPause) {
                                Text(if (isPlaying) "Pause" else "Play")
                            }
                            TextButton(onClick = onToggleGuided) {
                                Text(if (guidedMode) "Full page" else "Guided")
                            }
                            if (guidedMode) {
                                TextButton(onClick = onToggleDirection) {
                                    Text(if (readingDirection == ReadingDirection.RTL) "RTL" else "LTR")
                                }
                            }
                            TextButton(onClick = onOpenLibrary) { Text("Library") }
                        }
                    }
                    // copy-A A4: per-book reading mode picker.
                    ReadingModeSelector(
                        readingMode = readingMode,
                        onReadingModeChange = onReadingModeChange
                    )
                }
            }
        }

        if (pages.isEmpty()) {
            Text(
                "No pages imported for this comic.",
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(24.dp)
            )
        } else if (guidedMode) {
            GuidedPanelView(
                pages = pages,
                flatPanels = flatPanels,
                cursorPage = cursorPage,
                playingPanelIndex = playingPanelIndex,
                readingDirection = readingDirection,
                onPrefetchPanels = onPrefetchPanels,
                onToggleChrome = { showChrome = !showChrome },
                modifier = Modifier.weight(1f)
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
                val groups = remember(orderedPages.size, dualPageSettings, isLandscape) {
                    ComicFit.pageGroups(orderedPages.size, dualPageSettings, isLandscape, false)
                }
                val contentScale = contentScaleFor(scaleType)
                val groupIndex = remember(groups, displayCursor) {
                    groups.indexOfFirst { displayCursor in it }.coerceAtLeast(0)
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
                    verticalArrangement = Arrangement.spacedBy(pageSpacing)
                ) {
                    items(groups, key = { it.joinToString(",") }) { group ->
                        if (group.size == 1) {
                            // Display index -> original index (RTL reverses display only).
                            val origIndex = if (isRtl) pages.lastIndex - group[0] else group[0]
                            val pageBubbles = bubblesByPage[origIndex] ?: emptyList()
                            ComicPageStrips(
                                file = orderedPages[group[0]],
                                highlighted = group[0] == displayCursor,
                                contentScale = contentScale,
                                bubbles = pageBubbles,
                                onPageTap = { if (!zonesEnabled) onPageTap(origIndex) },
                                onBubbleSequenceEnd = { onBubbleSequenceEnd(origIndex) },
                                modifier = if (zonesEnabled || pageBubbles.isNotEmpty()) Modifier
                                else Modifier.clickable { onPageTap(origIndex) }
                            )
                        } else {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                group.forEach { index ->
                                    // Display index -> original index (RTL reverses display only).
                                    val origIndex = if (isRtl) pages.lastIndex - index else index
                                    val pageBubbles = bubblesByPage[origIndex] ?: emptyList()
                                    ComicPageStrips(
                                        file = orderedPages[index],
                                        highlighted = index == displayCursor,
                                        contentScale = contentScale,
                                        bubbles = pageBubbles,
                                        onPageTap = { if (!zonesEnabled) onPageTap(origIndex) },
                                        onBubbleSequenceEnd = { onBubbleSequenceEnd(origIndex) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .then(
                                                if (zonesEnabled || pageBubbles.isNotEmpty()) Modifier
                                                else Modifier.clickable { onPageTap(origIndex) }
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
    bubbles: List<BubbleRect> = emptyList(),
    onPageTap: () -> Unit = {},
    onBubbleSequenceEnd: () -> Unit = {},
) {
    // Copy-C C1: zoomIndex mirrors BubbleZoomSession.currentIndex so Compose
    // recomposes when the session advances; the session owns the sequence.
    var zoomIndex by remember(file) { mutableStateOf(-1) }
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
        val targetHeightPx = with(density) { maxHeight.toPx() }.toInt().coerceAtLeast(1)
        val zoomSession = remember(file, bubbles, targetWidthPx, targetHeightPx) {
            BubbleZoomSession(bubbles, targetWidthPx, targetHeightPx)
        }
        val zoomedBubble = zoomSession.bubbles.getOrNull(zoomIndex)
        val zoomScale = zoomedBubble?.let { zoomSession.scaleFor(it) } ?: 1f
        val zoomTranslation = zoomedBubble?.let { zoomSession.translationFor(it, zoomScale) }
        // The bubble gesture attaches only when the page has bubbles: without
        // bubbles the page keeps the exact WO-003/D1 tap behaviour (per-page
        // clickable when zones are off, tap-zone handler when on). With
        // bubbles, the gesture owns taps (advance-or-page-tap) and long-press
        // (enter zoom); the caller's onPageTap is a no-op when tap zones are
        // on, so the zone handler still owns plain taps. Known seam: with tap
        // zones ON, a tap while zoomed advances the bubble and may also fire
        // the zone action — zones are off by default.
        val gestureModifier = if (bubbles.isEmpty()) Modifier else Modifier.pointerInput(file, bubbles, zoomIndex) {
            detectTapGestures(
                onTap = {
                    if (zoomIndex >= 0) {
                        when (val next = zoomSession.advance()) {
                            is BubbleAdvance.NextBubble -> zoomIndex = zoomSession.currentIndex
                            BubbleAdvance.NextPage -> {
                                zoomIndex = -1
                                onBubbleSequenceEnd()
                            }
                        }
                    } else {
                        onPageTap()
                    }
                },
                onLongPress = {
                    if (bubbles.isNotEmpty() && zoomIndex < 0) {
                        zoomSession.enter()
                        zoomIndex = zoomSession.currentIndex
                    }
                }
            )
        }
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
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .then(gestureModifier),
                contentAlignment = Alignment.Center
            ) {
                Text("Loading page…", style = MaterialTheme.typography.bodySmall)
            }
        } else {
            Box(Modifier.fillMaxWidth().then(gestureModifier)) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            scaleX = zoomScale
                            scaleY = zoomScale
                            translationX = zoomTranslation?.first ?: 0f
                            translationY = zoomTranslation?.second ?: 0f
                            // Scale about the top-left origin, matching
                            // BubbleZoomSession.translationFor math.
                            transformOrigin = TransformOrigin(0f, 0f)
                        }
                ) {
                    currentPlan.strips.forEach { strip ->
                        ComicStripImage(
                            file = file,
                            plan = currentPlan,
                            strip = strip,
                            contentScale = contentScale,
                        )
                    }
                }
                if (zoomedBubble != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 8.dp)
                    ) {
                        Text(
                            "Bubble ${zoomIndex + 1} of ${bubbles.size} — tap for next",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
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
    val decoder: BitmapRegionDecoder = runCatching {
        BitmapRegionDecoder.newInstance(file.absolutePath, false)
    }.getOrNull() ?: return null
    // BitmapRegionDecoder is not Closeable; recycle() is its release hook.
    return try {
        if (decoder.width <= 0 || decoder.height <= 0) {
            null
        } else {
            val reqHeight = (targetWidthPx * 3).coerceAtLeast(1)
            StripPlan.compute(decoder.width, decoder.height, targetWidthPx, reqHeight)
        }
    } finally {
        decoder.recycle()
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
            val decoder: BitmapRegionDecoder = runCatching {
                BitmapRegionDecoder.newInstance(file.absolutePath, false)
            }.getOrNull() ?: return@withContext null
            try {
                val options = BitmapFactoryOptions(plan.sampleSize)
                decoder.decodeRegion(
                    Rect(0, topSrc, plan.sourceWidth, bottomSrc),
                    options,
                )
            } finally {
                decoder.recycle()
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

// ---------------------------------------------------------------------------
// WO-007 Guided Panel View (OCR-segmented panels from book_content.db).
// Remote strip/bubble rendering above stays the default; guided mode crops
// one segmented panel at a time from a 1280 px sampled page decode.
// ---------------------------------------------------------------------------

private val cropCache: android.util.LruCache<String, Bitmap> =
    object : android.util.LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.byteCount / 1024).coerceAtLeast(1)
    }

data class FlatPanel(val pageIdx: Int, val panelIndexInPage: Int, val box: PanelBox)

/** Flattens stored panels into display order for the active reading direction. */
fun flattenPanels(
    panels: List<BookContentDatabase.ComicPanel>,
    direction: ReadingDirection
): List<FlatPanel> {
    val byPage = panels.groupBy { it.pageIdx }
    return byPage.keys.sorted().flatMap { pageIdx ->
        val boxes = byPage.getValue(pageIdx).map {
            PanelBox(it.x, it.y, it.width, it.height)
        }
        PanelSegmenter.sortForReading(boxes, direction).map { box ->
            FlatPanel(
                pageIdx,
                byPage.getValue(pageIdx).indexOfFirst {
                    it.x == box.x && it.y == box.y
                }.coerceAtLeast(0),
                box
            )
        }
    }
}

@Composable
private fun GuidedPanelView(
    pages: List<File>,
    flatPanels: List<FlatPanel>,
    cursorPage: Int,
    playingPanelIndex: Int,
    readingDirection: ReadingDirection,
    onPrefetchPanels: (Int) -> Unit,
    onToggleChrome: () -> Unit,
    modifier: Modifier = Modifier
) {
    var currentIndex by remember(flatPanels) {
        mutableStateOf(
            flatPanels.indexOfFirst { it.pageIdx == cursorPage.coerceAtLeast(0) }
                .takeIf { it >= 0 } ?: 0
        )
    }
    LaunchedEffect(playingPanelIndex) {
        if (playingPanelIndex in flatPanels.indices) {
            currentIndex = playingPanelIndex
        }
    }
    val current = flatPanels.getOrNull(currentIndex)
    LaunchedEffect(current?.pageIdx) {
        current?.let { onPrefetchPanels(it.pageIdx) }
    }

    Column(modifier.fillMaxSize()) {
        if (current != null && current.pageIdx in pages.indices) {
            val file = pages[current.pageIdx]
            BoxWithConstraints(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .then(
                        if (currentIndex == playingPanelIndex) Modifier.border(
                            3.dp,
                            MaterialTheme.colorScheme.tertiary,
                            MaterialTheme.shapes.medium
                        )
                        else Modifier
                    )
                    .pointerInput(currentIndex, readingDirection) {
                        detectTapGestures { offset ->
                            val third = size.width / 3f
                            val forward = readingDirection == ReadingDirection.LTR
                            when {
                                offset.x < third -> {
                                    currentIndex = if (forward) {
                                        (currentIndex - 1).coerceAtLeast(0)
                                    } else {
                                        (currentIndex + 1).coerceAtMost(flatPanels.lastIndex)
                                    }
                                }
                                offset.x > size.width - third -> {
                                    currentIndex = if (forward) {
                                        (currentIndex + 1).coerceAtMost(flatPanels.lastIndex)
                                    } else {
                                        (currentIndex - 1).coerceAtLeast(0)
                                    }
                                }
                                else -> onToggleChrome()
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                val density = LocalDensity.current
                val targetWidthPx = with(density) { maxWidth.toPx() }.toInt().coerceAtLeast(1)
                val bitmap by produceState<ImageBitmap?>(
                    initialValue = null, file, current.box, targetWidthPx
                ) {
                    value = withContext(Dispatchers.IO) {
                        decodePanelCrop(file, current.box, targetWidthPx)
                    }?.asImageBitmap()
                }
                val image = bitmap
                if (image != null) {
                    Image(
                        bitmap = image,
                        contentDescription = "Comic panel page ${current.pageIdx + 1}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text("Loading panel…", style = MaterialTheme.typography.bodySmall)
                }
            }
            Text(
                "Panel ${currentIndex + 1} of ${flatPanels.size} · Page ${current.pageIdx + 1}",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 8.dp)
            )
        } else {
            Text(
                "No panels available yet.",
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(24.dp)
            )
        }
    }
}

/** Decodes the page at panel quality (≥1280 px wide), then crops the panel rect. */
private fun decodePanelCrop(file: File, box: PanelBox, targetWidthPx: Int): Bitmap? {
    val page = decodeGuidedPage(file, maxOf(targetWidthPx, 1280)) ?: return null
    val cacheKey = "${file.absolutePath}#${box.x},${box.y},${box.width},${box.height}@${page.width}"
    cropCache.get(cacheKey)?.let { return it }
    val left = (box.x * page.width).toInt().coerceIn(0, page.width - 1)
    val top = (box.y * page.height).toInt().coerceIn(0, page.height - 1)
    val right = ((box.x + box.width) * page.width).toInt().coerceIn(left + 1, page.width)
    val bottom = ((box.y + box.height) * page.height).toInt().coerceIn(top + 1, page.height)
    val cropped = Bitmap.createBitmap(page, left, top, right - left, bottom - top)
    cropCache.put(cacheKey, cropped)
    return cropped
}

private fun decodeGuidedPage(file: File, targetWidthPx: Int): Bitmap? {
    val cacheKey = "${file.absolutePath}#guided@${targetWidthPx}"
    pageCache.get(cacheKey)?.let { return it }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val options = BitmapFactory.Options().apply {
        inSampleSize = ImageDownsampling.calculateInSampleSize(
            bounds.outWidth, bounds.outHeight, targetWidthPx, targetWidthPx
        )
    }
    val sampled = BitmapFactory.decodeFile(file.absolutePath, options) ?: return null
    val result = if (sampled.width > targetWidthPx) {
        val targetHeight = (sampled.height * targetWidthPx / sampled.width).coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(sampled, targetWidthPx, targetHeight, true)
        if (scaled !== sampled) sampled.recycle()
        scaled
    } else {
        sampled
    }
    pageCache.put(cacheKey, result)
    return result
}
