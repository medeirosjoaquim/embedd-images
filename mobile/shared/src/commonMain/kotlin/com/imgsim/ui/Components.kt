package com.imgsim.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.ui.composed
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.imgsim.AppController
import kotlin.math.roundToInt

/** Rounded photo thumbnail; fades in when loaded. */
@Composable
fun Thumbnail(c: AppController, id: String, modifier: Modifier = Modifier, radius: Dp = 10.dp, sizeDp: Dp = 128.dp) {
    val px = with(LocalDensity.current) { sizeDp.toPx().roundToInt() }.coerceAtLeast(96)
    val image by produceState<ImageBitmap?>(null, id, px) { value = c.thumbnail(id, px) }
    val alpha by animateFloatAsState(if (image != null) 1f else 0f, label = "thumb")
    Box(modifier.clip(RoundedCornerShape(radius)).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        image?.let {
            Image(
                it, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().alpha(alpha),
            )
        }
    }
}

@Composable
fun FillImage(image: ImageBitmap, modifier: Modifier = Modifier) {
    Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
}

/** Small pill, e.g. a similarity score over a photo. */
@Composable
fun Badge(text: String, modifier: Modifier = Modifier, accent: Boolean = false) {
    val bg = if (accent) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.62f)
    val fg = if (accent) MaterialTheme.colorScheme.onPrimary else Color.White
    Text(
        text, modifier.clip(RoundedCornerShape(6.dp)).background(bg).padding(horizontal = 6.dp, vertical = 2.dp),
        color = fg, fontSize = 11.sp, fontWeight = FontWeight.Bold, lineHeight = 14.sp,
    )
}

/** Rounded card, used for every section. */
@Composable
fun Card(modifier: Modifier = Modifier, contentPadding: PaddingValues = PaddingValues(16.dp), content: @Composable () -> Unit) {
    Surface(
        modifier,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        content = { Box(Modifier.padding(contentPadding)) { content() } },
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(), modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun Stat(value: String, label: String, modifier: Modifier = Modifier, accent: Boolean = false) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value, style = MaterialTheme.typography.titleLarge,
            color = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
        Text(
            label, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun EmptyState(
    icon: Painter, title: String, body: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.size(76.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(36.dp))
        }
        Spacer(Modifier.height(2.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            body, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        action?.let { Spacer(Modifier.height(6.dp)); it() }
    }
}

/** Top bar row: back button (or a leading icon), title, optional trailing content. */
@Composable
fun TopBar(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier.fillMaxWidth().height(56.dp).padding(start = if (onBack != null) 6.dp else 20.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            androidx.compose.material3.IconButton(onClick = onBack) {
                AppIcon(IconType.Back, "Back", modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.size(4.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1)
            if (subtitle != null) {
                Text(
                    subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                )
            }
        }
        trailing?.invoke()
    }
}

/** Selected-chip row used for "taken within". */
@Composable
fun <T> ChipRow(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            val on = value == selected
            Surface(
                onClick = { onSelect(value) },
                shape = RoundedCornerShape(50),
                color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                Text(
                    label, Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

/** Click without the default ripple (photo cells, tab items, cards). */
fun Modifier.noRippleClickable(onClick: () -> Unit): Modifier = this.composed {
    clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
}

/** Screen with a TopBar on top of a scrollable column. */
@Composable
fun ScrollScreen(
    title: String,
    padding: PaddingValues,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    bottomBar: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(padding)) {
        TopBar(title, onBack = onBack, subtitle = subtitle, trailing = trailing)
        Box(Modifier.weight(1f)) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) { content() }
        }
        bottomBar?.invoke()
    }
}

/** 3-column photo grid. Optional score badges and selection circles. */
@Composable
fun PhotoGrid(
    c: AppController,
    ids: List<String>,
    modifier: Modifier = Modifier,
    scores: Map<String, Float> = emptyMap(),
    selected: Set<String> = emptySet(),
    selecting: Boolean = false,
    empty: (@Composable () -> Unit)? = null,
    onTap: (String) -> Unit,
) {
    if (ids.isEmpty() && empty != null) { Box(modifier.fillMaxSize()) { empty() }; return }
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        contentPadding = PaddingValues(start = 2.dp, end = 2.dp, top = 4.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        items(ids, key = { it }) { id ->
            val on = id in selected
            Box(
                Modifier.aspectRatio(1f).noRippleClickable { onTap(id) }
                    .then(if (on) Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp)) else Modifier),
            ) {
                Thumbnail(c, id, Modifier.fillMaxSize(), radius = 3.dp, sizeDp = 128.dp)
                if (on) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)))
                scores[id]?.let { s -> Badge(scoreText(s), Modifier.align(Alignment.BottomStart).padding(5.dp)) }
                if (selecting) Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp)
                        .clip(CircleShape)
                        .background(if (on) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.45f)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (on) AppIcon(IconType.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

fun scoreText(score: Float): String {
    val pct = (score * 100).toInt()
    return if (pct >= 100) "100" else if (pct >= 10) "$pct" else "0$pct"
}

/** Full-size photo with "Find similar photos". */
@Composable
fun PreviewDialog(c: AppController, id: String, onDismiss: () -> Unit, onFindSimilar: () -> Unit) {
    val image by produceState<ImageBitmap?>(null, id) { value = c.thumbnail(id, 1600) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(22.dp),
        text = {
            Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                image?.let { Image(it, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize()) }
                    ?: CircularProgressIndicator(Modifier.align(Alignment.Center))
            }
        },
        confirmButton = {
            Button(onClick = onFindSimilar, shape = RoundedCornerShape(12.dp)) {
                AppIcon(IconType.Spark, null, Modifier.size(18.dp)); Spacer(Modifier.size(8.dp)); Text("Find similar photos")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/** Line icon tinted with the current content colour (or [tint]). */
@Composable
fun AppIcon(type: IconType, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = Color.Unspecified) {
    val color = if (tint == Color.Unspecified) androidx.compose.material3.LocalContentColor.current else tint
    androidx.compose.material3.Icon(icon(type, color), contentDescription, modifier)
}
