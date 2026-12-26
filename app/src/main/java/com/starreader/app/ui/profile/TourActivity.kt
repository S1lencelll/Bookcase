package com.starreader.app.ui.profile

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.starreader.app.ui.anime.CinemaEngine
import com.starreader.app.ui.main.StarTour
import com.starreader.app.ui.theme.StarReaderTheme
import kotlinx.coroutines.delay

/** A separate player keeps the tour out of anime history, favourites and watch rooms. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class TourActivity : ComponentActivity() {
    private var player by mutableStateOf<ExoPlayer?>(null)
    private var error by mutableStateOf(false)
    private var route by mutableIntStateOf(0)
    private var resumeAt by mutableLongStateOf(0L)
    private var playing = true
    private var controls by mutableStateOf(true)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        resumeAt = state?.getLong("position") ?: 0L
        playing = state?.getBoolean("playing", true) ?: true
        setContent {
            StarReaderTheme(darkTheme = true) {
                val active = player
                val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
                    android.content.res.Configuration.ORIENTATION_LANDSCAPE
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    if (active != null) {
                        AndroidView(
                            onReset = null,
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                                    setControllerVisibilityListener(PlayerView.ControllerVisibilityListener {
                                        controls = it == android.view.View.VISIBLE
                                    })
                                    setFullscreenButtonClickListener {
                                        requestedOrientation = if (it) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                            else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                                    }
                                }
                            },
                            update = {
                                it.player = active
                                it.setFullscreenButtonState(landscape)
                            },
                            onRelease = { it.player = null },
                            modifier = Modifier.fillMaxSize()
                        )
                        LaunchedEffect(active, route) {
                            var lastPosition = active.currentPosition
                            var waiting = 0
                            while (!error && active === player) {
                                delay(500)
                                if (active !== player) break
                                if (active.isPlaying && active.currentPosition != lastPosition) {
                                    lastPosition = active.currentPosition
                                    resumeAt = lastPosition
                                }
                                waiting = if (active.playWhenReady && active.playbackState == Player.STATE_BUFFERING)
                                    waiting + 1 else 0
                                if (active.playerError != null || waiting >= 16) {
                                    val next = route + 1
                                    resumeAt = active.currentPosition.coerceAtLeast(0L)
                                    playing = active.playWhenReady
                                    active.stop()
                                    if (next < StarTour.routes.size) play(active, next)
                                    else error = true
                                    break
                                }
                            }
                        }
                    }
                    if (error) Column(
                        Modifier.align(Alignment.Center).background(Color.Black.copy(.85f)).padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("暂时无法播放，请检查网络", color = Color.White)
                        Spacer(Modifier.height(12.dp))
                        Button({ active?.let { play(it, 0) } }) { Text("重新连接") }
                    }
                    if (controls || error) Row(
                        Modifier.safeDrawingPadding().padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton({ finish() }) { Icon(Icons.Rounded.Close, "返回", tint = Color.White) }
                        Text(StarTour.title, color = Color.White)
                    }
                }
            }
        }
    }

    private fun play(p: ExoPlayer, line: Int) {
        error = false
        route = line
        p.setMediaItem(MediaItem.Builder().setUri(StarTour.routes[line]).setMimeType(MimeTypes.VIDEO_MP4)
            .setCustomCacheKey(StarTour.url).build(), resumeAt)
        p.prepare()
        p.playWhenReady = playing
    }

    override fun onStart() {
        super.onStart()
        val active = CinemaEngine.tourPlayer(this)
        active.setAudioAttributes(AudioAttributes.DEFAULT, true)
        active.setHandleAudioBecomingNoisy(true)
        active.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        })
        player = active
        if (!error) play(active, route)
    }

    override fun onSaveInstanceState(state: Bundle) {
        state.putLong("position", player?.currentPosition ?: resumeAt)
        state.putBoolean("playing", player?.playWhenReady ?: playing)
        super.onSaveInstanceState(state)
    }

    override fun onStop() {
        player?.let {
            if (!error) {
                resumeAt = it.currentPosition
                playing = it.playWhenReady
            }
            it.release()
        }
        player = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onStop()
    }
}
