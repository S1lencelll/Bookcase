package com.starreader.mobile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.ui.components.StarCaption
import com.starreader.app.ui.theme.StarGold
import com.starreader.app.ui.theme.StarIndigo
import kotlinx.coroutines.*
import kotlin.time.TimeSource

private val focusLengths = listOf(15, 25, 45, 60)

/** Intentionally not serialised. Leaving the lounge ends the session without a reward. */
internal class PocketFocus(val minutes: Int, val sound: String) {
    val affinity = focusLengths.indexOf(minutes) + 1
    val stars = affinity * 5
    var remaining by mutableIntStateOf(minutes * 60)
        private set
    private var closed = false

    init {
        require(affinity > 0 && sound in listOf("", "loft_rain", "loft_fire"))
    }

    fun cancel() { closed = true }

    suspend fun run(a: LibraryState, finish: (String) -> Unit) {
        a.audio.duringFocus(sound) {
            val start = TimeSource.Monotonic.markNow()
            while (!closed && a.online && a.reader == null && (a.page == Panel.HOME || a.page == Panel.FRIEND)) {
                currentCoroutineContext().ensureActive()
                val left = minutes * 60_000L - start.elapsedNow().inWholeMilliseconds
                if (left <= 0) {
                    closed = true
                    a.studio { it.copy(stars = it.stars + stars, affinity = it.affinity + affinity) }
                    val greeting = com.starreader.app.ui.starlight.CompanionDialogues.focusPraise(
                        a.data.studio.mascot, minutes, a.data.studio.affinity
                    )
                    finish("$greeting  星砂 +$stars · 亲密度 +$affinity")
                    break
                }
                remaining = ((left + 999) / 1000).toInt()
                delay(minOf(1000L, left))
            }
        }
    }
}

@Composable
internal fun PocketFocusEffect(a: LibraryState, session: PocketFocus, stop: () -> Unit, finish: (String) -> Unit) {
    LaunchedEffect(session, a.online) {
        if (!a.online) {
            session.cancel()
            stop()
            return@LaunchedEffect
        }
        try {
            session.run(a, finish)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            a.tell(e.notice())
        } finally {
            // A cancelled job may still be restoring ambience while another timer starts.
            if (isActive) stop()
        }
    }
}

@Composable
internal fun PocketFocusPicker(close: () -> Unit, begin: (PocketFocus) -> Unit) {
    var index by remember { mutableIntStateOf(1) }
    var sound by remember { mutableIntStateOf(0) }
    Sheet("专注陪读", close) {
        StarCaption("专注时长")
        Picker(focusLengths.map { "$it 分钟" }, index) { index = it }
        StarCaption("陪伴声音")
        Picker(listOf("保持当前", "雨声", "壁炉"), sound) { sound = it }
        Text("完成后获得 ${(index + 1) * 5} 星砂和 ${index + 1} 点亲密度。离开伴读阁、切至后台或提前结束将取消本次计时。", style = type.bodyMedium)
        Button({ begin(PocketFocus(focusLengths[index], listOf("", "loft_rain", "loft_fire")[sound])) },
            Modifier.fillMaxWidth()) { Text("开始专注") }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun PocketFocusClock(session: PocketFocus, stop: () -> Unit) {
    val left = session.remaining
    val minutes = left / 60
    val seconds = left % 60
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val dialSize = 66.dp * scale.coerceAtMost(1.4f)
    Surface(Modifier.keepScreenOn(), color = StarIndigo.copy(.9f), contentColor = Color.White, shape = RoundedCornerShape(40.dp)) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(dialSize).clearAndSetSemantics { contentDescription = "专注剩余 $minutes 分 $seconds 秒" },
                contentAlignment = Alignment.Center) {
                Canvas(Modifier.matchParentSize().padding(3.dp)) {
                    val line = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
                    drawCircle(Color.White.copy(.18f), style = line)
                    drawArc(StarGold, -90f, 360f * left / (session.minutes * 60), false, style = line)
                }
                Text("${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}",
                    fontWeight = FontWeight.SemiBold, fontSize = (14f * scale.coerceAtMost(1.4f) / scale).sp, maxLines = 1)
            }
            Spacer(Modifier.width(8.dp))
            FilledTonalButton(stop, shape = CircleShape) { Text("结束专注") }
        }
    }
}
