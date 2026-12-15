package com.starreader.app.ui.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID
import com.starreader.app.data.repo.EpubImporter

data class ChatAttachment(
    val id: String, val type: Type, val displayName: String, val localPath: String,
    val mimeType: String, val fileSizeBytes: Long, val extractedText: String? = null,
    val truncated: Boolean = false
) {
    enum class Type { IMAGE, FILE }
}

object ChatAttachments {
    suspend fun import(context: Context, uri: Uri, image: Boolean): ChatAttachment = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: if (image) "图片" else "文档"
        val dir = File(context.filesDir, "ai_attachments").apply { mkdirs() }
        val id = UUID.randomUUID().toString()
        val file = File(dir, id + if (image) ".jpg" else ".bin")
        try {
            if (image) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                require(bounds.outWidth > 0 && bounds.outHeight > 0) { "无法读取图片" }
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 3072) sample *= 2
                val decoded = resolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
                } ?: error("无法解码图片")
                try {
                    val ratio = minOf(1f, 1536f / maxOf(decoded.width, decoded.height))
                    val scaled = Bitmap.createScaledBitmap(decoded, (decoded.width * ratio).toInt().coerceAtLeast(1),
                        (decoded.height * ratio).toInt().coerceAtLeast(1), true)
                    try {
                        file.outputStream().use { check(scaled.compress(Bitmap.CompressFormat.JPEG, 85, it)) }
                    } finally { if (scaled !== decoded) scaled.recycle() }
                } finally { decoded.recycle() }
                return@withContext ChatAttachment(id, ChatAttachment.Type.IMAGE, name, file.path, "image/jpeg", file.length())
            }
            val extension = name.substringAfterLast('.').lowercase()
            require(extension in setOf("txt", "md", "json", "csv", "log", "epub")) { "请选择 TXT、MD、JSON、CSV、LOG 或 EPUB" }
            val limit = if (extension == "epub") 24 * 1024 * 1024 else 2 * 1024 * 1024
            resolver.openInputStream(uri)?.use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= limit) { "附件超过大小限制" }
                        output.write(buffer, 0, count)
                    }
                }
            } ?: error("无法打开附件")
            val raw = if (extension == "epub") {
                EpubImporter(context).extractAttachmentText(file, 60_001)
            } else {
                val bytes = file.readBytes()
                runCatching { Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString() }
                    .getOrElse { String(bytes, charset("GB18030")) }
            }
            ChatAttachment(id, ChatAttachment.Type.FILE, name, file.path,
                resolver.getType(uri) ?: "text/plain", file.length(), raw.removePrefix("\uFEFF").take(60_000), raw.length > 60_000)
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }

    fun encode(items: List<ChatAttachment>): String? = items.takeIf { it.isNotEmpty() }?.let {
        JSONArray().apply { items.forEach { item ->
            put(JSONObject().put("id", item.id).put("type", item.type.name).put("name", item.displayName)
                .put("path", item.localPath).put("mime", item.mimeType).put("size", item.fileSizeBytes)
                .put("text", item.extractedText).put("truncated", item.truncated))
        } }.toString()
    }

    fun decode(json: String?): List<ChatAttachment> = runCatching {
        val array = JSONArray(json ?: "[]")
        List(array.length()) { i ->
            val item = array.getJSONObject(i)
            ChatAttachment(item.getString("id"), ChatAttachment.Type.valueOf(item.getString("type")),
                item.getString("name"), item.getString("path"), item.getString("mime"), item.getLong("size"),
                item.optString("text").takeIf { item.has("text") && !item.isNull("text") }, item.optBoolean("truncated"))
        }
    }.getOrDefault(emptyList())

    fun dataUrl(item: ChatAttachment): String =
        "data:image/jpeg;base64," + Base64.encodeToString(File(item.localPath).readBytes(), Base64.NO_WRAP)
}
