package com.starreader.app.net

import android.content.Context
import android.webkit.CookieManager
import com.starreader.app.data.local.AppDatabase
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.OkHttpClient

/** Carries the source identity across redirects. Credentials are resolved for each actual destination. */
internal class LegadoSession(val sourceUrl: String, val configuredCookie: String?) {
    val received = mutableListOf<Cookie>()
}

internal object LegadoHttpClient {
    fun create(context: Context?, base: OkHttpClient, images: Boolean = false): OkHttpClient = base.newBuilder()
        .apply { if (context != null) addInterceptor(RouteInterceptor(context.applicationContext, images)) }
        .cookieJar(CookieJar.NO_COOKIES)
        .addNetworkInterceptor { chain ->
            val request = chain.request()
            if (request.tag(SourceRoutes.Mirror::class.java) != null)
                return@addNetworkInterceptor chain.proceed(request)
            val session = requireNotNull(request.tag(LegadoSession::class.java))
            val url = request.url.toString()
            val builder = request.newBuilder().removeHeader("Cookie")
            val trusted = SourceCookieManager.trusted(session.sourceUrl, url)
            val source = if (trusted && context != null)
                AppDatabase.get(context).legadoSourceDao().findForRequest(session.sourceUrl) else null
            val live = if (trusted) runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull() else null
            source?.savedUserAgent?.takeIf { it.isNotBlank() }?.let { builder.header("User-Agent", it) }
            val values = SourceCookieManager.cookieValues(session.configuredCookie.takeIf { trusted }, source?.savedCookie, live)
            session.received.filter { it.matches(request.url) }.forEach {
                if (it.expiresAt > System.currentTimeMillis()) values[it.name] = it.value else values.remove(it.name)
            }
            if (values.isNotEmpty()) builder.header("Cookie", values.entries.joinToString("; ") { "${it.key}=${it.value}" })
            val response = chain.proceed(builder.build())
            val saved = source?.savedCookie
            val rotated = SourceCookieManager.cookieValues(saved)
            var changed = false
            response.headers("Set-Cookie").forEach { raw ->
                Cookie.parse(request.url, raw)?.let {
                    session.received.add(it)
                    if (it.name in rotated && it.matches(request.url)) {
                        if (it.expiresAt <= System.currentTimeMillis()) rotated.remove(it.name)
                        else rotated[it.name] = it.value
                        changed = true
                    }
                }
                runCatching { CookieManager.getInstance().setCookie(url, raw) }
            }
            if (changed && context != null && saved != null) {
                val replacement = rotated.entries.joinToString("; ") { "${it.key}=${it.value}" }
                AppDatabase.get(context).legadoSourceDao().rotateCookie(session.sourceUrl, saved, replacement)
            }
            response
        }.build()
}
