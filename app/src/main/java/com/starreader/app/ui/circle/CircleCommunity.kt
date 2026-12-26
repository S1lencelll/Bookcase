package com.starreader.app.ui.circle

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.rounded.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.data.circle.*
import com.starreader.app.data.local.ReadingLogDao
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter

internal fun decodeReadingWeek(raw:String):ReadingWeek {
    val v=JSONObject(raw)
    require(v.optBoolean("optIn"))
    return ReadingWeek(v.getString("week"),v.getLong("readSec"),v.getLong("listenSec"),v.getInt("streak"))
}

internal fun ReadingWeek.Companion.key(date:LocalDate) = date.format(DateTimeFormatter.ISO_WEEK_DATE).substringBeforeLast("-")

internal suspend fun ReadingWeek.Companion.collect(dao:ReadingLogDao):ReadingWeek {
    val now=LocalDate.now()
    val records=dao.findBetween(now.with(DayOfWeek.MONDAY).toString(),now.toString())
    val days=dao.distinctDays().toSet()
    var end=if(now.toString() in days) now else now.minusDays(1)
    var streak=0
    while(end.toString() in days) { streak++; end=end.minusDays(1) }
    return ReadingWeek(key(now),records.sumOf { it.readDurationSec },records.sumOf { it.listenDurationSec },streak)
}

internal fun CircleUiState.weekState() = WeekBoardData(profiles,refreshing,starCooldownUserIds.toSet(),weekBusy,weekError)

@Composable
internal fun WeeklySwitch(identity:CircleIdentity, vm:CircleViewModel=androidx.lifecycle.viewmodel.compose.viewModel()) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val mine=state.profiles.find { it.userId==identity.userId }
    LaunchedEffect(identity.userId) { if (mine==null && !state.refreshing) vm.refresh() }
    WeeklySwitch(state, identity.userId) { vm.syncWeek(it) }
}

@Composable
internal fun WeeklySwitch(state: CircleUiState, uid: String, sync: (Boolean) -> Unit) {
    WeeklySwitch(state.weekState(), uid, sync)
}

@Composable
internal fun ManageBulletins(vm:CircleViewModel, state:CircleUiState) {
    var show by remember { mutableStateOf(false) }
    TextButton(onClick={show=true;vm.loadBoard()}) { Text("编辑圈主公告与本周话题") }
    if(!show) return
    val note=state.board["announcement"]
    val topic=state.board["weekly_topic"]
    var a by remember(note) { mutableStateOf(note?.value.orEmpty()) }
    var b by remember(topic) { mutableStateOf(topic?.value.orEmpty()) }
    AlertDialog(onDismissRequest={show=false},title={Text("圈主公告与话题")},text={
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement=Arrangement.spacedBy(10.dp)) {
            if(note==null || topic==null) Text("暂未读取到公告配置，请确认书圈服务已升级。")
            else {
                OutlinedTextField(a,{a=it.take(240)},label={Text("公告 · 留空隐藏")},maxLines=5)
                OutlinedTextField(b,{b=it.trimStart('#').take(20)},label={Text("本周话题 · 最多 20 字")},singleLine=true)
            }
            state.boardError?.let { Text(it,color=MaterialTheme.colorScheme.error) }
        }
    },confirmButton={TextButton(enabled=note!=null && topic!=null && !state.boardBusy,
        onClick={vm.saveBoard(a,b){show=false}}) { Text("保存") }},
        dismissButton={TextButton(onClick={show=false}) {Text("取消")}})
}

@Composable
internal fun Community(vm:CircleViewModel,state:CircleUiState,local:CirclePersonal,uid:String,participate:(String)->Unit) {
    val note=state.board["announcement"]?.value.orEmpty()
    val topic=state.board["weekly_topic"]?.value.orEmpty()
    val version=digest(note+"\u0000"+topic)
    var hidden by remember(version,local) { mutableStateOf(local.get("board_seen")==version) }
    var ranks by remember(uid) { mutableStateOf(false) }
    Bulletin(note,topic,hidden,{ hidden=it;local.save("board_seen",if(it) version else null) },
        { ranks=true },participate)
    if(ranks) WeeklyBoard(state, local.blocked, uid, vm::sendStar, { vm.syncWeek(it) }, vm::refresh) { ranks=false }
}
