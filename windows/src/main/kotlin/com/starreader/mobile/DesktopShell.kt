package com.starreader.mobile

import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import com.starreader.app.ui.components.starHover
import com.starreader.app.ui.components.StarTitle
import com.starreader.app.ui.main.tabInk
import com.starreader.app.ui.main.starTabVisual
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

import java.awt.Desktop
import java.nio.file.Files

internal val darkDesktop @Composable get() = LocalStarDarkTheme.current
internal val accent @Composable get() = StarTokens.PrimaryDeep
internal val deskBackground @Composable get() = StarTokens.PageBg
internal val deskSurface @Composable get() = StarTokens.CardBg
internal val ink @Composable get() = StarTokens.TextPrimary
internal val muted @Composable get() = StarTokens.TextSecondary
internal val line @Composable get() = StarTokens.DividerColor
internal val hand = PointerIcon.Hand

@Composable
internal fun DeskIcon(icon: ImageVector, hint: String, active: Boolean = false, enabled: Boolean = true,
                      size: Int = 38, action: () -> Unit) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(if (active) accent.copy(.125f) else Color.Transparent)
        .starHover(enabled).clickable(enabled=enabled,onClickLabel=hint,onClick=action),
        contentAlignment=Alignment.Center) {
        Icon(icon,hint,Modifier.size(20.dp),tint=when { !enabled -> muted.copy(.35f); active -> accent; else -> muted })
    }
}

@Composable
internal fun PrimaryAction(label: String, icon: ImageVector, enabled: Boolean = true, click: () -> Unit) {
    Button(click,enabled=enabled,shape=CircleShape,modifier=Modifier.heightIn(min = 40.dp).pointerHoverIcon(hand),
        colors=ButtonDefaults.buttonColors(containerColor=accent,contentColor=colors.onPrimary),
        contentPadding=PaddingValues(horizontal=15.dp)) {
        Icon(icon,null,Modifier.size(18.dp)); Spacer(Modifier.width(7.dp))
        Text(label,fontSize=14.sp,maxLines=1,fontWeight=FontWeight.Medium)
    }
}

@Composable
internal fun Logo(p: DesktopPlatform, size: Int = 40) {
    val bitmap = remember(p) {
        org.jetbrains.skia.Image.makeFromEncoded(Files.readAllBytes(p.media.resolve("ic_launcher_round.png"))).toComposeImageBitmap()
    }
    Image(bitmap,"星阅",Modifier.size(size.dp).clip(CircleShape),contentScale=ContentScale.Crop)
}

private data class EntryPoint(val panel: Panel, val name: String, val icon: ImageVector)

private val sections = listOf(
    "阅读" to listOf(EntryPoint(Panel.SHELF,"书架",Icons.AutoMirrored.Rounded.MenuBook),
        EntryPoint(Panel.DISCOVER,"发现",Icons.Rounded.Explore),EntryPoint(Panel.CIRCLE,"书圈",Icons.Rounded.Forum),
        EntryPoint(Panel.STATS,"阅历",Icons.Rounded.BarChart)),
    "收藏与记录" to listOf(EntryPoint(Panel.NOTES,"笔记",Icons.Rounded.Bookmarks),
        EntryPoint(Panel.HISTORY,"最近读过",Icons.Rounded.History),EntryPoint(Panel.DOWNLOADS,"下载管理",Icons.Rounded.DownloadForOffline)),
    "星光空间" to listOf(EntryPoint(Panel.MUSIC,"星光音乐",Icons.Rounded.Headphones),
        EntryPoint(Panel.HOME,"星光小屋",Icons.Rounded.Cottage),EntryPoint(Panel.CHAT,"AI 伴读",Icons.Rounded.AutoAwesome))
)

@Composable
private fun Sidebar(p: DesktopPlatform, compact: Boolean) {
    val a = p.state
    @Composable fun link(e: EntryPoint) {
        val selected = e.panel == a.page || when (e.panel) {
            Panel.STATS -> a.page in setOf(Panel.FINISHED,Panel.FOOTPRINTS,Panel.REPORT)
            Panel.PROFILE -> a.page in setOf(Panel.RULES,Panel.BACKUP,Panel.ABOUT,Panel.AI,Panel.SETTINGS,Panel.SPEECH)
            else -> false
        }
        val visual = if (e.panel.ordinal < 5) starTabVisual(e.panel.ordinal, selected) else null
        val color = visual?.ink ?: if (selected) accent else muted
        val pill = visual?.pillColor ?: lerp(accent,colors.secondary,.14f).copy(.14f)
        val foreground = if (selected) tabInk(color, pill.compositeOver(deskSurface), 4.5f) else color
        Row(Modifier.fillMaxWidth().padding(vertical=1.dp).heightIn(min=42.dp).clip(CircleShape)
            .background(if (selected) pill else Color.Transparent)
            .border(.7.dp, if (selected) accent.copy(.22f) else Color.Transparent, CircleShape)
            .starHover().selectable(selected, role=Role.Tab) { p.navigate(e.panel) }
            .padding(horizontal=if (compact) 0.dp else 15.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=if (compact) Arrangement.Center else Arrangement.Start) {
            Icon(visual?.icon ?: e.icon, if (compact) e.name else null, Modifier.size(22.dp),
                tint=if (visual == null) foreground else Color.Unspecified)
            if (!compact) {
                Spacer(Modifier.width(13.dp))
                Text(e.name,color=foreground,fontSize=14.sp,fontWeight=if (selected) FontWeight.Bold else FontWeight.Medium,maxLines=1)
                if (e.panel == Panel.MUSIC && a.audio.active != null) {
                    Spacer(Modifier.weight(1f)); Icon(Icons.Rounded.Equalizer,"正在播放",Modifier.size(16.dp),tint=accent)
                }
            }
        }
    }
    Column(Modifier.fillMaxHeight().width(if (compact) 66.dp else 196.dp).background(deskSurface)
        .padding(horizontal=if (compact) 9.dp else 14.dp)) {
        Row(Modifier.fillMaxWidth().height(82.dp).padding(horizontal=if (compact) 3.dp else 12.dp)
            .pointerHoverIcon(hand).clickable { p.navigate(Panel.SHELF) },verticalAlignment=Alignment.CenterVertically) {
            Logo(p,41)
            if (!compact) {
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("星阅",fontWeight=FontWeight.Bold,fontSize=22.sp,letterSpacing=2.sp,lineHeight=26.sp,color=ink)
                    Text("STAR READER",fontWeight=FontWeight.SemiBold,fontSize=9.sp,lineHeight=14.sp,letterSpacing=1.5.sp,color=muted)
                }
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            sections.forEachIndexed { i,(label,links) ->
                if (!compact) Text(label,Modifier.padding(start=15.dp,top=if (i>0) 19.dp else 4.dp,bottom=6.dp),
                    fontSize=11.sp,fontWeight=FontWeight.Medium,color=muted)
                else if (i > 0) HorizontalDivider(Modifier.padding(vertical=8.dp,horizontal=8.dp),color=line)
                links.forEach { link(it) }
            }
        }
        HorizontalDivider(Modifier.padding(vertical=10.dp),color=line)
        link(EntryPoint(Panel.CLOUD,"云同步",Icons.Rounded.CloudSync))
        link(EntryPoint(Panel.PROFILE,"我的与设置",Icons.Rounded.Settings))
        Spacer(Modifier.height(12.dp))
    }
    VerticalDivider(color=line)
}

@Composable
internal fun DesktopRoot(p: DesktopPlatform, toggleFull: () -> Unit = {}, full: Boolean = false, exit: (Boolean) -> Unit = {}) {
    val a = p.state
    val holder = rememberSaveableStateHolder()
    StarShell(a) {
        Box(Modifier.fillMaxSize().background(deskBackground)) {
            val current = a.reader
            val pdf = p.pdf
            when {
                a.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center).size(36.dp),color=accent,strokeWidth=3.dp)
                a.fatal.isNotEmpty() -> Column(Modifier.align(Alignment.Center).widthIn(max=460.dp).padding(24.dp),
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.ErrorOutline,null,tint=colors.error,modifier=Modifier.size(42.dp))
                    Text("书架未能打开",style=type.titleLarge); Text(a.fatal,color=muted)
                    OutlinedButton({ Desktop.getDesktop().open(p.home.toFile()) }) { Text("查看本地数据") }
                }
                pdf != null -> key(pdf.id) { PdfReader(p,pdf,toggleFull,full) }
                current != null -> key(current.id) { DesktopReader(p,current,toggleFull,full) }
                else -> BoxWithConstraints(Modifier.fillMaxSize()) {
                    StarBackdrop(Modifier.matchParentSize())
                    val compact = maxWidth < 1000.dp
                    Row(Modifier.fillMaxSize()) {
                        Sidebar(p,compact)
                        Column(Modifier.weight(1f).fillMaxHeight()) {
                            Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.TopCenter) {
                                if (a.page == Panel.SHELF) PocketWallpaper(a)
                                holder.SaveableStateProvider(a.page.name) {
                                    when (a.page) {
                                        Panel.SHELF -> DesktopShelf(p)
                                        Panel.ABOUT,Panel.PROFILE -> DesktopSettings(p)
                                        Panel.HOME,Panel.FRIEND -> StarRoomTheme { Studio(a) }
                                        else -> DeskPanel(p)
                                    }
                                }
                            }
                            if (a.page != Panel.MUSIC && a.page != Panel.BEAT && a.audio.active != null) MainMusic(a)
                        }
                    }
                }
            }
            if (a.busy.isNotEmpty()) Surface(Modifier.align(Alignment.TopCenter).padding(12.dp),
                shape=RoundedCornerShape(16.dp),color=deskSurface,shadowElevation=4.dp) {
                Row(Modifier.padding(horizontal=16.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp),color=accent,strokeWidth=2.dp)
                    Text(a.busy,Modifier.padding(start=10.dp),fontSize=13.sp)
                    if (a.documentJob?.isActive == true) TextButton({a.documentJob?.cancel()}) { Text("取消") }
                }
            }
            SnackbarHost(a.snack,Modifier.align(Alignment.BottomCenter).widthIn(max=500.dp).padding(bottom=20.dp))
            DesktopDialogs(p,exit)
        }
    }
}

@Composable
private fun DeskPanel(p: DesktopPlatform) {
    val a = p.state
    val width = when (a.page) {
        Panel.SETTINGS,Panel.SPEECH,Panel.AI,Panel.BACKUP,Panel.CLOUD,Panel.RULES -> 760.dp
        Panel.CIRCLE,Panel.HISTORY,Panel.NOTES,Panel.CHAT -> 880.dp
        else -> 1060.dp
    }
    Column(Modifier.widthIn(max=width).fillMaxSize().padding(horizontal=12.dp,vertical=8.dp)) {
        when (a.page) {
            Panel.DISCOVER -> Discover(a)
            Panel.CIRCLE -> Social(a)
            Panel.STATS -> Statistics(a)
            Panel.FINISHED -> FinishedShelf(a)
            Panel.FOOTPRINTS -> Footprints(a)
            Panel.REPORT -> ReadingReport(a)
            else -> Profile(a)
        }
    }
}

@Composable
internal fun SectionTitle(title: String, detail: String = "", extra: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        StarTitle(title, compact = true)
        if (detail.isNotBlank()) Text(detail,Modifier.padding(start=10.dp),color=muted,fontSize=13.sp)
        Spacer(Modifier.weight(1f))
        extra()
    }
}

@Composable
private fun DesktopSettings(p: DesktopPlatform) {
    val a = p.state
    val palette = a.prefs.appearance
    val state = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.align(Alignment.TopCenter).widthIn(max=1010.dp).fillMaxSize().verticalScroll(state)
            .padding(horizontal=32.dp,vertical=24.dp),verticalArrangement=Arrangement.spacedBy(17.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Logo(p,50)
                Column(Modifier.weight(1f).padding(start=14.dp)) {
                    Text("星阅",fontWeight=FontWeight.Bold,fontSize=24.sp)
                    Text("Windows 版    ${p.bridge.version}   ·   x64",color=muted,fontSize=13.sp)
                }
                OutlinedButton({ p.help = true }) { Text("快捷键    F1") }
            }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(deskSurface).padding(horizontal=18.dp,vertical=10.dp),
                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Text("外观",Modifier.weight(1f),fontSize=16.sp,fontWeight=FontWeight.Bold)
                listOf("跟随系统","浅色","深色").forEachIndexed { index, title ->
                    FilterChip(palette == index,{ a.settings { it.copy(appearance=index) } },{ Text(title) })
                }
            }
            @Composable fun group(title: String, body: @Composable ColumnScope.() -> Unit) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(deskSurface).padding(vertical=10.dp)) {
                    Text(title,Modifier.padding(horizontal=18.dp,vertical=8.dp),fontWeight=FontWeight.Bold,fontSize=16.sp,color=accent)
                    body()
                }
            }
            Row(horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                    group("阅读与听书") {
                        ItemRow(Icons.AutoMirrored.Rounded.MenuBook,"阅读偏好","显示与连续播放"){a.panel(Panel.SETTINGS)}
                        ItemRow(Icons.Rounded.RecordVoiceOver,"听书引擎","Windows 语音、语速与角色"){a.panel(Panel.SPEECH)}
                        ItemRow(Icons.Rounded.FormatListNumbered,"自定义分章","章节标题识别规则"){a.openRules()}
                        ItemRow(Icons.Rounded.AutoFixHigh,"正文净化","替换文字，保留原书"){a.openRules(true)}
                        ItemRow(Icons.Rounded.AutoAwesome,"AI 模型与工具","接口地址与密钥"){a.panel(Panel.AI)}
                    }
                    group("书架与数据") {
                        ItemRow(Icons.Rounded.CloudSync,"星光云同步","合并进度、笔记和阅读记录"){a.panel(Panel.CLOUD)}
                        ItemRow(Icons.Rounded.SettingsBackupRestore,"备份与恢复","导入导出星阅 JSON"){a.panel(Panel.BACKUP)}
                        ItemRow(Icons.Rounded.FolderOpen,"打开数据目录","本机书架与应用副本"){a.launch { Desktop.getDesktop().open(p.home.toFile()) }}
                        ItemRow(Icons.Rounded.Cached,"清理图片内存缓存","${a.artBytes / 1024} KB"){a.clearImages()}
                    }
                }
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                    group("星光空间") {
                        ItemRow(Icons.Rounded.FavoriteBorder,"看板娘","白龙同桌与星光猫娘"){a.panel(Panel.FRIEND)}
                        ItemRow(Icons.Rounded.Palette,"主题工坊","配色、字体与壁纸"){a.panel(Panel.WORKSHOP)}
                        ItemRow(Icons.Rounded.Photo,"每日一图","浏览与收藏插画"){a.panel(Panel.ART)}
                        ItemRow(Icons.Rounded.SportsEsports,"星光音律","四轨练习 · D F J K"){a.panel(Panel.BEAT)}
                        ItemRow(Icons.Rounded.Headphones,"星光音乐","本地曲库与环境音"){a.panel(Panel.MUSIC)}
                    }
                    group("联网与隐私") {
                        Setting(Icons.Rounded.Language,"允许联网",p.networkAllowed,
                            if (p.networkAllowed) "关闭后拦截新请求，不中断已开始的播放" else "本地阅读、查找和朗读可离线使用",
                            p::setNetworkAllowed)
                        ItemRow(Icons.Rounded.PrivacyTip,"隐私说明","查看联网功能与数据去向") {
                            a.launch { Desktop.getDesktop().open(p.media.resolve("隐私说明.txt").toFile()) }
                        }
                    }
                    group("关于星阅") {
                        ItemRow(Icons.Rounded.Code,"项目主页",p.bridge.repository){ a.native("open",json("url" to "https://github.com/${p.bridge.repository}")) }
                        ItemRow(Icons.Rounded.School,"桌面版使用说明","格式、快捷键与手机迁移"){ a.launch { Desktop.getDesktop().open(p.media.resolve("使用说明.txt").toFile()) } }
                        ItemRow(Icons.Rounded.Description,"开源许可","软件及第三方组件"){ a.launch { Desktop.getDesktop().open(p.media.resolve("licenses").toFile()) } }
                        ItemRow(Icons.Rounded.Forum,"我的书圈","登录、名片与想读清单"){a.panel(Panel.CIRCLE)}
                    }
                }
            }
        }
        VerticalScrollbar(rememberScrollbarAdapter(state),Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}
