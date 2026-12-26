package com.starreader.mobile

import androidx.compose.ui.window.ComposeUIViewController
import okio.*
import okio.Path.Companion.toPath
import platform.UIKit.UIViewController
import platform.UIKit.UIView
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf

class StarReaderHost(
    platform: StarPlatform, root: String, resources: String, version: String, repository: String,
    private val wallpaper: (String) -> UIView
) {
    private val bridge = Bridge(platform,version,repository)
    private val store = ShelfStore(FileSystem.SYSTEM, root.toPath())
    private val poster = resources.toPath() / "star_tour.jpg"

    fun makeController(): UIViewController = ComposeUIViewController {
        CompositionLocalProvider(LocalVideoPaper provides wallpaper) {
            StarReader(bridge,store,poster)
        }
    }

    fun handle(event: String, data: String) { bridge.post(event,data) }
}

internal val LocalVideoPaper = staticCompositionLocalOf<(String)->UIView> { { UIView() } }
