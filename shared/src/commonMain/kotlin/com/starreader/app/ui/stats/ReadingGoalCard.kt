package com.starreader.app.ui.stats

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.ui.components.*
import com.starreader.app.ui.theme.*

@Composable
internal fun ReadingGoalCard(
    fraction:Float, today:String, goal:Int, percent:String, streak:Long,
    period:String,time:String,words:String,books:String,booksLabel:String,
    onEdit:()->Unit, onGenerateCard:()->Unit, shareLabel:String="生成阅历名片"
) {
    val progress=fraction.coerceIn(0f,1f)
    NightCard(Modifier.fillMaxWidth(),stars=24,seed=19) {
        Column(Modifier.padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (progress >= 1f) "今日目标已达成" else "今日阅读", color = StarGold,
                        style = MaterialTheme.typography.labelLarge, lineHeight = 18.sp)
                    Spacer(Modifier.height(5.dp))
                    Text(today, color = Color.White,
                        style = MaterialTheme.typography.headlineMedium, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
                    Surface(onClick = { onEdit() }, color = Color.Transparent, shape = RoundedCornerShape(8.dp)) {
                        Row(Modifier.heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("目标 ${goal} 分钟", style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = .9f), modifier = Modifier.weight(1f, fill = false))
                            Spacer(Modifier.width(4.dp))
                            Icon(Icons.Rounded.Edit, "调整目标", Modifier.size(15.dp), tint = Color.White)
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                Box(Modifier.size(96.dp).clip(CircleShape).clickable(onClickLabel = "调整阅读目标") {
                    onEdit()
                }, contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val width = 6.dp.toPx()
                        val pad = 10.dp.toPx()
                        val diameter = size.minDimension - 2 * pad
                        val arc = Size(diameter, diameter)
                        repeat(48) { tick ->
                            rotate(tick * 7.5f) {
                                val major = tick % 6 == 0
                                drawLine(Color.White.copy(alpha = if (major) .9f else .38f),
                                    Offset(center.x, 1.dp.toPx()), Offset(center.x, (if (major) 5 else 3).dp.toPx()),
                                    strokeWidth = 1.dp.toPx(), cap = StrokeCap.Round)
                            }
                        }
                        drawArc(Color.White.copy(alpha = .16f), -90f, 360f, false, Offset(pad, pad), arc,
                            style = Stroke(width, cap = StrokeCap.Round))
                        if (progress > 0f) {
                            drawArc(Brush.sweepGradient(listOf(StarGold, Color.White, StarGold)),
                                -90f, 360f * progress, false, Offset(pad, pad), arc,
                                style = Stroke(width, cap = StrokeCap.Round))
                        }
                    }
                    Text(percent, color = Color.White, style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
            Spacer(Modifier.height(12.dp))
            Column(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .19f), RoundedCornerShape(14.dp))
                .border(.8.dp, Color.White.copy(.16f), RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    GoalStatCell(time, period + "时长", Modifier.weight(1f))
                    GoalStatCell("${streak} 天", "连续打卡", Modifier.weight(1f))
                }
                HorizontalDivider(Modifier.padding(vertical = 10.dp), color = Color.White.copy(.16f))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    GoalStatCell(words, period + "字数", Modifier.weight(1f))
                    GoalStatCell(books,booksLabel, Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(10.dp))
            Surface(onClick = onGenerateCard, modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp), color = Color.White) {
                Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Share, null, Modifier.size(18.dp), tint = StarTokens.PrimaryPurple)
                    Spacer(Modifier.width(8.dp))
                    Text(shareLabel, color = StarTokens.PrimaryPurple, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(20.dp), tint = StarTokens.PrimaryPurple)
                }
            }
        }
    }
}

@Composable
private fun GoalStatCell(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, lineHeight = 16.sp, color = Color.White.copy(alpha = .9f))
        Text(value, style = MaterialTheme.typography.titleMedium, lineHeight = 21.sp, fontWeight = FontWeight.Bold, color = Color.White)
    }
}
