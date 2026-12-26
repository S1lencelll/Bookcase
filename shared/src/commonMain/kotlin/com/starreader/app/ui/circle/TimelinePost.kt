@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.app.ui.circle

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.data.circle.*
import com.starreader.app.ui.circle.CircleUiTokens as StarTokens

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
    CircleCard(modifier = Modifier.clickable(onClick = onClick), pinned=post.isPinned) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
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
            } else StandaloneTags(post.tags)

            if (post.content.isNotBlank()) {
                body()
            }

            media()
            if (post.spoilerText.isNotBlank()) {
                CircleSpoilerBlock(spoilerText = post.spoilerText)
            }

            if(post.reactions.counts.keys.any { it!="star" }) {
                Text(com.starreader.app.data.circle.reactionLabels.mapNotNull { (key,emoji) ->
                    post.reactions.counts[key]?.let { "$emoji $it" }
                }.joinToString("   "), color=StarTokens.TextSecondary,fontSize=12.sp)
            }
            HorizontalDivider(thickness = 0.5.dp, color = StarTokens.DividerColor)

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                reactions()

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .heightIn(min=40.dp).clickable(onClick = onCommentClick)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChatBubbleOutline,
                        contentDescription = "评论",
                        tint = StarTokens.TextMuted,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (post.commentsCount > 0) "${post.commentsCount}" else "评论",
                        fontSize = 12.5.sp,
                        color = StarTokens.TextSecondary
                    )
                }
                Spacer(Modifier.weight(1f))
                bookmark()
            }
            PreviewComments(post,onCommentClick)
        }
    }
}
