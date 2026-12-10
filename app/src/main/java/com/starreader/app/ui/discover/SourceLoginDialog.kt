package com.starreader.app.ui.discover

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.starreader.app.data.local.LegadoSourceEntity
import com.starreader.app.net.SourceCookieManager
import com.starreader.app.net.SourceCookieStore
import com.starreader.app.ui.theme.StarGradient
import kotlinx.coroutines.launch

/**
 * 书源内置全屏 WebView 登录页（支持轻小说文库 Wenku8、哔哩轻小说、SF轻小说等需要登录的书源）：
 * - 顶部栏：返回按钮 + 书源名称 + 刷新按钮 + 星光紫粉渐变胶囊「我已登录，保存」
 * - 同步抓取 WebView Cookie 与 User-Agent，通过 SourceCookieManager 持久化到 Room + OkHttp
 * - 支持一键退出登录并清理 Cookie
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SourceLoginDialog(
    source: LegadoSourceEntity,
    overrideInitialUrl: String? = null,
    overridePostBody: String? = null,
    onDismiss: () -> Unit,
    onSaveLogin: suspend (currentUrl: String?, userAgent: String?) -> Boolean,
    onClearLogin: suspend () -> Unit,
    onSaved: (message: String, shouldRefresh: Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val initialUrl = remember(source.bookSourceUrl, source.loginUrl, overrideInitialUrl) {
        overrideInitialUrl?.takeIf { it.isNotBlank() }
            ?: source.loginUrl?.takeIf { it.isNotBlank() }
            ?: SourceCookieStore.resolveLoginUrl(source.bookSourceUrl)
    }
    var currentUrl by remember { mutableStateOf(initialUrl) }
    var progress by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val hasExisting = remember(source.bookSourceUrl, source.savedCookie) {
        SourceCookieManager.isLoggedIn(context, source)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
            ) {
                // 顶部栏：返回 + 书源名称 + 刷新 + 星光紫粉「我已登录，保存」胶囊
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = source.bookSourceName,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = currentUrl,
                            fontSize = 10.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { webViewRef?.reload() }) {
                        Icon(
                            Icons.Filled.Refresh,
                            contentDescription = "刷新网页",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(StarGradient)
                            .clickable(enabled = !saving) {
                                saving = true
                                val ua = webViewRef?.settings?.userAgentString
                                scope.launch {
                                    val ok = runCatching { onSaveLogin(webViewRef?.url ?: currentUrl, ua) }.getOrDefault(false)
                                    saving = false
                                    if (ok) {
                                        onSaved("已保存「${source.bookSourceName}」登录状态，正在自动刷新书单！", true)
                                    } else {
                                        onSaved("暂未检测到登录 Cookie，请先在网页中完成登录后再点保存", false)
                                    }
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (saving) "保存中..." else if (!overridePostBody.isNullOrBlank()) "验证完成，保存" else "我已登录，保存",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (progress in 1..99) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                    )
                }

                // 全屏内置 WebView
                AndroidView(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            webViewRef = this
                            val cm = CookieManager.getInstance()
                            cm.setAcceptCookie(true)
                            cm.setAcceptThirdPartyCookies(this, true)

                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean = false

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    if (!url.isNullOrBlank()) {
                                        currentUrl = url
                                    }
                                    runCatching { CookieManager.getInstance().flush() }
                                }
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    progress = newProgress
                                }
                            }
                            if (!overridePostBody.isNullOrBlank()) {
                                postUrl(initialUrl, overridePostBody.toByteArray(Charsets.UTF_8))
                            } else {
                                loadUrl(initialUrl)
                            }
                        }
                    }
                )

                // 底部提示 / 已登录时提供一键退出清除 Cookie
                if (hasExisting) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "已保存过此书源登录态，重新登录点右上角覆盖",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    runCatching { onClearLogin() }
                                    onSaved("已清除「${source.bookSourceName}」的登录状态", true)
                                }
                            },
                            shape = RoundedCornerShape(50)
                        ) {
                            Text("退出登录", fontSize = 11.5.sp)
                        }
                    }
                }
            }
        }
    }
}
