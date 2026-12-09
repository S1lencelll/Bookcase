package com.starreader.app.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import com.starreader.app.StarReaderApp
import com.starreader.app.ui.bookshelf.BookshelfRoute
import com.starreader.app.ui.discover.DiscoverRoute
import com.starreader.app.ui.profile.ProfileRoute
import com.starreader.app.ui.stats.StatsRoute
import com.starreader.app.ui.update.UpdateDialog
import kotlinx.coroutines.delay

private data class TabItem(val label: String, val icon: ImageVector)

private val tabs = listOf(
    TabItem("书架", Icons.AutoMirrored.Filled.MenuBook),
    TabItem("发现", Icons.Filled.Explore),
    TabItem("阅历", Icons.Filled.BarChart),
    TabItem("我的", Icons.Filled.Person)
)

/**
 * 应用主骨架：三个 Tab + 底部导航。
 * 阅读页不在这里，跳出去做全屏沉浸式（由外层 NavHost 处理）。
 */
@Composable
fun MainScaffold(
    onOpenBook: (Long) -> Unit,
    onOpenBookmark: (bookId: Long, chapterIndex: Int, charOffset: Int) -> Unit = { id, _, _ -> onOpenBook(id) },
    onOpenAiChat: () -> Unit = {}
) {
    var selected by rememberSaveable { mutableIntStateOf(0) }

    val app = LocalContext.current.applicationContext as StarReaderApp
    val updateManager = app.container.updateManager
    val updateState by updateManager.state.collectAsStateWithLifecycle()
    val updateDialogVisible by updateManager.dialogVisible.collectAsStateWithLifecycle()

    val discoverViewModel: com.starreader.app.ui.discover.DiscoverViewModel = androidx.lifecycle.viewmodel.compose.viewModel(
        factory = androidx.lifecycle.viewmodel.viewModelFactory {
            initializer {
                com.starreader.app.ui.discover.DiscoverViewModel(app)
            }
        }
    )

    // 进入书架后延迟 1.5 秒静默检查一次
    LaunchedEffect(Unit) {
        delay(1500L)
        updateManager.check(manual = false)
    }

    // 后台静默评估成就，晋级就弹一条轻量 Toast
    val toastContext = LocalContext.current
    LaunchedEffect(Unit) {
        delay(2500L)
        val update = runCatching {
            com.starreader.app.data.repo.AchievementEngine.evaluate(app.container.repository)
        }.getOrNull()
        val upgraded = update?.newlyUpgraded?.firstOrNull() ?: return@LaunchedEffect
        android.widget.Toast.makeText(
            toastContext,
            "🎖 徽章解锁：${upgraded.def.name} · ${upgraded.tierName}",
            android.widget.Toast.LENGTH_LONG
        ).show()
    }

    if (updateDialogVisible) {
        UpdateDialog(
            manager = updateManager,
            state = updateState,
            onDismiss = { updateManager.dismissDialog() }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp
            ) {
                tabs.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = selected == index,
                        onClick = { selected = index },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding())
        ) {
            when (selected) {
                0 -> BookshelfRoute(onOpenBook = onOpenBook)
                1 -> DiscoverRoute(
                    viewModel = discoverViewModel,
                    onOpenBook = onOpenBook
                )

                2 -> StatsRoute(onOpenBookmark = onOpenBookmark)
                else -> ProfileRoute(onOpenAiChat = onOpenAiChat)
            }
        }
    }
}
