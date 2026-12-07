package com.sovereign.storyweaver.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sovereign.storyweaver.data.EntityKind
import com.sovereign.storyweaver.data.EntityMention
import com.sovereign.storyweaver.data.EntityPopup
import com.sovereign.storyweaver.data.MentionJump

/**
 * Copy-C C2: X-Ray panel (clean-room from Kindle X-Ray, proprietary —
 * IDEAS-ONLY). Shows ONLY entities visible at the reader's current
 * position (the host queries [com.sovereign.storyweaver.data.EntityIndexStore]
 * with hideUnread on by default); an entity whose first mention is ahead
 * never appears here at all. Mention counts are visible counts only —
 * the panel never reveals how many mentions lie ahead.
 *
 * This file renders state the host supplies; all gating lives in
 * `data/EntityIndex.kt` (SQL predicate + in-code filter). Long-press
 * entity popups and jump-to-mention are the in-flow version of spoiler-safe
 * Q&A: "who is this person, right now, without leaving the page".
 *
 * ReaderScreen wiring (long-press hit-test on a word → popup) is a
 * follow-up once copy-D D1 tap-zone ownership settles — the popup and jump
 * models below are the contract it will call.
 *
 * Layout note: one [LazyColumn] for the whole panel. The entities list and
 * the mention list must never be nested scrolling columns inside a plain
 * Column (unbounded height), and a bare `return` inside a Column content
 * lambda is a non-local return Compose does not allow — both are avoided
 * here by construction.
 */

/** One row in the panel: a visible entity and its visible mention count. */
data class XRayEntityView(
    val entityKey: String,
    val displayName: String,
    val kind: EntityKind,
    val visibleMentionCount: Int,
    val firstChapter: Int
)

@Composable
fun XRayPanel(
    title: String,
    entities: List<XRayEntityView>,
    selectedEntity: XRayEntityView?,
    mentions: List<EntityMention>,
    hideUnread: Boolean,
    onSelectEntity: (XRayEntityView) -> Unit,
    onJumpToMention: (MentionJump) -> Unit,
    onRequestShowFuture: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxWidth().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        item {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("X-Ray — $title", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (hideUnread) "Showing only what you have read"
                        else "Showing future mentions — spoilers possible",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                TextButton(onClick = onClose) { Text("Close") }
            }
        }

        if (hideUnread) {
            item {
                TextButton(onClick = onRequestShowFuture) {
                    Text("Show future mentions…")
                }
            }
        }

        if (entities.isEmpty()) {
            item {
                Text(
                    "No people, places, or terms introduced yet at your current position.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            }
        } else {
            items(entities, key = { it.entityKey }) { entity ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onSelectEntity(entity) }
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(entity.displayName, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "${entity.kind.name.lowercase().replaceFirstChar { it.uppercase() }} · " +
                                "Ch. ${entity.firstChapter + 1}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Text(
                        "${entity.visibleMentionCount} mention" +
                            if (entity.visibleMentionCount == 1) "" else "s",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        val selected = selectedEntity
        if (selected != null && mentions.isNotEmpty()) {
            item {
                Text(
                    "Mentions of ${selected.displayName}",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)
                )
            }
            items(mentions, key = { it.globalOrder }) { mention ->
                Text(
                    mention.excerpt,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onJumpToMention(
                                MentionJump(
                                    entityKey = mention.entityKey,
                                    targetOrder = mention.globalOrder,
                                    targetChapter = mention.chapterIdx,
                                    returnOrder = -1, // host fills in the live cursor
                                    returnChapter = -1,
                                    returnLabel = "Back"
                                )
                            )
                        }
                        .padding(vertical = 6.dp)
                )
            }
        }
    }
}

/**
 * Long-press entity popup: short description (≤280 chars, enforced in
 * [com.sovereign.storyweaver.data.EntityIndex]) + "Open X-Ray".
 * The host supplies the popup built from unlocked text only.
 */
@Composable
fun EntityPopupCard(
    popup: EntityPopup,
    onOpenXRay: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.fillMaxWidth().padding(16.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(popup.displayName, style = MaterialTheme.typography.titleMedium)
            Text(
                popup.shortDescription,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 8.dp)
            )
            Text(
                "${popup.visibleMentionCount} mention" +
                    if (popup.visibleMentionCount == 1) "" else "s so far",
                style = MaterialTheme.typography.bodySmall
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onDismiss) { Text("Dismiss") }
                TextButton(onClick = onOpenXRay) { Text("Open X-Ray") }
            }
        }
    }
}

/** Transient bar after a jump: "Mention 3 of 14 — Back to page N". */
@Composable
fun MentionReturnBar(
    jump: MentionJump,
    mentionIndex: Int,
    mentionTotal: Int,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Mention $mentionIndex of $mentionTotal",
                style = MaterialTheme.typography.bodyMedium
            )
            TextButton(onClick = onBack) { Text(jump.returnLabel) }
        }
    }
}
