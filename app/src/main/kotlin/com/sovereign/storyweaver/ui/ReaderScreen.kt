package com.sovereign.storyweaver.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sovereign.storyweaver.data.ReadingMode
import com.sovereign.storyweaver.data.SqliteFts5RagEngine
import com.sovereign.storyweaver.domain.CanonicalSentence
import com.sovereign.storyweaver.domain.ChapterRange
import com.sovereign.storyweaver.domain.RagChunkHit
import com.sovereign.storyweaver.godot.ComposeFallbackRoomBridge
import kotlinx.coroutines.launch

/** Map a typography alignment onto Compose TextAlign. */
private fun textAlignFor(alignment: ReaderTextAlignment): TextAlign = when (alignment) {
    ReaderTextAlignment.START -> TextAlign.Start
    ReaderTextAlignment.CENTER -> TextAlign.Center
    ReaderTextAlignment.JUSTIFY -> TextAlign.Justify
}

private data class ParagraphBlock(
    val chapterIdx: Int,
    val paragraphIdx: Int,
    val sentences: List<CanonicalSentence>
)

/**
 * WO-001 §1.4 minimal distraction-free reader: virtualized LazyColumn bound to
 * real repositories, tap-paragraph-to-set-cursor (persisted by caller),
 * tap-background to hide/show chrome, and a ComposeFallbackRoomBridge
 * backdrop slot until WO-002 mounts GodotFragment.
 *
 * Copy-D D1: tap zones (Mihon ViewerNavigation, Apache-2.0). When
 * [tapZoneSettings] is enabled, taps on empty reader area resolve through
 * [TapZoneMap]: MENU toggles chrome, FORWARD/BACKWARD call
 * [onTapZoneForward]/[onTapZoneBackward] (the caller owns paragraph
 * navigation; StoryWeaver has no page-turn in the text reader yet). DISABLED
 * (the default) preserves the WO-001 behaviour. Taps landing on a paragraph
 * still set the cursor - the paragraph clickable consumes those before the
 * zone handler sees them.
 *
 * Copy-D D5: theme profiles (clean-room from FBReader ColorProfile /
 * ZLTextBaseStyle + Lectern L6 patterns). [themeProfile] supplies the 12
 * per-element colors (text + footer readout in v1; surfaces stay Material),
 * [typography] the font size / line spacing / margins / alignment, and
 * [footerSettings] the progress readout. No publisher CSS pipeline exists
 * in StoryWeaver's plain-text path yet, so the CSS-obedience toggles are
 * stored in the model for that future pipeline and do not change rendering
 * today.
 *
 * Copy-D D6: brightness-as-dimming-overlay (Mihon ReaderContentOverlay,
 * Apache-2.0). [brightness] in [-100, 0] dims the reader with a black rect
 * (alpha |brightness|/100) without touching system brightness; [dimmingColorArgb]
 * adds an optional color overlay. Drawn last, above content, with no
 * pointer handling, so taps pass through to the reader below.
 */
@Composable
fun ReaderScreen(
    title: String,
    chapters: List<ChapterRange>,
    sentences: List<CanonicalSentence>,
    cursorOrder: Int,
    bookId: String,
    ragEngine: SqliteFts5RagEngine,
    roomBridge: ComposeFallbackRoomBridge,
    onCursorChange: (CanonicalSentence) -> Unit,
    modifier: Modifier = Modifier,
    drawFallbackGradient: Boolean = true,
    roomStatusSuffix: String = "Compose fallback",
    companionLabel: String = "IDLE",
    onOpenSettings: () -> Unit = {},
    onVoiceTurn: () -> Unit = {},
    onOpenLibrary: () -> Unit = {},
    isPlaying: Boolean = false,
    playingOrder: Int = -1,
    onPlayPause: () -> Unit = {},
    onAskTextChange: (String) -> Unit = {},
    themeProfile: ReadingThemeProfile = ReadingThemeProfiles.DAY,
    typography: TypographySettings = TypographySettings(),
    footerSettings: FooterSettings = FooterSettings(),
    footerClockText: String? = null,
    footerBatteryPercent: Int? = null,
    // copy-A A4: per-book reading mode (Mihon viewerFlags), persisted by
    // the caller through ReaderSettingsStore.
    readingMode: ReadingMode = ReadingMode.DEFAULT,
    onReadingModeChange: (ReadingMode) -> Unit = {},
    // copy-D D6: brightness-as-dimming-overlay (Mihon ReaderContentOverlay).
    brightness: Int = 0,
    dimmingColorArgb: Long? = null,
    dimmingBlendMode: BlendMode? = null,
    // Copy-D D1: tap zones (Mihon ViewerNavigation). Restored by the
    // merge sweep (the D5 rebase dropped them); defaults keep them off.
    // MainActivity does not pass these yet — wiring the caller is a
    // follow-up once the coordinator sequences it.
    tapZoneSettings: TapZoneSettings = TapZoneSettings.DISABLED,
    isRightToLeft: Boolean = false,
    onTapZoneForward: () -> Unit = {},
    onTapZoneBackward: () -> Unit = {},
) {
    var showChrome by remember { mutableStateOf(true) }
    val preset by roomBridge.activePreset.collectAsState()
    val backdropBrush = remember(preset.lightHex) {
        val warm = runCatching { Color(android.graphics.Color.parseColor(preset.lightHex)) }
            .getOrDefault(Color(0xFFFFCF87))
        Brush.verticalGradient(listOf(warm.copy(alpha = 0.35f), Color(0xFF1B1712)))
    }

    val chapterTitles = remember(chapters) { chapters.associate { it.chapterIdx to it.title } }
    val blocks = remember(sentences) {
        sentences.groupBy { it.chapterIdx to it.paragraphIdx }
            .entries
            .sortedWith(compareBy({ it.key.first }, { it.key.second }))
            .map { (key, blockSentences) -> ParagraphBlock(key.first, key.second, blockSentences.sortedBy { it.globalOrder }) }
    }
    val cursorBlockKey = remember(blocks, cursorOrder) {
        blocks.firstOrNull { block -> block.sentences.any { it.globalOrder == cursorOrder } }
            ?.let { it.chapterIdx to it.paragraphIdx }
    }
    // Footer progress: paragraphs are the reader's pages in v1.
    val totalPages = blocks.size
    val currentPageNumber = remember(blocks, cursorBlockKey) {
        val idx = blocks.indexOfFirst { (it.chapterIdx to it.paragraphIdx) == cursorBlockKey }
        if (idx >= 0) idx + 1 else 1
    }
    // REA pass-2 copy (Komikku ChapterNavigator, Apache-2.0): chapter
    // scrubber + page slider. Webtoon modes get the vertical side rail;
    // pager modes get the horizontal bar in the chrome header. Jumps go
    // through onCursorChange — the LaunchedEffect above scrolls the list
    // to the cursor block, so no explicit scroll call is needed here.
    val isVerticalStrip = readingMode == ReadingMode.WEBTOON ||
        readingMode == ReadingMode.CONTINUOUS_VERTICAL
    val currentChapterIdx = chapterIndexForOrder(chapters, cursorOrder)
    fun jumpToChapter(idx: Int) {
        val target = chapters.getOrNull(idx) ?: return
        sentences.firstOrNull { it.chapterIdx == target.chapterIdx }
            ?.let(onCursorChange)
    }
    fun jumpToPage(blockIdx: Int) {
        blocks.getOrNull(blockIdx)?.sentences?.firstOrNull()?.let(onCursorChange)
    }
    val playingBlockKey = remember(blocks, playingOrder) {
        if (playingOrder < 0) null else blocks.firstOrNull { block ->
            block.sentences.any { it.globalOrder == playingOrder }
        }?.let { it.chapterIdx to it.paragraphIdx }
    }

    val listState = rememberLazyListState()
    LaunchedEffect(blocks, cursorBlockKey) {
        if (blocks.isNotEmpty()) {
            val blockIndex = blocks.indexOfFirst { (it.chapterIdx to it.paragraphIdx) == cursorBlockKey }
            // Item layout below is flat paragraphs only (chapter headers are
            // rendered inside the first paragraph block of each chapter).
            if (blockIndex >= 0) listState.scrollToItem(blockIndex)
        }
    }

    val zonesEnabled = tapZoneSettings.mode != TapNavigationMode.DISABLED
    Box(
        modifier = modifier
            .fillMaxSize()
            .then(
                if (zonesEnabled) {
                    Modifier.pointerInput(tapZoneSettings, isRightToLeft) {
                        detectTapGestures { offset ->
                            val x = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                            val y = (offset.y / size.height.toFloat()).coerceIn(0f, 1f)
                            when (TapZoneMap.actionAt(tapZoneSettings, isRightToLeft, x, y)) {
                                TapAction.MENU -> showChrome = !showChrome
                                TapAction.FORWARD -> onTapZoneForward()
                                TapAction.BACKWARD -> onTapZoneBackward()
                            }
                        }
                    }
                } else {
                    Modifier
                }
            )
    ) {
        // WO-003: the Godot fragment container now lives at the MainActivity root
        // (stable across Reader/Comic/Library switches). This screen only draws
        // its gradient when told to (Minimal Mode or no mounted room); in Godot
        // mode touches must reach the in-room companion orb, so no overlay here.
        if (drawFallbackGradient) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(backdropBrush)
                    .clickable { showChrome = !showChrome }
            )
        }

        Column(Modifier.fillMaxSize()) {
            if (showChrome) {
                Surface(color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Cursor: sentence $cursorOrder · " +
                                "Chapter ${(sentences.firstOrNull { it.globalOrder == cursorOrder }?.chapterIdx ?: 0) + 1} · " +
                                "Room: ${preset.presetKey} ($roomStatusSuffix) · Companion: $companionLabel",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            formatFooter(
                                currentPageNumber,
                                totalPages,
                                footerSettings,
                                footerClockText,
                                footerBatteryPercent
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(themeProfile.colors.footerText)
                        )
                        // copy-A A4: per-book reading mode picker.
                        ReadingModeSelector(
                            readingMode = readingMode,
                            onReadingModeChange = onReadingModeChange
                        )
                        // REA pass-2 copy (Komikku ChapterNavigator): the
                        // horizontal bar for pager modes; webtoon modes get
                        // the vertical rail beside the text instead.
                        if (!isVerticalStrip && (chapters.size > 1 || totalPages > 1)) {
                            ChapterNavigator(
                                isRtl = isRightToLeft,
                                isVerticalSlider = false,
                                onNextChapter = { jumpToChapter(currentChapterIdx + 1) },
                                enabledNext = currentChapterIdx < chapters.lastIndex,
                                onPreviousChapter = { jumpToChapter(currentChapterIdx - 1) },
                                enabledPrevious = currentChapterIdx > 0,
                                currentPage = currentPageNumber,
                                currentPageText = currentPageNumber.toString(),
                                totalPages = totalPages,
                                onPageIndexChange = { jumpToPage(it) },
                            )
                        }
                    }
                }
            }

            // REA pass-2 copy (Komikku ChapterNavigator): webtoon modes
            // get the vertical chapter rail beside the text; pager modes
            // get the horizontal bar in the chrome header instead.
            Row(Modifier.weight(1f).fillMaxWidth()) {
                if (showChrome && isVerticalStrip && (chapters.size > 1 || totalPages > 1)) {
                    ChapterNavigator(
                        isRtl = isRightToLeft,
                        isVerticalSlider = true,
                        onNextChapter = { jumpToChapter(currentChapterIdx + 1) },
                        enabledNext = currentChapterIdx < chapters.lastIndex,
                        onPreviousChapter = { jumpToChapter(currentChapterIdx - 1) },
                        enabledPrevious = currentChapterIdx > 0,
                        currentPage = currentPageNumber,
                        currentPageText = currentPageNumber.toString(),
                        totalPages = totalPages,
                        onPageIndexChange = { jumpToPage(it) },
                    )
                }
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    // Tap (without scroll) toggles chrome; paragraph taps still win.
                    .clickable { showChrome = !showChrome }
                    .padding(horizontal = typography.coercedMarginDp.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(blocks, key = { "b-${it.chapterIdx}-${it.paragraphIdx}" }) { block ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (block.paragraphIdx == 0) {
                            Text(
                                chapterTitles[block.chapterIdx] ?: "Chapter ${block.chapterIdx + 1}",
                                style = MaterialTheme.typography.headlineSmall,
                                color = Color(themeProfile.colors.text),
                                modifier = Modifier.padding(top = 12.dp)
                            )
                        }
                        val blockKey = block.chapterIdx to block.paragraphIdx
                        val isCursorBlock = blockKey == cursorBlockKey
                        val isPlayingBlock = blockKey == playingBlockKey
                        Surface(
                            color = when {
                                isPlayingBlock -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.9f)
                                isCursorBlock -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
                                else -> MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)
                            },
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { block.sentences.firstOrNull()?.let(onCursorChange) }
                        ) {
                            Text(
                                text = block.sentences.joinToString(" ") { it.text },
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    color = Color(themeProfile.colors.text),
                                    fontSize = typography.coercedFontSizeSp.sp,
                                    lineHeight = typography.lineHeightSp().sp,
                                    textAlign = textAlignFor(typography.alignment)
                                ),
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                }
            }
            }

            if (showChrome) {
                SpoilerSafeSearchBar(
                    bookId = bookId,
                    ragEngine = ragEngine,
                    cursorOrder = cursorOrder,
                    onVoiceTurn = onVoiceTurn,
                    onOpenSettings = onOpenSettings,
                    onOpenLibrary = onOpenLibrary,
                    isPlaying = isPlaying,
                    onPlayPause = onPlayPause,
                    onAskTextChange = onAskTextChange
                )
            }
        }

        // Copy-D D6: dimming overlay, drawn above content (no pointer
        // handling — taps pass through to the reader below).
        ReaderDimmingOverlay(
            brightness = brightness,
            colorArgb = dimmingColorArgb,
            colorBlendMode = dimmingBlendMode,
        )
    }
}

@Composable
private fun SpoilerSafeSearchBar(
    bookId: String,
    ragEngine: SqliteFts5RagEngine,
    cursorOrder: Int,
    onVoiceTurn: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenLibrary: () -> Unit = {},
    isPlaying: Boolean = false,
    onPlayPause: () -> Unit = {},
    onAskTextChange: (String) -> Unit = {}
) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<RagChunkHit>>(emptyList()) }
    var searched by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Surface(color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // WO-004 Play/Pause gets its own row: the search Row below is already
            // width-saturated (Ask + orb + Room + Library); squeezing the weighted
            // TextField made its label wrap to enormous height and starved the
            // LazyColumn to zero height (verified on device).
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Button(onClick = onPlayPause) { Text(if (isPlaying) "Pause" else "Play") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { change ->
                        query = change
                        onAskTextChange(change)
                    },
                    label = { Text("Ask (spoiler-safe)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(onClick = {
                    scope.launch {
                        results = ragEngine.searchUpToCursor(bookId, query, cursorOrder)
                        searched = true
                    }
                }) { Text("Ask") }
                // WO-002 accessibility mirror: TalkBack-visible equivalent of
                // tapping the in-room companion orb (requestVoiceTurn).
                IconButton(
                    onClick = onVoiceTurn,
                    modifier = Modifier.semantics {
                        contentDescription = "Companion orb: request voice turn"
                    }
                ) {
                    Text("◎", style = MaterialTheme.typography.titleLarge)
                }
                TextButton(onClick = onOpenSettings) { Text("Room") }
                TextButton(onClick = onOpenLibrary) { Text("Library") }
            }
            if (searched) {
                if (results.isEmpty()) {
                    Text("No matches at or before your cursor.", style = MaterialTheme.typography.bodySmall)
                } else {
                    Column(
                        Modifier
                            .heightIn(max = 140.dp)
                            .fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        results.forEach { hit ->
                            Text(
                                "Ch ${hit.chapterIdx + 1} · orders ${hit.startOrder}–${hit.endOrder}: ${hit.text.take(160)}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Per-book reading-mode picker (copy-A A4; Mihon ReadingMode flag values).
 * Shared by the text reader and the comic viewport. The selected mode is
 * prefixed with a bullet; Default means "use the global default (L→R)".
 */
@Composable
internal fun ReadingModeSelector(
    readingMode: ReadingMode,
    onReadingModeChange: (ReadingMode) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        for (mode in ReadingMode.entries) {
            TextButton(onClick = { onReadingModeChange(mode) }) {
                Text(
                    if (mode == readingMode) "• ${modeLabel(mode)}" else modeLabel(mode),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

private fun modeLabel(mode: ReadingMode): String = when (mode) {
    ReadingMode.DEFAULT -> "Default"
    ReadingMode.LEFT_TO_RIGHT -> "L→R"
    ReadingMode.RIGHT_TO_LEFT -> "R→L"
    ReadingMode.VERTICAL -> "Vertical"
    ReadingMode.WEBTOON -> "Webtoon"
    ReadingMode.CONTINUOUS_VERTICAL -> "Continuous"
}

/**
 * Brightness-as-dimming-overlay, ported from Mihon's ReaderContentOverlay
 * (Apache-2.0; see ui/ReaderDimming.kt for the attribution + the pure alpha
 * math). Negative brightness draws a black rect at alpha |brightness|/100;
 * an optional color rect composes with it via [colorBlendMode].
 */
@Composable
fun ReaderDimmingOverlay(
    brightness: Int,
    colorArgb: Long?,
    colorBlendMode: BlendMode?,
    modifier: Modifier = Modifier,
) {
    if (brightness < 0) {
        val brightnessAlpha = remember(brightness) {
            dimmingAlpha(brightness)
        }

        Canvas(
            modifier = modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = brightnessAlpha
                },
        ) {
            drawRect(Color.Black)
        }
    }

    if (colorArgb != null) {
        Canvas(
            modifier = modifier
                .fillMaxSize(),
        ) {
            drawRect(
                color = Color(colorArgb),
                blendMode = colorBlendMode ?: BlendMode.SrcOver,
            )
        }
    }
}
