package com.starreader.app.ui.anime

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.ui.discover.StarPalette as P
import kotlinx.coroutines.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RuleManager(lib:RuleLibrary,close:()->Unit,search:(String,String)->Unit,custom:()->Unit) {
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var bundled by remember {mutableStateOf(emptyList<KazumiRule>())}
    var index by remember {mutableStateOf(emptyList<RuleIndex>())}
    var installed by remember {mutableStateOf(lib.installed)}
    var tab by remember {mutableIntStateOf(if(installed.isEmpty()) 1 else 0)}
    var online by remember {mutableStateOf(false)}
    var busy by remember {mutableStateOf(false)}
    var message by remember {mutableStateOf("")}
    var pending by remember {mutableStateOf(emptyList<KazumiRule>())}
    var remove by remember {mutableStateOf<String?>(null)}
    var input by remember {mutableStateOf("")}
    var keyword by remember {mutableStateOf("海贼王")}
    var rev by remember {mutableIntStateOf(0)}
    fun reload() { installed=lib.installed;rev++ }
    fun work(action:suspend ()->Unit) {
        if(busy) return
        busy=true;message=""
        scope.launch {
            try {action()} catch(e:CancellationException) {throw e}
            catch(_:Exception) {message="暂时无法读取，请检查网络或规则格式。已安装版本不受影响。"}
            finally {busy=false}
        }
    }
    LaunchedEffect(Unit) {
        bundled=withContext(Dispatchers.IO) {
            val raw=ctx.assets.open("kazumi/rules.json").bufferedReader().use {org.json.JSONArray(it.readText())}
            (0 until raw.length()).mapNotNull {i->runCatching {KazumiRule(raw.getJSONObject(i).toString())}.getOrNull()}
        }
        if(!online) index=bundled.map {RuleIndex(it.name,it.version)}
    }
    fun stage(rows:List<RuleIndex>)=work {
        val local=bundled.associateBy {it.name}
        pending=withContext(Dispatchers.IO) {
            rows.mapNotNull { row -> runCatching {
                if(online) lib.fetch(row) else local.getValue(row.name)
            }.getOrNull() }
        }
        if(pending.size!=rows.size) message="有 "+(rows.size-pending.size)+" 条规则下载失败，保留已有版本。"
    }
    val pick=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) work {
            pending=withContext(Dispatchers.IO) {
                val bytes=requireNotNull(ctx.contentResolver.openInputStream(uri)).use {stream->
                    val out=java.io.ByteArrayOutputStream()
                    val buf=ByteArray(8192)
                    while(true) {
                        val n=stream.read(buf)
                        if(n<0) break
                        require(out.size()+n<=256*1024)
                        out.write(buf,0,n)
                    }
                    out.toString("UTF-8")
                }
                parseRules(bytes)
            }
        }
    }
    fun test(names:List<String>)=work {
        coroutineScope {
            var done=0
            names.forEach { name -> launch {
                lib.test(name,keyword.trim().ifBlank {"海贼王"})
                rev++
                message="已检测 "+(++done)+" / "+names.size+" · 可达不代表已播放"
            } }
        }
    }
    val versions=remember(rev,installed) {installed.associateWith {lib.get(it)?.version}}
    ModalBottomSheet(onDismissRequest=close,containerColor=P.PageBg,
        sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.89f).imePadding().padding(horizontal=16.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text("片源管理",Modifier.weight(1f),fontSize=22.sp,fontWeight=FontWeight.Bold,color=P.Title)
                TextButton(onClick=custom) {Text("自定义片库")}
            }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf("已安装","规则仓库","导入").forEachIndexed { i,t ->
                    FilterChip(selected=i==tab,onClick={tab=i},label={Text(t)})
                }
            }
            if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(message.isNotBlank()) Text(message,color=P.PrimaryDeep,fontSize=12.sp,modifier=Modifier.padding(vertical=6.dp))
            key(tab) {
                LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp),contentPadding=PaddingValues(bottom=32.dp)) {
                    if(tab==0) {
                        item {
                            val settings = remember { ctx.animePrefs() }
                            var automatic by remember { mutableStateOf(settings.getBoolean("autoNative", true)) }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("自动进入星阅放映室")
                                    Text("兼容的网页视频优先使用原生播放器", fontSize=12.sp, color=P.Subtitle)
                                }
                                Switch(automatic, {
                                    automatic = it
                                    settings.edit().putBoolean("autoNative", it).apply()
                                })
                            }
                        }
                        if(installed.isEmpty()) item {Text("去规则仓库选择片源，或导入 Kazumi JSON。")}
                        else item {
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                OutlinedTextField(keyword,{keyword=it.take(50)},Modifier.weight(1f),singleLine=true,label={Text("检测关键词")})
                                TextButton(enabled=!busy,onClick={test(installed)}) {Text("全部检测")}
                            }
                            Button(onClick={search("",keyword.trim())},enabled=installed.any {lib.enabled(it)},modifier=Modifier.fillMaxWidth().padding(top=10.dp)) {
                                Text("聚合搜索 · 已启用 "+installed.count {lib.enabled(it)}+" 个片源")
                            }
                        }
                        items(installed,key={it}) {name ->
                            val on=remember(rev,name) {lib.enabled(name)}
                            val status=remember(rev,name) {lib.status(name)}
                            Surface(shape=RoundedCornerShape(18.dp),color=P.Card) {
                                Column(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=8.dp)) {
                                    Row(verticalAlignment=Alignment.CenterVertically) {
                                        Text(name+"  v"+versions[name],Modifier.weight(1f),fontWeight=FontWeight.Bold,color=P.Title)
                                        Switch(on,{lib.enable(name,it);reload()})
                                    }
                                    Text(status.ifBlank {"尚未检测"},fontSize=12.sp,color=P.Subtitle)
                                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                                        TextButton(enabled=on,onClick={search(name,keyword.trim())}) {Text("搜索")}
                                        TextButton(enabled=!busy,onClick={test(listOf(name))}) {Text("检测")}
                                        if(lib.previous(name)) TextButton(enabled=!busy,onClick={lib.undo(name);reload();message="已切换至上一个版本"}) {Text("回退")}
                                        TextButton(enabled=!busy,onClick={remove=name}) {Text("移除")}
                                    }
                                }
                            }
                        }
                    } else if(tab==1) {
                        item {
                            Text("KazumiRules · "+(if(online) "在线索引" else "内置快照")+" · "+index.size+" 条",color=P.Subtitle,fontSize=13.sp)
                            Row(Modifier.horizontalScroll(rememberScrollState())) {
                                TextButton(enabled=!busy,onClick={work {
                                    index=withContext(Dispatchers.IO) {lib.repository()}
                                    online=true
                                    message="索引已刷新，按需选择更新"
                                }}) {Text("检查更新")}
                                val changes=index.filter { it.name !in versions || online && versions[it.name]!=it.version }
                                TextButton(enabled=!busy && changes.isNotEmpty(),onClick={stage(changes)}) {Text("批量导入 / 更新")}
                            }
                        }
                        items(index,key={it.name}) {row->
                            val existing=versions[row.name]
                            Surface(shape=RoundedCornerShape(16.dp),color=P.Card) {
                                Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(row.name,color=P.Title,fontWeight=FontWeight.Bold)
                                        Text("v"+row.version+(if(online) "" else "  ·  "+bundled.firstOrNull {it.name==row.name}?.mode.orEmpty()),
                                            color=P.Subtitle,fontSize=12.sp)
                                    }
                                    TextButton(enabled=!busy && existing!=row.version,onClick={stage(listOf(row))}) {
                                        Text(when(existing){null->"导入";row.version->"已安装";else->if(online) "更新" else "恢复快照"})
                                    }
                                }
                            }
                        }
                        item {Text("规则来自 Predidit / KazumiRules · MIT\\n仅导入信任的规则。部分站点需在原站验证，实际播放以站点为准。".replace("\\n","\n"),color=P.Subtitle,fontSize=12.sp)}
                    } else item {
                        Column(verticalArrangement=Arrangement.spacedBy(14.dp)) {
                            Text("支持单条 Kazumi 规则或规则数组，最多 256 KB。导入前请核对来源。",color=P.Subtitle)
                            OutlinedButton(enabled=!busy,onClick={pick.launch(arrayOf("*/*"))},modifier=Modifier.fillMaxWidth()) {Text("选择本地 JSON 文件")}
                            OutlinedTextField(input,{input=it.take(2048)},Modifier.fillMaxWidth(),label={Text("规则 HTTPS 地址")})
                            Button(enabled=!busy && input.isNotBlank(),onClick={work {
                                pending=withContext(Dispatchers.IO) {parseRules(RuleHttp.file(input.trim()))}
                            }}) {Text("读取规则")}
                        }
                    }
                }
            }
        }
    }
    if(pending.isNotEmpty()) AlertDialog(onDismissRequest={pending=emptyList()},title={Text("导入并启用 "+pending.size+" 条规则？")},
        text={Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("搜索词将发送至启用的片源。同名规则会保留上一版。",fontSize=13.sp)
            pending.forEach { rule ->
                Text(rule.name+"  v"+rule.version,Modifier.padding(top=10.dp),fontWeight=FontWeight.Bold)
                Text(rule.hosts.joinToString(" · "),fontSize=12.sp)
            }
        }},confirmButton={TextButton(onClick={
            pending.forEach {lib.save(it);lib.enable(it.name,true)}
            pending=emptyList();reload();tab=0
        }){Text("确认导入")}},dismissButton={TextButton(onClick={pending=emptyList()}){Text("取消")}})
    remove?.let {name-> AlertDialog(onDismissRequest={remove=null},title={Text("移除 "+name+"？")},
        text={Text("保留观看记录和追番。重新导入后可再次使用。")},confirmButton={TextButton(onClick={
            lib.remove(name);remove=null;reload()
        }){Text("移除")}},dismissButton={TextButton(onClick={remove=null}){Text("取消")}}) }
}
