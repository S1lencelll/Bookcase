package com.starreader.app.ui.profile

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.starreader.app.AppContainer
import kotlinx.coroutines.*

@Composable
internal fun CloudDialog(app:AppContainer,close:()->Unit) {
    val scope=rememberCoroutineScope()
    val me=produceState<com.starreader.app.data.circle.CircleIdentity?>(null) { value=app.circleStore.getIdentity() }.value ?: return
    val config=produceState<com.starreader.app.data.circle.CircleCloudConfig?>(null) { value=app.circleStore.getCloudConfig() }.value ?: return
    val social = com.starreader.app.data.circle.CircleSocial(androidx.compose.ui.platform.LocalContext.current,config,me.userId)
    var running by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var restore by remember { mutableStateOf(false) }
    fun sync(download:Boolean) {
        if(running) return
        running=true
        status=""
        scope.launch {
            try {
                check(app.circleStore.getIdentity().userId==me.userId && app.circleStore.getCloudConfig()==config)
                status=if(download) {
                    val data=app.circleApi.cloud(config,me).getOrThrow()
                    app.repository.restoreCloud(data,app.legadoService).also { social.restore(data) }
                } else {
                    val data=app.repository.exportCloud()
                    app.circleApi.cloud(config,me,social.attach(data)).getOrThrow()
                    "已备份至星光云"
                }
            } catch(e:CancellationException) {throw e}
            catch(e:Exception) {status=e.message?.take(100) ?: "同步失败，请检查书圈连接"}
            finally {running=false;restore=false}
        }
    }
    AlertDialog(onDismissRequest={if(!running) close()},title={Text("星光云同步")},
        text={
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement=Arrangement.spacedBy(12.dp)) {
                if(!me.isJoined) Text("请先在书圈登录，再使用星光云。")
                else if(running) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("正在同步，请稍候…") }
                else if(restore) Text("确认恢复云端的分组、书签和阅读进度？同一本书的进度会被覆盖，阅历按每天较长的记录合并，书圈清单与本机合并。")
                else {
                    Text("备份至 "+config.normalizedBaseUrl,style=MaterialTheme.typography.labelMedium)
                    Text("每次覆盖上一份。包含网络书目录、进度、书签摘录、书源规则、阅历、关注、想读、屏蔽、免打扰及收藏帖。原书文件和登录状态不上传，换机请先导入本地文件。")
                    Button(onClick={sync(false)},modifier=Modifier.fillMaxWidth()) { Text("一键备份到星光云") }
                    OutlinedButton(onClick={restore=true},modifier=Modifier.fillMaxWidth()) { Text("从星光云恢复") }
                    if(status.isNotBlank()) Text(status)
                }
            }
        },confirmButton={if(restore && !running) TextButton(onClick={sync(true)}) {Text("确认恢复")}},
        dismissButton={if(!running) TextButton(onClick={if(restore) restore=false else close()}) {Text(if(restore) "取消" else "关闭")}})
}
