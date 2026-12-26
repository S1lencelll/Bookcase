package com.starreader.app.data.music

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.os.Handler
import android.os.Looper
import android.service.media.MediaBrowserService
import androidx.annotation.MainThread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class BrowserState(
    val loading: Boolean = false, val error: String = "",
    val path: List<String> = emptyList(), val items: List<BrowserSong> = emptyList()
)

internal data class BrowserSong(
    val id: String, val title: String, val artist: String = "",
    val playable: Boolean = false, val folder: Boolean = false
)

internal fun browserSongs(children: List<MediaBrowser.MediaItem>): List<BrowserSong> {
    val byId = linkedMapOf<String, BrowserSong?>()
    for (item in children) {
        val id = item.mediaId?.takeIf { it.isNotBlank() } ?: continue
        if (!item.isPlayable && !item.isBrowsable) continue
        val description = item.description
        val title = description.title?.toString()?.trim().orEmpty()
        val song = BrowserSong(id, title.ifBlank { if (item.isBrowsable) "未命名目录" else "未命名歌曲" },
            description.subtitle?.toString()?.trim().orEmpty(), item.isPlayable, item.isBrowsable)
        // Repeated identical entries are harmless. Conflicting permission flags or songs are ambiguous.
        byId[id] = if (id in byId && byId[id] != song) null else song
    }
    return byId.values.filterNotNull()
}

/** Only traverse folders returned by this connection. IDs never survive a disconnect. */
internal class CloudBrowser(ctx: Context) {
    private val context = ctx.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val output = MutableStateFlow(BrowserState())
    val state: StateFlow<BrowserState> = output.asStateFlow()
    private val folders = mutableListOf<BrowserSong>()
    private var browser: MediaBrowser? = null
    private var controller: MediaController? = null
    private var subscription: MediaBrowser.SubscriptionCallback? = null
    private var subscribedId: String? = null
    private var generation = 0L

    private companion object {
        const val PACKAGE = "com.netease.cloudmusic"
        const val DENIED = "请开启网易云联动，并在系统设置中允许通知使用权"
        const val UNAVAILABLE = "网易云暂未开放音乐目录，可在网易云播放后使用联动"
        const val LOST = "网易云目录连接已断开，请刷新后再试"
    }

    private val timeout = Runnable { fail("网易云目录响应超时，请打开网易云后刷新") }
    private val checkAccess = object : Runnable {
        override fun run() {
            if (browser != null && allowed()) handler.postDelayed(this, 2_000)
        }
    }

    private fun allowed(): Boolean {
        val linked = CloudSession.state.value
        if (linked.enabled && linked.authorized && CloudSession.authorized(context)) return true
        fail(DENIED)
        return false
    }

    @Suppress("DEPRECATION")
    private fun findService(): ComponentName? {
        val query = Intent(MediaBrowserService.SERVICE_INTERFACE).setPackage(PACKAGE)
        val service = context.packageManager.queryIntentServices(query, 0).mapNotNull { it.serviceInfo }
            .firstOrNull {
                it.packageName == PACKAGE && it.exported && it.enabled && it.applicationInfo.enabled &&
                    (it.permission.isNullOrBlank() || context.checkSelfPermission(it.permission) == PackageManager.PERMISSION_GRANTED)
            } ?: return null
        return ComponentName(PACKAGE, service.name)
    }

    @MainThread
    fun start() {
        close()
        if (!allowed()) return
        val component = runCatching { findService() }.getOrNull() ?: return fail(UNAVAILABLE)
        val attempt = generation
        val callback = object : MediaBrowser.ConnectionCallback() {
            override fun onConnected() {
                if (attempt != generation || !allowed()) return
                try {
                    val client = requireNotNull(browser)
                    check(client.isConnected && client.serviceComponent == component)
                    val remote = MediaController(context, client.sessionToken)
                    check(remote.packageName == PACKAGE)
                    val root = client.root
                    check(root.isNotBlank())
                    controller = remote
                    CloudSession.browser(context, client.sessionToken)
                    if (!allowed()) return
                    folders.add(BrowserSong(root, "", folder = true))
                    load()
                } catch (_: RuntimeException) { fail(UNAVAILABLE) }
            }
            override fun onConnectionFailed() { if (attempt == generation) fail(UNAVAILABLE) }
            override fun onConnectionSuspended() { if (attempt == generation) fail(LOST) }
        }
        output.value = BrowserState(loading = true)
        try {
            browser = MediaBrowser(context, component, callback, null)
            handler.postDelayed(timeout, 10_000)
            handler.postDelayed(checkAccess, 2_000)
            browser?.connect()
        } catch (_: RuntimeException) { fail(UNAVAILABLE) }
    }

    private fun unsubscribe() {
        handler.removeCallbacks(timeout)
        subscription = null
        subscribedId?.let { runCatching { browser?.unsubscribe(it) } }
        subscribedId = null
    }

    private fun load() {
        unsubscribe()
        val id = folders.last().id
        val path = folders.drop(1).map { it.title }
        output.value = BrowserState(loading = true, path = path)
        val callback = object : MediaBrowser.SubscriptionCallback() {
            override fun onChildrenLoaded(parentId: String, children: MutableList<MediaBrowser.MediaItem>) {
                if (subscription !== this || parentId != id || !allowed()) return
                handler.removeCallbacks(timeout)
                try {
                    output.value = BrowserState(path = path, items = browserSongs(children))
                } catch (_: RuntimeException) { onError(parentId) }
            }

            override fun onError(parentId: String) {
                if (subscription !== this || parentId != id || !allowed()) return
                if (path.isEmpty()) return fail(UNAVAILABLE)
                unsubscribe()
                output.value = BrowserState(path = path, error = "网易云未能打开这个目录，请返回后重试")
            }
        }
        subscription = callback
        subscribedId = id
        handler.postDelayed(timeout, 10_000)
        try {
            requireNotNull(browser).subscribe(id, callback)
        } catch (_: RuntimeException) { callback.onError(id) }
    }

    @MainThread
    fun enter(node: BrowserSong) {
        if (!allowed() || !node.folder || output.value.items.none { it === node }) return
        if (folders.any { it.id == node.id }) {
            output.value = output.value.copy(error = "这个目录已经打开了，请选择其他目录")
            return
        }
        folders.add(node)
        load()
    }

    @MainThread
    fun back(): Boolean {
        if (folders.size <= 1 || !allowed()) return false
        folders.removeAt(folders.lastIndex)
        load()
        return true
    }

    @MainThread
    fun play(node: BrowserSong): String? {
        if (!allowed()) return DENIED
        if (!node.playable || output.value.items.none { it === node }) return "请在当前网易云目录中重新选择歌曲"
        return try {
            val client = requireNotNull(browser)
            val remote = requireNotNull(controller)
            check(client.isConnected && client.serviceComponent.packageName == PACKAGE)
            check(remote.packageName == PACKAGE && remote.sessionToken == client.sessionToken)
            remote.transportControls.playFromMediaId(node.id, android.os.Bundle())
            null
        } catch (_: RuntimeException) {
            fail(LOST)
            LOST
        }
    }

    private fun fail(message: String) {
        close()
        output.value = BrowserState(error = message)
    }

    @MainThread
    fun close() {
        generation++
        handler.removeCallbacks(checkAccess)
        unsubscribe()
        folders.clear()
        val old = browser
        browser = null
        runCatching { old?.disconnect() }
        if (controller != null) {
            controller = null
            CloudSession.browser(context, null)
        }
        output.value = BrowserState()
    }
}
