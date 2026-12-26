package com.starreader.app.ui.starbeat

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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import com.starreader.app.data.starbeat.*
import com.starreader.app.ui.circle.CircleAvatar
import kotlinx.coroutines.*
import java.text.SimpleDateFormat
import java.util.*

@Composable
internal fun RankingDialog(cloud: StarBeatCloud?,song:Song,initial:Chart,close:()->Unit) {
    var chart by remember(song.id) { mutableStateOf(initial) }
    Dialog(close,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Surface(Modifier.safeDrawingPadding().padding(10.dp).widthIn(max=520.dp).fillMaxWidth().fillMaxHeight(.94f),
            color=Night,shape=RoundedCornerShape(24.dp),border=BorderStroke(1.dp,Edge)) {
            Column(Modifier.padding(horizontal=14.dp,vertical=8.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(song.title,Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis,
                        color=Color.White,fontSize=19.sp,fontWeight=FontWeight.Black)
                    IconButton(close){Icon(Icons.Rounded.Close,"关闭高手榜",tint=Color.White)}
                }
                val strip=rememberScrollState()
                Row(Modifier.horizontalScroll(strip),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    song.charts.forEach { item ->
                        Text(item.name,Modifier.clip(BeatCut).background(if(item==chart) item.tier.accent else Glass)
                            .clickable {chart=item}.widthIn(max=190.dp).padding(12.dp,8.dp),
                            color=if(item==chart) Night else Color.White,maxLines=1,overflow=TextOverflow.Ellipsis,
                            fontSize=13.sp,fontWeight=FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(10.dp))
                key(chart.hash) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                        Leaderboard(cloud,chart,song=song,lobby=true)
                    }
                }
            }
        }
    }
}

private fun failureText(e:Exception) = when ((e as? BeatServiceError)?.status) {
    401,403 -> "书圈登录已失效或没有排行权限，请检查账号"
    404 -> "书圈服务器缺少成绩接口，请管理员启用星光音律成绩表"
    400 -> "服务端未接受成绩或查询，请检查榜单版本和提交权限"
    429 -> "请求过于频繁，稍后再试"
    else -> if(e is java.io.IOException) "暂时连不上书圈，检查网络后重试" else "榜单数据不完整，暂时无法显示"
}

@Composable
internal fun Leaderboard(cloud:StarBeatCloud?, chart:Chart, result:BeatResult?=null, song:Song, lobby:Boolean=false) {
    val ctx=LocalContext.current
    val store=remember {StarBeatStore(ctx.applicationContext)}
    val runs=remember(chart.hash,result){ store.attempts(chart.hash) }
    val pb=remember(chart.hash,result) {store.legacyBest(chart.hash)}
    val local=remember(chart.hash,runs,pb) {
        val date=SimpleDateFormat("MM/dd  HH:mm", Locale.getDefault())
        val rows=runs.map { run ->
            Ranking(date.format(Date(run.date)),"star_cat",null,false,run.score,run.accuracy,run.grade,run.maxCombo)
        }
        if (pb!=null && (rows.firstOrNull()?.score ?: -1)<pb.score)
            (listOf(Ranking("历史最佳","star_cat",null,false,pb.score,pb.accuracy,pb.grade,pb.combo))+rows).take(20)
        else rows
    }
    var global by remember(chart.hash,cloud){ mutableStateOf(cloud!=null) }
    var rows by remember(chart.hash,cloud){ mutableStateOf(emptyList<Ranking>()) }
    var loading by remember(chart.hash,cloud){ mutableStateOf(false) }
    var problem by remember(chart.hash,cloud){mutableStateOf("")}
    var note by remember(chart.hash,cloud){mutableStateOf("")}
    var uploaded by remember(chart.hash,cloud){mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    val candidate=if(lobby) runs.firstOrNull() else result?.let {Attempt(it.score,it.accuracy,it.maxCombo,it.grade,0)}
    suspend fun refresh(upload:Boolean) {
        if (cloud==null || loading) return
        problem=""
        loading=true
        try {
            if(upload && candidate!=null) {
                val changed=withContext(Dispatchers.IO) {cloud.submit(song,chart,candidate)}
                note=if(changed)"成绩已同步" else "已保留更高或相同的成绩"
                uploaded=true
            }
            rows=withContext(Dispatchers.IO) {cloud.top(chart.hash)}
        } catch (e: CancellationException) {throw e}
        catch(e:Exception) {problem=failureText(e)}
        finally {loading=false}
    }
    LaunchedEffect(cloud,chart.hash) {if(cloud!=null) refresh(false)}
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Brush.linearGradient(
        listOf(Color(0xff292548),Color(0xff161e38),Color(0xff13152c)))).padding(12.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Icon(Icons.Rounded.EmojiEvents,null,tint=Gold,modifier=Modifier.size(25.dp))
            Text("  高手榜",fontSize=18.sp,fontWeight=FontWeight.Black,color=Color.White)
            Text("   TOP 20",Modifier.weight(1f),fontSize=11.sp,letterSpacing=1.sp,fontWeight=FontWeight.Bold,color=Gold)
            if(global && cloud!=null) IconButton({ scope.launch {refresh(false)} },enabled=!loading,modifier=Modifier.size(36.dp)) {
                Icon(Icons.Rounded.Refresh,"刷新排行",tint=Ice)
            }
        }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Night.copy(.65f)).padding(3.dp)) {
            listOf("全圈同谱","本机记录").forEachIndexed { i, title ->
                val active=(i==0)==global
                Text(title,Modifier.weight(1f).clip(RoundedCornerShape(9.dp)).background(if(active) Lilac else Color.Transparent)
                    .clickable {global=i==0}.padding(vertical=9.dp),color=if(active) Night else Muted,
                    textAlign=TextAlign.Center,fontSize=13.sp,fontWeight=FontWeight.Bold)
            }
        }
        if(global) {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(),color=Ice)
            if(cloud==null) Text("登录星光书圈后可查看全圈同谱成绩。本机记录可离线查看。",color=Muted,fontSize=13.sp)
            if(problem.isNotBlank()) {
                Text(problem,color=Gold,fontSize=13.sp)
                Row {
                    TextButton({scope.launch {refresh(false)}},enabled=!loading){Text("重新连接",color=Ice)}
                    TextButton({global=false}) {Text("看本机记录",color=Lilac)}
                }
            }
            if (note.isNotEmpty()) Text(note,color=Ice,fontSize=13.sp)
            if (cloud!=null && candidate!=null && !uploaded) {
                OutlinedButton({scope.launch {refresh(true)}},enabled=!loading,modifier=Modifier.fillMaxWidth()) {
                    Text((if(lobby)"提交本机最佳" else "提交本局成绩")+"   "+candidate.score.paddedScore(),color=Ice)
                }
            }
            if (cloud!=null && rows.isEmpty() && !loading && problem.isBlank())
                Text("本谱还没有圈友上榜，等你来拿首席。",color=Muted,fontSize=13.sp)
            val mine=rows.indexOfFirst { it.mine }
            if(mine>=0) {
                val diff=if(mine>0) rows[mine-1].score-rows[mine].score else 0
                Text("我的排名   #${mine+1}"+when {mine==0->"    首席";diff==0->"    与上一名同分";else->"    距上一名 $diff 分"},
                    color=Ice,fontWeight=FontWeight.Bold,fontSize=13.sp)
            }
        } else {
            Text("同一谱面按得分、准度排序。仅收录原速非休闲场次，旧版个人最佳单独保留。",color=Muted,fontSize=12.sp)
            if(local.isEmpty()) Text("打完这张谱，第一条记录就会出现在这里。",color=Gold,fontSize=13.sp)
        }
        ScoreTable(if(global) rows else local,global)
    }
}

@Composable
internal fun ScoreTable(rows:List<Ranking>,global:Boolean) {
    if(rows.isEmpty()) return
    val medals=listOf(Gold,Color(0xffd8e6ff),Color(0xffffb598))
    val champion=rows.first()
    val podium=global && rows.size>=3
    if(podium) Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
        listOf(1,0,2).forEach { rank ->
            val row=rows[rank]
            val metal=medals[rank]
            Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
                if(rank==0) Icon(Icons.Rounded.EmojiEvents,null,Modifier.size(22.dp),tint=Gold)
                CircleAvatar(row.avatar,if(rank==0) 48.dp else 38.dp,photo=row.photo,
                    modifier=Modifier.border(2.dp,metal,CircleShape))
                Text(row.name,Modifier.padding(vertical=5.dp),fontSize=12.sp,color=if(row.mine) Ice else Color.White,
                    fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart=12.dp,topEnd=12.dp))
                    .background(Brush.verticalGradient(listOf(metal.copy(.34f),metal.copy(.055f))))
                    .padding(top=if(rank==0) 17.dp else 8.dp,bottom=9.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                    Text("0${rank+1}",fontSize=20.sp,fontStyle=FontStyle.Italic,color=metal,fontWeight=FontWeight.Black)
                    Text(row.score.paddedScore(),fontSize=13.sp,color=Color.White,fontFamily=FontFamily.Monospace,fontWeight=FontWeight.Bold)
                    Text("${row.grade}  %.2f%%".format(row.accuracy),color=metal,fontSize=11.sp,maxLines=1)
                    Text("${row.combo} 连击",fontSize=10.sp,color=Muted,maxLines=1)
                }
            }
        }
    } else Box(Modifier.fillMaxWidth().clip(BeatCut).background(Brush.linearGradient(listOf(Color(0xff664939),Color(0xff382c49))))) {
        Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically) {
            if(global) CircleAvatar(champion.avatar,42.dp,photo=champion.photo)
            else Icon(Icons.Rounded.EmojiEvents,null,tint=Gold,modifier=Modifier.size(34.dp))
            Column(Modifier.weight(1f).padding(horizontal=10.dp)) {
                Text("01  /  "+champion.name+if(champion.mine)" · 我" else "",color=Gold,fontSize=13.sp,maxLines=1,
                    overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Bold)
                Text(champion.score.paddedScore(),fontSize=23.sp,fontWeight=FontWeight.Black,
                    fontFamily=FontFamily.Monospace,color=Color.White)
                Text("%.2f%%  ·  %d 连击".format(champion.accuracy,champion.combo),fontSize=11.sp,color=Gold)
            }
            StarRankEmblem(champion.grade,Modifier.size(52.dp))
        }
    }
    rows.forEachIndexed { index,row ->
        if(index < (if(podium) 3 else 1)) return@forEachIndexed
        val i=index-1
        val color=medals.getOrNull(i+1) ?: if(row.mine) Ice else Muted
        Row(Modifier.fillMaxWidth().background(if(row.mine) Ice.copy(.14f) else Color.White.copy(.045f),RoundedCornerShape(12.dp))
            .padding(horizontal=8.dp,vertical=9.dp),verticalAlignment=Alignment.CenterVertically) {
            Text("%02d".format(i+2),Modifier.width(26.dp),fontSize=14.sp,color=color,fontWeight=FontWeight.Black)
            if(global) CircleAvatar(row.avatar,28.dp,photo=row.photo)
            Column(Modifier.weight(1f).padding(horizontal=7.dp)) {
                Text((if(row.owner)"♛ " else "")+row.name+(if(row.mine)" · 我" else ""),fontSize=13.sp,color=Color.White,
                    maxLines=1,overflow=TextOverflow.Ellipsis,fontWeight=FontWeight.Medium)
                Text("%.2f%%  ·  %d 连击".format(row.accuracy,row.combo),fontSize=11.sp,color=Muted,maxLines=1)
            }
            Text(row.score.paddedScore(),color=color,fontFamily=FontFamily.Monospace,fontWeight=FontWeight.Bold,fontSize=14.sp)
            StarRankEmblem(row.grade,Modifier.size(29.dp))
        }
    }
}
