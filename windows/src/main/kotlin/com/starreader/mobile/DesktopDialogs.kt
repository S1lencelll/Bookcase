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

import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.nio.file.Path

@Composable
internal fun DeskDialog(title: String, close: () -> Unit, width: Int = 540,
                        actions: @Composable RowScope.() -> Unit = {}, content: @Composable ColumnScope.() -> Unit) {
    Dialog(close,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.widthIn(max=width.dp).fillMaxWidth().heightIn(max=560.dp),color=deskSurface,
            shape=RoundedCornerShape(22.dp)) {
            Column(Modifier.padding(22.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(title,Modifier.weight(1f),fontSize=21.sp,fontWeight=FontWeight.SemiBold)
                    DeskIcon(Icons.Rounded.Close,"关闭",action=close)
                }
                Column(Modifier.weight(1f,fill=false).fillMaxWidth(),content=content)
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(12.dp,Alignment.End),content=actions)
            }
        }
    }
}

@Composable
internal fun BoxScope.DesktopDialogs(p: DesktopPlatform, exit: (Boolean) -> Unit) {
    if (p.networkSite.isNotEmpty()) DeskDialog("允许星阅联网？", { p.setNetworkAllowed(false) }, actions = {
        TextButton({ p.setNetworkAllowed(false) }) { Text("仅本地使用") }
        PrimaryAction("允许联网", Icons.Rounded.Language) { p.setNetworkAllowed(true) }
    }) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("即将访问 ${p.networkSite}", color = accent, fontWeight = FontWeight.SemiBold)
            Text("开启后，书源、封面和在线媒体会向相应服务发送请求。登录书圈、使用云同步或 AI 时，所选服务会收到完成操作所需的数据。")
            Text("仅在本机读书无需联网。可随时在「我的与设置」中更改。", color = muted)
            TextButton({ p.state.launch {
                java.awt.Desktop.getDesktop().open(p.media.resolve("隐私说明.txt").toFile())
            } }) { Text("查看隐私说明") }
        }
    }
    if (p.help) DeskDialog("键盘快捷键",{ p.help=false },actions={
        PrimaryAction("知道了",Icons.Rounded.Check){ p.help = false }
    }) {
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            listOf("选择文件" to "Ctrl + O","扫描文件夹" to "Ctrl + Shift + O","搜索书架" to "Ctrl + K",
                "书内搜索" to "Ctrl + F","添加书签 / 写笔记" to "Ctrl + B",
                "上下翻页" to "Page Up / Page Down","下一页" to "空格",
                "上一章 / 下一章" to "← / →","调整字号或 PDF 缩放" to "Ctrl + − / +",
                "专注阅读" to "F8","全屏或还原" to "F11","关闭当前书籍" to "Ctrl + W",
                "退出当前层" to "Esc","星光音律轨道" to "D  F  J  K").forEach { (name,keys) ->
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text(name,Modifier.weight(1f),fontSize=14.sp)
                    Text(keys,Modifier.clip(RoundedCornerShape(6.dp)).background(accent.copy(.09f)).padding(horizontal=9.dp,vertical=3.dp),
                        color=accent,fontSize=13.sp,fontWeight=FontWeight.Medium)
                }
            }
        }
    }
    p.scan?.let { scan ->
        val chosen = remember(scan) { mutableStateMapOf<Path,Boolean>().also { map -> scan.files.forEach { map[it] = true } } }
        var query by remember { mutableStateOf("") }
        val shown = remember(scan,query) { scan.files.filter { it.fileName.toString().contains(query.trim(),true) } }
        DeskDialog("选择要导入的文件",{ p.scan=null },width=690,actions={
            Text("已选 ${chosen.size} 项",color=muted,fontSize=14.sp)
            Spacer(Modifier.weight(1f))
            TextButton({p.scan=null}) { Text("取消") }
            PrimaryAction("导入所选",Icons.Rounded.Add,chosen.isNotEmpty()) {
                val files = scan.files.filter { chosen.containsKey(it) }
                p.scan = null
                p.importPaths(files,confirmed=true)
            }
        }) {
            OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),singleLine=true,
                shape=RoundedCornerShape(12.dp),placeholder={Text("搜索文件名")},leadingIcon={Icon(Icons.Rounded.Search,null)})
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                Text("找到 ${scan.files.size} 项",color=muted)
                Spacer(Modifier.weight(1f))
                TextButton({ shown.forEach { chosen[it] = true } }) { Text("全选当前") }
                TextButton({ shown.forEach { chosen.remove(it) } }) { Text("取消选择") }
            }
            if (scan.limited || scan.unreadable > 0) Text(listOfNotNull(
                if (scan.limited) "扫描已达上限，请分目录导入" else null,
                if (scan.unreadable > 0) "有 ${scan.unreadable} 个路径不可读" else null).joinToString(" · "),fontSize=13.sp,color=colors.error)
            val list = rememberLazyListState()
            Box(Modifier.fillMaxWidth().weight(1f)) {
                LazyColumn(Modifier.fillMaxSize().padding(end=12.dp),state=list) {
                    items(shown,key={it.toString()}) { file ->
                        val selected = file in chosen
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable {
                            if (selected) chosen.remove(file) else chosen[file]=true
                        }.padding(vertical=5.dp),verticalAlignment=Alignment.CenterVertically) {
                            Checkbox(selected,null,Modifier.padding(10.dp))
                            Column {
                                Text(file.fileName.toString(),maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=14.sp)
                                Text(file.parent?.toString().orEmpty(),maxLines=1,overflow=TextOverflow.Ellipsis,color=muted,fontSize=12.sp)
                            }
                        }
                    }
                }
                VerticalScrollbar(rememberScrollbarAdapter(list),Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
    p.report?.let { report ->
        DeskDialog("导入结果",{p.report=null},actions={PrimaryAction("完成",Icons.Rounded.Check){p.report=null}}) {
            Text(report.message,fontWeight=FontWeight.Bold)
            Column(Modifier.verticalScroll(rememberScrollState()).padding(top=12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                report.issues.forEach { Text(it,fontSize=14.sp,color=muted) }
            }
        }
    }
    p.progress?.let { progress ->
        Surface(Modifier.align(Alignment.BottomCenter).widthIn(max=480.dp).padding(20.dp),
            color=deskSurface,shape=RoundedCornerShape(18.dp),shadowElevation=7.dp) {
            Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(26.dp),color=accent,strokeWidth=3.dp)
                Column(Modifier.weight(1f).padding(horizontal=14.dp)) {
                    Text("正在导入   ${progress.done + 1} / ${progress.total}",fontSize=14.sp,fontWeight=FontWeight.Bold)
                    Text(progress.current,color=muted,maxLines=1,overflow=TextOverflow.Ellipsis,fontSize=12.sp)
                }
                TextButton({p.imports?.cancel()}) { Text("停止") }
            }
        }
    }
    if (p.dropping) Box(Modifier.fillMaxSize().background(Color(0xbb222139)),contentAlignment=Alignment.Center) {
        Column(Modifier.fillMaxSize().padding(32.dp).border(2.dp,Color.White.copy(.68f),RoundedCornerShape(24.dp)),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
            Icon(Icons.Rounded.FileDownload,"导入",Modifier.size(60.dp),tint=Color.White)
            Text("松开鼠标，添加到星阅",color=Color.White,fontWeight=FontWeight.Bold,fontSize=26.sp)
            Text("原文件仍保留在电脑上",color=Color.White.copy(.82f))
        }
    }
    if (p.closing) Box(Modifier.fillMaxSize().background(deskBackground.copy(.75f)).clickable {},contentAlignment=Alignment.Center) {
        Text("正在保存阅读进度…",color=ink)
    }
    if (p.saveError) AlertDialog(onDismissRequest={p.saveError=false},title={Text("书架还没有保存")},
        text={Text("请检查磁盘剩余空间及数据目录的写入权限。直接退出可能丢失最近的改动。")},
        confirmButton={TextButton({p.saveError=false;exit(false)}) { Text("重试保存") }},
        dismissButton={TextButton({p.saveError=false;exit(true)}) { Text("仍然退出",color=colors.error) }})
}
