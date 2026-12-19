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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.imgsim.AppController
import kotlin.math.roundToInt

@Composable
fun IndexScreen(c: AppController, padding: PaddingValues) {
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
    val done = embedded + failed
    val remaining = maxOf(0, total - done)
    val fraction = if (total > 0) done.toFloat() / total else 0f

    Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(12.dp))
        Text("ImgSim", style = MaterialTheme.typography.headlineLarge)
        Text(
            "Find similar photos. Everything stays on this device.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))

        if (!hasAccess) {
            Card(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppIcon(IconType.PhotoStack, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
                    Text("Photos access needed", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "ImgSim looks at your photos to find similar ones. Nothing leaves this device.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = { c.requestAccess() }, enabled = !requesting, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(16.dp)) {
                        Text("Allow access to Photos", style = MaterialTheme.typography.titleMedium)
                    }
                    if (requesting) Text(
                        "Waiting for the system permission prompt. If nothing appears, restart the phone and try again.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            ProgressCard(fraction, indexing, embedded, total)
            Spacer(Modifier.height(14.dp))
            ActionCard(indexing, rate, remaining, onStart = { c.startIndexing() }, onPause = { c.stopIndexing() })
            if (failed > 0) Hint("$failed photos couldn't be loaded and were skipped.")
            if (status.isNotEmpty() && !indexing) Hint(status)
            Spacer(Modifier.height(28.dp))
            SectionLabel("How it works")
            Card(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    HowLine("1", "Each photo gets a compact fingerprint from a small AI model, right on this phone.")
                    HowLine("2", "Similar fingerprints mean similar pictures: bursts, copies, the same scene or pet.")
                    HowLine("3", "Keep the app open while embedding. If you leave, the system finishes later while charging.")
                }
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { confirmReset = true }, enabled = !indexing) {
                AppIcon(IconType.Reset, null, modifier = Modifier.size(18.dp)); Spacer(Modifier.size(8.dp)); Text("Reset index")
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false },
        title = { Text("Reset index?") },
        text = { Text("Deletes all fingerprints on this device. Your photos are not touched.") },
        confirmButton = { TextButton(onClick = { c.resetIndex(); confirmReset = false }) { Text("Reset") } },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } },
    )
}

@Composable
private fun ProgressCard(fraction: Float, indexing: Boolean, embedded: Int, total: Int) {
    Card(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(108.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(progress = { 1f }, modifier = Modifier.size(108.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, trackColor = Color.Transparent, strokeWidth = 10.dp)
                CircularProgressIndicator(
                    progress = { fraction }, modifier = Modifier.size(108.dp),
                    color = MaterialTheme.colorScheme.primary, trackColor = Color.Transparent, strokeWidth = 10.dp,
                    strokeCap = androidx.compose.ui.graphics.StrokeCap.Round,
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("${(fraction * 100).roundToInt()}%", style = MaterialTheme.typography.titleLarge)
                    Text(if (indexing) "working" else "done", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.size(22.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Stat("$embedded", "embedded", Modifier.fillMaxWidth(), accent = true)
                HorizontalDivider(Modifier.fillMaxWidth().padding(vertical = 0.dp), thickness = 0.5.dp)
                Stat("$total", "photos", Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun ActionCard(indexing: Boolean, rate: Double, remaining: Int, onStart: () -> Unit, onPause: () -> Unit) {
    if (indexing) {
        Card(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(46.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                    AppIcon(IconType.Pause, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text("Embedding…", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (rate > 0) "${((rate * 10).roundToInt()) / 10.0} photos/s · about ${formatDuration((remaining / rate).toInt())} left" else "Starting…",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(onClick = onPause, shape = RoundedCornerShape(50)) { Text("Pause") }
            }
        }
    } else {
        Button(
            onClick = onStart, enabled = remaining > 0,
            modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(18.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
        ) {
            AppIcon(IconType.Spark, null, modifier = Modifier.size(22.dp))
            Spacer(Modifier.size(10.dp))
            Text(if (remaining > 0) "Embed $remaining photos" else "All photos embedded", style = MaterialTheme.typography.titleMedium)
        }
        if (remaining == 0) Box(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text(
                "New photos you take will appear here.", textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun HowLine(n: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(26.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
            Text(n, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
    }
}

fun formatDuration(seconds: Int): String = when {
    seconds >= 3600 -> "${seconds / 3600}h ${(seconds % 3600) / 60}m"
    seconds >= 60 -> "${seconds / 60}m ${seconds % 60}s"
    else -> "${seconds}s"
}
