package com.starreader.app.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forum
import androidx.compose.runtime.*
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.isActive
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
    TabItem("书圈", Icons.Filled.Forum),
    TabItem("阅历", Icons.Filled.BarChart),
    TabItem("我的", Icons.Filled.Person)
)

/**
 * 应用主骨架：五个 Tab + 底部导航。
 * 阅读页不在这里，跳出去做全屏沉浸式（由外层 NavHost 处理）。
 */
@Composable
fun MainScaffold(
    circleDraft: com.starreader.app.data.circle.CircleDraft? = null,
    clearDraft: () -> Unit = {},
    onOpenBook: (Long) -> Unit,
    onOpenBookmark: (bookId: Long, chapterIndex: Int, charOffset: Int) -> Unit = { id, _, _ -> onOpenBook(id) },
    onOpenAiChat: () -> Unit = {}
) {
    var target by rememberSaveable { mutableIntStateOf(-1) }
    var query by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableIntStateOf(0) }

    LaunchedEffect(circleDraft) { if (circleDraft != null) selected=2 }
    val app = LocalContext.current.applicationContext as StarReaderApp

    val discoverViewModel: com.starreader.app.ui.discover.DiscoverViewModel = androidx.lifecycle.viewmodel.compose.viewModel(
        factory = androidx.lifecycle.viewmodel.viewModelFactory {
            initializer {
                com.starreader.app.ui.discover.DiscoverViewModel(app)
            }
        }
    )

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

    val circle: com.starreader.app.ui.circle.CircleViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val me by circle.identity.collectAsStateWithLifecycle()
    val server by circle.config.collectAsStateWithLifecycle()
    val local = com.starreader.app.ui.circle.personal(circle)
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var messages by remember(me.userId,server) { mutableStateOf(emptySet<String>()) }
    var notices by remember(me.userId,server) { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(me.authToken,server,lifecycle,selected == 2) {
        val cfg = server ?: return@LaunchedEffect
        if (!me.isJoined) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            while (isActive) {
                app.container.circleApi.threads(cfg,me).onSuccess { rows ->
                    messages = rows.filter { it.unread > 0 }.map { it.peer }.toSet()
                }
                app.container.circleApi.inbox(cfg,me,true).onSuccess { rows ->
                    notices = rows.map { it.actorId }.toSet()
                }
                delay(45000L)
            }
        }
    }
    val expired by circle.loginExpired.collectAsStateWithLifecycle(false)
    var dismissed by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(me.isJoined) { if (me.isJoined) dismissed = false }
    if (expired && !me.isJoined && !dismissed) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { dismissed = true },
            title = { Text("书圈登录已过期") },
            text = { Text("请重新登录以查看圈友、动态和私信。你可以先继续阅读，稍后再到书圈登录。") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { selected = 2; dismissed = true }) { Text("去登录") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { dismissed = true }) { Text("稍后") }
            }
        )
    }
    val unread = me.isJoined && ((notices + messages) - local.blocked - local.muted).isNotEmpty()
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
                        icon = {
                            androidx.compose.material3.BadgedBox(badge = {
                                if (index == 2 && unread) androidx.compose.material3.Badge()
                            }) { Icon(tab.icon, contentDescription = if (index == 2 && unread) "书圈，有未读消息" else tab.label) }
                        },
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
            val tabStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            tabStates.SaveableStateProvider(selected) {
                when (selected) {
                0 -> BookshelfRoute(onOpenBook = onOpenBook)
                1, 2 -> DiscoverRoute(
                    circleOnly = selected == 2, target = target, query = query,
                    consumed = { target = -1; query = "" },
                    navigate = { kind, title -> query = title.trim(); target = kind; selected = 1 },
                    circleDraft=circleDraft,clearDraft=clearDraft,
                    viewModel = discoverViewModel,
                    onOpenBook = onOpenBook
                )

                3 -> StatsRoute(onOpenBookmark = onOpenBookmark)
                else -> ProfileRoute(onOpenAiChat = onOpenAiChat, onCircle = { selected = 2 })
                }
            }
        }
    }
}
