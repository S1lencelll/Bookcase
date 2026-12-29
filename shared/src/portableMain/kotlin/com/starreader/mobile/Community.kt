package com.starreader.app.ui.circle

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.starreader.mobile.*
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus
import kotlinx.serialization.json.jsonObject

internal val LocalCommunity = staticCompositionLocalOf<LibraryState?> { null }

@Composable
internal fun CirclePhoto(image:Any, modifier:Modifier) {
    val a = LocalCommunity.current ?: return
    val url = image as? String ?: return
    key(a, url) {
        val bitmap by produceState<ImageBitmap?>(null) {
            a.watchAvatar(url) { value = it }
        }
        bitmap?.let { Image(it,"自定义头像",modifier, contentScale=ContentScale.Crop) }
    }
}

internal fun decodeReadingWeek(raw:String):ReadingWeek {
    val v=codec.parseToJsonElement(raw).jsonObject
    require(v.flag("optIn"))
    return ReadingWeek(v.str("week"),v.long("readSec",-1),v.long("listenSec",-1),v.int("streak",-1))
}

internal val LocalDate.mondayOfWeek get() = plus(1-dayOfWeek.isoDayNumber,DateTimeUnit.DAY)

internal fun ReadingWeek.Companion.key(date:LocalDate):String {
    val monday=date.mondayOfWeek
    val year=monday.plus(3,DateTimeUnit.DAY).year
    val first=LocalDate(year,1,4).mondayOfWeek
    return "$year-W" + (1+(monday.toEpochDays()-first.toEpochDays())/7).toString().padStart(2,'0')
}

internal fun Library.weekTotals(date:LocalDate = moment().date):ReadingWeek {
    val week = date.mondayOfWeek
    val logs = (0 until date.dayOfWeek.isoDayNumber).mapNotNull { diary[week.plus(it,DateTimeUnit.DAY).toString()] }
    val read=logs.sumOf { (it.seconds - it.listening).coerceAtLeast(0) }
    val play=logs.sumOf { it.listening.coerceAtLeast(0) }
    return ReadingWeek(ReadingWeek.key(date), read.coerceAtMost(604800),play.coerceAtMost(604800),streak(date))
}

internal fun weekLabel(date:LocalDate):String {
    val monday = date.mondayOfWeek
    fun pretty(d:LocalDate) = "${d.month.ordinal+1} 月 ${d.day} 日"
    return pretty(monday)+" – "+pretty(monday.plus(6,DateTimeUnit.DAY))
}
