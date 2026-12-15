package com.starreader.app.ui.anime

import android.content.SharedPreferences
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*

internal fun SharedPreferences.ruleIndex(item:Series):Int? {
    val name=getString("episodeName:"+item.id,null) ?: return null
    return episodeMatch(name,item.episodes).takeIf {it>=0}
}

@Composable
internal fun RuleLines(lib:RuleLibrary,series:Series,auto:Boolean,choose:(Series)->Unit) {
    val hits=remember(series.id) { series.hits.filter {lib.enabled(it.rule)} }
    val last = remember(series.id) { if (auto) lib.lastLine(series.id) else null }
    var hit by remember(series.id) { mutableStateOf(
        hits.find { last != null && it.rule == last.first && it.source == last.second } ?: hits.firstOrNull()
    ) }
    var roads by remember(series.id) { mutableStateOf(emptyList<Road>()) }
    var loading by remember {mutableStateOf(true)}
    var retry by remember {mutableIntStateOf(0)}
    fun select(h:RuleHit,line:Road) {
        choose(series.copy(hits=listOf(h)+series.hits.filterNot {it==h},episodes=line.episodes,road=line.label))
    }
    LaunchedEffect(series.id,hit,retry) {
        val h=hit ?: return@LaunchedEffect
        loading=true
        roads=withContext(Dispatchers.IO) {runCatching {lib.get(h.rule)?.roads(h)}.getOrNull().orEmpty()}
        loading=false
        if (auto && roads.isNotEmpty()) {
            val label = if (last != null && last.first == h.rule && last.second == h.source) last.third else series.road
            select(h, roads.find { it.label == label } ?: roads.first())
        }
    }
    if(hits.isEmpty()) {
        Text("暂无可用来源，请在片源管理中启用对应规则。")
        return
    }
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        hits.forEachIndexed {i,h ->
            FilterChip(hit==h,{hit=h},{Text(h.rule+if(hits.count {it.rule==h.rule}>1) " "+(i+1) else "")})
        }
    }
    if(loading) LinearProgressIndicator(Modifier.fillMaxWidth())
    else if(roads.isEmpty()) TextButton(onClick={retry++}) { Text("选集失败 · 点此重试或换个来源") }
    else Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        roads.forEach {line->
            FilterChip(series.hits.first()==hit && series.episodes==line.episodes,
                {hit?.let {select(it,line)}},{Text(line.label+" · "+line.episodes.size+" 集",fontSize=13.sp)})
        }
    }
    Spacer(Modifier.height(8.dp))
}
