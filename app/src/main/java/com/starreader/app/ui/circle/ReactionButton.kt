package com.starreader.app.ui.circle

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.unit.*
import com.starreader.app.data.circle.*

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ReactionButton(vm:CircleViewModel,post:CirclePost,toggle:()->Unit) {
    var expanded by remember(post.id) { mutableStateOf(false) }
    val pop by androidx.compose.animation.core.animateFloatAsState(if(post.isLikedByMe) 1.16f else 1f,
        androidx.compose.animation.core.spring(dampingRatio=.45f),label="reaction")
    val haptic=androidx.compose.ui.platform.LocalHapticFeedback.current
    val counts=post.reactions.counts
    val popular=counts.keys.sortedByDescending { counts[it] }.take(2)
    Box {
        Row(Modifier.clip(CircleShape).heightIn(min=42.dp).combinedClickable(
            onClickLabel=if(post.isLikedByMe) "取消回应" else "送星光",
            onClick=toggle,onLongClickLabel="选择表情",onLongClick={
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                expanded=true
            }).padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically) {
            val symbols=if(post.isLikedByMe) listOf(post.reactions.mine ?: "star") else popular.ifEmpty { listOf("star") }
            Text(symbols.joinToString("") { reactionLabels[it].orEmpty() },Modifier.scale(pop),fontSize=15.sp)
            Text(if(post.likesCount>0) "  ${post.likesCount}" else "  星光",fontSize=12.sp,
                color=if(post.isLikedByMe) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded,{expanded=false}) {
            Text("选择回应",Modifier.padding(start=16.dp,top=4.dp),style=MaterialTheme.typography.labelMedium)
            Row { reactionLabels.forEach { (key,label) ->
                TextButton(onClick={expanded=false;vm.toggleLike(post,key)}) {
                    Column(horizontalAlignment=Alignment.CenterHorizontally) {
                        Text(label+" "+(counts[key] ?: 0))
                        Text(when(key) { "fire"->"神作"; "laugh"->"笑死"; "tear"->"泪目"; else->"星光" },fontSize=12.sp)
                    }
                }
            } }
        }
    }
}
