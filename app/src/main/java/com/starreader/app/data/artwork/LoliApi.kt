package com.starreader.app.data.artwork

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

enum class ArtworkSource(val label: String) {
    PIXIV("Pixiv 插画"), LOLI("LoliAPI 壁纸")
}

/** LoliAPI returns one wallpaper per call. Its id is local to the pc/pe collection. */
internal object LoliApi {
    private const val canonical = "eo-img.loliapi.com"
    private val hosts = setOf(canonical, "eo-img.544521.xyz", "eo-img.521799.xyz",
        "eo-img.20240828.xyz", "eo-img.mint.ac.cn")
    private val path = Regex("""/i/(pc|pe)/img(\d{1,10})\.(webp|jpg|jpeg|png)""")

    fun requestUrl(aspect: Composition): HttpUrl {
        val route = when (aspect) {
            Composition.VERTICAL -> "acg/pe"
            Composition.HORIZONTAL -> "acg/pc"
            Composition.ANY -> "bg"
        }
        return "https://www.loliapi.com/$route/?type=json".toHttpUrl()
    }

    fun urls(raw: String): List<String> {
        val url = raw.toHttpUrlOrNull() ?: return emptyList()
        if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() || url.password.isNotEmpty() ||
            !path.matches(url.encodedPath) || url.query != null || url.fragment != null) return emptyList()
        // Never follow arbitrary hosts supplied by metadata. Newly rotated mirrors
        // can still be read through the service's own CDN using the same asset path.
        if (!url.host.startsWith("eo-img.")) return emptyList()
        val primary = url.newBuilder().host(canonical).build().toString()
        return listOfNotNull(url.toString().takeIf { url.host in hosts },primary).distinct()
    }

    fun read(data: JSONObject): DailyArtwork? {
        if (data.has("r18") && data.opt("r18") != false) return null
        val url = urls(data.optString("url").ifBlank { data.optString("imgurl") }).firstOrNull() ?: return null
        val (group,id,ext) = path.matchEntire(url.toHttpUrl().encodedPath)!!.destructured
        val width = data.optInt("width")
        val height = data.optInt("height")
        if (width !in 1..65535 || height !in 1..65535) return null
        val name = if (group == "pe") "手机壁纸" else "桌面壁纸"
        return DailyArtwork(id.toLong(),0,0,"$name · $id","",width,height,emptyList(),ext,
            url,"",0,ArtworkSource.LOLI)
    }
}
