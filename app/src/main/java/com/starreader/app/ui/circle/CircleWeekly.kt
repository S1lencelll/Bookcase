package com.starreader.app.ui.circle

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.starreader.app.data.circle.CircleProfile
import com.starreader.app.ui.circle.CircleUiTokens as T
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter

internal fun rankedWeek(profiles: List<CircleProfile>, uidBlockList: Set<String>, date: LocalDate): List<Pair<CircleProfile, ReadingWeek>> {
    val week = ReadingWeek.key(date)
    return rankedWeek(profiles,uidBlockList,week)
}

@Composable
internal fun WeeklyBoard(
    state: CircleUiState, blocked: Set<String>, uid: String, send: (CircleProfile) -> Unit,
    sync: (Boolean) -> Unit, refresh: () -> Unit, close: () -> Unit
) {
    val monday = LocalDate.now().with(DayOfWeek.MONDAY)
    val dates = remember(monday) {
        val format = DateTimeFormatter.ofPattern("M 月 d 日")
        monday.format(format) + " – " + monday.plusDays(6).format(format)
    }
    RankingTable(ReadingWeek.key(monday),dates,state.weekState(),blocked,uid,send,sync,refresh,close)
}
