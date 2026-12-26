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


import kotlinx.serialization.encodeToString

@Composable internal fun CloudScreen(a:LibraryState){
    val client=a.vault
    val owner=client.id
    val scope=rememberCoroutineScope()
    var action by remember(owner){mutableIntStateOf(0)}
    var busy by remember(owner){mutableStateOf(false)}
    var message by remember(owner){mutableStateOf("")}
    fun sync(upload:Boolean){
        if(busy)return
        busy=true
        message=""
        scope.launch{
            val created=mutableListOf<Long>()
            try {
                val remote=client.readCloud()
                val old=withContext(Dispatchers.Default){remote?.let{MirrorBackup.unpack(it.str("payload"))}}
                ensureActive()
                val snapshot=a.data
                if(upload){
                    val packed=withContext(Dispatchers.Default){MirrorBackup.pack(MirrorBackup.snapshot(snapshot,old,a.store::catalog))}
                    client.writeCloud(owner,remote,packed)
                    message="已备份至星光云"
                }else{
                    if(old==null)problem("星光云暂无备份")
                    val merged=withContext(Dispatchers.Default){
                        MirrorBackup.restore(snapshot,old){id,chapters->
                            ensureActive()
                            created+=id
                            a.store.write(a.store.toc(id),codec.encodeToString(chapters))
                        }
                    }
                    if(snapshot!=a.data || client.id!=owner)problem("书架或账号已变化，请重试")
                    a.edit{merged.value}
                    created.clear()
                    message="已匹配 ${merged.matched} 本，跳过 ${merged.missed} 本。未匹配的本地书请先导入原文件。"
                }
            }catch(e:CancellationException){throw e}catch(e:Exception){message=e.notice()}
            finally{
                if(created.isNotEmpty())withContext(NonCancellable+Dispatchers.Default){created.forEach{id->runCatching{a.store.deleteBook(id)}}}
                busy=false
            }
        }
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
        NightCard(Modifier.fillMaxWidth(),stars=36,seed=97){
            Column(Modifier.padding(20.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Icon(Icons.Rounded.Cloud,null,tint=Color.White,modifier=Modifier.size(32.dp))
                Text(if(owner.isEmpty())"登录书圈，继续你的阅读" else client.me.display,style=type.headlineSmall,color=Color.White)
                Text(client.site.ifBlank{"书架、分组与阅读足迹"},style=type.bodyMedium,color=Color.White.copy(.88f))
            }
        }
        if(owner.isEmpty()) Button({a.panel(Panel.CIRCLE)},Modifier.fillMaxWidth()){Text("去书圈登录")}
        else {
            Text("同步进度、已读章节、书签摘录、分组、阅历和兼容的网络书目录。原书文件、登录凭证及对话记录不会上传。",style=type.bodyMedium)
            Text("恢复时会合并已读章节，保留时间较新的进度。请先导入本地原书。",style=type.bodyMedium,color=colors.onSurfaceVariant)
            if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Button({action=1},Modifier.fillMaxWidth(),enabled=!busy){Text("一键备份到星光云")}
            OutlinedButton({action=2},Modifier.fillMaxWidth(),enabled=!busy){Text("从星光云恢复")}
            if(message.isNotBlank()) Text(message,style=type.bodyLarge,color=colors.primary)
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
