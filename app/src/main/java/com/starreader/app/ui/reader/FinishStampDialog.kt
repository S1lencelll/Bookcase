package com.starreader.app.ui.reader

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.starreader.app.ui.theme.StarGradient
import com.starreader.app.ui.theme.StarGold

/**
 * 「星光通关盖章」：进度首次 ≥95% 时弹出，给书打分 + 写短评。
 */
@Composable
fun FinishStampDialog(
    bookTitle: String,
    rating: Int,
    review: String,
    onRatingChange: (Int) -> Unit,
    onReviewChange: (String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface) {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(22.dp)) {
                // 顶部「盖章」徽记
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .background(StarGradient),
                    contentAlignment = Alignment.Center
                ) {
                    Text("🏮", fontSize = 24.sp)
                }

                Spacer(Modifier.height(12.dp))
                Text("星光通关盖章", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "《$bookTitle》读完了，给这段旅程留个印记吧",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (1..5).forEach { index ->
                        Text(
                            if (index <= rating) "★" else "☆",
                            fontSize = 26.sp,
                            color = if (index <= rating) StarGold else MaterialTheme.colorScheme.outline,
                            modifier = Modifier
                                .clickable { onRatingChange(index) }
                                .padding(2.dp)
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = review,
                    onValueChange = onReviewChange,
                    placeholder = { Text("写句短评（可留空）", fontSize = 12.sp) },
                    minLines = 3,
                    maxLines = 5,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) { Text("稍后再说", fontSize = 12.sp) }
                    Spacer(Modifier.width(4.dp))
                    Surface(
                        onClick = onSave,
                        shape = RoundedCornerShape(18.dp),
                        color = StarGold
                    ) {
                        Text(
                            "盖章收藏",
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp)
                        )
                    }
                }
            }
        }
    }
}
