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


/** Transform only text segments, never image URLs or the cached source document. */
internal fun Content.cleaned(rules:List<Replacement>):Content {
    if(text.isBlank() || rules.none{it.enabled})return this
    val result=StringBuilder()
    val positions=mutableListOf<TextBlock>()
    var start=0
    fun append(end:Int) {
        var value=text.substring(start,end)
        for (rule in rules) {
            if (!rule.enabled || rule.find.isEmpty() || !value.contains(rule.find)) continue
            if(rule.replace.length>rule.find.length) {
                var at=0
                var size=value.length.toLong()
                while(true){
                    val hit=value.indexOf(rule.find,at)
                    if(hit<0)break
                    size+=rule.replace.length-rule.find.length
                    if(size>maxOf(524288L, text.length*2L))problem("净化规则导致正文过长，请调整替换内容")
                    at=hit+rule.find.length
                }
            }
            value=value.replace(rule.find,rule.replace)
        }
        result.append(value)
        if(result.length>maxOf(524288L,text.length*2L))problem("净化结果过长，请调整规则")
        start=end
    }
    for (picture in pictures.sortedBy{it.offset}){
        append(picture.offset.coerceIn(start,text.length))
        positions+=picture.copy(offset=result.length)
    }
    append(text.length)
    return Content(result.toString(),positions).takeIf{it.readable}?:this
}

@Composable internal fun Rules(a:LibraryState) {
    val tab=a.ruleTab
    val list = rememberLazyListState()
    LaunchedEffect(tab) { list.scrollToItem(0) }
    var mode by remember {mutableIntStateOf(-1)}
    var heading by remember {mutableStateOf("")}
    var expression by remember{mutableStateOf("")}
    var sample by rememberSaveable{mutableStateOf("第十二章 深夜来信\n今天的月亮很亮。\n第十三章 星光如昨")}
    val data=a.data
    val isChapter=tab==0
    fun edit(n:Int){
        heading=if(isChapter)data.chapterRules.getOrNull(n)?.name.orEmpty() else data.replacements.getOrNull(n)?.find.orEmpty()
        expression=if(isChapter)data.chapterRules.getOrNull(n)?.pattern.orEmpty() else data.replacements.getOrNull(n)?.replace.orEmpty()
        mode=n
    }
    LazyColumn(state=list,contentPadding=PaddingValues(horizontal=16.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
        item{ StarSegmentedPill(listOf("自定义分章","正文净化"),tab,{a.ruleTab=it}) }
        item{
            PocketMessage(if(isChapter) Icons.AutoMirrored.Rounded.Rule else Icons.Rounded.FindReplace,
                if(isChapter)"仅用于新导入的 TXT。自定义规则优先，保留内置分章和原书进度。"
                else "按顺序替换正文中的固定文字。留空即删除匹配内容，原书和离线缓存保持不变。")
        }
        item{ Button({edit(if(isChapter)data.chapterRules.size else data.replacements.size)},Modifier.fillMaxWidth(),
            enabled=if(isChapter)data.chapterRules.size<50 else data.replacements.size<80){
            Icon(Icons.Rounded.Add,null);Text(if(isChapter)"新建分章规则" else "新建净化规则")
        }}
        if(isChapter)itemsIndexed(data.chapterRules){i,h->
            StarSectionCard{
                ItemRow(Icons.AutoMirrored.Rounded.Rule,h.name,h.pattern){edit(i)}
                Setting(Icons.Rounded.CheckCircle,"启用规则",h.isEnabled){b->
                    if(b && runCatching{Regex(h.pattern)}.isFailure)a.tell("请先修改无效的正则表达式")
                    else a.edit{it.copy(chapterRules=it.chapterRules.mapIndexed{k,v->if(k==i)v.copy(isEnabled=b) else v})}
                }
            }
        } else itemsIndexed(data.replacements){i,r->
            StarSectionCard{
                ItemRow(Icons.Rounded.FindReplace,r.find,"替换为 · "+r.replace.ifBlank{"删除"}){edit(i)}
                Setting(Icons.Rounded.CheckCircle,"启用规则",r.enabled){b->
                    a.edit{it.copy(replacements=it.replacements.mapIndexed{k,v->if(k==i)v.copy(enabled=b) else v})}
                }
            }
        }
        if(!isChapter && data.replacements.isEmpty()) item {
            StarEmptyState(Icons.Rounded.AutoFixHigh,"还没有净化规则","添加常见水印或译名，先在示例文本里查看替换效果。")
        }
        if(isChapter) item {
            StarCaption("内置分章")
            StarSectionCard{
                com.starreader.app.data.repo.ChapterRules.DEFAULT_RULES.forEach{rule->
                    ItemRow(Icons.Rounded.ContentCopy,rule.name,"以此规则为模板"){
                        edit(data.chapterRules.size);heading=rule.name+" · 自定义";expression=rule.pattern
                    }
                }
            }
        }
    }
    if(mode>=0)Sheet(if(isChapter)"分章规则" else "净化规则",{mode=-1}){
        val existing=mode < if(isChapter)data.chapterRules.size else data.replacements.size
        Field(heading,if(isChapter)"规则名称" else "查找文字",{heading=it.take(if(isChapter)50 else 100)})
        Field(expression,if(isChapter)"正则表达式" else "替换文字（可留空）",{expression=it.take(if(isChapter)240 else 200)})
        Field(sample,"示例文本",{sample=it.take(600)},true)
        var preview by remember{mutableStateOf("")}
        LaunchedEffect(sample,expression,heading){
            delay(250)
            preview=withContext(Dispatchers.Default){
                if(!isChapter)if(heading.isBlank())"" else sample.replace(heading,expression).take(400)
                else if(expression.isBlank())"" else runCatching{
                    val rule=Regex(expression)
                    sample.lines().filter{it.length in 1..60 && rule.containsMatchIn(it.trim())}.joinToString("\n").ifBlank{"未找到匹配章节"}
                }.getOrDefault("正则格式有误")
            }
        }
        if(preview.isNotBlank())Text(preview,style=type.bodyMedium,color=colors.primary)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
            if(existing)TextButton({
                if(isChapter)a.edit{it.copy(chapterRules=it.chapterRules.filterIndexed{i,_->i!=mode})}
                else a.edit{it.copy(replacements=it.replacements.filterIndexed{i,_->i!=mode})}
                mode=-1
            }){Text("删除规则",color=colors.error)}
            Button({
                val invalid=isChapter && (expression.isBlank() || runCatching{Regex(expression)}.isFailure)
                if(invalid){a.tell("请输入有效的正则表达式");return@Button}
                if(isChapter){
                    val list=data.chapterRules.toMutableList()
                    val rule=Heading(heading.trim(),expression)
                    if(existing)list[mode]=rule else list.add(rule)
                    a.edit{it.copy(chapterRules=list)}
                }else{
                    val list=data.replacements.toMutableList()
                    val rule=Replacement(heading,expression)
                    if(existing)list[mode]=rule else list.add(rule)
                    a.edit{it.copy(replacements=list)}
                }
                mode=-1
            },enabled=heading.isNotBlank()){Text("保存并启用")}
        }
    }
}
