package com.starreader.app.ui.anime

import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import org.json.*
import org.jsoup.Jsoup
import org.jsoup.helper.W3CDom
import org.w3c.dom.Node
import org.w3c.dom.NodeList
import java.net.InetAddress
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.xml.xpath.*

internal data class RuleHit(val rule:String,val source:String,val title:String,val cover:String="")
internal data class Road(val label:String,val episodes:List<Episode>)

internal object RuleHttp {
    fun url(raw:String):HttpUrl {
        val u=requireNotNull(AnimeCatalog.secure(raw)) {"仅支持 HTTPS"}.toHttpUrl()
        require(u.port==443 && u.host.contains('.') && !u.host.matches(Regex("[0-9.]+")) &&
            !u.host.endsWith(".local") && !u.host.endsWith(".localhost")) {"需要公开域名"}
        return u
    }
    private val client=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .callTimeout(10,TimeUnit.SECONDS).connectTimeout(5,TimeUnit.SECONDS)
        .dns(object : okhttp3.Dns {
            override fun lookup(host:String) = InetAddress.getAllByName(host).filterNot {
                it.isSiteLocalAddress || it.isLoopbackAddress || it.isLinkLocalAddress || it.isAnyLocalAddress ||
                    it.isMulticastAddress || (it.address.size==16 && (it.address[0].toInt() and 254)==252) ||
                    (it.address.size==4 && it.address[0].toInt()==100 && (it.address[1].toInt() and 192)==64)
            }.ifEmpty { throw java.net.UnknownHostException("非公网地址") }
        }).build()
    // Same public DNS filtering as rule requests, with HTTPS-only CDN redirects.
    val artworkClient by lazy {
        client.newBuilder().followRedirects(true)
            .connectTimeout(3, TimeUnit.SECONDS).callTimeout(7, TimeUnit.SECONDS)
            .addNetworkInterceptor { chain ->
                val req = chain.request()
                if (!req.url.isHttps || AnimeArtwork.resolve(req.url.toString()) == null) {
                    throw java.io.IOException("无效的封面地址")
                }
                chain.proceed(req)
            }.build()
    }
    fun read(request:Request,limit:Int=3*1024*1024):String {
        var req=request
        repeat(4) {
            url(req.url.toString())
            client.newCall(req).execute().use { res ->
                if(res.isRedirect && req.method=="GET") {
                    val next=requireNotNull(req.url.resolve(res.header("Location").orEmpty()))
                    require(next.host==req.url.host && next.isHttps) {"站点跳转，请检查规则"}
                    req=req.newBuilder().url(next).build()
                } else {
                    check(res.isSuccessful) {"HTTP "+res.code}
                    val body=requireNotNull(res.body)
                    require(!body.source().request(limit+1L)) {"返回内容过大"}
                    return body.string()
                }
            }
        }
        error("重定向过多")
    }
    fun probe(req:Request):String=client.newCall(req).execute().use { response ->
        when {
            !response.isSuccessful -> "播放页 HTTP "+response.code
            response.header("Content-Type").orEmpty().startsWith("video/") ||
                response.peekBody(80).string().trimStart().startsWith("#EXTM3U") -> "媒体可达"
            else -> "页面可达，待实播"
        }
    }
    fun file(url:String)=read(Request.Builder().url(url(url)).build(),256*1024)
}

private fun JSONObject.str(k:String)=optString(k).takeUnless { it=="null" }.orEmpty().trim()
private fun JSONObject.eachField(action:(String,String)->Unit) {
    keys().forEach { k->action(k,str(k)) }
}

// Restricted JSONPath subset used by Kazumi's nested and delimited chapter formats.
private fun Any.path(path:String):List<Any> {
    if(path.isBlank()) return emptyList()
    var rows=listOf(this)
    for(step in path.removePrefix("$").removePrefix(".").split('.').filter { it.isNotEmpty() }) {
        val field=step.substringBefore('[')
        rows=rows.flatMap { node ->
            val v=if(field.isEmpty()) node else (node as? JSONObject)?.opt(field)
            when {
                v==null || v==JSONObject.NULL -> emptyList()
                step.endsWith("[*]") && v is JSONArray -> List(v.length().coerceAtMost(2500)) {v.get(it)}
                '[' in step && v is JSONArray -> listOfNotNull(v.opt(step.substringAfter('[').substringBefore(']').toIntOrNull() ?: -1))
                else -> listOf(v)
            }
        }.take(2500)
    }
    return rows
}
private fun Any.value(path:String)=path(path).firstOrNull()?.toString()?.trim().orEmpty()
private class Markup(html:String) {
    private val doc=W3CDom().namespaceAware(false).fromJsoup(Jsoup.parse(html))
    private val xpath=XPathFactory.newInstance().newXPath()
    private val cache=mutableMapOf<String,XPathExpression>()
    fun select(pattern:String,parent:Node=doc):List<Node> {
        val relative=if(parent==doc) pattern else pattern.split('|').joinToString("|") {
            val part=it.trim()
            if(part.startsWith("//")) ".$part" else part
        }
        val expr=cache.getOrPut(relative) {xpath.compile(relative)}
        val nodes=expr.evaluate(parent,XPathConstants.NODESET) as NodeList
        return List(nodes.length.coerceAtMost(2500)) {nodes.item(it)}
    }
    fun text(pattern:String,parent:Node)=select(pattern,parent).firstNotNullOfOrNull {
        it.textContent?.trim()?.takeIf(String::isNotEmpty)
    }.orEmpty()
}
private fun Node.attr(key:String)=attributes?.getNamedItem(key)?.nodeValue.orEmpty()
private fun Node.href()=if(nodeType==Node.ATTRIBUTE_NODE) nodeValue else attr("href")

internal class KazumiRule(raw:String) {
    val json=JSONObject(raw)
    val name=json.str("name")
    val version=json.str("version")
    val base=RuleHttp.url(json.str("baseURL"))
    private val searchApi=json.optJSONObject("searchApiConfig").takeIf {json.str("searchMode")=="api"}
    private val chapterApi=json.optJSONObject("chapterApiConfig").takeIf {json.str("chapterMode")=="api"}
    val hosts=linkedSetOf(base.host)
    val mode=when {
        searchApi!=null && chapterApi!=null -> "接口"
        searchApi!=null || chapterApi!=null -> "混合"
        else -> "网页"
    }
    init {
        require(raw.length<=65536 && name.matches(Regex("""[\p{L}\p{N} _.-]{1,48}""")) &&
            name !in setOf(".","..") && version.length in 1..32 && json.optInt("api",1) in 1..10 &&
            json.str("type") in listOf("","anime")) {"规则名称、版本或类型不支持"}
        fun endpoint(pattern:String) {
            val u=RuleHttp.url(pattern)
            require('@' !in pattern.substringAfter("://").substringBefore('/'))
            hosts+=u.host
        }
        val xp=XPathFactory.newInstance().newXPath()
        fun xpath(key:String) {
            val pattern=json.str(key)
            require(pattern.length in 1..768 && !Regex("""\w+:\w+\s*\(""").containsMatchIn(pattern)) {"无效的 "+key}
            xp.compile(pattern)
        }
        if(searchApi==null) {
            require("@keyword" in json.str("searchURL")) {"搜索地址缺少关键词"}
            endpoint(json.str("searchURL"))
            for(k in listOf("searchList","searchName","searchResult")) xpath(k)
        } else for(k in listOf("listPath","sourcePath","namePath")) require(searchApi.str(k).isNotEmpty())
        if(chapterApi==null) {
            xpath("chapterRoads");xpath("chapterResult")
        } else {
            require(chapterApi.str("format") in setOf("nested","delimited"))
            chapterApi.optJSONObject("episodePage")?.str("url")?.takeIf { it.isNotBlank() }?.let(::endpoint)
        }
        for(cfg in listOfNotNull(searchApi,chapterApi)) {
            val req=cfg.getJSONObject("request")
            require(req.str("method").uppercase() in listOf("","POST","GET"))
            endpoint(req.str("url"))
        }
    }
    private fun link(href:String,from:HttpUrl=base):String? {
        if(href.isBlank() || href.startsWith("#")) return null
        val resolved = from.resolve(href) ?: return null
        // AGE publishes absolute HTTP hrefs even on its HTTPS pages. Never downgrade the transport.
        val uri = if (base.host == "www.agedm.io" && resolved.host == base.host &&
            resolved.scheme == "http" && resolved.port == 80) {
            resolved.newBuilder().scheme("https").port(443).build()
        } else resolved
        if(uri.host !in hosts) return null
        return runCatching { RuleHttp.url(uri.toString()).toString() }.getOrNull()
    }
    private fun expand(s:String,vars:Map<String,String>,encode:Boolean=false)=Regex("@[a-zA-Z]+").replace(s) { m ->
        val v=vars[m.value] ?: return@replace m.value
        if(encode) URLEncoder.encode(v,"UTF-8").replace("+","%20") else v
    }
    private fun target(req:JSONObject,vars:Map<String,String>):HttpUrl {
        val url=RuleHttp.url(expand(req.str("url"),vars,true))
        require(url.host in hosts)
        return url.newBuilder().apply {
            req.optJSONObject("query")?.eachField {k,v->addQueryParameter(k,expand(v,vars))}
        }.build()
    }
    private fun request(url:HttpUrl):Request.Builder {
        require(url.host in hosts)
        val b=Request.Builder().url(url).header("User-Agent",json.str("userAgent").ifEmpty {
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/130.0 Mobile Safari/537.36"
        })
        json.str("referer").takeIf {it.isNotEmpty()}?.let { b.header("Referer",RuleHttp.url(it).toString()) }
        return b
    }
    private fun api(cfg:JSONObject,vars:Map<String,String>):Request {
        val req=cfg.getJSONObject("request")
        val b=request(target(req,vars))
        req.optJSONObject("headers")?.eachField { k,v ->
            if (k.lowercase() in setOf("accept","x-bangumi-app","accept-language")) b.header(k,v)
        }
        if(req.str("method").equals("POST",true)) {
            val fields=req.optJSONObject("body") ?: JSONObject()
            if(req.str("bodyType")=="json") {
                fun replace(value:Any):Any = when(value) {
                    is JSONObject -> JSONObject().apply {value.keys().forEach {put(it,replace(value.get(it)))}}
                    is JSONArray -> JSONArray().apply {repeat(value.length()){put(replace(value.get(it)))}}
                    is String -> expand(value,vars)
                    else -> value
                }
                b.post(replace(fields).toString().toRequestBody("application/json".toMediaType()))
            } else b.post(FormBody.Builder().apply { fields.eachField { k,v->add(k,expand(v,vars)) } }.build())
        }
        return b.build()
    }
    fun search(query:String,fetch:(Request)->String={RuleHttp.read(it)}):List<RuleHit> {
        require(query.isNotBlank())
        val vars=mapOf("@keyword" to query.trim())
        val cfg=searchApi
        val items=if(cfg!=null) {
            val data=JSONTokener(fetch(api(cfg,vars))).nextValue()
            data.path(cfg.str("listPath")).mapNotNull { row ->
                val title=row.value(cfg.str("namePath")).ifBlank {row.value("$.name")}
                val id=row.value(cfg.str("sourcePath"))
                if(title.isBlank() || id.isBlank()) return@mapNotNull null
                val from=cfg.str("sourceTemplate").let { if(it.isBlank()) id else expand(it,mapOf("@source" to id),true) }
                val src=if(chapterApi==null) link(from) ?: return@mapNotNull null else from
                val image = AnimeArtwork.resolve(row.value(cfg.str("coverPath")), base.toString())
                    ?: (row as? JSONObject)?.let { AnimeArtwork.json(it, base.toString()) }.orEmpty()
                RuleHit(name,src,title,image)
            }
        } else {
            val url=RuleHttp.url(expand(json.str("searchURL"),vars,true))
            val req=request(url)
            if(json.optBoolean("usePost")) {
                val form=FormBody.Builder()
                repeat(url.querySize) { form.add(url.queryParameterName(it),url.queryParameterValue(it).orEmpty()) }
                req.url(url.newBuilder().query(null).build()).post(form.build())
            }
            val page=Markup(fetch(req.build()))
            page.select(json.str("searchList")).take(100).mapNotNull { row ->
                val anchor=page.select(json.str("searchResult"),row).firstOrNull() ?: return@mapNotNull null
                val src=link(anchor.href()) ?: return@mapNotNull null
                val images = page.select(".//img | .//picture/source | .//*[@style or @data-bg or @data-original]",row)
                val title=page.text(json.str("searchName"),row).ifBlank {anchor.attr("title")}
                    .ifBlank {images.firstOrNull()?.attr("alt").orEmpty()}
                if(title.isBlank()) return@mapNotNull null
                val cover = (images + row).firstNotNullOfOrNull { AnimeArtwork.image(url.toString(), it::attr) }
                RuleHit(name,src,title,cover.orEmpty())
            }
        }
        return items.filter {it.title.length<=180 && it.source.length<=2048}.distinctBy {it.source}.take(80)
    }
    /** Repair an old saved result using only its original rule and exact source identifier. */
    fun savedCover(hit: RuleHit, fetch: (Request) -> String = { RuleHttp.read(it) }): String? {
        require(hit.rule == name)
        if (chapterApi == null) {
            val url = RuleHttp.url(hit.source)
            val doc = Jsoup.parse(fetch(request(url).build()), hit.source)
            AnimeArtwork.detail(doc, hit.source)?.let { return it }
        }
        return search(hit.title, fetch).firstOrNull {
            it.source == hit.source && titleKey(it.title) == titleKey(hit.title)
        }?.cover?.takeIf { it.isNotBlank() }
    }

    fun roads(hit:RuleHit,fetch:(Request)->String={RuleHttp.read(it)}):List<Road> {
        require(hit.rule==name)
        val cfg=chapterApi
        val vars=mapOf("@source" to hit.source)
        val paths=if(cfg==null) {
            val detail=RuleHttp.url(hit.source)
            val page=Markup(fetch(request(detail).build()))
            page.select(json.str("chapterRoads")).take(24).mapIndexed { i,row ->
                Road("线路 "+(i+1),page.select(json.str("chapterResult"),row).mapNotNull { node ->
                    val u=link(node.href(),detail) ?: return@mapNotNull null
                    if(u==hit.source) return@mapNotNull null
                    Episode(node.textContent.trim().ifBlank {node.attr("title")}.take(72),u)
                })
            }
        } else {
            val data=JSONTokener(fetch(api(cfg,vars))).nextValue()
            val page=cfg.optJSONObject("episodePage")
            fun episode(label:String,url:String,i:Int,j:Int):Episode? {
                val fields=vars+mapOf("@roadIndex" to i.toString(),"@episodeNumber" to (j+1).toString(),
                    "@episodeIndex" to j.toString(),"@episodeUrl" to url)
                val dest=if(page!=null) target(page,fields).toString() else link(url) ?: return null
                return Episode(label.take(72),dest)
            }
            if(cfg.str("format")=="delimited") {
                val sep=cfg.str("roadSeparator").ifBlank {"$$$"}
                val names=data.value(cfg.str("roadNamesPath")).split(sep)
                data.value(cfg.str("roadEpisodesPath")).split(sep).take(24).mapIndexed { i,line ->
                    val field=cfg.str("fieldSeparator").ifBlank {"$"}
                    Road(names.getOrNull(i).orEmpty(),line.split(cfg.str("episodeSeparator").ifBlank {"#"}).take(2500)
                        .mapIndexedNotNull { j,pair -> if(field !in pair) null else episode(pair.substringBefore(field),pair.substringAfter(field),i,j) })
                }
            } else {
                val roads=if(cfg.str("roadsPath").isBlank()) listOf(data) else data.path(cfg.str("roadsPath"))
                roads.take(24).mapIndexed { i,road ->
                    Road(road.value(cfg.str("roadNamePath")),road.path(cfg.str("episodesPath")).mapIndexedNotNull { j,ep ->
                        episode(ep.value(cfg.str("episodeNamePath")),ep.value(cfg.str("episodeUrlPath")),i,j)
                    })
                }
            }
        }
        return paths.mapIndexed { i,road ->
            val eps=road.episodes.filter {it.url.length<=4096}.distinctBy {it.url}.mapIndexed {j,e->
                e.copy(name=e.name.ifBlank {"第"+(j+1)+"集"})
            }
            Road(road.label.take(32).ifBlank {"线路 "+(i+1)},eps)
        }.filter {it.episodes.isNotEmpty()}.distinctBy {it.episodes}
    }
}
