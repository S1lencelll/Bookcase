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
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*


import kotlinx.serialization.encodeToString

/** A login may change while decoding, fingerprinting or writing a catalog. Revert even
 * an existing book's extended catalog before letting another sync observe it. */
internal suspend fun LibraryState.restoreCloud(session: CloudSession, snapshot: Library, old: JsonObject): Merged =
    catalogChanges.withLock {
        fun validate() {
            vault.requireSession(session)
            if (snapshot != data) problem("书架已变化，请重试")
        }
        validate()
        val previous = mutableMapOf<Long, String?>()
        try {
            val merged = withContext(Dispatchers.Default) {
                MirrorBackup.restore(store.forTransfer(snapshot), old, store::catalog) { id, chapters ->
                    ensureActive()
                    if (id !in previous) {
                        previous[id] = if (snapshot.book(id) == null) null else store.read(store.toc(id))
                    }
                    store.write(store.toc(id), codec.encodeToString(chapters))
                }
            }
            validate()
            edit { merged.value }
            previous.clear()
            merged
        } finally {
            if (previous.isNotEmpty()) withContext(NonCancellable + Dispatchers.Default) {
                previous.forEach { (id, contents) ->
                    runCatching {
                        if (contents == null) store.deleteBook(id) else store.write(store.toc(id), contents)
                    }
                }
            }
        }
    }

@Composable internal fun CloudScreen(a:LibraryState){
    val client=a.vault
    val session=client.cloudSession
    val owner=session.owner
    val scope=rememberCoroutineScope()
    var action by remember(session){mutableIntStateOf(0)}
    var busy by remember(session){mutableStateOf(false)}
    var message by remember(session){mutableStateOf("")}
    var failed by remember(session){mutableStateOf(false)}
    fun sync(upload:Boolean){
        if(busy)return
        busy=true
        failed=false
        message=""
        scope.launch{
            try {
                val remote=client.readCloud(session)
                val old=withContext(Dispatchers.Default){remote?.let{MirrorBackup.unpack(it.str("payload"))}}
                ensureActive()
                client.requireSession(session)
                val snapshot=a.data
                if(upload){
                    val packed=withContext(Dispatchers.Default){
                        MirrorBackup.pack(MirrorBackup.snapshot(a.store.forTransfer(snapshot),old,a.store::catalog))
                    }
                    client.writeCloud(session,remote,packed)
                    message="已备份至星光云"
                }else{
                    if(old==null)problem("星光云暂无备份")
                    message=a.restoreCloud(session,snapshot,old).summary()
                }
            }catch(e:CancellationException){throw e}catch(e:Exception){failed=true;message=e.notice()}
            finally{busy=false}
        }
    }
    val scroll = rememberScrollState()
    LaunchedEffect(message) {
        if(message.isNotBlank()){
            withFrameNanos { }
            scroll.scrollTo(scroll.maxValue)
        }
    }
    Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
        NightCard(Modifier.fillMaxWidth(),stars=36,seed=97){
            Column(Modifier.padding(20.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Icon(Icons.Rounded.Cloud,null,tint=Color.White,modifier=Modifier.size(32.dp))
                Text(if(owner.isEmpty())"登录书圈，继续你的阅读" else client.me.display,style=type.headlineSmall,color=Color.White)
                Text(client.site.ifBlank{"书架、分组与阅读足迹"},style=type.bodyMedium,color=Color.White.copy(.88f))
            }
        }
        StarSectionCard {
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("同步内容",style=type.titleMedium)
                Text("阅读进度、已读章节、书签摘录、分组、阅历和兼容的网络书目录。",style=type.bodyMedium)
                Text("原书文件、登录凭证和对话记录不会上传。",style=type.bodySmall,color=colors.onSurfaceVariant)
            }
        }
        if(owner.isEmpty()) Button({a.panel(Panel.CIRCLE)},Modifier.fillMaxWidth()){Text("去书圈登录")}
        else {
            PocketMessage(Icons.Rounded.Info,"恢复前请先导入本地原书。恢复时会合并已读章节，保留较新的进度。")
            if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Button({action=1},Modifier.fillMaxWidth(),enabled=!busy){Text("一键备份到星光云")}
            OutlinedButton({action=2},Modifier.fillMaxWidth(),enabled=!busy){Text("从星光云恢复")}
            if(message.isNotBlank()) PocketMessage(if(failed)Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                message,error=failed)
        }
    }
    if(action!=0){
        val upload=action==1
        Confirm(if(upload)"更新云端备份" else "恢复书架记录",
            if(upload)"将书架、书签摘录、书源和自定义规则合并至 ${client.site} 的个人备份，更新后旧版本无法单独取回。"
            else "使用云端分组和置顶设置，合并本机进度、书签和阅历。",
            if(upload)"确认备份" else "合并恢复",{action=0}){action=0;sync(upload)}
    }
}
