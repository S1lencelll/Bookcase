@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.circle

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.data.circle.*
import com.starreader.app.ui.circle.CircleUiTokens as StarTokens

private const val FEED_LINES = 6

/** Hosts without a sticker library keep the original, readable text. */
internal typealias CircleInlineRenderer = @Composable (AnnotatedString) -> Pair<AnnotatedString, Map<String, InlineTextContent>>
internal val LocalCircleInline = staticCompositionLocalOf<CircleInlineRenderer> { { it to emptyMap() } }

@Composable
internal fun CirclePreviewText(text: String, maxLines: Int, modifier: Modifier = Modifier,
    color: Color = Color.Unspecified, fontSize: TextUnit = TextUnit.Unspecified,
    style: TextStyle = LocalTextStyle.current) {
    val (body, inline) = LocalCircleInline.current(AnnotatedString(text))
    Text(body, modifier, inlineContent = inline, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        color = color, fontSize = fontSize, style = style)
}

/** Measure actual wrapped lines. Preserve inline member links when the post is opened. */
@Composable
internal fun FeedBody(text: AnnotatedString, fontSize: TextUnit = 15.sp, lineHeight: TextUnit = 23.sp,
    inlineContent: Map<String, InlineTextContent> = emptyMap()) {
    var expanded by rememberSaveable(text.text) { mutableStateOf(false) }
    var overflow by remember(text.text) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        val fade = if (expanded || !overflow) Modifier else Modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                val mask = Brush.verticalGradient(listOf(Color.Black, Color.Black.copy(.08f)),
                    startY = (size.height - lineHeight.toPx() * 1.45f).coerceAtLeast(0f), endY = size.height)
                onDrawWithContent { drawContent(); drawRect(mask, blendMode = BlendMode.DstIn) }
            }
        Text(text, Modifier.fillMaxWidth().then(fade), fontSize = fontSize, lineHeight = lineHeight, inlineContent = inlineContent,
            maxLines = if (expanded) Int.MAX_VALUE else FEED_LINES, overflow = TextOverflow.Clip,
            color = StarTokens.TextPrimary, onTextLayout = { result ->
                overflow = if (expanded) result.lineCount > FEED_LINES else result.didOverflowHeight
            })
        if (overflow) TextButton(onClick = { expanded = !expanded }, Modifier.align(Alignment.CenterHorizontally)) {
            Text(if (expanded) "收起全文" else "展开全文", color = StarTokens.PrimaryDeep)
            Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null,
                Modifier.size(18.dp), tint = StarTokens.PrimaryDeep)
        }
    }
}

@Composable
internal fun TimelinePost(
    post: CirclePost,
    canDelete: Boolean,
    isAdminDelete: Boolean,
    onPin: (() -> Unit)?,
    onClick: () -> Unit,
    onCommentClick: () -> Unit,
    onDeleteClick: () -> Unit,
    book: @Composable () -> Unit,
    body: @Composable () -> Unit,
    media: @Composable () -> Unit,
    reactions: @Composable () -> Unit,
    bookmark: @Composable () -> Unit
) {
    CircleCard(modifier = Modifier.clip(StarTokens.card).clickable(onClickLabel = "查看动态", onClick = onClick), pinned=post.isPinned) {
        Column(
            modifier = Modifier.padding(start = 15.dp, end = 15.dp, top = 13.dp,
                bottom = if (post.preview.isEmpty()) 4.dp else 13.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CirclePostHeader(
                post = post,
                canDelete = canDelete,
                isAdminDelete = isAdminDelete,
                onPin = onPin,
                onDelete = onDeleteClick
            )

            QuoteBlock(post.quoteText,post.bookTitle,post.quoteChapter)
            if (post.bookTitle.isNotBlank()) {
                book()
            } else if (post.cardTag == null) StandaloneTags(post.tags)

            if (post.content.isNotBlank()) {
                body()
            }

            media()
            if (post.spoilerText.isNotBlank()) {
                CircleSpoilerBlock(spoilerText = post.spoilerText)
            }

            if(post.reactions.counts.keys.any { it!="star" }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    for (key in com.starreader.app.data.circle.reactionLabels.keys) {
                        post.reactions.counts[key]?.let { count ->
                            ReactionGlyph(key, Modifier.size(17.dp))
                            Text(" $count  ", color = StarTokens.TextSecondary, fontSize = 12.sp)
                        }
                    }
                }
            }
            // Keep the bookmark at the right edge even when scaled text needs a scrollable action row.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(15.dp)) {
                    reactions()
                    Row(Modifier.clip(StarTokens.inner).heightIn(min = 44.dp)
                        .clickable(role = Role.Button, onClick = onCommentClick).padding(horizontal = 7.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.ChatBubbleOutline, if (post.commentsCount > 0) "评论" else null,
                            tint = StarTokens.TextSecondary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (post.commentsCount > 0) post.commentsCount.toString() else "评论",
                            fontSize = 13.sp, color = StarTokens.TextSecondary)
                    }
                }
                bookmark()
            }
            PreviewComments(post,onCommentClick)
        }
    }
}
