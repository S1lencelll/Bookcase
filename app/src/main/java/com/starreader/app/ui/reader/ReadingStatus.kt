package com.starreader.app.ui.reader

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import java.util.Date

internal fun batteryLevel(level: Int, scale: Int): Int? =
    if (scale <= 0 || level < 0 || level > scale) null else (level * 100L / scale).toInt()

/** A separate layer keeps clock/battery updates out of page measurement and bitmap caches. */
@Composable
internal fun ReadingStatus(color: Color, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    fun now() = DateFormat.getTimeFormat(context).format(Date())
    var time by remember { mutableStateOf(now()) }
    var percent by remember { mutableStateOf<Int?>(null) }
    var charging by remember { mutableStateOf(false) }
    LifecycleStartEffect(context) {
        time = now()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_BATTERY_CHANGED) {
                    percent = batteryLevel(intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
                        intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1))
                    charging = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ==
                        BatteryManager.BATTERY_STATUS_CHARGING
                } else time = now()
            }
        }
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED).apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_LOCALE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            ?.let { receiver.onReceive(context, it) }
        onStopOrDispose { context.unregisterReceiver(receiver) }
    }

    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(time, color = color, fontSize = 11.sp, maxLines = 1, softWrap = false,
            overflow = TextOverflow.Clip, modifier = Modifier.weight(1f, fill = false))
        percent?.let { value ->
            Spacer(Modifier.width(6.dp))
            if (charging) {
                Icon(Icons.Default.Bolt, "充电中", Modifier.size(14.dp), tint = color)
            } else {
                Canvas(Modifier.size(16.dp, 9.dp)) {
                    val stroke = 1.dp.toPx()
                    val width = size.width - stroke * 2
                    drawRoundRect(color, Offset(stroke / 2, stroke / 2),
                        Size(width - stroke, size.height - stroke), CornerRadius(stroke * 2), style = Stroke(stroke))
                    drawRoundRect(color, Offset(width + stroke / 2, size.height * .3f),
                        Size(stroke * 1.5f, size.height * .4f), CornerRadius(stroke))
                    drawRoundRect(color, Offset(stroke * 2, stroke * 2),
                        Size((width - stroke * 4) * value / 100f, size.height - stroke * 4), CornerRadius(stroke))
                }
            }
            Spacer(Modifier.width(3.dp))
            Text("$value%", color = color, fontSize = 11.sp, maxLines = 1)
        }
    }
}
