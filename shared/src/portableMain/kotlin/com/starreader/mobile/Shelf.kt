@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.starreader.app.ui.components.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.ui.backhandler.BackHandler
import com.starreader.app.ui.bookshelf.*

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun Shelf(a: LibraryState) {
    val control = remember(a) { ShelfController(a) }
    val medium = a.shelfView.medium
    val order = remember(a.data.shelfOrders, medium, a.prefs.sort) { a.data.ordered(medium) }
    val actions = control.actions()
    val state = a.shelfView.copy(isGridView = a.prefs.grid, grouped = a.prefs.group,
        sort = order.sort, undoCount = actions.undoCount, importing = a.importing != null)
    val index = remember(a.data.books, a.data.folders, medium, order, today()) {
        a.data.catalogFor(medium, order, now())
    }
    val view = remember(index, state) { index.page(state) }
    val selected = view.books.filter { it.id in state.selectedIds }
    val showList = remember(a.data.books, a.data.follows) {
        val followed = a.data.follows.mapTo(hashSetOf()) { it.id }
        a.data.books.filter { it.playable && (it.animeProvider == null || it.origin in followed) }
            .sortedByDescending { it.readAt }
    }
    val shows = showList.filter { it.title.contains(state.query.trim(), true) }
    var moving by remember(medium) { mutableStateOf(emptyList<Volume>()) }
    var pairing by remember(medium) { mutableStateOf(emptyList<Volume>()) }
    var web by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Volume?>(null) }
    var deleting by remember { mutableStateOf<Volume?>(null) }
    var episodes by remember { mutableStateOf<Volume?>(null) }
    var review by remember { mutableStateOf<Volume?>(null) }
    var renaming by remember { mutableStateOf<Volume?>(null) }

    LaunchedEffect(index, state.selectedGroup) {
        if (state.selectedGroup.isNotEmpty() && index.folders.none { it.name == state.selectedGroup }) control.closeGroup()
    }
    val events = ShelfEvents<Volume>(
        setMedium = control::switchTo, setQuery = control::query,
        openGroup = { control.enter(it) }, openSmart = { control.enter(smart = it) },
        showActions = { editing = it },
        toggleSort = { control.sort(if (state.sort == ShelfSort.TITLE) ShelfSort.RECENT else ShelfSort.TITLE) },
        checkUpdates = { control.refresh(index) },
        drop = { from, to, action -> control.drop(index, from, to, action) { pairing = it } },
        toggleSelectBook = control::select, toggleSelectAllVisible = { control.selectVisible(view.books) },
        deleteSelected = { selected.forEach { a.remove(it.id) }; control.batch(false) },
        updateFlags = { pin, finish -> control.flags(selected, pin, finish) },
        moveToFolder = control::move, onMoveRequest = { moving = it },
        onImport = { a.native("import") }, onFolder = { a.native("import", json("type" to "folder")) },
        onScan = { a.native("import", json("type" to "scan")) },
        onHistory = { a.panel(Panel.HISTORY) }, onOpenRules = { a.panel(Panel.RULES) },
        onWebImport = { web = true }, onSpeechHint = { a.tell("导入一本书后，在阅读页底部点「听书」") }
    )
    ShelfContent(state, index, actions, events, a.data.books.isEmpty(),
        canRefresh = index.scope(state).any { it.web && !it.done && it.origin.isNotBlank() },
        canNavigateBack = moving.isEmpty() && pairing.isEmpty() && !web && editing == null,
        snackbarHostState = a.snack,
        todayMinutes = ((a.data.diary[today()]?.seconds ?: 0L)/60L).toInt(),
        streakDays = a.data.streak(), dailyGoalMinutes = a.prefs.goal, onOpenBook = { a.open(it) },
        readingTitle = { book -> if (book.sourceType == PDF) book.progressLabel else withContext(Dispatchers.Default) {
            runCatching { a.store.catalog(book.id).getOrNull(book.chapter)?.title }.getOrNull()
        } },
        artwork = { StarAction(Icons.Rounded.AutoAwesome, "每日一图", it) { a.panel(Panel.ART) } },
        companion = { FriendOnShelf(a) },
        backHandler = { enabled, back -> BackHandler(enabled, back) },
        wallpaper = { PocketWallpaper(a) },
        animeCount = showList.size, animeNoMatch = shows.isEmpty(),
        recentAnime = { shows.firstOrNull { it.readAt > 0 }?.let { RecentCard(a, listOf(it)) } },
        animeItems = {
            gridItems(shows, key = { "anime:" + it.id }) { v ->
                val open = { if (v.count > 1) episodes = v else a.open(v.id) }
                if (state.isGridView) BookGridItem(v, false, false, open) { editing = v }
                else BookListRow(v, false, false, open) { editing = v }
            }
        }
    )
    if (a.scanned.isNotEmpty()) {
        fun importFiles(ids: List<String>) {
            a.scanned = emptyList()
            a.native("scanResult", json("ids" to JsonArray(ids.map(::JsonPrimitive))))
        }
        ScanResultSheet(a.scanned, { importFiles(emptyList()) }) { selectedFiles ->
            importFiles(selectedFiles.map { it.uri })
        }
    }
    if (web) Editor("网页链接导入", "", { web = false }) { url ->
        a.launch("正在读取目录") {
            val volume = a.addWeb(Entry("", url.trim()), null)
            control.switchTo(volume.medium)
            web = false
            a.tell("《${volume.title}》已加入书架")
        }
    }
    if (moving.isNotEmpty()) MoveToFolderSheet(moving, index.folders, order.recent,
        onDismiss = { moving = emptyList() }) { name, create ->
        control.move(moving, name, create)
        moving = emptyList()
    }
    if (pairing.isNotEmpty()) Editor("新建分组", "", { pairing = emptyList() }) { name ->
        control.move(pairing, name, true)
        pairing = emptyList()
    }
    episodes?.let { v-> EpisodePicker(a,v){episodes=null} }
    review?.let { v-> Editor("阅读短评",v.review,{review=null}){ t->a.modify(v.id){it.copy(review=t)};review=null} }
    editing?.let { v ->
        Sheet(v.title,{editing=null}) {
            Text("${v.format} · ${v.progressLabel}",style=type.bodyMedium,color=colors.onSurfaceVariant)
            ItemRow(Icons.Rounded.PushPin,if(v.pinned>0)"取消置顶" else "置顶") {
                a.modify(v.id){it.copy(pinned=if(it.pinned>0) 0 else now())};editing=null
            }
            if(v.playable && v.count>1) ItemRow(Icons.Rounded.FormatListNumbered,"选集"){editing=null;episodes=v}
            if(!v.playable)ItemRow(Icons.Rounded.RateReview,"写短评",v.review.take(48).ifBlank{null}){editing=null;review=v}
            if(!v.playable) ItemRow(Icons.Rounded.DriveFileMove,"移至分组",v.group.ifBlank{"未分组"}){editing=null;moving=listOf(v)}
            ItemRow(Icons.Rounded.Edit,"更改名称"){editing=null;renaming=v}
            if (v.playable && v.count>1) {
                var rows by remember {mutableStateOf(emptyList<Chapter>())}
                LaunchedEffect(v.id) { rows=withContext(Dispatchers.Default){a.store.catalog(v.id)} }
                rows.forEachIndexed { n, row -> TextButton({editing=null;a.open(v.id,n)}){ Text(row.title) } }
            }
            if (v.sourceType==WEB) ItemRow(Icons.Rounded.Download,"管理缓存","已缓存 ${v.cached} 章"){editing=null;a.panel(Panel.DOWNLOADS)}
            ItemRow(Icons.Rounded.TaskAlt,if(v.done)"标记为在读" else "标记已完成"){a.modify(v.id){it.copy(done=!it.done)};editing=null}
            ItemRow(Icons.Rounded.DeleteOutline,"从书架移除",tint=StarTokens.TintPink){editing=null;deleting=v}
        }
    }
    renaming?.let { v -> Editor("更改名称",v.title,{renaming=null}) { name -> a.modify(v.id){it.copy(title=name)};renaming=null } }
    deleting?.let { v -> Confirm("移除《${v.title}》？","这会删除星阅内的副本、缓存和笔记。原文件保留。","移除",{deleting=null}){
        a.remove(v.id);deleting=null
    } }
}

@Composable
private fun RecentCard(a: LibraryState,recent:List<Volume>) {
    val cards=remember(recent){recent.map { v->
        ShelfResume(v.id,v.title,v.progress,if(v.playable)v.progressLabel else v.facts.remainingLabel(),v.pinned>0,
            v.chapter,v.offset,v.isComic,v.fresh,v.playable)
    }}
    ResumeShelf(cards,((a.data.diary[today()]?.seconds ?: 0)/60).toInt(),a.data.streak(),a.prefs.goal,
        open={a.open(it)},heading={n->
            val v=recent[n]
            val title by produceState<String?>(null,v.id,v.chapter,v.count){
                if(v.sourceType!=PDF)value=withContext(Dispatchers.Default){runCatching{a.store.catalog(v.id).getOrNull(v.chapter)?.title}.getOrNull()}
            }
            if(v.sourceType==PDF)v.progressLabel else title
        }){n,mod->
        val v=recent[n]
        Cover(a,v.title,v.cover,mod,v)
    }
}
