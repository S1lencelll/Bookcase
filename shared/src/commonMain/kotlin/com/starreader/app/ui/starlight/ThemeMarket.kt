@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.starlight

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*
import kotlin.math.roundToInt
import androidx.compose.foundation.lazy.*

internal data class ThemeListing(val id:String,val name:String,val author:String,val version:Int,val likes:Int,
    val favorite:Boolean,val mine:Boolean)

@Composable
internal fun ThemeMarket(draft: WorkshopSkin, back:()->Unit, open:()->Unit, export:(Boolean)->Unit,
    list:suspend (String,String)->List<ThemeListing>, favorite:suspend (String,Boolean)->Unit,
    download:suspend (String)->Unit, publish:suspend (Boolean)->Unit, remove:suspend (String)->Unit,
    explain:(Throwable)->String) {
    var files by remember {mutableStateOf(false)}
    var status by remember {mutableStateOf("")}
    var confirm by remember {mutableStateOf("")}
    var busy by remember {mutableStateOf(false)}
    var q by remember {mutableStateOf("")}
    var items by remember {mutableStateOf(emptyList<ThemeListing>())}
    var order by remember {mutableIntStateOf(0)}
    val scope=rememberCoroutineScope()
    fun run(block:suspend ()->Unit) {
        if(busy)return
        busy=true;status=""
        scope.launch {
            try { block() }catch(e:CancellationException){throw e}catch(e:Exception){status=if(e is IllegalArgumentException)"主题包无效，或素材超过 6 MB" else explain(e)}
            finally {busy=false}
        }
    }
    suspend fun refresh() {
        items=list(listOf("new","hot","fav")[order],q)
        if(items.isEmpty())status="没有符合条件的主题"
    }
    Panel("主题包与社区",back,false){
        LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(bottom=26.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
            item {
                Tile {
                    Text(draft.name,fontWeight=FontWeight.Bold,fontSize=20.sp)
                    Option("包含壁纸、字体和个人图标",files){files=it}
                    Hint("默认只分享样式。仅添加允许分发的素材，主题包最多 6 MB。同名发布会更新版本。")
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton({open()},enabled=!busy){Text("打开包")}
                        TextButton({export(files)},enabled=!busy && draft.name.isNotBlank()){Text("导出包")}
                        Button({confirm="new"},enabled=!busy && draft.name.isNotBlank()){Text("发布")}
                    }
                }
            }
            item {
                Row(verticalAlignment=Alignment.CenterVertically){
                    OutlinedTextField(q, { q = it.take(60) }, Modifier.weight(1f), singleLine = true,
                        shape = RoundedCornerShape(16.dp), placeholder = { Text("搜索主题或作者") })
                    ActionGlyph(Icons.Rounded.Search,"查询社区"){run{refresh()}}
                }
                Choices(listOf("最新","热门","收藏"),order){order=it;run{refresh()}}
                if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
                if (status.isNotBlank()) Text(status,
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primary.copy(.08f),
                        RoundedCornerShape(12.dp)).padding(12.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            }
            items(items) {v->
                Tile {
                    Text(v.name, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleMedium)
                    Hint(v.author+"　·　v"+v.version+"　·　"+v.likes+" 人收藏")
                    val id=v.id
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton({run{favorite(id,!v.favorite);refresh()}}){
                            Text(if(v.favorite)"取消收藏" else "收藏")
                        }
                        TextButton({run {download(id)}}){Text("下载预览")}
                        if (v.mine) TextButton({ confirm = id }) { Text("下架", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
    }
    if(confirm!="") AlertDialog(onDismissRequest={confirm=""},title={Text(if(confirm=="new")"发布到书圈社区？" else "下架此主题？")},
        text={Text(if(confirm=="new")if(files)"其他用户将能下载主题和全部所选素材。请确认你有权分享。" else "仅分享主题样式和名称。" else "下架后将移除社区收藏。")},
        confirmButton={TextButton({val id=confirm;confirm="";run{
            if(id=="new") publish(files) else remove(id)
            refresh()
        }}){Text("确认")}},dismissButton={TextButton({confirm=""}){Text("取消")}})
}
