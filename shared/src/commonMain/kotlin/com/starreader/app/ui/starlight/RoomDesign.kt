package com.starreader.app.ui.starlight

import androidx.compose.ui.graphics.Color

internal enum class Visit(val label:String, val reward:Int, val minutes:Int = 0) {
    HELLO("今日见面",10), BOOK("阅读 10 分钟",15,10), STUDY("阅读 30 分钟",25,30)
}

internal val creamThread = Color(0xffe7c894)
