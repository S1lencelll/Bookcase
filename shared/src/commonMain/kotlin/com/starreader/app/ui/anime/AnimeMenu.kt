package com.starreader.app.ui.anime

internal data class Episode(val name: String, val url: String)

internal interface AnimeDisplay {
    val id: String
    val name: String
    val cover: String
    val info: String
    val episodes: List<Episode>
    val sources: Int
}

internal object AnimeMenu {
    const val CALENDAR = "https://api.bgm.tv/calendar"
    val platforms = listOf("无尽","光速","百度资源","自定义","番茄动漫","动漫共和国","次元城")
    val hosts=listOf("api.wujinapi.me","api.guangsuapi.com","api.apibdzy.com")
    const val TOMATO=4
    const val REPUBLIC=5
    const val CYCANI=6
    val sites=mapOf(TOMATO to "https://www.fqdm.cc",REPUBLIC to "https://www.dmghg1.com")
}
