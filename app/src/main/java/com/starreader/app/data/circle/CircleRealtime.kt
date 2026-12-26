package com.starreader.app.data.circle

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** 只把失效信号传回 UI。消息内容始终通过已授权的列表接口读取。 */
internal fun circleEvents(client:OkHttpClient, cfg:CircleCloudConfig, me:CircleIdentity) = callbackFlow {
    require(me.isJoined && cfg.isConfigured)
    val endpoint=cfg.collectionsBaseUrl.removeSuffix("/collections")+"/realtime"
    val stream=client.newBuilder().readTimeout(330,TimeUnit.SECONDS).callTimeout(0,TimeUnit.SECONDS).build()
    val call=stream.newCall(Request.Builder().url(endpoint).header("Accept","text/event-stream").build())
    val job=launch(Dispatchers.IO) {
        try {
            call.execute().use { response ->
                check(response.isSuccessful)
                val source=requireNotNull(response.body).source()
                var event=""
                while (isActive) {
                    val line=source.readUtf8LineStrict(1024L*1024L)
                    if(line.startsWith("event:")) event=line.substringAfter(':').trim()
                    if(!line.startsWith("data:")) continue
                    if(event=="PB_CONNECT") {
                        val id=JSONObject(line.substringAfter(':')).getString("clientId")
                        val body=JSONObject().put("clientId",id).put("subscriptions",JSONArray(listOf(
                            "circle_messages/*","circle_notifications/*"))).toString()
                        val req=Request.Builder().url(endpoint).header("Authorization","Bearer "+me.authToken)
                            .post(body.toRequestBody("application/json".toMediaType())).build()
                        client.newCall(req).execute().use { check(it.isSuccessful) }
                        trySend("ready")
                    } else if(event.startsWith("circle_messages") || event.startsWith("circle_notifications")) {
                        trySend(event.substringBefore('/'))
                    }
                }
            }
        } catch(e:Exception) {
            if(isActive) close(e)
        } finally { close() }
    }
    awaitClose { call.cancel();job.cancel() }
}
