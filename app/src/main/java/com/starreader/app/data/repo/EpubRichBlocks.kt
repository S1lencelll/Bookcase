package com.starreader.app.data.repo

import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/** A compact, versioned sidecar for EPUB structure; TXT offsets remain the reading fallback. */
object EpubRichBlocks {
    fun parse(xhtml: String): String {
        val blocks = JSONArray()
        val body = Jsoup.parse(xhtml).body()
        val notes = JSONObject()
        body.select("aside[id]").forEach { aside ->
            if (aside.attr("epub:type").contains("footnote") || aside.className().contains("footnote")) {
                notes.put(aside.id(), aside.text())
            }
        }
        fun append(element: Element) {
            val tag = element.normalName()
            when (tag) {
                "script", "style", "nav", "aside" -> return
                "h1", "h2", "h3", "h4", "p", "blockquote", "li" -> {
                    val text = StringBuilder()
                    val spans = JSONArray()
                    fun walk(node: Node, bold: Boolean = false, italic: Boolean = false) {
                        when (node) {
                            is TextNode -> {
                                val start = text.length
                                text.append(node.text())
                                if (text.length > start && (bold || italic)) spans.put(JSONObject()
                                    .put("start", start).put("end", text.length)
                                    .put("bold", bold).put("italic", italic))
                            }
                            is Element -> {
                                val start = text.length
                                node.childNodes().forEach {
                                    walk(it, bold || node.normalName() in listOf("b", "strong"),
                                        italic || node.normalName() in listOf("i", "em"))
                                }
                                if (node.normalName() == "a" && node.attr("href").startsWith("#")) {
                                    val note = notes.optString(node.attr("href").drop(1))
                                    if (note.isNotBlank()) spans.put(JSONObject().put("start", start)
                                        .put("end", text.length).put("note", note))
                                }
                            }
                        }
                    }
                    element.childNodes().forEach { walk(it) }
                    val value = text.toString().trim()
                    if (value.isNotEmpty()) blocks.put(JSONObject()
                        .put("type", if (tag.startsWith("h")) "heading" else if (tag == "blockquote") "quote" else "paragraph")
                        .put("level", tag.drop(1).toIntOrNull() ?: 0)
                        .put("text", value).put("spans", spans)
                        .put("align", element.attr("align").ifBlank { element.attr("style") })
                        .put("indent", tag == "p"))
                }
                "img" -> blocks.put(JSONObject().put("type", "image").put("src", element.attr("src")))
                "hr" -> blocks.put(JSONObject().put("type", "divider"))
                else -> element.children().forEach(::append)
            }
        }
        body.children().forEach(::append)
        return JSONObject().put("version", 1).put("blocks", blocks).put("footnotes", notes).toString()
    }
}
