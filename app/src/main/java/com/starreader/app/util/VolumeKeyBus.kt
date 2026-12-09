package com.starreader.app.util

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

enum class VolumeDirection { UP, DOWN }

/**
 * 轻量音量键事件总线：阅读页激活且允许音量键翻页时拦截音量键，听书时自动放行给系统。
 */
object VolumeKeyBus {
    @Volatile
    var interceptInReader: Boolean = false

    private val _events = MutableSharedFlow<VolumeDirection>(extraBufferCapacity = 4)
    val events: SharedFlow<VolumeDirection> = _events.asSharedFlow()

    fun emit(direction: VolumeDirection) {
        _events.tryEmit(direction)
    }
}
