package com.starreader.mobile

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.serialization.json.*
import kotlin.coroutines.resume

/** Small, stable interface for the Swift shell. Strings keep suspend functions and platform types out of the header. */
interface StarPlatform {
    fun execute(action: String, data: String, reply: NativeReply)
    fun cancel(requestId: String)
}

class NativeReply internal constructor(private var send: ((String) -> Unit)?) {
    fun finish(json: String) {
        val callback = send ?: return
        send = null
        callback(json)
    }
}

internal data class NativeEvent(val action: String, val data: JsonObject)
internal class Bridge(val platform: StarPlatform, val version: String, val repository: String,
                      val desktop: Boolean = false) {
    val events = Channel<NativeEvent>(Channel.UNLIMITED)
    fun post(event: String, data: String) {
        val row = runCatching { codec.parseToJsonElement(data).jsonObject }.getOrNull() ?: return
        events.trySend(NativeEvent(event,row))
    }

    suspend fun call(action: String, data: JsonObject = json()): JsonObject {
        val id = freshId().toString()
        val payload = JsonObject(data + ("_id" to JsonPrimitive(id))).toString()
        val raw = withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine { c ->
                c.invokeOnCancellation { platform.cancel(id) }
                platform.execute(action, payload, NativeReply { if (c.isActive) c.resume(it) })
            }
        }
        val row = codec.parseToJsonElement(raw).jsonObject
        if (row.str("error").isNotBlank()) problem(row.str("error"))
        return row
    }
    suspend fun request(url: String, method: String = "GET", body: String = "", token: String = "",
                        form: Boolean = false, credential: String = "", charset: String = "", site: String = ""): JsonObject {
        if (!https(url)) problem("请选择 HTTPS 地址")
        return call("request", json("url" to url,"method" to method,"body" to body,"token" to token,
            "form" to form, "credential" to credential, "charset" to charset, "site" to site))
    }
    suspend fun read(url: String) = request(url).str("text")
    suspend fun page(url: String, site: String?) = request(url, site=site.orEmpty()).str("text")
    suspend fun getKey(name: String) = call("secret", json("name" to name)).str("value")
    suspend fun setKey(name: String, value: String) { call("secret", json("name" to name, "value" to value)) }
}

internal fun https(text: String): Boolean {
    if (!text.startsWith("https://", true) || text.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return false
    val host = text.drop(8).takeWhile { it !in "/?#" }
    return host.isNotEmpty() && '@' !in host && !host.startsWith(':')
}

internal fun quoted(value: String): String = buildString {
    val hex = "0123456789ABCDEF"
    for (b in value.encodeToByteArray()) {
        val byte = b.toInt() and 255
        val c = byte.toChar()
        if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-._~") append(c)
        else append('%').append(hex[byte ushr 4]).append(hex[byte and 15])
    }
}

internal fun joinUrl(base: String, ref: String): String {
    val link = ref.trim().replace(" ","%20")
    if (https(link)) return link
    if (link.isBlank() || link.startsWith('#') || !https(base)) return ""
    if (link.startsWith("//")) return ("https:" + link).takeIf(::https).orEmpty()
    if (':' in link.takeWhile { it !in "/?#" }) return ""
    val server = "https://" + base.drop(8).takeWhile { it !in "/?#" }
    val current = base.drop(server.length).substringBefore('?').substringBefore('#')
    val path = when {
        link.startsWith('/') -> link
        link.startsWith('?') -> current + link
        else -> current.substringBeforeLast('/', "") + "/" + link
    }
    val tail = path.takeWhile { it !in "?#" }
    val rows = mutableListOf<String>()
    tail.drop(1).split('/').forEach { p ->
        when (p) {
            "." -> Unit
            ".." -> if (rows.isNotEmpty()) rows.removeAt(rows.lastIndex)
            else -> rows += p
        }
    }
    return (server + "/" + rows.joinToString("/") + path.drop(tail.length)).takeIf(::https).orEmpty()
}
