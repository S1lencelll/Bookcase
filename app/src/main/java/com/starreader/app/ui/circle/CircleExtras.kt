@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.starreader.app.ui.circle

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.compose.animation.core.*
import com.starreader.app.data.circle.*
import com.starreader.app.ui.circle.CircleUiTokens as T

@Composable
internal fun CircleMembers(vm: CircleViewModel, people: List<CircleProfile>, search:(String)->Unit) {
    var open by remember { mutableStateOf(false) }
    var member by remember { mutableStateOf<CircleProfile?>(null) }
    var editSelf by remember { mutableStateOf(false) }
    val state by vm.uiState.collectAsState()
    val me by vm.identity.collectAsState()
    MemberCountBadge(people,state.error != null) { open=true }
    var manage by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf<CircleProfile?>(null) }
    if (open) {
        val visible = people.filterNot { it.removed }.sortedByDescending { it.online }
        var query by remember { mutableStateOf("") }
        val directory = if (me.isOwner && manage) state.profiles else visible
        val matches = directory.filter { it.nickname.contains(query.trim(), true) || it.currentBookTitle.contains(query.trim(), true) }
        CircleSheet(if(manage) "成员管理" else "圈友名单", Icons.Rounded.PeopleAlt, { open=false;manage=false },
            "${visible.size} 位圈友 · ${visible.count { it.online }} 人在线", action = {
                if(me.isOwner) {
                    IconButton(onClick={open=false;manage=false;vm.showInvite()}) { Icon(Icons.Rounded.PersonAdd, "入圈暗号") }
                    IconButton(onClick={manage=!manage}) {
                        Icon(if (manage) Icons.Rounded.Check else Icons.Rounded.ManageAccounts, if(manage) "完成" else "管理")
                    }
                }
            }) {
            DirectoryList(matches,query,{query=it},{ open=false;manage=false;member=it },
                if(me.isOwner && manage) { p -> target=p } else null)
        }
    }
    target?.takeIf {me.isOwner}?.let { p ->
        fun act(action:String) { vm.moderate(p,action);target=null }
        AlertDialog(onDismissRequest={target=null},title={Text("管理 · "+p.nickname)},
            text={Text("禁言会限制发帖、评论和发送私信。移除会停止账号访问书圈，保留历史数据，可随时恢复。", Modifier.verticalScroll(rememberScrollState()))},
            confirmButton={
                if(p.removed) TextButton(onClick={act("restore")}) { Text("恢复入圈") }
                else {
                    TextButton(onClick={act(if(p.muted) "unmute" else "mute")}) { Text(if(p.muted) "解除禁言" else "禁言") }
                    TextButton(onClick={act("remove")}) { Text("确认移除",color=MaterialTheme.colorScheme.error) }
                }
            },dismissButton={TextButton(onClick={target=null}) {Text("取消")}})
    }
    member?.let { p -> CircleMemberCardSheet(state.profiles.find { it.userId==p.userId } ?: p,
        isCoolingDown=p.userId in state.starCooldownUserIds,onDismiss={member=null},
        ownCard = p.userId == me.userId, vm=vm, onEditSelf={member=null;editSelf=true},
        onSendStar={vm.sendStar(p)}, onSearchBook={search(it);member=null;open=false}) }
    if(editSelf && me.isJoined) {
        val current=state.profiles.firstOrNull { it.userId==me.userId }
        CircleEditProfileSheet(identity=me,accountName=current?.accountName.orEmpty(),
            avatarUrl=current?.avatarUrl.orEmpty(), onPassword=vm::changePassword,
            busy=state.busyProfileSave,onDismiss={editSelf=false},onLogout={editSelf=false;vm.logout()},
            onSave={nickname,key,bio,share,photo,clear ->
                vm.updateMyProfile(nickname,key,bio,share,photo,clear) { editSelf=false }
            })
    }
}

@Composable
internal fun CircleSettings(vm: CircleViewModel) {
    CircleHeaderAction(Icons.Rounded.Settings, "邀请和书圈设置") { vm.showInvite() }
}

@Composable
internal fun Invitation(vm: CircleViewModel, state: CircleUiState, owner: Boolean) {
    val clipboard = LocalClipboardManager.current
    var input by remember(state.invite) { mutableStateOf("") }
    var url by remember(state.server) { mutableStateOf(state.server) }
    var edit by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val context = LocalContext.current
    CircleSheet("星光书圈", Icons.Rounded.GroupAdd, { vm.hideInvite() },
        if (owner) "邀请圈友与管理书圈" else "邀请朋友加入书圈") {
        Column(Modifier.fillMaxWidth().weight(1f,fill=false).verticalScroll(rememberScrollState()).padding(bottom=20.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Box(Modifier.fillMaxWidth().clip(T.card).background(com.starreader.app.ui.theme.StarTokens.HeroGradient)) {
                com.starreader.app.ui.theme.Starfield(Modifier.matchParentSize(), starCount=24, seed=15, twinkle=false)
                Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment=Alignment.CenterHorizontally,
                    verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Text("入圈暗号",color=Color(0xFFFFDF9C),fontWeight=FontWeight.SemiBold)
                    val code = state.invite?.value.orEmpty()
                    Text(code.ifEmpty { "暂未获取" },fontSize=26.sp,lineHeight=34.sp,fontWeight=FontWeight.Bold,
                        textAlign=TextAlign.Center,color=Color.White)
                    if(code.isNotBlank()) Button(onClick={
                        clipboard.setText(AnnotatedString("来星阅和我一起读书吧！打开「书圈」，输入入圈暗号：$code"))
                        android.widget.Toast.makeText(context,"邀请文案已复制",0).show()
                    },colors=ButtonDefaults.buttonColors(containerColor=Color.White,contentColor=WishPlate)) {
                        Icon(Icons.Rounded.ContentCopy,null,Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("复制邀请文案")
                    } else TextButton(onClick={vm.loadInvite()}) { Text("重新获取",color=Color.White) }
                }
            }
            if(owner) {
                CircleCard {
                    Column(Modifier.fillMaxWidth().padding(8.dp)) {
                        ReportQueue(vm)
                        HorizontalDivider(color=T.DividerColor)
                        ManageBulletins(vm,state)
                    }
                }
                OutlinedTextField(input,{input=it},label={Text("修改入圈暗号")},singleLine=true,
                    shape=T.inner, modifier=Modifier.fillMaxWidth())
                Button(onClick={vm.updateCode(input)},enabled=input.isNotBlank() && state.invite!=null,
                    modifier=Modifier.fillMaxWidth()) { Text("保存暗号") }
                TextButton(onClick={edit=!edit}, modifier=Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.Settings, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("服务器地址设置")
                    Icon(if(edit) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,null)
                }
                if(edit) {
                    OutlinedTextField(url,{url=it},label={Text("服务器地址")},singleLine=true,modifier=Modifier.fillMaxWidth())
                    TextButton(onClick={confirm=true},enabled=url.isNotBlank() && url!=state.server) { Text("切换服务器") }
                }
            }
        }
    }
    if(confirm) ConfirmCircleAction("切换服务器后将退出当前账号，需要重新登录。",{confirm=false}) {vm.switchServer(url)}
}
