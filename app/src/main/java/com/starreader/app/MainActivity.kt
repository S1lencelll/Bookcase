package com.starreader.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.lifecycleScope
import com.starreader.app.data.music.*
import com.starreader.app.ui.starlight.SharedMusicPrompt
import kotlinx.coroutines.*
import com.starreader.app.ui.downloads.DownloadCenter
import com.starreader.app.ui.downloads.LocalDownloadCenter
import androidx.activity.enableEdgeToEdge
import com.starreader.app.ui.StarReaderNavHost
import com.starreader.app.ui.theme.StarReaderTheme
import com.starreader.app.util.IncomingBookBus
import com.starreader.app.util.VolumeDirection
import com.starreader.app.util.VolumeKeyBus

class MainActivity : ComponentActivity() {

    companion object {
        internal const val OPEN_DOWNLOADS = "com.starreader.app.OPEN_DOWNLOADS"
    }

    private val downloads = DownloadCenter()
    private val musicShare = mutableStateOf<SharedMusic?>(null)
    private val incoming by viewModels<IncomingBookBus> {
        viewModelFactory {
            initializer { IncomingBookBus((application as StarReaderApp).container.repository) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleIncomingIntent(intent)
        setContent {
            StarReaderTheme {
                CompositionLocalProvider(LocalDownloadCenter provides downloads) {
                    StarReaderNavHost(incoming)
                    downloads.Host()
                    musicShare.value?.let { share ->
                        androidx.compose.runtime.key(share) {
                            SharedMusicPrompt(share) { musicShare.value = null }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        CloudSession.refresh(applicationContext)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == OPEN_DOWNLOADS) {
            downloads.open()
            return
        }
        if (intent == null || intent.action !in setOf(Intent.ACTION_VIEW, Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE)) return
        val uris = LinkedHashSet<Uri>()
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                intent.data?.let { uris.add(it) }
            }

            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val single = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (single != null) uris.add(single)
                intent.data?.let { uris.add(it) }
            }

            Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                list?.forEach { uris.add(it) }
            }
        }

        // 兜底检查 clipData（很多新版应用通过 ClipData 传 Uri 与读权限）
        val clip = intent.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i)?.uri?.let { uris.add(it) }
            }
        }

        val files = uris.filter { it.scheme == "content" || it.scheme == "file" }
        val text = listOfNotNull(intent.getCharSequenceExtra(Intent.EXTRA_TEXT),intent.dataString,
            intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT),
            clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text).joinToString(" ")
        val link = sharedSongLink(text)
        val type = intent.type.orEmpty()
        lifecycleScope.launch {
            val audio = withContext(Dispatchers.IO) { files.filter { isSharedAudio(it, type) } }
            if (link != null || audio.isNotEmpty() || type.startsWith("audio/")) {
                musicShare.value = SharedMusic(audio,link)
            } else if (files.isEmpty()) {
                android.widget.Toast.makeText(this@MainActivity, "请分享电子书、音频文件或音乐平台的歌曲链接", android.widget.Toast.LENGTH_SHORT).show()
            }
            if (link == null && !type.startsWith("audio/")) incoming.enqueue(files - audio.toSet())
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (VolumeKeyBus.interceptInReader) {
            when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    VolumeKeyBus.emit(VolumeDirection.UP)
                    return true
                }

                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    VolumeKeyBus.emit(VolumeDirection.DOWN)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }
}
