package com.starreader.app.data.repo

import com.starreader.app.data.local.WebRuleEntity
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.IOException

internal data class WebCatalog(val url:String,val toc:WebNovelParser.TocResult,val initial:Int=0) {
    companion object {
        private val chapterPath=Regex("""/(?:\d+/\d+/|novel/\d+/yuedu-)\d+(?:_\d+)?\.s?html?$""",RegexOption.IGNORE_CASE)
        fun chapterAddress(url:String)=url.toHttpUrlOrNull()?.let {chapterPath.containsMatchIn(it.encodedPath)}==true
        fun splitChapter(url:String)=url.toHttpUrlOrNull()?.host?.removePrefix("www.")=="flwmti.com" && url.substringBefore('?').substringAfterLast('/').matches(Regex("""yuedu-\d+\.html"""))

        suspend fun readPart(url:String,page:Int,load:suspend()->Result<String>):String? {
            repeat(3) { attempt->
                val result=load()
                val error=result.exceptionOrNull()
                if(error is CancellationException) throw error
                if(error?.message?.contains(Regex("""HTTP 4\d\d"""))==true) return null
                val html=result.getOrNull()
                if(!html.isNullOrBlank()) {
                    val doc=Jsoup.parse(html,url)
                    checkPage(doc)
                    val number=Regex("""第\s*(\d+)\s*页""").find(doc.selectFirst("h1")?.text().orEmpty())?.groupValues?.get(1)?.toIntOrNull()
                    if(number!=null && number!=page) return null
                    if(doc.selectFirst("#chaptercontent")?.text()?.isNotBlank()==true) return html
                }
                if(attempt<2) kotlinx.coroutines.delay(350L*(attempt+1))
            }
            return null
        }

        private val directory=Regex("""^(?:返回|回到|查看|完整|全部|章节|章節|本书|本書|小说|小說|正文|书籍)*(?:目录|目錄|章节列表|章節列表|全部章节|全部章節)$""")
        private val nav=Regex("""^(?:上|下|前|后|後)一?[页頁章話话節节回]$""")
        private fun label(s:String)=s.filter {it.isLetterOrDigit()}
        private fun checkPage(doc:Document) {
            if(doc.selectFirst("#challenge-form,#challenge-running,script[src*=/cdn-cgi/challenge-platform]")!=null ||
                Regex("just a moment|attention required|请稍候|安全验证|访问受限|403 forbidden|404 not found|人机验证",RegexOption.IGNORE_CASE).containsMatchIn(doc.title()))
                throw IOException("页面要求验证或暂不可用，请打开网页确认后重试")
        }
        fun key(url:String?)=url?.toHttpUrlOrNull()?.let {
            it.host+it.encodedPath.replace(Regex("""_\d+(?=\.html?$)"""),"")+(it.encodedQuery?.let {q->"?"+q} ?: "")
        }
        suspend fun resolve(start:String,rule:WebRuleEntity?,load:suspend(String)->String):WebCatalog {
            val origin=start.toHttpUrl()
            fun sameSite(base:String,raw:String):String? {
                if(ChapterLinkRepair.placeholder(raw)) return null
                val url=base.toHttpUrl().resolve(raw)?.newBuilder()?.fragment(null)?.build() ?: return null
                return url.takeIf {it.host==origin.host && it.port==origin.port && it.scheme==origin.scheme &&
                    it.username.isEmpty() && it.password.isEmpty()}?.toString()
            }
            val html=load(start)
            val doc=Jsoup.parse(html,start)
            checkPage(doc)
            val direct=WebNovelParser.parseToc(html,start,rule)
            val candidates=linkedSetOf<String>()
            val links=doc.select("a[href]")
            val numeric=chapterPath.containsMatchIn(origin.encodedPath)
            val hasNav=links.any {nav.matches(label(it.text()))}
            links.filter {directory.matches(label(it.text())) || it.attr("rel")=="contents"}.forEach {
                sameSite(start,it.attr("href"))?.let(candidates::add)
            }
            doc.select("meta[property=og:novel:read_url],meta[property=og:novel:book_url]").forEach {
                sameSite(start,it.attr("content"))?.let(candidates::add)
            }
            if(numeric) sameSite(start,"./")?.let(candidates::add)
            candidates.remove(origin.toString())
            val body=doc.selectFirst("#content,#chaptercontent,.read-content,.readcontent,#BookText,article")?.text().orEmpty()
            val chapter=numeric || direct.entries.size<4 && (hasNav || candidates.isNotEmpty()) &&
                (body.length>=80 || ChapterLinkRepair.numbered(doc.selectFirst("h1")?.text().orEmpty()) ||
                    direct.entries.size<=3 && hasNav && links.any {label(it.text()).endsWith("章")})
            suspend fun pages(root:String,first:String):WebNovelParser.TocResult {
                val visited=linkedSetOf<String>()
                var url=root
                var raw=first
                val toc=WebNovelParser.parseToc(raw,url,rule)
                val rows=linkedMapOf<String,WebNovelParser.TocEntry>()
                while(visited.add(url)) {
                    val current=Jsoup.parse(raw,url)
                    checkPage(current)
                    val list=if(url==root) toc else WebNovelParser.parseToc(raw,url,rule)
                    val before=rows.size
                    list.entries.filterNot {nav.matches(label(it.title)) || directory.matches(label(it.title))}
                        .forEach {rows.putIfAbsent(it.url,it)}
                    if(rows.size==before && url!=root) throw IOException("后续目录页无有效章节，请稍后重试")
                    val options=current.select(".listpage select option[value]")
                    if(options.isNotEmpty() && options.last()?.hasAttr("selected")==true) break
                    val next=WebNovelParser.parseNextPage(raw,url,rule) ?:
                        current.selectFirst("a.morechapter[href]")?.attr("href") ?: current.select("a[href]").firstOrNull {
                        label(it.text()) in setOf("下一页","下一頁","下页","下頁") &&
                            (it.closest(".page,.pages,.pagination,.pagelink,#pagelink,.listpage")!=null ||
                                list.entries.count {e->ChapterLinkRepair.numbered(e.title)}>=3)
                    }?.attr("href") ?: break
                    val target=sameSite(url,next) ?: break
                    if(target in visited || rows.containsKey(target)) break
                    if(visited.size>=100) throw IOException("目录超过 100 页，未保存截断目录")
                    raw=load(target);url=target
                }
                return toc.copy(entries=rows.values.toList())
            }
            if(chapter || direct.entries.size<2 && candidates.isNotEmpty()) {
                var failure:Exception?=null
                for(url in candidates.take(4)) {
                    try {
                        val toc=pages(url,load(url))
                        val index=toc.entries.indexOfFirst {key(it.url)==key(start)}
                        if(toc.entries.size>=2 && (index>=0 || !chapter && toc.entries.any {ChapterLinkRepair.numbered(it.title)}))
                            return WebCatalog(url,toc,index.coerceAtLeast(0))
                    } catch(e:CancellationException) {throw e}
                      catch(e:Exception) {failure=e}
                }
                if(chapter && candidates.isNotEmpty()) throw IOException(failure?.message ?: "未找到包含本章的完整目录，请粘贴本书目录页")
            }
            if(!chapter && direct.entries.size>=2) return WebCatalog(start,pages(start,html))
            if(WebNovelParser.parseContent(html,start,rule).length<80) throw IOException("未找到小说目录或可读正文")
            return WebCatalog(start,direct.copy(entries=listOf(WebNovelParser.TocEntry(direct.bookTitle,start))))
        }
    }
}
