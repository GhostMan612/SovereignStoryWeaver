package com.sovereign.storyweaver.comic

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.sovereign.storyweaver.data.BookContentDatabase
import com.sovereign.storyweaver.data.BubbleOcrIndexer
import com.sovereign.storyweaver.data.ComicLayoutStore
import com.sovereign.storyweaver.data.DetectedPanel
import com.sovereign.storyweaver.data.FileComicPageStore
import com.sovereign.storyweaver.data.ImageDownsampling
import com.sovereign.storyweaver.data.NormalizedRect
import com.sovereign.storyweaver.data.OcrBlock
import com.sovereign.storyweaver.domain.ReadingDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt

/**
 * WO-007 comic pipeline per page: decode at OCR width → segment panels on a
 * ≤640 px copy (peak-RAM budget) → ML Kit OCR → assign blocks to panels →
 * normalize/classify → persist panels + dialogue sentences + FTS chunks.
 * Intermediate bitmaps are recycled immediately; pages are processed lazily
 * (3 ahead of the viewport) and re-processing is a no-op once segmented.
 */
class ComicOcrPipeline(
    private val pageStore: FileComicPageStore,
    private val bookDb: BookContentDatabase,
    /**
     * Copy-C C1 round 3: bubble-index sidecar store. Null keeps the
     * pre-sidecar behaviour (panels + sentences only); MainActivity passes
     * `databases.layoutStore`. When present, each processed page also gets
     * its bubbles indexed (see [processPage]).
     */
    private val layoutStore: ComicLayoutStore? = null
) {
    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    suspend fun processPage(bookId: String, pageIdx: Int, direction: ReadingDirection): Boolean =
        withContext(Dispatchers.IO) {
            // Copy-C C1 round 3: a segmented page is done only when its
            // bubble index is at the current version too. A version
            // mismatch (or a page indexed before the sidecar existed)
            // re-runs the page: panels + OCR + bubbles, then re-stamps.
            // With no layout store the guard is exactly the old one.
            if (bookDb.isPageSegmented(bookId, pageIdx)) {
                val bubbleStale = layoutStore != null &&
                    layoutStore.bubbleIndexVersion(bookId, pageIdx) != BubbleOcrIndexer.BUBBLE_INDEX_VERSION
                if (!bubbleStale) return@withContext false
            }
            val file = pageStore.pageFile(bookId, pageIdx) ?: return@withContext false
            val ocrBitmap = decodeSampled(file, OCR_TARGET_WIDTH) ?: return@withContext false
            var segmentBitmap: Bitmap? = null
            try {
                segmentBitmap = if (ocrBitmap.width > SEGMENT_TARGET_WIDTH) {
                    val h = (ocrBitmap.height * SEGMENT_TARGET_WIDTH / ocrBitmap.width).coerceAtLeast(1)
                    Bitmap.createScaledBitmap(ocrBitmap, SEGMENT_TARGET_WIDTH, h, true)
                } else {
                    ocrBitmap
                }
                val boxes = segment(segmentBitmap, direction)
                val text = recognizer
                    .process(InputImage.fromBitmap(ocrBitmap, 0))
                    .await()
                // Copy-C C1 round 3: keep the full block rects (not just
                // centres) so the bubble indexer can cluster them. Blocks
                // with no usable bounding box are dropped; previously they
                // fell through as (0,0) centres assigned to panel 0.
                val ocrBlocks = text.textBlocks.mapNotNull { block ->
                    val r = block.boundingBox ?: return@mapNotNull null
                    if (r.width() <= 0 || r.height() <= 0) return@mapNotNull null
                    OcrBlock(
                        NormalizedRect(
                            r.left.toFloat() / ocrBitmap.width,
                            r.top.toFloat() / ocrBitmap.height,
                            r.width().toFloat() / ocrBitmap.width,
                            r.height().toFloat() / ocrBitmap.height
                        ),
                        block.text
                    )
                }
                val specs = buildSpecs(boxes, ocrBlocks.map { block ->
                    (block.rect.centerX to block.rect.centerY) to block.text
                })
                bookDb.replaceComicPage(bookId, pageIdx, specs)
                layoutStore?.let { store ->
                    val panels = boxes.mapIndexed { index, box ->
                        DetectedPanel(NormalizedRect(box.x, box.y, box.width, box.height), index)
                    }
                    val dialogueBlocks = ocrBlocks.filter { VisualSfxClassifier.classify(it.text) == null }
                    val indexed = BubbleOcrIndexer.buildBubbles(
                        panels, dialogueBlocks, direction == ReadingDirection.RTL
                    )
                    store.putBubbles(bookId, pageIdx, indexed.map { it.bubble })
                    indexed.forEach { entry ->
                        store.putBubbleText(bookId, pageIdx, entry.bubble.readingOrder, entry.text)
                    }
                    // Stamped last: a crash before this leaves the page
                    // un-stamped, so the next prefetch re-indexes it.
                    store.putBubbleIndexVersion(bookId, pageIdx, BubbleOcrIndexer.BUBBLE_INDEX_VERSION)
                }
                true
            } finally {
                ocrBitmap.recycle()
                if (segmentBitmap !== ocrBitmap) segmentBitmap?.recycle()
            }
        }

    /** Processes [fromPage]..[fromPage]+[ahead] lazily; per-page failures are isolated. */
    suspend fun processAhead(
        bookId: String,
        fromPage: Int,
        totalPages: Int,
        direction: ReadingDirection,
        ahead: Int = 3
    ) {
        val end = minOf(fromPage + ahead, totalPages)
        for (page in fromPage until end) {
            runCatching { processPage(bookId, page, direction) }
                .onFailure { Log.w(TAG, "Comic OCR failed page=$page: ${it.message}") }
        }
    }

    private fun segment(bitmap: Bitmap, direction: ReadingDirection): List<PanelBox> {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val luminance = IntArray(pixels.size) { idx ->
            val px = pixels[idx]
            val r = (px shr 16) and 0xFF
            val g = (px shr 8) and 0xFF
            val b = px and 0xFF
            (0.299 * r + 0.587 * g + 0.114 * b).roundToInt()
        }
        return PanelSegmenter.segment(width, height, luminance, direction)
    }

    private fun buildSpecs(
        boxes: List<PanelBox>,
        blocks: List<Pair<Pair<Float, Float>, String>>
    ): List<BookContentDatabase.ComicPanelSpec> {
        val dialogueByPanel = MutableList(boxes.size) { StringBuilder() }
        val sfxByPanel = arrayOfNulls<String>(boxes.size)
        blocks.forEach { (center, text) ->
            val (cx, cy) = center
            val panelIndex = boxes.indexOfFirst { box ->
                cx in box.x..box.right && cy in box.y..box.bottom
            }.takeIf { it >= 0 } ?: boxes.indices.minByOrNull { idx ->
                val dx = boxes[idx].centerX - cx
                val dy = boxes[idx].centerY - cy
                dx * dx + dy * dy
            } ?: return@forEach
            // Per-block classification: lettered SFX becomes a Bus-3 cue while
            // remaining blocks in the same panel stay narrator dialogue.
            val blockSfx = VisualSfxClassifier.classify(text)
            if (blockSfx != null && sfxByPanel[panelIndex] == null) {
                sfxByPanel[panelIndex] = blockSfx
            } else if (blockSfx == null) {
                if (dialogueByPanel[panelIndex].isNotEmpty()) dialogueByPanel[panelIndex].append('\n')
                dialogueByPanel[panelIndex].append(text)
            }
        }
        return boxes.mapIndexed { index, box ->
            BookContentDatabase.ComicPanelSpec(
                x = box.x, y = box.y, width = box.width, height = box.height,
                dialogue = ComicTextNormalizer.normalize(dialogueByPanel[index].toString()),
                sfxTag = sfxByPanel[index]
            )
        }
    }

    private fun decodeSampled(file: File, targetWidth: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = ImageDownsampling.calculateInSampleSize(
                bounds.outWidth, bounds.outHeight, targetWidth, targetWidth
            )
        }
        val sampled = BitmapFactory.decodeFile(file.absolutePath, options) ?: return null
        if (sampled.width <= targetWidth) return sampled
        val targetHeight = (sampled.height * targetWidth / sampled.width).coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(sampled, targetWidth, targetHeight, true)
        if (scaled !== sampled) sampled.recycle()
        return scaled
    }

    private suspend fun <T> com.google.android.gms.tasks.Task<T>.await(): T =
        suspendCancellableCoroutine { continuation ->
            addOnSuccessListener { result -> continuation.resume(result) }
            addOnFailureListener { error -> continuation.resumeWithException(error) }
            continuation.invokeOnCancellation {
                // ML Kit tasks are not cancellable; the result is simply dropped.
            }
        }

    companion object {
        private const val TAG = "StoryWeaver"
        const val OCR_TARGET_WIDTH = 1280
        const val SEGMENT_TARGET_WIDTH = 640
    }
}
