package com.starreader.app.ui.ai

import org.json.JSONArray
import org.json.JSONObject

internal class ChatToolCalls {
    private class Call {
        val id = StringBuilder()
        val name = StringBuilder()
        val arguments = StringBuilder()
    }
    private val calls = sortedMapOf<Int, Call>()

    fun merge(changes: JSONArray) {
        for (i in 0 until changes.length()) {
            val item = changes.optJSONObject(i) ?: continue
            val index = item.optInt("index", i)
            if (index !in 0..3) continue
            val call = calls.getOrPut(index, ::Call)
            if (!item.isNull("id")) call.id.append(item.optString("id"))
            item.optJSONObject("function")?.let {
                if (!it.isNull("name")) call.name.append(it.optString("name"))
                if (!it.isNull("arguments") && call.arguments.length < 8_000) {
                    call.arguments.append(it.optString("arguments").take(8_000 - call.arguments.length))
                }
            }
        }
    }

    fun complete() = JSONArray().apply {
        calls.forEach { (index, call) ->
            if (call.name.isNotBlank()) put(JSONObject().put("type", "function")
                .put("id", call.id.toString().ifBlank { "call_$index" })
                .put("function", JSONObject().put("name", call.name.toString()).put("arguments", call.arguments.toString())))
        }
    }

    companion object {
        fun schema(web: Boolean, shelf: Boolean) = JSONArray().apply {
            if (web) put(function("web_search", "搜索公开的实时资料。仅在需要时调用，查询不得包含私人材料。",
                "query" to "string"))
            if (shelf) put(function("read_bookshelf_chapter", "读取用户已挂载的书籍章节，chapterIndex 从 0 开始。",
                "bookName" to "string", "chapterIndex" to "integer"))
        }

        private fun function(name: String, description: String, vararg properties: Pair<String, String>): JSONObject {
            val fields = JSONObject()
            val required = JSONArray()
            properties.forEach { (key, type) ->
                fields.put(key, JSONObject().put("type", type))
                required.put(key)
            }
            return JSONObject().put("type", "function").put("function", JSONObject()
                .put("name", name).put("description", description).put("parameters", JSONObject()
                    .put("type", "object").put("properties", fields).put("required", required)))
        }
    }
}

/** Retains a partial tag between SSE chunks, leaving every other character intact. */
internal class ChatThinking {
    val answer = StringBuilder()
    val reasoning = StringBuilder()
    private var inside = false
    private var pending = ""

    fun append(delta: String) {
        pending += delta
        while (pending.isNotEmpty()) {
            val tag = if (inside) "</think>" else "<think>"
            val position = pending.indexOf(tag)
            if (position >= 0) {
                target().append(pending.substring(0, position))
                pending = pending.substring(position + tag.length)
                inside = !inside
            } else {
                val retained = (minOf(pending.length, tag.lastIndex) downTo 1)
                    .firstOrNull { pending.endsWith(tag.take(it)) } ?: 0
                target().append(pending.dropLast(retained))
                pending = pending.takeLast(retained)
                return
            }
        }
    }

    fun finish() {
        target().append(pending)
        pending = ""
    }

    private fun target() = if (inside) reasoning else answer
}
