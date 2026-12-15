package com.starreader.app.data.circle

import java.security.MessageDigest
import java.text.Normalizer

internal fun digest(value: String): String = MessageDigest.getInstance("SHA-256")
    .digest(value.toByteArray()).joinToString("") { "%02x".format(it) }

private fun normalize(value: String) = Normalizer.normalize(value, Normalizer.Form.NFKC)
    .trim().removeSurrounding("《","》").lowercase().filterNot { it.isWhitespace() }

data class CircleWork(val title: String, val author: String, val comic: Boolean = false, val chapter: String = "") {
    private val name = normalize(title)
    private val writer = normalize(author).takeUnless { it in setOf("佚名","未知","未知作者","作者未知","匿名","unknown","无名氏") }.orEmpty()
    val key = if (name.isBlank() || writer.isBlank()) "" else digest("$comic\u0000$name\u0000$writer")
    fun matches(post: CirclePost): Boolean {
        if ("番剧" in post.tags || key.isEmpty() || comic != ("漫画" in post.tags)) return false
        return key == post.workKey.ifBlank { CircleWork(post.bookTitle,post.bookAuthor,comic).key }
    }
    fun fold(other: String): Boolean {
        if (other.isBlank()) return false
        val number = Regex("""^第(\d+)([章话回节])""")
        val here = number.find(normalize(chapter)) ?: return true
        val there = number.find(normalize(other)) ?: return true
        return here.groupValues[2] != there.groupValues[2] ||
            (there.groupValues[1].toIntOrNull() ?: return true) > (here.groupValues[1].toIntOrNull() ?: return true)
    }
}

fun CirclePost.work() = CircleWork(bookTitle,bookAuthor,"漫画" in tags)
