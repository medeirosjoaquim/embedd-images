package com.imgsim.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.imgsim.AppController
import com.imgsim.PhotoGroup
import kotlin.math.roundToInt

private val Windows = listOf(0.0 to "Any time", 1.0 / 60 to "1 min", 1.0 to "1 hour", 24.0 to "1 day", 168.0 to "1 week")

@Composable
private fun DetailOpen(c: AppController, open: Boolean) {
    DisposableEffect(open) {
        c.detailOpen.value = open
        onDispose { c.detailOpen.value = false }
    }
}

/** Groups tab: list of similar-photo groups -> group detail (select / delete / find similar). */
@Composable
fun GroupsStack(c: AppController, padding: PaddingValues) {
    val groups by c.groups.collectAsState()
    var open by remember { mutableStateOf<PhotoGroup?>(null) }
    // Show the live version of the open group: it shrinks after deleting photos.
    val live = open?.let { g -> groups.firstOrNull { it.id == g.id } ?: g }
    DetailOpen(c, live != null)

    live?.let { g -> GroupDetail(c, g, onBack = { open = null }); return }

    Column(Modifier.fillMaxSize().padding(padding)) {
        TopBar("Groups", subtitle = if (groups.isEmpty()) "Photos that look alike" else "${groups.size} groups · ${groups.sumOf { it.photoIds.size }} photos")
        GroupsList(c, padding = PaddingValues(0.dp), onOpen = { open = it })
    }
}

/** Settings + group cards. Used at top level and (without settings) inside a detail is not needed. */
@Composable
private fun GroupsList(c: AppController, padding: PaddingValues, onOpen: (PhotoGroup) -> Unit) {
    val groups by c.groups.collectAsState()
    val grouping by c.grouping.collectAsState()
    val threshold by c.threshold.collectAsState()
    val windowHours by c.windowHours.collectAsState()
    val embedded by c.embedded.collectAsState()

    LaunchedEffect(embedded) { if (groups.isEmpty() && embedded > 1 && !grouping) c.regroup() }

    when {
        embedded < 2 -> Box(Modifier.fillMaxSize()) {
            EmptyState(icon(IconType.Grid, MaterialTheme.colorScheme.onSurfaceVariant), "No groups yet", "Embed your photos first (Index tab). Groups appear here automatically.")
        }
        else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            item(key = "settings") {
                Card(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Similarity", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    "${(threshold * 100).roundToInt()}%", style = MaterialTheme.typography.headlineMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            if (grouping) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Grouping…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        val state = rememberSliderState(threshold, 0, 0.5f..0.99f)
                        Slider(
                            state = state,
                            onValueChange = { state.value = it; c.threshold.value = (it * 100).roundToInt() / 100f },
                            onValueChangeFinished = { c.regroup() },
                        )
                        Spacer(Modifier.height(2.dp))
                        Text("Taken within", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        ChipRow(Windows, windowHours, onSelect = { c.windowHours.value = it; c.regroup() })
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "90% and up: near-duplicates and bursts. Around 75%: same scene or subject.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
            if (groups.isEmpty() && !grouping) item(key = "empty") {
                Box(Modifier.fillMaxWidth()) {
                    EmptyState(
                        icon(IconType.Grid, MaterialTheme.colorScheme.onSurfaceVariant), "No groups at this setting",
                        "Lower the similarity to find more: around 75% finds photos of the same scene or subject.",
                    )
                }
            }
            items(groups, key = { it.id }) { g -> GroupCard(c, g, Modifier.padding(bottom = 10.dp), onClick = { onOpen(g) }) }
        }
    }
}

/** One group: photo strip + count in its own fixed-width column (never squeezed). */
@Composable
private fun GroupCard(c: AppController, group: PhotoGroup, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val strip = group.photoIds.take(4)
    Card(modifier.fillMaxWidth().noRippleClickable(onClick), contentPadding = PaddingValues(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            strip.forEach { id -> Thumbnail(c, id, Modifier.weight(1f).aspectRatio(1f), radius = 12.dp, sizeDp = 150.dp) }
            // Fewer than 4 photos: keep the strip width stable with empty slots.
            repeat(4 - strip.size) { Spacer(Modifier.weight(1f).aspectRatio(1f)) }
            Spacer(Modifier.width(2.dp))
            Column(Modifier.width(50.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "${group.photoIds.size}", style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary, maxLines = 1,
                )
                Text("photos", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                AppIcon(IconType.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp).size(18.dp))
            }
        }
    }
}

@Composable
private fun GroupDetail(c: AppController, group: PhotoGroup, onBack: () -> Unit) {
    var selecting by remember { mutableStateOf(false) }
    val selected = remember(group.id) { mutableStateListOf<String>() }
    var previewId by remember { mutableStateOf<String?>(null) }
    // "Find similar" from a preview pushes query screens on top of this group.
    val stack = remember(group.id) { mutableStateListOf<String>() }
    stack.lastOrNull()?.let { id ->
        SimilarScreen(
            c, queryId = id, title = "Similar photos", preview = null,
            load = { c.similarTo(id) }, onBack = { stack.removeAt(stack.lastIndex) },
            onPreview = { previewId = it },
        )
        return
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(
            "${group.photoIds.size} photos", onBack = onBack,
            subtitle = if (selecting) "${selected.size} selected" else "Photos that look alike",
            trailing = { TextButton(onClick = { selecting = !selecting; selected.clear() }) { Text(if (selecting) "Done" else "Select") } },
        )
        // Selection actions sit at the bottom, above the home indicator; the tab bar is hidden here.
        Box(Modifier.weight(1f)) {
            PhotoGrid(
                c, group.photoIds, selected = if (selecting) selected.toSet() else emptySet(), selecting = selecting,
            ) { id ->
                if (selecting) { if (id in selected) selected.remove(id) else selected.add(id) } else previewId = id
            }
        }
        AnimatedVisibility(selecting) {
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 16.dp, vertical = 10.dp)
                    .navigationBarsPadding(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { selected.clear(); selected.addAll(group.photoIds.drop(1)) },
                    modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(16.dp),
                ) { Text("Keep newest only", maxLines = 1) }
                Button(
                    onClick = { c.delete(selected.toList()); selected.clear(); selecting = false },
                    enabled = selected.isNotEmpty(), modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                ) { AppIcon(IconType.Trash, null, Modifier.size(18.dp)); Spacer(Modifier.size(8.dp)); Text("Delete ${selected.size}", maxLines = 1) }
            }
        }
    }
    previewId?.let { id -> PreviewDialog(c, id, onDismiss = { previewId = null }, onFindSimilar = { previewId = null; stack.add(id) }) }
}
