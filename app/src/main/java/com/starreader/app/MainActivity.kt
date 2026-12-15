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
import androidx.activity.enableEdgeToEdge
import com.starreader.app.ui.StarReaderNavHost
import com.starreader.app.ui.theme.StarReaderTheme
import com.starreader.app.util.IncomingBookBus
import com.starreader.app.util.VolumeDirection
import com.starreader.app.util.VolumeKeyBus

class MainActivity : ComponentActivity() {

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
                StarReaderNavHost(incoming)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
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
        if (files.isEmpty()) {
            android.widget.Toast.makeText(this, "请分享 TXT、EPUB、CBZ、ZIP 或 PDF 文件附件", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        incoming.enqueue(files)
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
