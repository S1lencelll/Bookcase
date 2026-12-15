package com.starreader.app.ui.anime

import android.content.SharedPreferences
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import coil.compose.AsyncImage
import com.starreader.app.ui.discover.StarPalette as P
import org.json.JSONArray

private fun SharedPreferences.recentIds():List<String> {
    val array=runCatching { JSONArray(getString("history","[]") ?: "[]") }.getOrElse {JSONArray()}
    return List(array.length()) {array.optString(it)}.distinct()
}

internal fun SharedPreferences.recentShows()=recentIds().mapNotNull {
    Series.decode(getString("seen:"+it,null))?.takeIf { series -> series.episodes.isNotEmpty() }
}

internal fun SharedPreferences.recordSeries(item:Series) {
    val ids=listOf(item.id)+(recentIds()-item.id)
    val edit=edit().putLong("seenAt:"+item.id,System.currentTimeMillis()).putString("history",JSONArray(ids.take(100)).toString())
        .putString("seen:"+item.id,item.encode())
    ids.drop(100).forEach { edit.remove("seen:"+it) }
    edit.apply()
}

private fun SharedPreferences.forget(ids:Set<String>) {
    val edit=edit().putString("history",JSONArray(recentIds()-ids).toString())
    if(Series.decode(getString("last",null))?.id in ids) edit.remove("last")
    ids.forEach { edit.remove("seen:"+it).remove("index:"+it).remove("pos:"+it).remove("duration:"+it).remove("seenAt:"+it) }
    edit.apply()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WatchHistory(prefs:SharedPreferences,version:Int,dismiss:()->Unit,play:(Series)->Unit,changed:()->Unit) {
    val shows=remember(version) {prefs.recentShows()}
    var remove by remember {mutableStateOf<Set<String>?>(null)}
    ModalBottomSheet(onDismissRequest=dismiss,containerColor=P.PageBg,
        sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Row(Modifier.padding(horizontal=20.dp),verticalAlignment=Alignment.CenterVertically) {
            Text("观看历史",Modifier.weight(1f),fontWeight=FontWeight.Bold,color=P.Title,fontSize=20.sp)
            if(shows.isNotEmpty()) TextButton(onClick={remove=shows.map {it.id}.toSet()}) { Text("清空") }
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max=550.dp),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            if(shows.isEmpty()) item {Text("看过的番剧会留在这里",color=P.Subtitle,modifier=Modifier.padding(24.dp))}
            items(shows,key={it.id}) { item ->
                val index=prefs.getInt("index:"+item.id,0).coerceIn(item.episodes.indices)
                val seconds=prefs.getLong("pos:"+item.id,0L)/1000
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(P.Card)
                    .clickable {play(item)}.padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.size(54.dp,74.dp).clip(RoundedCornerShape(10.dp)).background(P.SoftPurple),contentAlignment=Alignment.Center) {
                        Icon(Icons.Rounded.PlayArrow,null,tint=P.Primary)
                        if(item.cover.isNotBlank()) AsyncImage(item.cover,null,Modifier.matchParentSize(),contentScale=ContentScale.Crop)
                    }
                    Column(Modifier.weight(1f).padding(start=12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Text(item.name,color=P.Title,maxLines=1,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Bold)
                        Text(sourceLabel(item),color=P.Subtitle,fontSize=12.sp)
                        Text(item.episodes[index].name+"  ·  %02d:%02d".format(seconds/60,seconds%60),color=P.PrimaryDeep,fontSize=13.sp)
                    }
                    IconButton(onClick={remove=setOf(item.id)}) {Icon(Icons.Rounded.Close,"删除记录",tint=P.Subtitle)}
                }
            }
        }
    }
    remove?.let { ids ->
        AlertDialog(onDismissRequest={remove=null},title={Text(if(ids.size>1) "清空观看历史？" else "删除观看记录？")},
            text={Text("同时移除对应的续播进度，保留追番。")},
            confirmButton={TextButton(onClick={prefs.forget(ids);changed();remove=null}) {Text("删除")}},
            dismissButton={TextButton(onClick={remove=null}) {Text("取消")}})
    }
}
