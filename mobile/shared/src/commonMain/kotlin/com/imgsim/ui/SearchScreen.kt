package com.imgsim.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.dp
import com.imgsim.AppController
import com.imgsim.Match

/** Marks the tab as showing a detail screen, so the tab bar hides; cleared when we leave. */
@Composable
private fun DetailOpen(c: AppController, open: Boolean) {
    DisposableEffect(open) {
        c.detailOpen.value = open
        onDispose { c.detailOpen.value = false }
    }
}

/** Search tab: library grid -> similar photos -> (tap) preview -> "Find similar" pushes another level. */
@Composable
fun SearchStack(c: AppController, padding: PaddingValues) {
    val external by c.externalQuery.collectAsState()
    val embedded by c.embedded.collectAsState()
    // Every level is a query: the first is the picked photo or the shared photo, then results we tapped.
    val queries = remember { mutableStateListOf<Query>() }
    var previewId by remember { mutableStateOf<String?>(null) }
    val shared = external
    val levels = queries.size + (if (shared != null && queries.isEmpty()) 1 else 0)
    DetailOpen(c, levels > 0)

    when {
        queries.isNotEmpty() -> {
            val q = queries.last()
            SimilarScreen(
                c, queryId = q.id, title = if (levels == 1) "Similar photos" else "Similar, level $levels", preview = null,
                load = { c.similarTo(q.id) },
                onBack = { queries.removeAt(queries.lastIndex) },
                onPreview = { previewId = it },
            )
        }
        shared != null -> SimilarScreen(
            c, queryId = null, title = "Shared photo", preview = shared.preview,
            load = { c.similarToVector(shared.vector) },
            onBack = { c.showExternalQuery(null) },
            onPreview = { previewId = it },
        )
        else -> Column(Modifier.fillMaxSize().padding(padding)) {
            TopBar("Search", subtitle = "Tap any photo to find similar ones")
            if (embedded == 0) {
                Box(Modifier.fillMaxSize()) {
                    EmptyState(
                        icon(IconType.Search, MaterialTheme.colorScheme.onSurfaceVariant), "Nothing to search yet",
                        "Embed your photos first (Index tab). Then pick a photo here, or share one from your gallery app.",
                    )
                }
            } else {
                val photos by c.photos.collectAsState()
                PhotoGrid(c, photos.map { it.id }) { queries.add(Query(it)) }
            }
        }
    }

    previewId?.let { id ->
        PreviewDialog(c, id, onDismiss = { previewId = null }, onFindSimilar = { previewId = null; queries.add(Query(id)) })
    }
}

private class Query(val id: String)

/** The query photo, the match count, and a grid of matches with their similarity. */
@Composable
fun SimilarScreen(
    c: AppController,
    queryId: String?,
    title: String,
    preview: ImageBitmap?,
    load: suspend () -> List<Match>,
    onBack: () -> Unit,
    onPreview: (String) -> Unit,
) {
    val results by produceState<List<Match>?>(null, queryId, preview) { value = load() }
    val embedded by c.embedded.collectAsState()
    val list = results

    Column(Modifier.fillMaxSize()) {
        TopBar(title, onBack = onBack, subtitle = list?.let { "${it.size} matches" })
        Row(Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(88.dp)) {
                if (queryId != null) Thumbnail(c, queryId, Modifier.fillMaxSize(), radius = 16.dp, sizeDp = 220.dp)
                else preview?.let { FillImage(it, Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp))) }
            }
            Spacer(Modifier.width(16.dp))
            Column {
                when {
                    list == null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("Comparing…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    list.isEmpty() -> Text(
                        if (embedded == 0) "Embed your library first (Index tab)." else "No similar photos found.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> {
                        Text("${list.size}", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
                        Text("similar photos", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        list?.let { PhotoGrid(c, it.map { m -> m.id }, scores = it.associate { m -> m.id to m.score }, onTap = onPreview) }
    }
}
