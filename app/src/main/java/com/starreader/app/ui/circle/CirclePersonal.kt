package com.starreader.app.ui.circle

import android.content.SharedPreferences
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.starreader.app.StarReaderApp
import com.starreader.app.data.circle.*
import kotlinx.coroutines.launch
import org.json.JSONObject

internal class CirclePersonal(val prefs: SharedPreferences) {
    var revision by mutableIntStateOf(0)
    fun ids(key: String): Set<String> {
        revision
        return prefs.getStringSet(key,emptySet()).orEmpty()
    }
    val blocked get() = ids("block")
    val followed get() = ids("follow")
    val muted get() = ids("mute")
    val favorites get() = ids("fav_post")
    fun toggle(key: String, id: String) {
        val old = ids(key)
        prefs.edit().putStringSet(key,if(id in old) old-id else old+id).apply()
    }
    fun save(key: String, value: String?) {
        prefs.edit().putString(key,value).apply()
    }
    fun get(key: String) = prefs.getString(key,null)
    fun wishes(): Map<String,CircleWork> {
        revision
        return prefs.all.filterKeys { it.startsWith("wish:") }.mapNotNull { (key,value) ->
            runCatching {
                val data=JSONObject(value as String)
                key to CircleWork(data.getString("title"),data.getString("author"),data.getBoolean("comic"))
            }.getOrNull()
        }.toMap()
    }
}

@Composable
internal fun personal(vm: CircleViewModel, guest:Boolean=false): CirclePersonal {
    val me by vm.identity.collectAsStateWithLifecycle()
    val cfg by vm.config.collectAsStateWithLifecycle()
    val app=LocalContext.current.applicationContext
    val local=remember(me.userId,cfg,guest) {
        val scope=digest(cfg?.collectionsBaseUrl.orEmpty()+"|"+if(guest) "" else me.userId)
        CirclePersonal(app.getSharedPreferences("circle_$scope",0))
    }
    DisposableEffect(local) {
        val listener=SharedPreferences.OnSharedPreferenceChangeListener { _,key ->
            if(key=="fav_post" || key=="follow" || key=="block" || key=="mute" || key?.startsWith("wish:")==true) local.revision++
        }
        local.prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { local.prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return local
}

@Composable
internal fun MemberActions(vm: CircleViewModel, profile: CircleProfile) {
    val local=personal(vm)
    val id=profile.userId
    var menu by remember { mutableStateOf(false) }
    var reason by remember(id) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val context=LocalContext.current
    val cfg by vm.config.collectAsStateWithLifecycle()
    val me by vm.identity.collectAsStateWithLifecycle()
    val scope=rememberCoroutineScope()
    Row(Modifier.fillMaxWidth()) {
        if (id != me.userId && id !in local.blocked && !profile.removed) {
            TextButton(onClick = { local.toggle("follow", id) }) {
                Text(if (id in local.followed) "已关注" else "＋ 关注")
            }
        }
        if(id !in local.blocked) Box(Modifier.weight(1f)) { DirectChat(vm,profile) }
        Box {
            TextButton(onClick={menu=true}) { Text(if(id in local.blocked) "已屏蔽 · 管理" else "更多") }
            DropdownMenu(menu,{menu=false}) {
                DropdownMenuItem(text={Text(if(id in local.muted) "关闭免打扰" else "私信免打扰")},
                    onClick={local.toggle("mute",id);menu=false})
                DropdownMenuItem(text={Text(if(id in local.blocked) "解除屏蔽" else "在本机屏蔽动态和私信")},
                    onClick={local.toggle("block",id);menu=false})
                DropdownMenuItem(text={Text("向圈主举报")},onClick={menu=false;reason=""})
            }
        }
    }
    reason?.let { input ->
        AlertDialog(onDismissRequest={if(!busy) reason=null},title={Text("举报 "+profile.nickname)},
            text={OutlinedTextField(input,{reason=it.take(300)},enabled=!busy,label={Text("请说明原因，仅圈主可见")})},
            dismissButton={TextButton(enabled=!busy,onClick={reason=null}){Text("取消")}},
            confirmButton={TextButton(enabled=!busy && input.isNotBlank() && cfg!=null,onClick={
                val server=cfg ?: return@TextButton
                busy=true
                scope.launch {
                    val result=(context.applicationContext as StarReaderApp).container.circleApi.report(server,me,id,input)
                    busy=false
                    if(result.isSuccess) reason=null
                    Toast.makeText(context,if(result.isSuccess) "已提交圈主" else "提交失败，请重试",0).show()
                }
            }) { Text("提交举报") }})
    }
}

@Composable
internal fun ReportQueue(vm: CircleViewModel) {
    var open by remember { mutableStateOf(false) }
    TextButton(onClick={open=true}) { Text("管理举报  ›") }
    if(!open) return
    val me by vm.identity.collectAsStateWithLifecycle()
    val cfg by vm.config.collectAsStateWithLifecycle()
    val state by vm.uiState.collectAsStateWithLifecycle()
    val server=cfg ?: return
    val api=(LocalContext.current.applicationContext as StarReaderApp).container.circleApi
    var rows by remember { mutableStateOf<List<CircleReport>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    val scope=rememberCoroutineScope()
    LaunchedEffect(server,me.userId,reload) {
        failed=false
        api.reports(server,me).onSuccess {rows=it}.onFailure {failed=true}
    }
    var inspect by remember { mutableStateOf<CircleProfile?>(null) }
    var mute by remember { mutableStateOf<CircleProfile?>(null) }
    inspect?.let { profile -> CircleMemberCardSheet(profile,profile.userId in state.starCooldownUserIds,
        {inspect=null},{vm.sendStar(profile)},{},profile.userId==me.userId, vm=vm) }
    mute?.let { p -> ConfirmCircleAction("确认禁言「${p.nickname}」？",{mute=null}) {
        vm.moderate(p,"mute"); mute=null
    } }
    AlertDialog(onDismissRequest={open=false},title={Text("待处理举报")},text={
        LazyColumn(Modifier.heightIn(max=420.dp)) {
            item {
                Text("标记处理只归档举报。屏蔽仅影响本机，删除原帖会影响全圈。")
                if(failed) TextButton(onClick={reload++}) {Text("操作失败，重试")}
                else if(rows==null) LinearProgressIndicator()
                else if(rows.isNullOrEmpty()) Text("暂无待处理举报",Modifier.padding(vertical=16.dp))
            }
            items(rows.orEmpty(),key={it.id}) { report ->
                HorizontalDivider()
                Text((state.profiles.find {it.userId==report.target}?.nickname ?: report.target)+" · "+formatCircleRelativeTime(report.created))
                Text(report.reason)
                val member = state.profiles.firstOrNull { it.userId==report.target }
                if(member != null) Row {
                    TextButton(onClick={inspect=member}) {Text("查看名片")}
                    if(!member.muted && !member.isOwner && !member.removed)
                        TextButton(onClick={mute=member}) {Text("禁言")}
                }
                TextButton(onClick={scope.launch {
                    api.resolve(server,me,report.id).onSuccess {reload++}.onFailure {failed=true}
                }}) {Text("标记已处理")}
            }
        }
    },confirmButton={TextButton(onClick={open=false}) {Text("关闭")}})
}
