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
import com.starreader.app.ui.starlight.StarMascot
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*


import androidx.compose.foundation.text.selection.SelectionContainer

internal suspend fun Bridge.complete(endpoint:String,model:String,prompt:String,turns:List<ChatLine>):String {
    require(https(endpoint)&&model.isNotBlank()){"请先配置 AI 模型"}
    val messages=mutableListOf(json("role" to "system","content" to prompt))
    for(line in turns.takeLast(13))messages+=json("role" to if(line.answer)"assistant" else "user","content" to line.text.take(6000))
    val payload=json("model" to model,"messages" to JsonArray(messages))
    val key=getKey("assistant@$endpoint")
    val result=request(endpoint,"POST",payload.toString(),if(key.isEmpty())"" else "Bearer $key")
    return codec.parseToJsonElement(result.str("text")).jsonObject.rows("choices").firstOrNull()
        ?.child("message")?.str("content")?.trim()?.takeIf(String::isNotBlank)?.take(20000)?:problem("服务未返回回答")
}

@Composable internal fun ChatRoom(a:LibraryState){
    val endpoint=a.prefs.aiEndpoint
    val model=a.prefs.model
    var history by remember{mutableStateOf(false)}
    var query by rememberSaveable{mutableStateOf("")}
    var id by rememberSaveable(endpoint){mutableLongStateOf(freshId())}
    var remove by remember{mutableStateOf(false)}
    var running by remember{mutableStateOf<Job?>(null)}
    var error by remember{mutableStateOf("")}
    val conversation=a.data.chats.find{it.id==id}
    val list=rememberLazyListState()
    val scope=rememberCoroutineScope()
    fun choose(newId:Long){
        running?.cancel()
        running=null;id=newId;history=false;query="";error=""
    }
    Bar("AI 伴读对话",a::back){
        StarAction(Icons.Rounded.History,"历史对话"){history=true}
        StarAction(Icons.Rounded.Add,"新对话"){choose(freshId())}
        StarAction(Icons.Rounded.Tune,"AI 模型与工具"){a.panel(Panel.AI)}
    }
    LaunchedEffect(conversation?.messages?.size,id,running!=null){
        if(conversation!=null)list.scrollToItem(0)
    }
    if(history)Sheet("历史对话",{history=false}){
        if(a.data.chats.isEmpty())Text("暂时没有对话")
        a.data.chats.forEach{chat->
            ItemRow(Icons.Rounded.Forum,chat.title,"${chat.messages.size} 条 · ${chat.endpoint.substringAfter("://").substringBefore('/')}"){choose(chat.id)}
        }
    }
    if(remove)Confirm("删除当前对话","仅删除本机保存的这段内容。","删除",{remove=false},destructive=true){
        remove=false
        a.edit{lib->lib.copy(chats=lib.chats.filterNot{it.id==id})}
        choose(freshId())
    }
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp)){
        LazyColumn(state=list,reverseLayout=conversation!=null,modifier=Modifier.weight(1f),
            contentPadding=PaddingValues(bottom=14.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
            if(conversation==null) item {
                NightCard(Modifier.fillMaxWidth(),stars=42,seed=77){
                    Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                        Icon(Icons.Rounded.AutoAwesome,null,tint=Color.White)
                        Text("今天想读点什么？",style=type.titleLarge,color=Color.White)
                        Text("这里不会自动附带正文。想按进度回顾剧情，请在阅读页打开「伴读与回顾」。",style=type.bodyMedium,color=Color.White.copy(.92f))
                    }
                }
            }
            if(endpoint.isEmpty() || model.isBlank()) item {
                StarSectionCard { ItemRow(Icons.Rounded.Tune,"配置 AI 模型","使用自己的服务地址与密钥"){a.panel(Panel.AI)} }
            }
            if(running!=null)item{LinearProgressIndicator(Modifier.fillMaxWidth())}
            items(conversation?.messages.orEmpty().asReversed()){line->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=if(line.answer)Arrangement.Start else Arrangement.End){
                    Surface(Modifier.widthIn(max=530.dp).fillMaxWidth(.91f),
                        shape=RoundedCornerShape(18.dp,18.dp,if(line.answer)18.dp else 3.dp,if(line.answer)3.dp else 18.dp),
                        color=if(line.answer)colors.surface else colors.primaryContainer,
                        contentColor=if(line.answer)colors.onSurface else colors.onPrimaryContainer,
                        border=BorderStroke(StarTokens.BorderWidth,colors.outlineVariant)){
                        SelectionContainer{Text(line.text,Modifier.padding(14.dp),style=type.bodyLarge)}
                    }
                }
            }
            if(conversation==null)item{
                Picker(listOf("推荐同类小说","梳理人物关系","解读一段话"),-1){query=listOf("请推荐与这本小说同类型的三本书，并说明理由。","请根据下面的内容梳理人物关系，不要剧透。","请用通俗的话解读以下这段文字。")[it]}
            }
        }
        if(error.isNotEmpty()) Text(error,Modifier.heightIn(max=72.dp).verticalScroll(rememberScrollState()),
            color=colors.error,style=type.bodyMedium)
        val mismatch=conversation!=null && conversation.endpoint!=endpoint
        if(mismatch) TextButton({choose(freshId())}){Text("已切换接口，轻点开始新对话")}
        else if(endpoint.isNotEmpty())Row(verticalAlignment=Alignment.CenterVertically) {
            Text("发送到 ${endpoint.substringAfter("://").substringBefore('/')} · 附最近 12 条对话",
                Modifier.weight(1f),style=type.labelSmall,color=colors.onSurfaceVariant,maxLines=2,overflow=TextOverflow.Ellipsis)
            if(conversation!=null)StarAction(Icons.Rounded.DeleteOutline,"删除对话",enabled=running==null){remove=true}
        }
        Row(verticalAlignment=Alignment.CenterVertically,modifier=Modifier.padding(bottom=12.dp)){
            OutlinedTextField(query,{query=it.take(6000)},Modifier.weight(1f),shape=RoundedCornerShape(18.dp),maxLines=3,colors=pocketFieldColors(),
                placeholder={Text("问问星光 AI")})
            if(running!=null)StarAction(Icons.Rounded.Stop,"停止生成"){running?.cancel()}
            else StarAction(Icons.AutoMirrored.Rounded.Send,"发送",enabled=query.isNotBlank() && endpoint.isNotBlank() && !mismatch){
                val text=query.trim()
                val next=conversation?:BookChat(id,text.take(24),endpoint,emptyList())
                val turns=next.messages+ChatLine(false,text)
                error=""
                running=scope.launch {
                    try {
                        val prompt = StarMascot.entries.firstOrNull { it.name == next.mascot }?.loungePrompt()
                            ?: "你是星阅阅读助手。尊重阅读进度，不剧透，内容不足时如实说明。"
                        val reply=a.bridge.complete(endpoint,model,prompt,turns)
                        ensureActive()
                        val updated=next.copy(messages=(turns+ChatLine(true,reply)).takeLast(120))
                        a.edit{lib->lib.copy(chats=(listOf(updated)+lib.chats.filterNot{it.id==updated.id}).take(40))}
                        if(query.trim()==text)query=""
                    }catch(e:CancellationException){throw e}catch(e:Exception){error=e.notice()}
                    finally{if(id==next.id)running=null}
                }
            }
        }
    }
}
