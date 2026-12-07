package com.sovereign.storyweaver.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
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
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.sovereign.storyweaver.data.ImageDownsampling
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Bounded page cache (WO-003 zero-OOM): ~24 MB of sampled bitmaps, LRU-evicted. */
private val pageCache: LruCache<String, Bitmap> = object : LruCache<String, Bitmap>(24 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
}

/**
 * WO-003 comic viewport: virtualized page list behind translucent chrome.
 * Pages decode downsampled to the view width on Dispatchers.IO (bounds-only
 * first pass + inSampleSize + final scale to target width) — a full-res
 * bitmap is never held, and the LruCache caps retained pages.
 */
@Composable
fun ComicViewport(
    title: String,
    pages: List<File>,
    cursorPage: Int,
    fillBackground: Boolean,
    onPageTap: (Int) -> Unit,
    onOpenLibrary: () -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    LaunchedEffect(pages) {
        if (pages.isNotEmpty()) {
            listState.scrollToItem(cursorPage.coerceIn(0, pages.lastIndex))
        }
    }
    Column(
        modifier
            .fillMaxSize()
            .then(
                if (fillBackground) Modifier.background(MaterialTheme.colorScheme.background)
                else Modifier
            )
    ) {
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

        if (pages.isEmpty()) {
            Text(
                "No pages imported for this comic.",
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(24.dp)
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                itemsIndexed(pages, key = { _, file -> file.absolutePath }) { index, file ->
                    ComicPageImage(
                        file = file,
                        highlighted = index == cursorPage,
                        modifier = Modifier.clickable { onPageTap(index) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ComicPageImage(
    file: File,
    highlighted: Boolean,
    modifier: Modifier = Modifier
) {
    var aspect by remember(file) { mutableStateOf(0.7f) } // width/height placeholder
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
        val bitmap by produceState<ImageBitmap?>(initialValue = null, file, targetWidthPx) {
            value = withContext(Dispatchers.IO) { decodeSampled(file, targetWidthPx) }
                ?.also { decoded ->
                    // Modifier.aspectRatio takes width/height (source 800x1200 -> 0.667).
                    aspect = if (decoded.height > 0) decoded.width.toFloat() / decoded.height else 1.4f
                }
                ?.asImageBitmap()
        }
        val current = bitmap
        if (current != null) {
            Image(
                bitmap = current,
                contentDescription = "Comic page",
                contentScale = ContentScale.FillWidth,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspect)
            )
        } else {
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspect)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Text("Loading page…", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** Bounds pass → power-of-two sample → scale to target width. Cached by path+width. */
private fun decodeSampled(file: File, targetWidthPx: Int): Bitmap? {
    val cacheKey = "${file.absolutePath}@${targetWidthPx}"
    pageCache.get(cacheKey)?.let { return it }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val reqHeight = (targetWidthPx * 3).coerceAtLeast(1)
    val options = BitmapFactory.Options().apply {
        inSampleSize = ImageDownsampling.calculateInSampleSize(
            bounds.outWidth, bounds.outHeight, targetWidthPx, reqHeight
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
