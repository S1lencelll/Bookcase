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

import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.KeyboardType

internal fun isNewer(local:String, remote:String):Boolean {
    fun parts(text:String):List<Int>? {
        val raw=text.removePrefix("v")
        if(!Regex("\\d+(?:\\.\\d+){1,2}").matches(raw))return null
        return raw.split('.').map{it.toIntOrNull() ?: return null}
    }
    val before=parts(local) ?: return false
    val after=parts(remote) ?: return false
    for(n in 0..2) {
        val a=before.getOrElse(n){0}
        val b=after.getOrElse(n){0}
        if(a!=b)return b>a
    }
    return false
}

internal fun updateTag(local:String, result:JsonObject):String? {
    val tag=result.str("tag_name")
    if(result.flag("draft") || result.flag("prerelease") || !isNewer(local,tag))return null
    return tag.takeIf { result.rows("assets").any{ row->
        row.str("name")=="StarReader-$tag-unsigned.ipa" && row.str("state")=="uploaded" && row.long("size")>0
    } }
}

private val repositoryName=Regex("[A-Za-z0-9_-]+/[A-Za-z0-9_.-]+")
internal suspend fun LibraryState.checkVersion(silent:Boolean=false){
    val repo=bridge.repository
    if(!repo.matches(repositoryName)){if(!silent)tell("当前构建没有关联 GitHub 仓库");return}
    val data=bridge.read("https://api.github.com/repos/$repo/releases/latest")
    val tag=updateTag(bridge.version,codec.parseToJsonElement(data).jsonObject)
    if(tag!=null)update=tag else if(!silent)tell("暂未发现新版 iOS 安装包")
}

@Composable
internal fun TourPreview(a:LibraryState) {
    val poster=artwork(a,null,"@tour")
    if(poster!=null)com.starreader.app.ui.main.TourCard(poster){a.tour()}
    else NightCard(Modifier.fillMaxWidth().aspectRatio(16f/9f).clickable{a.tour()}) {
        Text("观看星阅介绍",Modifier.align(Alignment.Center))
    }
}

@Composable
internal fun Profile(a:LibraryState) {
    val page=a.page
    val p=a.prefs
    if(page==Panel.ART){Artwork(a);return}
    if(page==Panel.WORKSHOP){Workshop(a);return}
    if(page==Panel.PROFILE){UserHome(a);return}
    if(page==Panel.CHAT){ChatRoom(a);return}
    if(page==Panel.BEAT){Rhythm(a);return}
    if(page==Panel.FRIEND || page==Panel.HOME || page==Panel.MUSIC){Studio(a);return}
    val title = when(page){
        Panel.CLOUD->"星光云同步";Panel.RULES->"分章与正文净化";Panel.SPEECH->"听书引擎设置"
        Panel.NOTES->"金句笔记";Panel.HISTORY->"阅读与播放足迹";Panel.WORKSHOP->"主题工坊"
        Panel.SETTINGS->"阅读与听书";Panel.DOWNLOADS->"下载管理";Panel.BACKUP->"备份与恢复"
        Panel.ABOUT->"关于星阅";Panel.AI->"AI 伴读";else->"我的"
    }
    Bar(title,if(page==Panel.PROFILE)null else a::back){
        when(page){
            Panel.PROFILE -> StarAction(Icons.Rounded.Settings,"阅读与听书"){a.panel(Panel.SETTINGS)}
            Panel.NOTES -> StarAction(Icons.Rounded.IosShare,"导出 Markdown",enabled=a.data.marks.isNotEmpty()){a.export(true)}
            else -> Unit
        }
    }
    when(page){
        Panel.NOTES-> Notes(a)
        Panel.HISTORY->History(a)
        Panel.DOWNLOADS->Downloads(a)
        Panel.CLOUD->CloudScreen(a)
        Panel.RULES->Rules(a)
        Panel.SETTINGS,Panel.SPEECH->PreferencesScreen(a)
        Panel.AI->AssistantSettings(a)
        else-> LazyColumn(state=com.starreader.app.ui.main.rememberTabListState(),contentPadding=PaddingValues(horizontal=16.dp,vertical=6.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
            if(page==Panel.BACKUP){
                item{ StarCaption("本地备份") }
                item{ StarSectionCard{
                    ItemRow(Icons.Rounded.UploadFile,"导出书架记录","分组、进度、书签与每日阅读时长"){a.export(false)}
                    StarIndentedDivider()
                    ItemRow(Icons.Rounded.FileOpen,"从文件恢复","兼容星阅 v1 书架备份",StarTokens.TintBlue){a.native("import",json("type" to "backup"))}
                }}
                item{ PocketMessage(Icons.Rounded.Info,"换设备时，先导入相同书籍，再恢复记录。备份含阅读摘录，不含原书、账号或密钥，请妥善保管。") }
                item{ StarSectionCard {
                    ItemRow(Icons.Rounded.Cloud,"星光云同步","通过书圈账号跨设备同步",StarTokens.TintMint){a.panel(Panel.CLOUD)}
                }}
            }else if(page==Panel.ABOUT){
                item{ TourPreview(a) }
                item{ Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    Text("星阅",style=type.titleLarge,fontWeight=FontWeight.SemiBold)
                    InfoPill("iOS ${a.bridge.version}")
                }}
                if(a.bridge.repository.matches(repositoryName)) item{
                    val url="https://github.com/${a.bridge.repository}"
                    StarSectionCard {
                        ItemRow(Icons.Rounded.SystemUpdate,"检查更新","仅在新版 IPA 可用时提醒"){a.launch("检查更新"){a.checkVersion()}}
                        StarIndentedDivider()
                        Setting(Icons.Rounded.Notifications,"自动检查新版本",p.checkUpdate){b->a.settings{it.copy(checkUpdate=b)}}
                        StarIndentedDivider()
                        ItemRow(Icons.Rounded.Code,"项目主页",a.bridge.repository){a.native("open",json("url" to url))}
                        StarIndentedDivider()
                        ItemRow(Icons.Rounded.ContentCopy,"复制 AltStore 订阅地址","请确认最新发布页已包含 altstore.json"){
                            a.launch{
                                val feed="$url/releases/latest/download/altstore.json"
                                val result=codec.parseToJsonElement(a.bridge.read("https://api.github.com/repos/${a.bridge.repository}/releases/latest")).jsonObject
                                if(result.rows("assets").none{it.str("name")=="altstore.json"})problem("最新版本还没有提供订阅文件")
                                a.bridge.call("copy",json("text" to feed));a.tell("已复制订阅地址")
                            }
                        }
                    }
                }
                item{PocketMessage(Icons.Rounded.Info,"个人签名版由你自行安装和续签。更新前建议导出书架记录，并使用同一 Apple ID 覆盖安装。")}
            }
        }
    }
}

@Composable private fun PreferencesScreen(a:LibraryState) {
    val p=a.prefs
    var choose by remember { mutableIntStateOf(0) }
    var voices by remember {mutableStateOf<List<JsonObject>>(emptyList())}
    val voiceOnly=a.page==Panel.SPEECH
    LaunchedEffect(Unit){ a.launch{voices=a.bridge.call("voices").rows("items")} }
    fun title(id:String) = voices.find{it.str("id")==id}?.str("name") ?: "系统默认"
    LazyColumn(contentPadding=PaddingValues(horizontal=16.dp,vertical=6.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        if(!voiceOnly)item{ com.starreader.app.ui.profile.LookPicker(p.appearance){n->a.settings{it.copy(appearance=n)}} }
        if(!voiceOnly)item{ StarSectionCard{
            if (!a.bridge.desktop) {
                Setting(Icons.Rounded.Schedule,"阅读时显示时间和电量",p.showStatus){b->a.settings{it.copy(showStatus=b)}}
                Setting(Icons.Rounded.SwipeVertical,"小说滚动阅读",p.scroll){b->a.settings{it.copy(scroll=b)}}
                Setting(Icons.Rounded.ViewDay,"漫画条漫模式",p.comicStrip){b->a.settings{it.copy(comicStrip=b)}}
            }
            Setting(Icons.Rounded.SkipNext,"连续播放",p.autoNext,"听书和影音结束后自动播放下一节"){b->a.settings{it.copy(autoNext=b)}}
        }}
        item{ StarCaption("系统朗读") }
        item{
            StarSectionCard{
                ItemRow(Icons.Rounded.RecordVoiceOver,"旁白音色",title(p.narrator)){choose=1}
                StarIndentedDivider()
                Setting(Icons.Rounded.People,"对话使用另一种音色",p.dialogue){b->a.settings{it.copy(dialogue=b)}}
                if(p.dialogue)ItemRow(Icons.Rounded.VoiceChat,"对话音色",title(p.dialogVoice)){choose=2}
                if(p.dialogue) {
                    Setting(Icons.Rounded.People,"多角色配音",p.speechMultiRole,
                        "按说话提示分配音色，具名角色会从已选声线中固定选用一种。"){b->a.settings{it.copy(speechMultiRole=b)}}
                    if(p.speechMultiRole) characterRoles.forEachIndexed { index, role ->
                        val voice = p.speechActors[role.name]
                        ItemRow(Icons.Rounded.VoiceChat,role.label,if(voice.isNullOrBlank())"跟随对话音色" else title(voice)){
                            choose = index + 3
                        }
                    }
                }
                Setting(Icons.Rounded.GraphicEq,"标点韵律与停顿",p.expressive){b->a.settings{it.copy(expressive=b)}}
                if(p.expressive) {
                    Column(Modifier.padding(horizontal=16.dp)) {
                        Text("情绪强度",style=type.labelLarge)
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            emotionStrengths.forEachIndexed { i, label ->
                                FilterChip(p.speechStyle==i, {a.settings{it.copy(speechStyle=i)}}, {Text(label)})
                            }
                        }
                    }
                }
                Column(Modifier.padding(16.dp)){
                    StarAdjustment("语速", "${(p.speechRate*100).toInt()}%", p.speechRate,
                        {n->a.settings{it.copy(speechRate=n)}},valueRange=.6f..1.6f,steps=19,reference=1f)
                }
            }
        }
        item{
            StarSectionCard{
                Column(Modifier.padding(16.dp)){
                    Text("默认播放速度",style=type.titleMedium)
                    val rates=listOf(.75f,1f,1.25f,1.5f,2f)
                    Row(Modifier.fillMaxWidth().padding(top=8.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                        rates.forEach { rate ->
                            val active = p.playRate == rate
                            Surface(onClick={a.settings{it.copy(playRate=rate)}},modifier=Modifier.weight(1f)
                                .semantics { selected=active },shape=RoundedCornerShape(12.dp),
                                color=if(active)colors.primary else colors.surface,
                                contentColor=if(active)colors.onPrimary else colors.onSurface,
                                border=BorderStroke(StarTokens.BorderWidth,if(active)colors.primary else colors.outlineVariant)){
                                Box(Modifier.heightIn(min=44.dp),contentAlignment=Alignment.Center){
                                    Text(rate.toString().removeSuffix(".0")+"×",style=type.labelMedium,maxLines=1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    val role=characterRoles.getOrNull(choose-3)
    if(choose!=0)Sheet(role?.label ?: if(choose==1)"旁白音色" else "对话音色",{choose=0}){
        val current=if(role!=null)p.speechActors[role.name].orEmpty() else if(choose==1)p.narrator else p.dialogVoice
        (listOf(json("name" to if(role==null)"系统默认" else "跟随对话音色"))+voices).forEach { row->
            val id=row.str("id")
            ItemRow(if(id==current)Icons.Rounded.CheckCircle else Icons.Rounded.Headphones,row.str("name"),row.str("language").ifEmpty{null}){
                if(role!=null)a.settings { old ->
                    old.copy(speechActors=if(id.isBlank())old.speechActors-role.name else old.speechActors+(role.name to id))
                }else if(choose==1)a.settings{it.copy(narrator=id)}else a.settings{it.copy(dialogVoice=id)}
                choose=0
            }
        }
    }
}

@Composable internal fun PrivateField(value:String,label:String,change:(String)->Unit) {
    var visible by remember {mutableStateOf(false)}
    OutlinedTextField(value,change,Modifier.fillMaxWidth(),singleLine=true,shape=RoundedCornerShape(15.dp),
        label={Text(label)},colors=pocketFieldColors(),trailingIcon={IconButton({visible=!visible}) { Icon(if(visible)Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
            if(visible)"隐藏" else "显示") }},keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(keyboardType=KeyboardType.Password),
        visualTransformation=if(visible)VisualTransformation.None else PasswordVisualTransformation())
}
