package com.starreader.app.ui.main

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Person
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Alignment
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private data class TabItem(val label: String, val icon: ImageVector)

private val tabs = listOf(
    TabItem("书架", Icons.AutoMirrored.Filled.MenuBook),
    TabItem("发现", Icons.Filled.Explore),
    TabItem("书圈", Icons.Filled.Forum),
    TabItem("阅历", Icons.Filled.BarChart),
    TabItem("我的", Icons.Filled.Person)
)

@Composable
internal fun StarNavigationBar(
    selected: Int,
    onSelect: (Int) -> Unit,
    unread: Boolean = false,
    style: Int? = null,
    activeText: Color = MaterialTheme.colorScheme.primary,
    tabIcon: @Composable (Int, ImageVector, String) -> Unit = { _, icon, label -> Icon(icon, label) }
) {
    Column {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = .6.dp)
        val colors = MaterialTheme.colorScheme
        Surface(color=colors.surface, tonalElevation=0.dp) {
            Row(
                Modifier.fillMaxWidth().windowInsetsPadding(NavigationBarDefaults.windowInsets)
                    .heightIn(min=80.dp).selectableGroup(),
                horizontalArrangement=Arrangement.spacedBy(8.dp),
                verticalAlignment=Alignment.CenterVertically
            ) {
                tabs.forEachIndexed { index, tab ->
                    val active = selected == index
                    val showLabel = style != 1 && (style != 2 || active)
                    Column(Modifier.weight(1f).testTag("star.tab.$index").selectable(active, role=Role.Tab, onClick={ onSelect(index) })
                        .heightIn(min=80.dp).padding(vertical=8.dp),
                        horizontalAlignment=Alignment.CenterHorizontally,
                        verticalArrangement=Arrangement.Center) {
                        val ink = if (active) colors.onSurface else colors.onSurfaceVariant
                        Box(Modifier.widthIn(max=64.dp).fillMaxWidth().height(32.dp)
                            .background(if (active) colors.primaryContainer else Color.Transparent, CircleShape),
                            contentAlignment=Alignment.Center) {
                            CompositionLocalProvider(LocalContentColor provides ink) {
                                BadgedBox(badge={ if (index == 2 && unread) Badge() }) {
                                    tabIcon(index, tab.icon, if(index == 2 && unread) "书圈，有未读消息" else tab.label)
                                }
                            }
                        }
                        if (showLabel) {
                            Spacer(Modifier.height(6.dp))
                            Text(tab.label, maxLines=1, fontWeight=FontWeight.Medium,
                                style=MaterialTheme.typography.labelMedium, color=if(active) activeText else ink)
                        }
                    }
                }
            }
        }
    }
}
