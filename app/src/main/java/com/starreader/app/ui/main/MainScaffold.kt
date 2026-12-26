package com.starreader.app.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.starreader.app.ui.starlight.*
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.*
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.isActive
import com.starreader.app.ui.theme.StarTokens
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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

    var dailyArtOpen by rememberSaveable { mutableStateOf(false) }
    var starBeatOpen by rememberSaveable { mutableStateOf(false) }
    val launchHome=LocalContext.current.getSharedPreferences("star_companion",0).getBoolean("entry",false)
    var studio by rememberSaveable { mutableStateOf<Place?>(if(launchHome) Place.HOME else null) }
    var lobby by rememberSaveable { mutableStateOf(false) }
    val skin=com.starreader.app.ui.theme.LocalSkin.current
    var previous by rememberSaveable { mutableStateOf<Place?>(null) }
    var expandMusic by rememberSaveable { mutableStateOf(false) }
    var artDraft by rememberSaveable { mutableStateOf<com.starreader.app.data.circle.CircleDraft?>(null) }
    LaunchedEffect(circleDraft) {
        if (circleDraft != null) {
            dailyArtOpen = false
            starBeatOpen = false
            studio = null
            previous = null
            selected = 2
        }
    }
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
    val push by circle.connected.collectAsStateWithLifecycle()
    val tick by circle.liveTick.collectAsStateWithLifecycle()
    LaunchedEffect(me.authToken,server,lifecycle) {
        val cfg = server ?: return@LaunchedEffect
        if(me.isJoined && cfg.isConfigured) lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            circle.realtime(cfg,me)
        }
    }
    LaunchedEffect(me.authToken,server,lifecycle,selected == 2,push,tick) {
        val cfg = server ?: return@LaunchedEffect
        if (!me.isJoined) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            if(tick>0L) delay(300L)
            while (isActive) {
                app.container.circleApi.threads(cfg,me).onSuccess { rows ->
                    messages = rows.filter { it.unread > 0 }.map { it.peer }.toSet()
                }
                app.container.circleApi.inbox(cfg,me,true).onSuccess { rows ->
                    notices = rows.map { it.actorId }.toSet()
                }
                delay(if(push) 180000L else 45000L)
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
            text = { Text("请重新登录以查看圈友、动态和私信。你可以先继续阅读，稍后再到书圈登录。",
                Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { selected = 2; dismissed = true }) { Text("去登录") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { dismissed = true }) { Text("稍后") }
            }
        )
    }
    val unread = me.isJoined && ((notices + messages) - local.blocked - local.muted).isNotEmpty()
    CompositionLocalProvider(LocalOpenBook provides onOpenBook, LocalStudioAction provides { action ->
        when(action) {
            "beat" -> starBeatOpen=true
            "art" -> dailyArtOpen=true
            "watch" -> lobby=true
            "stats","shelf" -> { studio=null;previous=null;selected=if(action=="stats")3 else 0 }
        }
    }, LocalVisit provides { page ->
        if (page != studio) { expandMusic=false; previous=studio; studio=page }
    }, LocalChat provides {
        studio=null
        previous=null
        onOpenAiChat()
    }) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Column {
            if (studio == null) MiniPlayer { previous=null;expandMusic=true;studio=Place.MUSIC }
            StarNavigationBar(selected, { selected = it }, unread, skin?.style?.nav, StarTokens.PrimaryDeep) {
                index, icon, text -> StudioTabIcon(index, icon, text)
            }
            }
        }
    ) { innerPadding ->
        val bottom = PaddingValues(bottom = innerPadding.calculateBottomPadding())
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom)
                .consumeWindowInsets(bottom)
                .imePadding()
        ) {
            val tabStates = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
            tabStates.SaveableStateProvider(selected) {
                when (selected) {
                0 -> BookshelfRoute(onOpenBook = onOpenBook, onOpenDailyArt = { dailyArtOpen = true })
                1, 2 -> CompositionLocalProvider(com.starreader.app.ui.circle.LocalFindWork provides { kind,name ->
                    query=name.trim()
                    target=when(kind) { "anime" -> 4; "comic" -> 3; else -> 0 }
                    selected=1
                }) {
                    DiscoverRoute(
                    circleOnly = selected == 2, target = target, query = query,
                    consumed = { target = -1; query = "" },
                    navigate = { kind, title -> query = title.trim(); target = kind; selected = 1 },
                    circleDraft = circleDraft ?: artDraft,
                    clearDraft = { if (circleDraft != null) clearDraft() else artDraft = null },
                    onOpenDailyArt = { dailyArtOpen = true },
                    onStarBeat = { starBeatOpen = true },
                    viewModel = discoverViewModel,
                    onOpenBook = onOpenBook
                    )
                }

                3 -> StatsRoute(onOpenBookmark = onOpenBookmark)
                else -> com.starreader.app.ui.theme.StudioTheme(skin?.takeIf {it.style.profile}) { ProfileRoute(onOpenAiChat = onOpenAiChat, onCircle = { selected = 2 },
                    onStarBeat = { starBeatOpen = true }) }
                }
            }
        }
    }
    val back: () -> Unit = { studio=previous;previous=null }
    when(studio) {
        Place.MUSIC -> com.starreader.app.ui.theme.StudioTheme(skin?.takeIf {it.style.music}) { MusicPage(back, expandMusic) }
        Place.FRIEND -> CompanionPage(back)
        Place.HOME -> HomePage(back)
        Place.THEME -> WorkshopPage(back)
        null -> Unit
    }
    }
    if(lobby) com.starreader.app.ui.anime.RoomLobby {lobby=false}
    if (starBeatOpen) {
        LaunchedEffect(Unit) {
            if (com.starreader.app.data.music.Music.state.value.play)
                com.starreader.app.data.music.Music.send(app,"pause")
        }
        com.starreader.app.ui.starbeat.StarBeatRoot(server, me, onClose = { starBeatOpen = false },
            onDraft = if (circleDraft != null || artDraft != null) null else { draft ->
                artDraft = draft
                starBeatOpen = false
                selected = 2
            })
    } else if (dailyArtOpen) {
        com.starreader.app.ui.discover.DailyArtworkScreen(
            onClose = { dailyArtOpen = false },
            onDraft = if (circleDraft != null || artDraft != null) null else { draft ->
                artDraft = draft
                dailyArtOpen = false
                selected = 2
            }
        )
    }
}
