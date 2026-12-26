package com.starreader.app.data.artwork

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

class DailyArtworkClientTest {
    private val url = "https://i.pixiv.re/img-original/img/2025/01/02/03/04/05/90_p1.png"
    private fun item() = JSONObject().put("r18",false).put("pid",90).put("uid",55).put("title","星空")
        .put("author","一月").put("width",2000).put("height",3000).put("p",1).put("aiType",1)
        .put("tags",JSONArray(listOf("风景","星空")))
        .put("urls",JSONObject().put("original",url)
            .put("regular",url.replace("img-original","img-master").replace(".png","_master1200.jpg")))
    private fun payload(vararg items: JSONObject) =
        JSONObject().put("error","").put("data",JSONArray(items.toList())).toString()

    @Test fun ratingRespectsSwitchAndSurvivesCache() {
        val old=JSONObject(ArtworkFilter().json()).also { it.remove("includeR18") }
        assertFalse(ArtworkFilter.read(old.toString()).includeR18)
        val enabled=ArtworkFilter(includeR18=true)
        val flagged=DailyArtworkClient.parse(payload(item().put("r18",true)),includeR18=true).single()
        assertTrue(flagged.allowedBy(enabled))
        val second=item().put("pid",91)
        val urls=second.getJSONObject("urls")
        for(k in listOf("original","regular")) urls.put(k,urls.getString(k).replace("90_p","91_p"))
        assertEquals(listOf(true,false), DailyArtworkClient.parse(
            payload(item().put("r18",true),second),includeR18=true).map { it.isR18 })
        assertEquals("2", DailyArtworkClient.requestUrl(enabled).queryParameter("r18"))
        assertTrue(enabled.forSource(ArtworkSource.LOLI).forSource(ArtworkSource.PIXIV).includeR18)
        assertFalse(flagged.allowedBy(ArtworkFilter()))
        assertFalse(flagged.allowedBy(enabled.forSource(ArtworkSource.LOLI)))
        assertTrue(DailyArtwork.read(flagged.json())!!.isR18)
        assertTrue(DailyArtworkClient.parse(payload(item().put("r18","false"))).isEmpty())
    }

    @Test fun parsesBothLayersAndRestoresAlbumEntry() {
        val art = DailyArtworkClient.parse(payload(item(),item())).single()
        assertEquals("pixiv_90_p1.png",art.fileName)
        assertEquals("image/png",art.mime)
        assertEquals(2000,art.width)
        assertEquals(listOf("风景","星空"),art.tags)
        assertTrue(art.regularUrl.endsWith("90_p1_master1200.jpg"))
        assertEquals(url,art.originalUrl)
        assertEquals(art,DailyArtwork.read(art.json()))
    }

    @Test fun rejectsRejectedRatingsMissingRatingsAndWrongPages() {
        val unknown = item().also { it.remove("r18") }
        val mismatch = item().put("p",2)
        val badHost = item().put("urls",JSONObject().put("original",url.replace("pixiv.re","example.com")))
        assertTrue(DailyArtworkClient.parse(payload(unknown,item().put("r18",true),mismatch,badHost)).isEmpty())
    }

    @Test fun handlesEmptyAndServiceErrors() {
        assertTrue(DailyArtworkClient.parse(payload()).isEmpty())
        assertThrows(ArtworkError::class.java) { DailyArtworkClient.parse("""{"error":"invalid"}""") }
        val error = assertThrows(ArtworkError::class.java) { DailyArtworkClient.parse("",429) }
        assertTrue(error.message!!.contains("稍等"))
    }

    @Test fun pinsRatingAndEscapesSearch() {
        val filter = ArtworkFilter(false,Composition.VERTICAL,"星空&r18=1",55,"一月",ArtworkMirror.NL)
        assertEquals(filter,ArtworkFilter.read(filter.json()))
        val request = DailyArtworkClient.requestUrl(filter)
        assertEquals(listOf("0"),request.queryParameterValues("r18"))
        assertEquals("3",request.queryParameter("num"))
        assertEquals(listOf("original","regular"),request.queryParameterValues("size"))
        assertEquals("lt1",request.queryParameter("aspectRatio"))
        assertEquals("55",request.queryParameter("uid"))
        assertEquals(filter.tag,request.queryParameter("tag"))
        assertEquals("i.pixiv.nl",request.queryParameter("proxy"))
        assertEquals("true",DailyArtworkClient.requestUrl(ArtworkFilter()).queryParameter("excludeAI"))
    }

    @Test fun mirrorsAreOrderedAndRestricted() {
        val other = url.replace(".re/",".nl/")
        val libre = url.replace("i.pixiv.re","proxy.libre.land/pixiv/image")
        val darkness = url.replace("i.pixiv.re","pixiv.darkness.services")
        val all = listOf(url,other,libre,darkness)
        assertEquals(all,buildMirrorUrls(url))
        assertEquals(listOf(other,url,libre,darkness),buildMirrorUrls(other,"i.pixiv.nl"))
        assertEquals(all,buildMirrorUrls(url,"invalid.org"))
        assertEquals(all,buildMirrorUrls("$libre?token=private#fragment"))
        assertEquals(libre,buildMirrorUrls(darkness,ArtworkMirror.LIBRE.host).first())
        assertEquals(darkness,buildMirrorUrls(url,ArtworkMirror.DARKNESS.host).first())
        assertTrue(buildMirrorUrls(libre.replace("/pixiv/image/","/other/")).isEmpty())
        assertTrue(buildMirrorUrls("http://i.pixiv.nl/a").isEmpty())
        assertTrue(buildMirrorUrls(url.replace(".re/",".re.invalid/")).isEmpty())
    }

    @Test fun newestHundredUniquePagesOnly() {
        val art = requireNotNull(DailyArtwork.read(item()))
        val result = limitAlbum(listOf(art,art) + (2..120).map { art.copy(pageIndex = it) })
        assertEquals(100,result.size)
        assertEquals(art,result.first())
        assertEquals(100,result.last().pageIndex)
    }

    @Test fun copyIsByteExactAndRejectsTruncation() {
        val input = ByteArray(200003) { (it * 71).toByte() }
        val output = ByteArrayOutputStream()
        val progress = mutableListOf<Int>()
        ArtworkSaver.transfer(input.inputStream(),output,input.size.toLong(),progress::add)
        assertArrayEquals(input,output.toByteArray())
        assertEquals(100,progress.last())
        assertThrows(IOException::class.java) {
            ArtworkSaver.transfer(input.inputStream(),ByteArrayOutputStream(),input.size + 1L) {}
        }
    }
}
