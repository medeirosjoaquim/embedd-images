package com.imgsim.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberSliderState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.imgsim.AppController
import com.imgsim.Match
import com.imgsim.PhotoGroup
import kotlin.math.roundToInt

private enum class Tab(val label: String, val icon: String) { Index("Index", "⬇"), Search("Search", "⌕"), Groups("Groups", "▦") }

@Composable
fun App(controller: AppController) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
        var tab by remember { mutableStateOf(Tab.Index) }
        val external by controller.externalQuery.collectAsState()
        LaunchedEffect(external) { if (external != null) tab = Tab.Search }

        Scaffold(
            bottomBar = {
                NavigationBar {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(
                            selected = tab == t,
                            onClick = { tab = t },
                            icon = { Text(t.icon, fontSize = 20.sp) },
                            label = { Text(t.label) },
                        )
                    }
                }
            },
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                when (tab) {
                    Tab.Index -> IndexScreen(controller)
                    Tab.Search -> SearchScreen(controller)
                    Tab.Groups -> GroupsScreen(controller)
                }
            }
        }
    }
}

// ---------------- Index ----------------

@Composable
private fun IndexScreen(c: AppController) {
    val hasAccess by c.hasAccess.collectAsState()
    val requesting by c.accessRequested.collectAsState()
    val photos by c.photos.collectAsState()
    val embedded by c.embedded.collectAsState()
    val failed by c.failed.collectAsState()
    val indexing by c.indexing.collectAsState()
    val rate by c.rate.collectAsState()
    val status by c.status.collectAsState()
    var confirmReset by remember { mutableStateOf(false) }
    val total = photos.size
    val remaining = maxOf(0, total - embedded - failed)

    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("ImgSim", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold) }
        if (!hasAccess) item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("ImgSim needs access to your photos. Everything stays on this device.")
                Button(onClick = { c.requestAccess() }, enabled = !requesting) { Text("Allow access to Photos") }
                if (requesting) Text(
                    "Waiting for the system permission prompt… If nothing appears, restart the phone and try again.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Photos: $total")
                Text("Embedded: $embedded")
                if (failed > 0) Text("Couldn't load: $failed")
                if (total > 0) LinearProgressIndicator(
                    progress = { ((embedded + failed).toFloat() / total).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (indexing && rate > 0) {
                    val eta = (remaining / rate).roundToInt()
                    Text("${(rate * 10).roundToInt() / 10.0} photos/s · about ${formatDuration(eta)} left",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        item {
            if (indexing) OutlinedButton(onClick = { c.stopIndexing() }) { Text("Pause") }
            else Button(onClick = { c.startIndexing() }, enabled = hasAccess && remaining > 0) {
                Text(if (remaining > 0) "Embed $remaining photos" else "All photos embedded")
            }
        }
        item {
            Text(
                "Everything runs on this phone. Keep the app open (the screen stays on). If you leave, " +
                    "the system continues later while charging. Progress is saved continuously.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (status.isNotEmpty()) item { Text(status, style = MaterialTheme.typography.bodySmall) }
        item { TextButton(onClick = { confirmReset = true }, enabled = !indexing) { Text("Reset index") } }
    }

    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false },
        title = { Text("Reset index?") },
        text = { Text("Deletes all embeddings. Your photos are not touched.") },
        confirmButton = { TextButton(onClick = { c.resetIndex(); confirmReset = false }) { Text("Reset") } },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
    )
}

private fun formatDuration(seconds: Int): String = when {
    seconds >= 3600 -> "${seconds / 3600}h ${(seconds % 3600) / 60}m"
    seconds >= 60 -> "${seconds / 60}m ${seconds % 60}s"
    else -> "${seconds}s"
}

// ---------------- Search ----------------

@Composable
private fun SearchScreen(c: AppController) {
    val external by c.externalQuery.collectAsState()
    var queryId by remember { mutableStateOf<String?>(null) }
    val photos by c.photos.collectAsState()

    when {
        external != null -> SimilarScreen(
            c, title = "Shared photo", queryId = null, preview = external!!.preview,
            load = { c.similarToVector(external!!.vector) },
            onBack = { c.showExternalQuery(null) },
            onPick = { queryId = it; c.showExternalQuery(null) },
        )
        queryId != null -> SimilarScreen(
            c, title = "Similar photos", queryId = queryId, preview = null,
            load = { c.similarTo(queryId!!) },
            onBack = { queryId = null },
            onPick = { queryId = it },
        )
        else -> Column(Modifier.fillMaxSize()) {
            Text("Pick a photo to find similar ones", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
            PhotoGrid(c, photos.map { it.id }) { queryId = it }
        }
    }
}

@Composable
private fun SimilarScreen(
    c: AppController,
    title: String,
    queryId: String?,
    preview: ImageBitmap?,
    load: suspend () -> List<Match>,
    onBack: () -> Unit,
    onPick: (String) -> Unit,
) {
    val results by produceState<List<Match>?>(null, queryId, preview) { value = load() }
    var previewId by remember { mutableStateOf<String?>(null) }
    val embedded by c.embedded.collectAsState()

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ Back") }
            Text(title, style = MaterialTheme.typography.titleMedium)
        }
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(120.dp)) {
                if (queryId != null) Thumbnail(c, queryId) else preview?.let { ImageFill(it) }
            }
            Spacer(Modifier.size(12.dp))
            when {
                results == null -> CircularProgressIndicator()
                results!!.isEmpty() -> Text(if (embedded == 0) "Embed your library first (Index tab)." else "No similar photos found.")
                else -> Text("${results!!.size} similar photos")
            }
        }
        Spacer(Modifier.height(8.dp))
        results?.let { list ->
            PhotoGrid(c, list.map { it.id }, scores = list.associate { it.id to it.score }) { previewId = it }
        }
    }
    previewId?.let { id -> PreviewDialog(c, id, onDismiss = { previewId = null }, onFindSimilar = { previewId = null; onPick(id) }) }
}

// ---------------- Groups ----------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GroupsScreen(c: AppController) {
    val groups by c.groups.collectAsState()
    val grouping by c.grouping.collectAsState()
    val threshold by c.threshold.collectAsState()
    val windowHours by c.windowHours.collectAsState()
    val embedded by c.embedded.collectAsState()
    var open by remember { mutableStateOf<PhotoGroup?>(null) }

    LaunchedEffect(Unit) { if (groups.isEmpty() && embedded > 1) c.regroup() }

    open?.let { g ->
        // Show the live version of the group (it may shrink after deleting)
        val live = groups.firstOrNull { it.id == g.id } ?: g
        GroupDetail(c, live, onBack = { open = null })
        return
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        item {
            Column(Modifier.padding(vertical = 12.dp)) {
                Text("Similarity ≥ ${(threshold * 100).roundToInt() / 100.0}")
                val sliderState = rememberSliderState(threshold, 0, 0.5f..0.99f)
                Slider(
                    state = sliderState,
                    onValueChange = {
                        sliderState.value = it
                        c.threshold.value = (it * 100).roundToInt() / 100f
                    },
                    onValueChangeFinished = { c.regroup() },
                )
                Text("Taken within", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0.0 to "Any", 1.0 / 60 to "1 min", 1.0 to "1 h", 24.0 to "1 day", 168.0 to "1 week").forEach { (h, label) ->
                        FilterChip(
                            selected = windowHours == h,
                            onClick = { c.windowHours.value = h; c.regroup() },
                            label = { Text(label) },
                        )
                    }
                }
                Text(
                    "Around 0.90 and up: near-duplicates and bursts. Around 0.75: same scene or subject.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            HorizontalDivider()
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (grouping) { CircularProgressIndicator(Modifier.size(18.dp)); Spacer(Modifier.size(8.dp)) }
                Text("${groups.size} groups · ${groups.sumOf { it.photoIds.size }} photos",
                    style = MaterialTheme.typography.labelLarge)
            }
        }
        items(groups, key = { it.id }) { g ->
            Row(
                Modifier.fillMaxWidth().clickable { open = g }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                g.photoIds.take(4).forEach { id -> Box(Modifier.size(64.dp)) { Thumbnail(c, id) } }
                Spacer(Modifier.weight(1f))
                Text("${g.photoIds.size}", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun GroupDetail(c: AppController, group: PhotoGroup, onBack: () -> Unit) {
    var selecting by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }
    var previewId by remember { mutableStateOf<String?>(null) }
    var similarId by remember { mutableStateOf<String?>(null) }

    similarId?.let { id ->
        SimilarScreen(c, "Similar photos", id, null, { c.similarTo(id) }, onBack = { similarId = null }, onPick = { similarId = it })
        return
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ Groups") }
            Text("${group.photoIds.size} photos", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = { selecting = !selecting; selected.clear() }) { Text(if (selecting) "Done" else "Select") }
        }
        if (selecting) Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { selected.clear(); selected.addAll(group.photoIds.drop(1)) }) { Text("Keep newest only") }
            Button(
                onClick = { c.delete(selected.toList()); selected.clear(); selecting = false },
                enabled = selected.isNotEmpty(),
            ) { Text("Delete ${selected.size}") }
        }
        PhotoGrid(c, group.photoIds, selected = if (selecting) selected.toSet() else null) { id ->
            if (selecting) { if (id in selected) selected.remove(id) else selected.add(id) } else previewId = id
        }
    }
    previewId?.let { id ->
        PreviewDialog(c, id, onDismiss = { previewId = null }, onFindSimilar = { previewId = null; similarId = id })
    }
}

// ---------------- shared pieces ----------------

@Composable
private fun PhotoGrid(
    c: AppController,
    ids: List<String>,
    scores: Map<String, Float> = emptyMap(),
    selected: Set<String>? = null,
    onTap: (String) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(105.dp),
        contentPadding = PaddingValues(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        if (ids.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(1.dp)) }
        items(ids, key = { it }) { id ->
            Box(Modifier.aspectRatio(1f).clickable { onTap(id) }) {
                Thumbnail(c, id)
                scores[id]?.let { s ->
                    Text(
                        "${(s * 100).roundToInt() / 100.0}",
                        Modifier.align(Alignment.BottomStart).padding(3.dp)
                            .background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 4.dp),
                        color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    )
                }
                if (selected != null) Text(
                    if (id in selected) "●" else "○",
                    Modifier.align(Alignment.TopEnd).padding(4.dp),
                    color = if (id in selected) Color(0xFF2F80ED) else Color.White, fontSize = 22.sp,
                )
            }
        }
    }
}

@Composable
fun Thumbnail(c: AppController, id: String, sizeDp: Int = 110) {
    val px = with(LocalDensity.current) { sizeDp.dp.toPx().roundToInt() }
    val image by produceState<ImageBitmap?>(null, id) { value = c.thumbnail(id, px) }
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(4.dp)).background(Color.Gray.copy(alpha = 0.15f))) {
        image?.let { ImageFill(it) }
    }
}

@Composable
private fun ImageFill(image: ImageBitmap) {
    Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
}

@Composable
private fun PreviewDialog(c: AppController, id: String, onDismiss: () -> Unit, onFindSimilar: () -> Unit) {
    val image by produceState<ImageBitmap?>(null, id) { value = c.thumbnail(id, 1600) }
    AlertDialog(
        onDismissRequest = onDismiss,
        text = {
            Surface {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
                        image?.let { Image(it, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
                            ?: CircularProgressIndicator(Modifier.align(Alignment.Center))
                    }
                }
            }
        },
        confirmButton = { Button(onClick = onFindSimilar) { Text("Find similar photos") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}
