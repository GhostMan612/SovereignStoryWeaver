/*
 * Chapter navigator (chapter prev/next + page slider), adapted from
 * Komikku (https://github.com/komikku-app/komikku), Apache License,
 * Version 2.0. See NOTICE for the full attribution.
 * Source: app/src/main/java/eu/kanade/presentation/reader/components/
 * ChapterNavigator.kt — ChapterNavigator() + ChapterNavigatorVert()
 * (Komikku master, verified live 8 Dec 2026). The vertical-slider
 * variant is the SY addition Komikku carries; the horizontal bar is
 * upstream Mihon.
 *
 * Adaptations for StoryWeaver:
 * - Komikku's custom tachiyomi Slider wrapper and MR string resources
 *   do not exist here: the Material3 Slider is used directly (Float
 *   value / valueRange) and the prev/next controls are text buttons
 *   ("‹ Prev" / "Next ›") instead of material-icons-extended vectors,
 *   which StoryWeaver does not depend on. The vertical slider keeps
 *   Komikku's rotation trick (graphicsLayer rotationZ + swapped layout
 *   constraints) verbatim — it is plain Compose layout code.
 * - Komikku's isTabletUi() padding switch is dropped (fixed 8.dp).
 * - Komikku navigates chapters + pages of a manga; here a "page" is a
 *   paragraph block of the text reader (ReaderScreen's LazyColumn
 *   items) and a "chapter" is a ChapterRange. The caller owns the jumps
 *   (onNextChapter / onPreviousChapter / onPageIndexChange); this file
 *   only renders the controls and resolves the current chapter index
 *   ([chapterIndexForOrder]).
 * - The Preview (TachiyomiPreviewTheme) is dropped.
 */

package com.sovereign.storyweaver.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.sovereign.storyweaver.domain.ChapterRange

/**
 * Which chapter contains global sentence [order]. Orders before the
 * first chapter resolve to 0; orders past the last chapter resolve to
 * the last chapter. Empty chapter list resolves to 0.
 */
fun chapterIndexForOrder(chapters: List<ChapterRange>, order: Int): Int {
    if (chapters.isEmpty()) return 0
    val idx = chapters.indexOfLast { order >= it.startOrder }
    return idx.coerceIn(0, chapters.lastIndex)
}

/**
 * Chapter scrubber + page slider. Horizontal bar by default; set
 * [isVerticalSlider] for the side-rail variant used by vertical-strip
 * (webtoon) reading modes. [currentPage] is 1-based; [onPageIndexChange]
 * receives a 0-based page index.
 */
@Composable
fun ChapterNavigator(
    isRtl: Boolean,
    isVerticalSlider: Boolean,
    onNextChapter: () -> Unit,
    enabledNext: Boolean,
    onPreviousChapter: () -> Unit,
    enabledPrevious: Boolean,
    currentPage: Int,
    currentPageText: String,
    totalPages: Int,
    onPageIndexChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (isVerticalSlider) {
        ChapterNavigatorVert(
            onNextChapter = onNextChapter,
            enabledNext = enabledNext,
            onPreviousChapter = onPreviousChapter,
            enabledPrevious = enabledPrevious,
            currentPage = currentPage,
            currentPageText = currentPageText,
            totalPages = totalPages,
            onPageIndexChange = onPageIndexChange,
            modifier = modifier,
        )
        return
    }
    val layoutDirection = if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    val haptic = LocalHapticFeedback.current

    // Match with toolbar background color set in the reader chrome.
    val backgroundColor = MaterialTheme.colorScheme
        .surfaceColorAtElevation(3.dp)
        .copy(alpha = if (isSystemInDarkTheme()) 0.9f else 0.95f)
    val buttonColor = IconButtonDefaults.filledIconButtonColors(
        containerColor = backgroundColor,
        disabledContainerColor = backgroundColor,
        contentColor = MaterialTheme.colorScheme.primary,
    )
    val textColor = MaterialTheme.colorScheme.onSurface

    CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Ltr
    ) {
        Row(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                enabled = if (isRtl) enabledNext else enabledPrevious,
                onClick = if (isRtl) onNextChapter else onPreviousChapter,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.primary
                ),
            ) {
                Text(if (isRtl) "Next ›" else "‹ Prev")
            }

            if (totalPages > 1) {
                CompositionLocalProvider(
                    LocalLayoutDirection provides layoutDirection
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(24.dp))
                            .background(backgroundColor)
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(contentAlignment = Alignment.CenterEnd) {
                            Text(text = currentPageText, color = textColor)
                            // Taking up full length so the slider doesn't shift when 'currentPage' length changes
                            Text(text = totalPages.toString(), color = Color.Transparent)
                        }

                        val interactionSource = remember { MutableInteractionSource() }
                        val sliderDragged by interactionSource.collectIsDraggedAsState()
                        LaunchedEffect(currentPage) {
                            if (sliderDragged) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                        Slider(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 8.dp),
                            value = currentPage.toFloat(),
                            valueRange = 1f..totalPages.toFloat(),
                            onValueChange = {
                                val page = it.toInt()
                                if (page == currentPage) return@Slider
                                onPageIndexChange(page - 1)
                            },
                            interactionSource = interactionSource,
                        )

                        Text(text = totalPages.toString(), color = textColor)
                    }
                }
            } else {
                Spacer(Modifier.weight(1f))
            }

            TextButton(
                enabled = if (isRtl) enabledPrevious else enabledNext,
                onClick = if (isRtl) onPreviousChapter else onNextChapter,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.primary
                ),
            ) {
                Text(if (isRtl) "‹ Prev" else "Next ›")
            }
        }
    }
}

@Composable
fun ChapterNavigatorVert(
    onNextChapter: () -> Unit,
    enabledNext: Boolean,
    onPreviousChapter: () -> Unit,
    enabledPrevious: Boolean,
    currentPage: Int,
    currentPageText: String,
    totalPages: Int,
    onPageIndexChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current

    Column(
        modifier = modifier
            .fillMaxHeight()
            .padding(vertical = 8.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Match with toolbar background color set in the reader chrome.
        val backgroundColor = MaterialTheme.colorScheme
            .surfaceColorAtElevation(3.dp)
            .copy(alpha = if (isSystemInDarkTheme()) 0.9f else 0.95f)
        val buttonColor = IconButtonDefaults.filledIconButtonColors(
            containerColor = backgroundColor,
            disabledContainerColor = backgroundColor,
            contentColor = MaterialTheme.colorScheme.primary,
        )
        val textColor = MaterialTheme.colorScheme.onSurface

        FilledIconButton(
            enabled = enabledPrevious,
            onClick = onPreviousChapter,
            colors = buttonColor,
        ) {
            Text("‹", modifier = Modifier.rotate(90f))
        }

        if (totalPages > 1) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(backgroundColor)
                    .padding(vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(text = currentPageText, color = textColor)

                val interactionSource = remember { MutableInteractionSource() }
                val sliderDragged by interactionSource.collectIsDraggedAsState()
                LaunchedEffect(currentPage) {
                    if (sliderDragged) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
                Slider(
                    modifier = Modifier
                        .padding(vertical = 8.dp)
                        .graphicsLayer {
                            rotationZ = 90f
                            transformOrigin = TransformOrigin(0f, 0f)
                        }
                        .layout { measurable, constraints ->
                            val placeable = measurable.measure(
                                Constraints(
                                    minWidth = constraints.minHeight,
                                    maxWidth = constraints.maxHeight,
                                    minHeight = constraints.minWidth,
                                    maxHeight = constraints.maxWidth,
                                ),
                            )
                            layout(placeable.height, placeable.width) {
                                placeable.place(0, -placeable.height)
                            }
                        }
                        .weight(1f),
                    value = currentPage.toFloat(),
                    valueRange = 1f..totalPages.toFloat(),
                    onValueChange = {
                        val page = it.toInt()
                        if (page == currentPage) return@Slider
                        onPageIndexChange(page - 1)
                    },
                    interactionSource = interactionSource,
                )

                Text(text = totalPages.toString(), color = textColor)
            }
        } else {
            Spacer(Modifier.weight(1f))
        }

        FilledIconButton(
            enabled = enabledNext,
            onClick = onNextChapter,
            colors = buttonColor,
        ) {
            Text("›", modifier = Modifier.rotate(90f))
        }
    }
}
