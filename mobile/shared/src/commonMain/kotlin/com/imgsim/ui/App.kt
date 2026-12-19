package com.imgsim.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.imgsim.AppController

enum class Tab(val label: String) { Index("Index"), Search("Search"), Groups("Groups") }

private val TabIcon = mapOf(Tab.Index to IconType.Home, Tab.Search to IconType.Search, Tab.Groups to IconType.Grid)

/**
 * Bottom tab bar. It slides away while a detail screen is open (group, similar photos,
 * selection mode): those screens own the full height, so nothing covers their action buttons.
 */
@Composable
fun TabBar(current: Tab, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 3.dp, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.navigationBarsPadding().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Tab.entries.forEach { t ->
                val selected = t == current
                Column(
                    Modifier.weight(1f).noRippleClickable { onSelect(t) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                    ) {
                        AppIcon(
                            TabIcon.getValue(t), null,
                            tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 22.dp, vertical = 7.dp).size(24.dp),
                        )
                    }
                    Text(
                        t.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Root: one tab visible at a time; each tab manages its own detail screens. */
@Composable
fun App(controller: AppController) {
    ImgSimTheme {
        val tab by controller.currentTab.collectAsState()
        val detail by controller.detailOpen.collectAsState()
        val external by controller.externalQuery.collectAsState()
        LaunchedEffect(external) { if (external != null) controller.currentTab.value = Tab.Search }

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                AnimatedVisibility(
                    tab == Tab.Index || !detail,
                    enter = fadeIn() + slideInVertically(tween(180)) { it },
                    exit = fadeOut() + slideOutVertically(tween(150)) { it },
                ) { TabBar(tab, onSelect = { controller.currentTab.value = it }) }
            },
        ) { padding -> Box(Modifier.fillMaxSize().padding(padding)) { when (tab) {
            Tab.Index -> IndexScreen(controller, padding)
            Tab.Search -> SearchStack(controller, padding)
            Tab.Groups -> GroupsStack(controller, padding)
        } } }
    }
}

@Composable
fun ScreenBody(padding: PaddingValues, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(modifier.fillMaxSize().padding(padding)) { content() }
}
