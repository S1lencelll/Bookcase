package com.starreader.app.ui.discover

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.starreader.app.data.local.LegadoSourceEntity
import com.starreader.app.net.RoutePlan
import com.starreader.app.net.SourceRoutes
import kotlinx.coroutines.*

private class RouteDraft(initial: RoutePlan) {
    var plan by mutableStateOf(initial)
    var input by mutableStateOf("")
    var error by mutableStateOf("")
    val results = mutableStateMapOf<String,String>()
    var testing by mutableStateOf(false)
    fun add(original: String?): Boolean {
        if (input.isBlank()) return true
        val host = SourceRoutes.validate(input)
        error = when {
            host == null -> "请输入 HTTPS 站点根地址，不含路径、账号或参数"
            host == original || host in plan.mirrors -> "已存在这条线路"
            plan.mirrors.size >= 5 -> "每组最多添加 5 条备用线路"
            else -> ""
        }
        if (error.isNotEmpty()) return false
        plan = plan.copy(mirrors = plan.mirrors + requireNotNull(host))
        input = ""
        return true
    }
}

@Composable
internal fun RouteDialog(source: LegadoSourceEntity, close: () -> Unit) {
    val ctx = LocalContext.current
    val key = source.bookSourceUrl
    val drafts = remember(key) { listOf(false,true).map { RouteDraft(SourceRoutes.load(ctx,key,it)) } }
    var tab by remember { mutableIntStateOf(0) }
    val draft = drafts[tab]
    val images = tab == 1
    val jmImages = images && key == com.starreader.app.data.repo.JmComic.SITE
    val original = SourceRoutes.original(key,images)
    val plan = draft.plan
    val scope = rememberCoroutineScope()
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.imePadding().padding(14.dp).widthIn(max=480.dp).fillMaxWidth().heightIn(max=650.dp),
            shape=RoundedCornerShape(26.dp), color=MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("线路管理",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                Text(source.bookSourceName,style=MaterialTheme.typography.bodySmall,maxLines=1)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    listOf("接口线路","图片线路").forEachIndexed { i,title ->
                        FilterChip(selected=tab==i,onClick={tab=i},label={Text(title)})
                    }
                }
                Column(Modifier.weight(1f,fill=false).verticalScroll(androidx.compose.runtime.key(tab) { rememberScrollState() }),
                    verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text(if(images) "阅读图片和离线下载。原图地址随章节变化。" else "搜索、目录与章节列表。登录和提交仍走原站。",
                        fontSize=13.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("故障自动切换",Modifier.weight(1f),fontWeight=FontWeight.SemiBold)
                        Switch(checked=plan.automatic,onCheckedChange={draft.plan=plan.copy(automatic=it)})
                    }
                    val presets=SourceRoutes.defaults(key,images)
                    if(presets.mirrors.isNotEmpty()) {
                        val jm=!images && key==com.starreader.app.data.repo.JmComic.SITE
                        val suggestions=if(jm) com.starreader.app.data.repo.JmComic.published else presets.mirrors
                        val missing=suggestions.filterNot {it in plan.mirrors}
                        if(missing.isNotEmpty() && plan.mirrors.size<5) {
                            TextButton(onClick={
                                draft.plan=plan.copy(mirrors=(plan.mirrors+missing).take(5))
                            }) { Text(if(jm) "补充发布页线路 · 请先测速" else "补充内置备用线路") }
                        }
                    }
                    val last = SourceRoutes.current(key,images)
                    if (last != null) Text("上次成功 · $last",fontSize=12.sp,color=MaterialTheme.colorScheme.primary)
                    val hosts = (listOfNotNull(original)+plan.mirrors).distinct()
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("首选线路",Modifier.weight(1f),fontSize=14.sp)
                        TextButton(enabled=!draft.testing && hosts.isNotEmpty(),onClick={
                            draft.testing=true
                            scope.launch {
                                try {
                                    hosts.map { host -> launch {
                                        draft.results[host]="测速中…"
                                        draft.results[host]=withContext(Dispatchers.IO) { SourceRoutes.measure(host, jmImages) }
                                    } }.joinAll()
                                } finally { draft.testing=false }
                            }
                        }) { Text(if(draft.testing) "测速中…" else "全部测速") }
                    }
                    (listOf("") + plan.mirrors).forEach { entry ->
                        val host = entry.ifEmpty { original.orEmpty() }
                        Surface(shape=RoundedCornerShape(14.dp),color=if(plan.preferred==entry)
                            MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant) {
                            Row(Modifier.fillMaxWidth().clickable { draft.plan=plan.copy(preferred=entry) }.padding(10.dp),
                                verticalAlignment=Alignment.CenterVertically) {
                                RadioButton(selected=plan.preferred==entry,onClick=null)
                                Column(Modifier.weight(1f).padding(start=10.dp)) {
                                    Text(when {
                                        entry.isNotBlank() -> host
                                        images -> "跟随每页原图地址"
                                        else -> "原站 · $host"
                                    },fontSize=13.sp)
                                    draft.results[host]?.let { Text(it,fontSize=12.sp,fontWeight=FontWeight.Bold) }
                                }
                                if(entry.isNotBlank()) TextButton(onClick={
                                    draft.plan=plan.copy(mirrors=plan.mirrors-entry,
                                        preferred=if(plan.preferred==entry) "" else plan.preferred)
                                    draft.results.remove(entry)
                                }) { Text("移除") }
                            }
                        }
                    }
                    OutlinedTextField(draft.input,{draft.input=it;draft.error=""},singleLine=true,
                        label={Text("备用站点 · HTTPS")},placeholder={Text("https://mirror.example.org")},
                        modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(14.dp),
                        trailingIcon={TextButton(onClick={draft.add(original)},enabled=draft.input.isNotBlank()){Text("添加")}})
                    if(draft.error.isNotEmpty()) Text(draft.error,color=MaterialTheme.colorScheme.error,fontSize=12.sp)
                    Text(if (jmImages) "测速使用公开占位图，不发送阅读记录。原图地址可能与备用线路相同，请求会自动去重。仅添加可信的图片站。"
                        else "仅添加可信、路径兼容的站点。备用站可见请求路径和查询词。测速仅检查站点首页响应，不能保证内容可读。",fontSize=12.sp,
                        color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End) {
                    TextButton(onClick=close) { Text("取消") }
                    Button(onClick={
                        val invalid = drafts.indices.firstOrNull { !drafts[it].add(SourceRoutes.original(key,it==1)) }
                        if(invalid!=null) tab=invalid else {
                            drafts.forEachIndexed { i,item -> SourceRoutes.save(ctx,key,i==1,item.plan) }
                            close()
                        }
                    }) { Text("保存两组") }
                }
            }
        }
    }
}
