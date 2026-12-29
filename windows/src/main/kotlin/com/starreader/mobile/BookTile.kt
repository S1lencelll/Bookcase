@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.starreader.mobile

import com.starreader.app.ui.components.starHover
import com.starreader.app.ui.bookshelf.displayBookText
import com.starreader.app.ui.bookshelf.ShelfBookCaption
import com.starreader.app.ui.bookshelf.BookCover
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
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloatAsState

@Composable
internal fun BookTile(p: DesktopPlatform, v: Volume, grid: Boolean) {
    val a=p.state
    var menu by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf(false) }
    var hover by remember { mutableStateOf(false) }
    val translate by animateFloatAsState(if (hover && grid) -3f else 0f)
    val frame = Modifier.fillMaxWidth().pointerHoverIcon(hand)
        .onPointerEvent(PointerEventType.Enter){hover=true}
        .onPointerEvent(PointerEventType.Exit){hover=false}
        .onPointerEvent(PointerEventType.Press) { if (it.buttons.isSecondaryPressed) menu=true }
        .graphicsLayer { translationY = translate.dp.toPx() }
        .then(if (grid) Modifier else Modifier.clip(RoundedCornerShape(StarTokens.CardRadius)).background(deskSurface).starHover())
        .clickable { a.open(v.id) }
    @Composable fun actions() {
        Box {
            DeskIcon(Icons.Rounded.MoreHoriz,"管理《${v.title}》",size=31) { menu=true }
            DropdownMenu(menu,{menu=false}) {
                @Composable fun entry(label:String,icon:ImageVector,run:()->Unit) {
                    DropdownMenuItem({Text(label)},{menu=false;run()},leadingIcon={Icon(icon,null,Modifier.size(19.dp))})
                }
                entry(if (v.playable) "播放" else "打开",Icons.AutoMirrored.Rounded.MenuBook) { a.open(v.id) }
                entry(if (v.isPinned) "取消置顶" else "置顶",Icons.Rounded.PushPin) {
                    a.modify(v.id) { it.copy(pinned=if(it.isPinned) 0L else now()) }
                }
                entry("编辑信息与分组",Icons.Rounded.Edit) { edit=true }
                entry(if (v.done) "取消完成" else "标记完成",Icons.Rounded.CheckCircleOutline) {
                    a.modify(v.id) { it.copy(done=!it.done) }
                }
                if (v.web) entry("检查更新",Icons.Rounded.Refresh) { a.launch("正在检查更新") {
                    val n=a.refreshShelf(listOf(v)); a.tell(if(n>0) "书籍已经更新" else "暂无新章节")
                } }
                if (v.sourceType in setOf(TXT,EPUB)) entry("导出为 TXT",Icons.AutoMirrored.Rounded.TextSnippet) {
                    a.launch { a.exportText(v,withContext(Dispatchers.IO){ a.store.catalog(v.id) }) }
                }
                if (!v.web && v.origin.isBlank()) entry("另存副本",Icons.Rounded.SaveAlt) {
                    a.launch {
                        val owner = p.owner ?: return@launch
                        if (saveAs(owner,a.store.media(v.id).toFile().toPath(),v.fileName)) a.tell("已保存文件副本")
                    }
                }
                HorizontalDivider(color=line)
                entry("从书架移除",Icons.Rounded.DeleteOutline) { remove=true }
            }
        }
    }
    if (grid) Column(frame) {
        val ratio = (LocalSkin.current?.style?.ratio ?: 73).coerceIn(55,100) / 100f
        BookCover(v,Modifier.fillMaxWidth().aspectRatio(ratio))
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                ShelfBookCaption(displayBookText(v.title), if (v.done) 1f else v.progress)
            }
            actions()
        }
    } else Row(frame.padding(horizontal=16.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(14.dp)) {
        BookCover(v,Modifier.size(45.dp,61.dp),compact=true)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                if(v.isPinned) Icon(Icons.Rounded.PushPin,"置顶",Modifier.size(16.dp),tint=accent)
                Text(v.title,fontSize=16.sp,color=ink,fontWeight=FontWeight.SemiBold,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
            Text(listOf(v.author,v.format,v.group).filter {it.isNotBlank()}.joinToString("  ·  "),
                color=muted,maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=13.sp)
        }
        Column(Modifier.width(168.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Text(v.progressLabel,fontSize=13.sp,color=muted,maxLines=1,overflow=TextOverflow.Ellipsis)
            StarProgressBar(if (v.done) 1f else v.progress,Modifier.fillMaxWidth())
        }
        actions()
    }
    if (edit) EditVolume(a,v) { edit=false }
    if (remove) Confirm("移除《${v.title}》？","将移除星阅内的副本、离线章节和相关笔记。电脑上的原文件会保留。",
        "移除",{remove=false},true) {
        remove=false; a.remove(v.id)
        if (p.folder.isNotEmpty() && a.data.books.none { it.group==p.folder }) p.folder=""
    }
}

@Composable
private fun EditVolume(a: LibraryState,v:Volume,close:()->Unit) {
    var name by remember { mutableStateOf(v.title) }
    var author by remember { mutableStateOf(v.author) }
    var group by remember { mutableStateOf(v.group) }
    val groups = a.data.folders.filter {it.isComic == v.isComic}.map {it.name}
    DeskDialog("编辑信息",close,actions={
        TextButton(close) { Text("取消") }
        PrimaryAction("保存",Icons.Rounded.Check,name.isNotBlank()) {
            val folder=group.trim()
            a.edit { lib ->
                val updated = if (!v.playable && folder.isNotBlank() && folder !in groups)
                    lib.regroup(v.isComic,null,folder) else lib
                updated.change(v.id){ it.copy(title=name.trim(),author=author.trim(),group=folder) }
            }
            close()
        }
    }) {
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(13.dp)) {
            OutlinedTextField(name,{name=it.take(150)},Modifier.fillMaxWidth(),singleLine=true,label={Text("标题")})
            OutlinedTextField(author,{author=it.take(80)},Modifier.fillMaxWidth(),singleLine=true,label={Text("作者或艺术家")})
            OutlinedTextField(group,{group=it.filterNot(Char::isISOControl).take(32)},Modifier.fillMaxWidth(),singleLine=true,label={Text("分组 · 留空可移出分组")})
            if (groups.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                groups.forEach { s -> FilterChip(group==s,{group=if(group==s) "" else s},{Text(s)}) }
            }
            Text("来源文件    ${v.fileName}",color=muted,fontSize=13.sp)
        }
    }
}
