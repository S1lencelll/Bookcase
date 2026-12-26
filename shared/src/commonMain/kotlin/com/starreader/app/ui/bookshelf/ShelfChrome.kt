@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.bookshelf

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.*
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



import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalDensity

/** Platform integrations supply the artwork shortcut and file picker. The layout is shared. */
@Composable
internal fun ShelfTitleBar(
    count: Int, onHistory: () -> Unit, onImport: () -> Unit,
    isGridView: Boolean, isSearching: Boolean, onSearch: () -> Unit,
    onToggleView: () -> Unit, onMore: () -> Unit,
    artwork: (@Composable (Modifier)->Unit)? = null
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val n = if (artwork != null) 6 else 5
        val fontScale = LocalDensity.current.fontScale
        val narrow = maxWidth < 302.dp || fontScale > 1.16f
        val reserved = if (narrow) 66.dp else if (count > 99) 103.dp else 92.dp
        val cell = ((maxWidth - reserved) / n).coerceIn(38.dp, 48.dp)
        val action = Modifier.width(cell).height(48.dp)
        Row(Modifier.fillMaxWidth().heightIn(min=56.dp), verticalAlignment=Alignment.CenterVertically) {
            if (narrow) Column(Modifier.weight(1f)) {
                Text("书架", fontSize=19.sp, maxLines=1, fontWeight=FontWeight.Bold)
                Text("共 $count", style=MaterialTheme.typography.labelSmall, color=StarTokens.PrimaryDeep, maxLines=1)
            } else Row(Modifier.weight(1f), verticalAlignment=Alignment.CenterVertically) {
                StarTitle("书架", compact=true)
                Text(count.toString(),Modifier.padding(start=6.dp).background(MaterialTheme.colorScheme.surface,CircleShape)
                    .padding(horizontal=6.dp,vertical=1.dp),maxLines=1,style=MaterialTheme.typography.labelMedium,color=StarTokens.PrimaryDeep)
            }
            Row(Modifier.widthIn(max=cell*n).horizontalScroll(rememberScrollState()),
                horizontalArrangement=Arrangement.End,verticalAlignment=Alignment.CenterVertically) {
                artwork?.invoke(action)
                @Composable fun button(icon: ImageVector, label: String, onClick: () -> Unit) {
                    IconButton(onClick, modifier=action) { Icon(icon, label, tint=StarTokens.TextPrimary) }
                }
                button(Icons.Filled.History,"浏览记录",onHistory)
                button(Icons.Filled.Add,"导入书籍",onImport)
                button(if(isSearching) Icons.Filled.Close else Icons.Filled.Search,
                    if(isSearching) "关闭搜索" else "搜索",onSearch)
                button(if(isGridView) Icons.AutoMirrored.Filled.List else Icons.Filled.GridView,
                    if(isGridView) "切换列表" else "切换网格",onToggleView)
                button(Icons.Filled.MoreVert,"更多",onMore)
            }
        }
    }
}

@Composable
internal fun SmartShelves(count: (SmartShelf)->Int, selected: SmartShelf? = null, open: (SmartShelf)->Unit){
    LazyRow(Modifier.fillMaxWidth().padding(top=11.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        items(SmartShelf.entries, key={it.name}) { group ->
            val icon = when (group) {
                SmartShelf.RECENT -> Icons.Rounded.History
                SmartShelf.UPDATED -> Icons.Rounded.AutoAwesome
                SmartShelf.WAITING -> Icons.Rounded.HourglassEmpty
                SmartShelf.OFFLINE -> Icons.Rounded.OfflinePin
                SmartShelf.UNREAD -> Icons.Rounded.BookmarkBorder
                SmartShelf.FINISHED -> Icons.Rounded.DoneAll
            }
            val scheme = MaterialTheme.colorScheme
            val active=selected==group
            Surface(onClick = { open(group) }, shape = RoundedCornerShape(13.dp),
                color = if(active)scheme.primaryContainer else scheme.surface) {
                Row(Modifier.heightIn(min = 42.dp).padding(horizontal = 11.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(icon,null,Modifier.size(16.dp),tint=StarTokens.PrimaryDeep)
                    Text(group.label,style=MaterialTheme.typography.labelLarge)
                    Text(count(group).toString(),color=StarTokens.PrimaryDeep,style=MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

internal data class ShelfResume(
    val id: Long, val title: String, val progress: Float, val remaining: String, val pinned: Boolean,
    val chapter: Int, val page: Int, val comic: Boolean, val fresh: Int, val media: Boolean=false
)

@Composable
internal fun ResumeShelf(
    rows:List<ShelfResume>, today:Int, streak:Int, goal:Int,
    open:(Long)->Unit, heading:@Composable (Int)->String?, cover:@Composable (Int,Modifier)->Unit
){
    if(rows.isEmpty())return
    val pager=rememberPagerState { rows.size }
    val pale=Color.White.copy(alpha=.88f)
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(
        Brush.linearGradient(listOf(Color(0xFF332763), Color(0xFF6345AC), Color(0xFF865ACA))))) {
        Starfield(Modifier.matchParentSize(), starCount = 35, seed = 11)
        HorizontalPager(state=pager,key={rows[it].id},modifier=Modifier.fillMaxWidth()) { index->
            val book=rows[index]
            val fallback="第 ${book.chapter+1} " + if(book.media)"集" else if(book.comic)"话" else "章"
            val position=heading(index)?.takeIf{it.isNotBlank()}?:fallback
            val action = if (book.media) "继续播放" else "继续阅读"
            Column(Modifier.fillMaxWidth().semantics {
                contentDescription = "$action，${book.title}，$position，${(book.progress.coerceIn(0f,1f)*100).toInt()}%"
            }.clickable(onClickLabel=action){ open(book.id) }
                .padding(horizontal=14.dp,vertical=12.dp)){
                Row(verticalAlignment=Alignment.CenterVertically) {
                    cover(index,Modifier.size(57.dp,83.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f).heightIn(min=106.dp),verticalArrangement=Arrangement.SpaceBetween){
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text("✦ 今日 $today / ${goal}分 · 连续 ${streak}天", Modifier.weight(1f),
                                color=Color(0xffffe4ab),fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                            if(rows.size>1)repeat(rows.size){ dot->
                                val selected=pager.currentPage==dot
                                val width by animateDpAsState(if(selected)13.dp else 4.dp,label="继续阅读页码")
                                Box(Modifier.padding(start=4.dp).size(width,4.dp)
                                    .background(Color.White.copy(alpha=if(selected)1f else .4f),CircleShape))
                            }
                        }
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            if(book.pinned)Icon(Icons.Rounded.PushPin,"已置顶",Modifier.size(15.dp),tint=StarGold)
                            Text(book.title, Modifier.weight(1f), color=Color.White,style=MaterialTheme.typography.titleMedium,
                                fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
                            if(book.fresh>0)Text(" 新增 ${book.fresh}" + if(book.comic)" 话" else " 章",color=StarGold,fontSize=11.sp)
                        }
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Text(position,Modifier.weight(1f),color=pale,fontSize=12.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
                            if(book.comic)Text(" · 第 ${book.page+1} 页",color=pale,fontSize=12.sp)
                        }
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Text("${(book.progress.coerceIn(0f,1f)*100).toInt()}% · ${book.remaining}",
                                Modifier.weight(1f),color=pale,style=MaterialTheme.typography.labelSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
                            Text(if(book.media)"继续播放 ›" else "继续阅读 ›",Modifier.background(Color.White.copy(.17f),CircleShape)
                                .padding(horizontal=10.dp,vertical=5.dp),color=Color.White,style=MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                StarProgressBar(book.progress,Modifier.fillMaxWidth(),3.dp,Color.White.copy(.22f),
                    Brush.horizontalGradient(listOf(Color(0xffd8c8ff),Color(0xffffe1a2))))
            }
        }
    }
}

@Composable
internal fun ShelfBookCaption(title:String,progress:Float,position:String,group: (@Composable ()->Unit)?=null) {
    Spacer(Modifier.height(7.dp))
    Text(title,fontSize=12.sp,fontWeight=FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
    group?.invoke()
    Spacer(Modifier.height(5.dp))
    StarProgressBar(progress,Modifier.fillMaxWidth(),3.dp,progressBrush=StarTokens.AccentGradient)
    Spacer(Modifier.height(3.dp))
    Text(position,style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
}
