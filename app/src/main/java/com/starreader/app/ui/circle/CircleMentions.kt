package com.starreader.app.ui.circle

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.starreader.app.data.circle.CircleProfile
import com.starreader.app.ui.circle.CircleUiTokens as T

internal fun mediaTags(old:Set<String>,kind:String):Set<String> =
    (listOf(kind).filter { it.isNotBlank() } + (old-"漫画"-"番剧")).distinct().take(4).toSet()

@Composable
internal fun WorkTabs(current:Int,select:(Int)->Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        listOf("小说","漫画","追番").forEachIndexed { index,label ->
            FilterChip(current==index,{select(index)},label={Text(label)})
        }
    }
}

// 重名无法从历史纯文本中消歧，避免将通知误发给同名圈友。
private fun unique(people:Collection<CircleProfile>) = people.filter { !it.removed && it.nickname.isNotBlank() }
    .groupBy { it.nickname }.values.mapNotNull { it.singleOrNull() }.sortedByDescending { it.nickname.length }

private fun mentions(text:String,people:Collection<CircleProfile>): List<Pair<IntRange,CircleProfile>> {
    if ('@' !in text) return emptyList()
    val names=unique(people)
    return text.indices.filter { text[it]=='@' && (it==0 || !text[it-1].isLetterOrDigit()) }.mapNotNull { start ->
        val profile=names.firstOrNull {
            val end=start+1+it.nickname.length
            text.startsWith(it.nickname,start+1) && (end==text.length || !text[end].isLetterOrDigit())
        } ?: return@mapNotNull null
        (start..start+profile.nickname.length) to profile
    }
}

internal fun mentionMembers(text:String,people:Collection<CircleProfile>) =
    mentions(text,people).map { it.second }.distinctBy {it.userId}.take(10)

@Composable
internal fun MentionSuggestions(text:String,update:(String)->Unit) {
    val start=text.lastIndexOf('@')
    if(start<0 || (start>0 && text[start-1].isLetterOrDigit())) return
    val term=text.substring(start+1)
    if(term.length>32 || term.any {it.isWhitespace()}) return
    val rows=unique(LocalCircleMembers.current.values).filter {it.nickname.contains(term,true)}.take(12)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        rows.forEach { p ->
            AssistChip(onClick={update(text.take(start)+"@"+p.nickname+" ")},label={Text("@"+p.nickname)})
        }
    }
}

@Composable
internal fun MentionText(text:String) {
    val people=LocalCircleMembers.current
    val open=LocalOpenCircleCard.current
    val tint=T.PrimaryDeep
    val annotated=remember(text,people,open,tint) {
        buildAnnotatedString {
            append(text)
            for((range,p) in mentions(text,people.values)) {
                addStyle(SpanStyle(color=tint,fontWeight=FontWeight.SemiBold),range.first,range.last+1)
                addLink(LinkAnnotation.Clickable(p.userId){open(p)},range.first,range.last+1)
            }
        }
    }
    Text(annotated,fontSize=14.sp,lineHeight=22.sp,color=T.TextPrimary)
}
