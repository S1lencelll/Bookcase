package com.starreader.app.ui.anime

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.*
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import org.json.JSONObject

// Login and the session stay in the site's WebView. No JS bridge or cookie copying.
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun CycaniPage(
    close: () -> Unit,
    episode: Episode? = null,
    rule:KazumiRule?=null,
    resumeMs:Long=0,
    allowAuto: Boolean = true,
    switchSource:()->Unit={},
    selectEpisode:()->Unit={},
    onProgress: (Long) -> Unit = {},
    onNative: suspend (WebMedia, () -> Unit, () -> Boolean) -> Boolean = { _, _, _ -> false }
) {
    val context = LocalContext.current
    val login = Cycani.SITE + "/login"
    val target = episode?.url ?: login
    val initialPosition = remember(target) { resumeMs }
    var resolving by remember(target) {
        mutableStateOf(episode != null && allowAuto && context.animePrefs().getBoolean("autoNative", true))
    }
    var auto by remember(target) { mutableStateOf(resolving) }
    var transfer by remember(target) { mutableStateOf<WebMedia?>(null) }
    var retrying by remember(target) { mutableStateOf(false) }
    var probeId by remember(target) { mutableIntStateOf(0) }
    var probePending by remember(target) { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var failed by remember { mutableStateOf(false) }
    var active by remember { mutableStateOf(false) }
    fun message(text: String) = Toast.makeText(context,text,Toast.LENGTH_SHORT).show()
    fun allowed(url:String)=if(rule==null) Cycani.allowedPage(url)
        else runCatching {RuleHttp.url(url).host in rule.hosts}.getOrDefault(false)
    val web = remember {
        WebView(context).apply {
            settings.apply {
                // The site serves only an app download prompt in its mobile layout.
                if(rule==null) userAgentString = userAgentString
                    .replace(Regex("[(]Linux; Android [^)]*[)]"), "(X11; Linux x86_64)")
                    .replace(" Mobile ", " ").replace("Version/4.0 ", "")
                useWideViewPort = true
                loadWithOverviewMode = true
                builtInZoomControls = true
                displayZoomControls = false
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (!request.isForMainFrame || allowed(request.url.toString())) return false
                    message("仅支持当前片源的站内页面")
                    return true
                }
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) failed = true
                }
                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                    if (request.isForMainFrame) failed = true
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView, value: Int) { progress = value }
            }
            loadUrl(target)
        }
    }
    LifecycleResumeEffect(web) {
        active = true
        web.onResume()
        onPauseOrDispose {
            active = false
            probeId++
            probePending = false
            resolving = false
            if (episode != null) web.evaluateJavascript("document.querySelector('video')?.pause()",null)
            web.onPause()
        }
    }
    val path = Uri.parse(target).path
    fun onEpisode() = episode != null && active && web.url?.let {
        allowed(it) && Uri.parse(it).path == path && (rule==null ||
            (Uri.parse(it).fragment==Uri.parse(target).fragment && Uri.parse(it).encodedQuery==Uri.parse(target).encodedQuery))
    } == true

    // The browser stays alive until the new player is ready. Pause only the selected video.
    val videoScript = """
        const docs=[document];
        for (const f of document.querySelectorAll('iframe')) {
            try { if (f.clientWidth>120 && f.clientHeight>60 && f.contentDocument) docs.push(f.contentDocument); } catch (_) {}
        }
        const videos=docs.flatMap(d=>Array.from(d.querySelectorAll('video'))).filter(v=>
            v.clientWidth>120 && v.clientHeight>60 && !v.ended && !v.error && v.readyState>0);
        if (videos.length!==1) return null;
        const v=videos[0];
    """
    fun returnToWeb() {
        auto = false
        resolving = false
        val pending = transfer
        transfer = null
        retrying = false
        if (pending?.wasPlaying == true && onEpisode()) {
            web.evaluateJavascript("""(() => { $videoScript
                if (v.dataset.starPaused === "1") {
                    delete v.dataset.starPaused;
                    v.play().catch(()=>{});
                }
            })()""", null)
        }
    }
    fun checkPlayback(manual: Boolean = false) {
        if (transfer != null || (probePending && !manual)) return
        if (!onEpisode()) {
            if (manual) message("请先登录并打开所选剧集，可点「本集」返回")
            return
        }
        val current = web.url
        val probe = ++probeId
        probePending = true
        web.evaluateJavascript("""(() => {
            $videoScript
            if ($initialPosition>0 && !v.dataset.starResumed && !v.paused) {
                v.dataset.starResumed="1";
                if (v.currentTime<5 && v.duration*1000>$initialPosition) v.currentTime=$initialPosition/1000;
            }
            const source=Array.from(v.querySelectorAll('source')).find(s=>s.src===v.currentSrc);
            return {src:v.currentSrc, type:source?.type || v.getAttribute('type') || '',
                dimensions:v.videoWidth>0 && v.videoHeight>0, playing:!v.paused,
                encrypted:!!v.mediaKeys, duration:v.duration, ms:Math.floor(v.currentTime*1000)};
        })()""") { raw ->
            if (probeId != probe) return@evaluateJavascript
            probePending = false
            if (transfer != null || !onEpisode() || web.url != current) return@evaluateJavascript
            val json = runCatching { JSONObject(raw) }.getOrNull()
            if (json == null) {
                if (manual) message("请先在网页内开始播放")
                return@evaluateJavascript
            }
            val video = WebVideo(json.optString("src"), json.optDouble("duration",0.0),
                json.optLong("ms",-1), json.optBoolean("playing"), json.optBoolean("encrypted"),
                json.optBoolean("dimensions"), json.optString("type"))
            if (!resolving && video.playing && video.positionMs > 0) onProgress(video.positionMs)
            if (!manual && !auto) return@evaluateJavascript
            val candidate = video.candidate(manual, resolving, initialPosition)
            if (candidate != null) {
                // The episode, the DOM element and its source must still match at handoff.
                web.evaluateJavascript("""(() => { $videoScript
                    if (v.mediaKeys || v.currentSrc !== ${JSONObject.quote(video.src)}) return false;
                    if (!v.paused) { v.dataset.starPaused="1"; v.pause(); }
                    return true;
                })()""") pauseResult@{ paused ->
                    if (probeId != probe) return@pauseResult
                    probePending = false
                    if (paused == "true" && active && probeId == probe && current == web.url && (manual || auto)) {
                        auto = false
                        resolving = false
                        transfer = candidate
                    }
                }
                probePending = true
            } else if (manual) message("当前视频暂不支持原生播放，请在网页中观看")
            else if (video.protected) returnToWeb()
        }
    }

    LaunchedEffect(active, resolving, failed) {
        if (failed) returnToWeb()
        if (active && resolving) {
            delay(10_000)
            resolving = false
        }
    }
    // Don't let a covered browser or a stale login callback take over another episode.
    LaunchedEffect(active, failed, transfer) {
        if (!active || failed || episode == null) return@LaunchedEffect
        val media = transfer
        if (media != null) {
            val ok = onNative(media, { retrying = true }) { transfer === media && onEpisode() && !failed }
            if (!ok && transfer === media && active) {
                returnToWeb()
                message("连接未成功，已保留原网页，可重试或换源")
            }
            return@LaunchedEffect
        }
        while (active && transfer == null) {
            checkPlayback()
            delay(when { resolving -> 500L; auto -> 1000L; else -> 3000L })
        }
    }

    val accent = Color(0xffe0d5ff)
    Column(Modifier.fillMaxSize().background(Color(0xff19152b)).systemBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick=close) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft,"返回星阅",tint=Color.White) }
            Text(if(rule!=null) episode?.name.orEmpty() else if (episode == null) "次元城 · 站内登录" else "次元城", Modifier.weight(1f),
                color=Color.White,fontSize=15.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
            if (transfer != null) {
                Text("正在连接",fontSize=13.sp,color=accent)
            } else if (episode != null) {
                if(rule!=null) {
                    TextButton(onClick={returnToWeb();switchSource()}) { Text("换源",color=accent) }
                    TextButton(onClick={returnToWeb();selectEpisode()}) { Text("选集",color=accent) }
                } else TextButton(onClick={returnToWeb();failed=false;web.loadUrl(login+"?redirect="+Uri.encode(target.removePrefix(Cycani.SITE)))}) { Text("登录",color=accent) }
                if(rule==null) TextButton(onClick={failed=false;auto=allowAuto && context.animePrefs().getBoolean("autoNative",true);resolving=auto;web.loadUrl(target)}) { Text("本集",color=accent) }
                TextButton(onClick={returnToWeb(); checkPlayback(true)}) { Text("切到星阅",color=accent) }
            } else TextButton(onClick=close) { Text("完成",color=accent) }
            if (transfer == null) IconButton(onClick={failed=false;web.reload()}) { Icon(Icons.Rounded.Refresh,"重新加载",tint=accent) }
        }
        if(rule!=null) Text(rule.name+"  ·  "+Uri.parse(target).host,Modifier.padding(horizontal=16.dp,vertical=4.dp),color=accent,fontSize=12.sp)
        if (progress < 100) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp),color=accent)
        if (failed || (episode != null && !auto && transfer == null && !resolving && rule == null)) {
            Row(Modifier.padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically) {
                Text(if(failed) "加载失败，请刷新或换源" else "网页播放",Modifier.weight(1f),color=Color.White,fontSize=13.sp)
                if (episode != null) TextButton(onClick={returnToWeb(); switchSource()}) {Text("换源",color=accent)}
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(factory={web}, modifier=Modifier.fillMaxSize(),
                onRelease={ active=false; it.stopLoading(); it.destroy() })
            if ((resolving || transfer != null) && !failed) Surface(Modifier.fillMaxSize(), color=Color(0xff19152b)) {
                Box(contentAlignment=Alignment.Center) {
                    NightSky(Modifier.fillMaxSize())
                    Column(horizontalAlignment=Alignment.CenterHorizontally) {
                        CircularProgressIndicator(Modifier.size(32.dp),color=accent)
                        Text(when {
                            retrying -> "连接超时，正在重试…"
                            transfer != null -> "正在准备播放…"
                            else -> "正在连接星阅放映室…"
                        }, Modifier.padding(16.dp).background(Color(0xcc19152b),
                            androidx.compose.foundation.shape.RoundedCornerShape(18.dp)).padding(12.dp), color=Color.White)
                        Row {
                            TextButton(onClick={returnToWeb()}) { Text("网页播放", color=accent) }
                            TextButton(onClick={returnToWeb(); switchSource()}) { Text("换源", color=accent) }
                        }
                    }
                }
            }
        }
    }
}
