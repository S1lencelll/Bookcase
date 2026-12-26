package com.starreader.app.ui.reader

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.starreader.app.data.local.CharacterCardEntity
import com.starreader.app.data.local.CharacterEvent
import com.starreader.app.data.repo.CharacterName
import com.starreader.app.data.repo.SplitRequest
import com.starreader.app.ui.theme.StarTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun IdentityEditor(
    vm: ReaderViewModel, card: CharacterCardEntity, people: List<CharacterCardEntity>,
    events: List<CharacterEvent>, split: Boolean, close: () -> Unit, done: (Long) -> Unit
) {
    var picked by remember { mutableStateOf<Long?>(null) }
    val other = people.firstOrNull { it.id == picked }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun save(action: suspend () -> Long) {
        if (saving) return
        saving = true
        scope.launch {
            try { done(action()) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.message ?: "保存失败，请重试" }
            finally { saving = false }
        }
    }
    if (!split) {
        if (other == null) PersonFinder("选择并入的人物",people.filterNot { it.id == card.id }, close) { picked = it }
        else AlertDialog(onDismissRequest = { if (!saving) close() }, title = { Text("确认合并人物？") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("保留「${card.name}」的姓名和分类。将「${other.name}」的别名、经历和对外关系一并移入，原来的两张卡会合成一张。")
                    Text("双方之间的连线会移除。合并后如需分开，要重新选择经历。", color = StarTokens.TextSecondary)
                    error?.let { Text(it,color = MaterialTheme.colorScheme.error) }
                }
            }, confirmButton = { TextButton({
                save { vm.stories.merge(vm.storyBook,card.id,other.id); card.id }
            }, enabled = !saving) { Text("确认合并") } }, dismissButton = { TextButton(close, enabled = !saving) { Text("取消") } })
        return
    }

    val identity = remember(card.name) { CharacterName.of(card.name) }
    val base = identity.base
    var keep by remember { mutableStateOf(identity.label) }
    var name by remember { mutableStateOf(base) }
    var label by remember { mutableStateOf("") }
    var ids by remember { mutableStateOf(setOf<Long>()) }
    var partial by remember { mutableStateOf(false) }
    var excerpt by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    var search by remember { mutableStateOf("") }
    val available = remember(search, events) {
        events.filter { it.detail.contains(search.trim(),true) || it.chapterTitle.contains(search.trim()) ||
            (it.chapterIndex+1).toString() == search.trim() }
    }
    Dialog(onDismissRequest = { if (!saving) close() }) {
        Surface(shape = RoundedCornerShape(24.dp), color = StarTokens.PageBg) {
            Column(Modifier.fillMaxWidth().fillMaxHeight(.87f).padding(16.dp)) {
                Text("拆分人物", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp),
                    contentPadding = PaddingValues(vertical = 12.dp)) {
                    item {
                        Text("给同名人物加上不同的身份标签。选中的经历移入新卡，其他记录留在原卡。", fontSize = 13.sp)
                        OutlinedTextField(keep,{keep=it},Modifier.fillMaxWidth(),singleLine = true,label = { Text("原人物 $base 的身份") })
                        OutlinedTextField(name,{name=it},Modifier.fillMaxWidth(),singleLine = true,label = { Text("新人物姓名") })
                        OutlinedTextField(label,{label=it},Modifier.fillMaxWidth(),singleLine = true,label = { Text("新人物身份") })
                    }
                    item {
                        OutlinedTextField(search,{search=it},Modifier.fillMaxWidth(),singleLine = true,label = { Text("搜索经历或章号") })
                        if (events.size == 1) Text("目前只有一条经历。勾选后，保留要移到新卡的连续文字。", fontSize = 12.sp)
                    }
                    items(available,key = { it.id }) { event ->
                        val checked = event.id in ids
                        Surface(onClick = {
                            ids = if (checked) ids - event.id else ids + event.id
                            partial = events.size == 1 && ids.size == 1
                            excerpt = if (partial) event.detail else ""
                        }, color = if (checked) StarTokens.TintPurple.background else StarTokens.CardBg,shape = RoundedCornerShape(14.dp)) {
                            Column(Modifier.fillMaxWidth().padding(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked,null)
                                    Text("   第 ${event.chapterIndex+1} 章  ${event.chapterTitle}",fontSize = 13.sp)
                                }
                                Text(event.detail,Modifier.padding(top = 6.dp),fontSize = 13.sp,lineHeight = 20.sp)
                                if (checked && ids.size == 1) {
                                    if (events.size > 1) TextButton({
                                        partial = !partial
                                        excerpt = if (partial) event.detail else ""
                                    }) { Text(if (partial) "改为整条移动" else "仅拆出部分文字") }
                                    if (partial) OutlinedTextField(excerpt,{excerpt=it},Modifier.fillMaxWidth(),
                                        label = { Text("仅保留要移走的连续原文") })
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(close,enabled = !saving) { Text("取消") }
                    Button({ error = null; confirm = true },enabled = ids.isNotEmpty() && !saving &&
                        (!partial || excerpt.isNotBlank())) { Text("拆出 ${ids.size} 条") }
                }
            }
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { if (!saving) confirm = false },title = { Text("确认拆分？") },
        text = { Column {
            Text("新建「$name $label」并移入选中的经历。整段独有的连线会一起移动，共用片段和部分文字的连线留在原卡。")
            error?.let { Text(it,color = MaterialTheme.colorScheme.error) }
        } },
        confirmButton = { TextButton({ save { vm.stories.split(vm.storyBook,SplitRequest(card.id,ids,keep,name,label,
            if (partial) excerpt else "")) } },enabled = !saving) { Text("确认拆分") } },
        dismissButton = { TextButton({confirm=false},enabled = !saving) {Text("返回编辑")} })
}
