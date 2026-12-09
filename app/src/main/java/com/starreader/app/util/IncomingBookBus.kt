package com.starreader.app.util

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 接收从 QQ / 微信 / 文件管理器通过「用其他应用打开」或「分享」传入的书籍 Uri。
 */
object IncomingBookBus {
    private val _pendingUris = MutableStateFlow<List<Uri>>(emptyList())
    val pendingUris: StateFlow<List<Uri>> = _pendingUris.asStateFlow()

    fun enqueue(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _pendingUris.value = _pendingUris.value + uris
    }

    fun consumeAll(): List<Uri> {
        val list = _pendingUris.value
        if (list.isNotEmpty()) _pendingUris.value = emptyList()
        return list
    }
}
