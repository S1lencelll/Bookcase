package com.starreader.app.ui.comic

import android.content.Intent
import android.net.Uri
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.starreader.app.data.circle.CircleDraft
import com.starreader.app.data.repo.TencentComic

/** 官网章节保留网站自己的登录、付费和阅读界面。星阅只管理选话和章级进度。 */
@android.annotation.SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun OfficialChapter(
    url: String, title: String, vm: ComicReaderViewModel, back: () -> Unit,
    directory: () -> Unit, share: (CircleDraft) -> Unit
) {
    val context = LocalContext.current
    var failed by remember(url) { mutableStateOf(false) }
    var attempt by remember(url) { mutableIntStateOf(0) }
    fun browser() {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { failed = true }
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).systemBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = back) { Text("返回") }
            Column(Modifier.weight(1f)) {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("腾讯动漫 · 官方阅读", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
            }
            TextButton(onClick = { browser() }) { Text("浏览器") }
        }
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            if (failed) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("官方阅读页加载失败，可在浏览器打开")
                    TextButton(onClick = { attempt++; failed = false }) { Text("重新加载") }
                }
            } else key(url, attempt) {
                AndroidView(modifier = Modifier.fillMaxSize(), factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                                if (req.url.scheme != "https") return true
                                if (!req.isForMainFrame) return false
                                val next = req.url.buildUpon().clearQuery().fragment(null).build().toString()
                                if (TencentComic.isChapter(next) && next != url) {
                                    val index = vm.toc.indexOfFirst { it.chapterUrl == next }
                                    if (index >= 0) vm.open(index)
                                    return true
                                }
                                return req.url.host !in setOf("m.ac.qq.com", "ac.qq.com")
                            }
                            override fun onReceivedError(view: WebView, req: WebResourceRequest, error: WebResourceError) {
                                if (req.isForMainFrame && vm.officialUrl == url) failed = true
                            }
                        }
                        loadUrl(url)
                    }
                }, onRelease = { it.stopLoading(); it.destroy() })
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton({ vm.open(vm.chapter - 1) }, enabled = vm.chapter > 0) { Text("上一话") }
            FilledTonalButton(directory) { Text("目录") }
            TextButton({ vm.book?.let { share(CircleDraft(it.title, it.author, it.displayCoverPath.orEmpty(),
                title, "推荐漫画《${it.title}》", comic = true)) } }) { Text("推漫") }
            TextButton({ vm.open(vm.chapter + 1) }, enabled = vm.chapter < vm.toc.lastIndex) { Text("下一话") }
        }
    }
}
