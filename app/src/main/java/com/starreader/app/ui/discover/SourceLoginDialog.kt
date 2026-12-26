package com.starreader.app.ui.discover

import android.annotation.SuppressLint
import android.webkit.CookieManager
import com.starreader.app.data.repo.LinovelibSearch
import com.starreader.app.data.repo.SourceBook
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import java.net.URI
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
    searchQuery: String? = null,
    overrideInitialUrl: String? = null,
    overridePostBody: String? = null,
    onDismiss: () -> Unit,
    onSaveLogin: suspend (currentUrl: String?, userAgent: String?) -> Boolean,
    onClearLogin: suspend () -> Unit,
    onSaved: (message: String, shouldRefresh: Boolean, verified:List<SourceBook>?) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val initialUrl = remember(source.bookSourceUrl, source.loginUrl, overrideInitialUrl) {
        val url = overrideInitialUrl?.takeIf { it.isNotBlank() } ?: source.loginUrl?.takeIf { it.isNotBlank() }
        runCatching { URI(source.bookSourceUrl).resolve(requireNotNull(url).trim()) }
            .getOrNull()?.takeIf { it.scheme in listOf("https","http") && it.host!=null && it.userInfo==null }
            ?.toString() ?: SourceCookieStore.resolveLoginUrl(source.bookSourceUrl)
    }
    var currentUrl by remember { mutableStateOf(initialUrl) }
    var progress by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    val hasExisting = remember(source.bookSourceUrl, source.savedCookie) {
        SourceCookieManager.isLoggedIn(context, source)
    }

    val verifying = !searchQuery.isNullOrBlank()
    val retryChapter = source.bookSourceUrl == com.starreader.app.data.repo.Novalpie.SITE &&
        com.starreader.app.data.repo.Novalpie.link(overrideInitialUrl.orEmpty())?.chapterId != null
    val biliSearch = verifying && SourceCookieManager.trusted("https://www.linovelib.com", initialUrl) &&
        URI(initialUrl).path.trimEnd('/')=="/S6"
    var challenge by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    var triedDetail by remember { mutableStateOf(false) }
    fun save(verified:List<SourceBook>?=null) {
        if (saving || !loaded) return
        val view = webViewRef ?: return
        val page = view.url ?: currentUrl
        val ua = view.settings.userAgentString
        saving = true
        scope.launch {
            val ok = runCatching { onSaveLogin(page,ua) }.getOrDefault(false)
            saving = false
            if (verified!=null) onSaved("已从哔哩轻小说带回 "+verified.size+" 本作品",true,verified)
            else if (retryChapter && SourceCookieManager.trusted(source.bookSourceUrl, page))
                onSaved("正在使用原站网页会话重试本话",true,null)
            else if (ok) onSaved(if (verifying) "已保存，正在补搜「$searchQuery」" else "已保存该源的登录状态",true,null)
            else onSaved("暂未检测到会话，请先在网页完成登录或验证",false,null)
        }
    }

    // A successful submission may update the DOM in place. Reuse the visible book cards
    // without resubmitting the search or reading form values from the verification page.
    LaunchedEffect(webViewRef,loaded,currentUrl) {
        val view=webViewRef ?: return@LaunchedEffect
        if (!biliSearch || !loaded) return@LaunchedEffect
        var pending=false
        while (true) {
            val url=view.url ?: return@LaunchedEffect
            if (!SourceCookieManager.trusted(LinovelibSearch.SITE,url)) return@LaunchedEffect
            if (!pending && !saving) {
                pending=true
                view.evaluateJavascript("""(() => {
                    if (location.hostname!=='www.linovelib.com' && location.hostname!=='linovelib.com') return null;
                    if (document.querySelector('input[name=search_code]')) return 1;
                    const text=document.body.innerText.slice(0,4000);
                    if (!/相关结果|相關結果|搜索结果|搜尋結果|共搜索到/.test(text) &&
                        !document.querySelector('ol.book-ol li.book-li,ul.search-result li,li.search-result-list')) {
                        if (document.querySelector('h1.book-name') && location.pathname.startsWith('/novel/')) return 2;
                        return null;
                    }
                    const rows=new Set();
                    for(const a of document.querySelectorAll('a[href*="/novel/"]')){
                        rows.add(a.closest('li,article,tr,.bookbox,.book-item,.book-img-text,.book-list-item,.book-layout') || a);
                        if(rows.size>=100) break;
                    }
                    return Array.from(rows, row=>{
                        const node=row.cloneNode(true);
                        node.querySelectorAll('script,style,form,input,textarea,iframe,button,select').forEach(n=>n.remove());
                        for(const el of [node,...node.querySelectorAll('*')]){
                            for(const attr of el.getAttributeNames()){
                                if(!['href','class','src','data-original','data-src','title'].includes(attr)) el.removeAttribute(attr);
                            }
                        }
                        return node.outerHTML;
                    }).join('').slice(0,400000);
                })()""") { raw ->
                    pending=false
                    if (view!==webViewRef || !loaded || view.url!=url || saving) return@evaluateJavascript
                    challenge=raw=="1"
                    if (raw=="2" && !triedDetail) { triedDetail=true; save() }
                    else if (raw.startsWith('"') && raw.length>4) {
                        scope.launch {
                            val found=withContext(Dispatchers.Default) {
                                runCatching { LinovelibSearch.parse(source,url,org.json.JSONTokener(raw).nextValue() as String) }
                                    .getOrDefault(emptyList())
                            }
                            if (found.isNotEmpty() && view===webViewRef && view.url==url && !challenge) save(found)
                        }
                    }
                }
            }
            delay(750)
        }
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
                    .statusBarsPadding().navigationBarsPadding().imePadding()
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
                            text = android.net.Uri.parse(currentUrl).host.orEmpty(),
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
                            .clickable(enabled = !saving && loaded) {
                                if (challenge) onSaved("请先输入验证码并在网页内提交",false,null) else save()
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = when { saving -> "保存中…"; !loaded -> "载入中…"; retryChapter -> "返回并重试"; verifying -> "完成并补搜"; else -> "完成并保存" },
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (verifying) {
                    Text(if (biliSearch) "搜索「$searchQuery」 · 输入验证码并提交，识别到结果后自动返回"
                        else "搜索「$searchQuery」 · 完成后点右上角，只重试当前来源",
                        modifier=Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal=16.dp,vertical=9.dp),
                        fontSize=12.sp,maxLines=2,overflow=TextOverflow.Ellipsis,
                        color=MaterialTheme.colorScheme.onPrimaryContainer)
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
                    onRelease = { view ->
                        webViewRef = null
                        view.stopLoading()
                        view.destroy()
                    },
                    factory = { ctx ->
                        WebView(ctx).apply {
                            webViewRef = this
                            val cm = CookieManager.getInstance()
                            cm.setAcceptCookie(true)
                            cm.setAcceptThirdPartyCookies(this, true)

                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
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
                                ): Boolean = request?.url?.scheme !in listOf("https","http")

                                override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                                    currentUrl = url
                                    loaded = false
                                    challenge = false
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    if (!url.isNullOrBlank()) {
                                        currentUrl = url
                                    }
                                    loaded = true

                                }
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    progress = newProgress
                                }
                            }
                            if (!overridePostBody.isNullOrBlank() && initialUrl==overrideInitialUrl) {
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
                            text = "已保存本站会话，可重新登录更新",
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
                                    if (runCatching { onClearLogin() }.isFailure) {
                                        onSaved("清除失败，请重试",false,null)
                                        return@launch
                                    }
                                    onSaved("已清除「${source.bookSourceName}」的登录状态", true,null)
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
