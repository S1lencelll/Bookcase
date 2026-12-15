package com.starreader.app.data.repo

import org.json.JSONObject
import java.net.URLEncoder

internal object MangaDex {
    const val SITE="https://api.mangadex.org"
    private val uuid=Regex("[a-f0-9-]{36}")
    private const val languages="availableTranslatedLanguage%5B%5D=zh&availableTranslatedLanguage%5B%5D=zh-hk"

    fun listUrl(query:String,page:Int):String {
        val filter=if(query.isBlank()) "order%5BlatestUploadedChapter%5D=desc" else "title="+URLEncoder.encode(query,"UTF-8")
        return "$SITE/manga?limit=20&offset="+(page-1).coerceAtLeast(0)*20+
            "&contentRating%5B%5D=safe&"+languages+"&includes%5B%5D=cover_art&includes%5B%5D=author&"+filter
    }

    fun books(raw:String,name:String):List<SourceBook> {
        val rows=JSONObject(raw).getJSONArray("data")
        return buildList {
            for(i in 0 until rows.length()) {
                val row=rows.getJSONObject(i)
                val id=row.getString("id")
                val attr=row.getJSONObject("attributes")
                if(!uuid.matches(id) || attr.optString("contentRating")!="safe") continue
                val titles=attr.getJSONObject("title")
                val aliases=attr.optJSONArray("altTitles")
                val zh=listOf("zh","zh-hk").firstNotNullOfOrNull { lang ->
                    titles.optString(lang).takeIf { it.isNotBlank() } ?: (0 until (aliases?.length() ?: 0)).firstNotNullOfOrNull {
                        aliases?.optJSONObject(it)?.optString(lang)?.takeIf { text -> text.isNotBlank() }
                    }
                }
                val title=zh ?: titles.optString(titles.keys().next())
                val rel=row.getJSONArray("relationships")
                var author=""
                var cover:String?=null
                for(j in 0 until rel.length()) {
                    val r=rel.getJSONObject(j)
                    val values=r.optJSONObject("attributes") ?: continue
                    when(r.optString("type")) {
                        "author" -> author=values.optString("name")
                        "cover_art" -> cover="https://uploads.mangadex.org/covers/"+id+"/"+values.optString("fileName")+".256.jpg"
                    }
                }
                val desc=attr.optJSONObject("description")
                add(SourceBook(title,author,"$SITE/manga/$id",cover,desc?.optString("zh")?.ifBlank {desc.optString("zh-hk")},
                    "中文漫画",null,SITE,name))
            }
        }
    }

    suspend fun toc(url:String,get:suspend (String)->String):List<SourceChapter> {
        val id=url.removePrefix("$SITE/manga/")
        require(uuid.matches(id))
        val result=linkedMapOf<String,SourceChapter>()
        var offset=0
        do {
            val page=JSONObject(get("$SITE/manga/$id/feed?translatedLanguage%5B%5D=zh&translatedLanguage%5B%5D=zh-hk&order%5Bchapter%5D=asc&limit=100&offset="+offset))
            val list=page.getJSONArray("data")
            for(i in 0 until list.length()) {
                val row=list.getJSONObject(i)
                val key=row.getString("id")
                val attr=row.getJSONObject("attributes")
                if(!uuid.matches(key) || attr.optInt("pages")<=0 || !attr.isNull("externalUrl")) continue
                val no=if(attr.isNull("chapter")) "番外" else "第"+attr.optString("chapter")+"话"
                val lang=if(attr.optString("translatedLanguage")=="zh") "简" else "繁"
                val title=if(attr.isNull("title")) "" else attr.optString("title")
                result[key]=SourceChapter("[$lang] $no $title","$SITE/chapter/$key")
            }
            offset+=list.length()
            if(list.length()==0) break
        } while(offset<page.optInt("total") && offset<10000)
        return result.values.toList()
    }

    suspend fun pages(url:String,get:suspend (String)->String):List<String> {
        val id=url.removePrefix("$SITE/chapter/")
        require(uuid.matches(id))
        val response=JSONObject(get("$SITE/at-home/server/$id?forcePort443=true"))
        val base=response.getString("baseUrl")
        require(base.startsWith("https://"))
        val chapter=response.getJSONObject("chapter")
        val pages=chapter.getJSONArray("data")
        val small=chapter.optJSONArray("dataSaver")
        val reduced=small!=null && small.length()==pages.length()
        val prefix=base+(if(reduced) "/data-saver/" else "/data/")+chapter.getString("hash")+"/"
        return List(pages.length()) {prefix+(if(reduced) requireNotNull(small) else pages).getString(it)}
    }
}
