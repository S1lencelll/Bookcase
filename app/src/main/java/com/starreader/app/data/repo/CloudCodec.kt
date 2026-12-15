package com.starreader.app.data.repo

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

internal object CloudCodec {
    private const val LIMIT=32*1024*1024
    private val sensitive=Regex("""(?i)(cookie|authorization|password|api[_-]?key|token|secret|sessionid|https?://[^/\s]+@|[?&](sign|key|auth|sid)=)""")
    fun safe(text:String)=!sensitive.containsMatchIn(text.replace("\\/","/"))
    fun pack(text:String):String {
        val bytes=text.toByteArray()
        require(bytes.size<=LIMIT) { "书架清单过大，请使用本地备份" }
        val output=ByteArrayOutputStream()
        GZIPOutputStream(output).use { it.write(bytes) }
        return Base64.getEncoder().encodeToString(output.toByteArray()).also {
            require(it.length<=5242880) { "压缩后超过 5 MB，请使用本地备份" }
        }
    }
    fun unpack(data:String):String {
        require(data.length<=5242880)
        val out=ByteArrayOutputStream()
        GZIPInputStream(Base64.getDecoder().decode(data).inputStream()).use { input ->
            val buf=ByteArray(8192)
            while(true) {
                val n=input.read(buf)
                if(n<0) break
                require(out.size()+n<=LIMIT)
                out.write(buf,0,n)
            }
        }
        return out.toString("UTF-8")
    }
}
