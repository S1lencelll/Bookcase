package com.starreader.app.ui.starlight

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import com.starreader.app.ui.theme.WorkshopSkin
import com.starreader.app.ui.theme.encode
import com.starreader.app.ui.theme.decode
import org.json.*
import java.io.*
import java.util.UUID
import java.util.zip.*

private const val HOUSE="star_companion"
private const val MUSIC="starlight_music"
private const val STYLE="appearance"
private val sections=listOf(HOUSE,MUSIC,STYLE)
private const val LIMIT=768L*1024*1024
private const val CONFIG=12*1024*1024
private const val PACK=6*1024*1024
private const val BACKUP="StarReader.Studio/1"
private const val THEME="StarReader.Pack/1"

// Only the local, non-executable data for these features may be imported. In particular
// never restore account keys, overlay permissions, a script, or an arbitrary content URI.
private fun valid(group:String,k:String,v:Any):Boolean {
    if(k.length !in 1..256 || k.any {it.isISOControl()}) return false
    fun int(range:IntRange)=v is Int && v in range
    fun str(limit:Int)=v is String && v.length<=limit
    return when(group){
        HOUSE -> when {
            k in setOf("x","y")->v is Number && v.toDouble() in 0.0..1.0
            k in setOf("role","outfit","mood")->int(0..3)
            k in setOf("layout","daylight","weather")->int(0..2)
            k in setOf("stars","affinity")->int(0..10000000)
            k in setOf("onShelf","entry","wander") || k.startsWith("item:")->v is Boolean
            k=="talk"->str(200000) && JSONArray(v.toString()).length()<=60 && readLines(v.toString()).size%2==0
            k=="notes"->str(1800)
            k.matches(Regex("layout:[012]"))->str(9000) && unpack(JSONArray(v.toString())).size<=30
            k in setOf("roomPaper","first","gift","title","address") || k.startsWith("claim:") ||
                k.startsWith("slot:") || k.matches(Regex("sprite:[0-3]:[0-3]"))->str(3000)
            else->false
        }
        MUSIC -> when {
            k=="lastMs"->v is Number && v.toLong() in 0..86400000L
            k=="order"->int(0..2)
            k=="size"->int(14..28)
            k=="ink"->v is Int && v in listOf(-1,0xffffdda1.toInt(),0xffa1ffee.toInt(),0xffffc3e6.toInt())
            k=="fade"->v is Boolean
            k in setOf("volume","bookVolume") || k.matches(Regex("layer[0-3]"))->int(0..100)
            k.startsWith("offset:")->int(-15000..15000)
            k.startsWith("lrc:")->str(256000)
            k=="lastSong" || k.matches(Regex("book:[0-9]+"))->str(200)
            k in setOf("tracks","lists","lastQueue") || k.startsWith("list:")->str(CONFIG) &&
                JSONArray(v.toString()).let { a->a.length()<=30000 && (0 until a.length()).all {a.get(it) is String} }
            else->false
        }
        STYLE -> when {
            k=="mode"->int(0..2)
            k=="workshop"->str(16000)
            k=="themes"->str(CONFIG) && JSONArray(v.toString()).length()<=500
            k.startsWith("scene.")->str(20)
            else->false
        }
        else -> false
    }
}

private fun transform(root:JSONObject,themeOnly:Boolean,asset:(String)->String) {
    fun link(u:String)=if(u.isBlank()) "" else asset(u)
    fun skin(text:String):String {
        val d=WorkshopSkin.decode(text,true)
        return d.copy(wall=link(d.wall),style=d.style.copy(typeUri=link(d.style.typeUri),iconUri=link(d.style.iconUri))).encode(true)
    }
    require(root.getString("format")==if(themeOnly) THEME else BACKUP)
    if(themeOnly) { root.put("theme",skin(root.getString("theme")));return }
    sections.forEach {group->
        val o=root.getJSONObject(group)
        for(k in o.keys().asSequence().toList()) {
            require(valid(group,k,o.get(k))) {"不支持的数据项"}
            when {
                k=="workshop" ->o.put(k,skin(o.getString(k)))
                k=="themes" -> {
                    val a=JSONArray(o.getString(k))
                    o.put(k,JSONArray(List(a.length()){skin(a.getString(it))}).toString())
                }
                k=="roomPaper" || k.startsWith("sprite:")->o.put(k,link(o.getString(k)))
                k=="tracks" -> {
                    val a=JSONArray(o.getString(k))
                    val ids=hashSetOf<String>()
                    for(i in 0 until a.length()){
                        val t=JSONObject(a.getString(i))
                        val id=t.getString("id")
                        require(id.matches(Regex("(file|link):[a-zA-Z0-9-]{1,90}")) && ids.add(id))
                        require(t.getString("title").length<=500 && t.getString("artist").length<=500)
                        val u=t.getString("uri")
                        if(id.startsWith("file:")) t.put("uri",asset(u)) else {
                            val uri=java.net.URI(u)
                            require(uri.scheme=="https" && uri.host!=null && uri.userInfo==null)
                        }
                        a.put(i,t.toString())
                    }
                    o.put(k,a.toString())
                }
            }
        }
    }
}

private fun InputStream.copyLimited(out:OutputStream,limit:Long):Long {
    val buffer=ByteArray(32768)
    var count=0L
    while(true) {
        val n=read(buffer)
        if(n<0)break
        count+=n
        require(count<=limit){"文件超出容量限制"}
        out.write(buffer,0,n)
    }
    return count
}

internal fun writeStar(ctx:Context,output:OutputStream,skin:WorkshopSkin?=null,includeAssets:Boolean=true) {
    val root=JSONObject().put("format",if(skin==null)BACKUP else THEME).put("created",System.currentTimeMillis())
    if(skin!=null)root.put("theme",skin.encode(includeAssets))
    else for(g in sections) {
        val data=JSONObject()
        ctx.getSharedPreferences(g,0).all.forEach { (k,v)->
            if(v!=null && valid(g,k,v)) data.put(k,v)
        }
        root.put(g,data)
    }
    val map=mutableMapOf<String,String>()
    var total=0L
    ZipOutputStream(output.buffered()).use {zip->
        transform(root,skin!=null){source->
            require(source.startsWith("content://"))
            map.getOrPut(source) {
                val uri=Uri.parse(source)
                require(map.size<2048)
                val ext=android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(ctx.contentResolver.getType(uri))
                    ?.takeIf {it.matches(Regex("[a-z0-9]{1,8}"))} ?: "bin"
                val name="media/${map.size}.$ext"
                zip.putNextEntry(ZipEntry(name))
                total+=ctx.contentResolver.openInputStream(uri)!!.use {it.copyLimited(zip,(if(skin==null)LIMIT else PACK.toLong())-total)}
                zip.closeEntry()
                "content://star-archive/$name"
            }
        }
        val bytes=root.toString().toByteArray()
        require(bytes.size<=CONFIG)
        zip.putNextEntry(ZipEntry("manifest.json"))
        zip.write(bytes)
        zip.closeEntry()
    }
}

internal class PreparedStar(val root:JSONObject,private val dir:File,val count:Int) {
    val theme get()=if(root.has("theme")) WorkshopSkin.decode(root.getString("theme"),true) else null
    private var retained=false
    fun discard(){if(!retained)dir.deleteRecursively()}
    fun retain(){retained=true}
    fun description():String {
        val h=root.getJSONObject(HOUSE)
        val m=root.getJSONObject(MUSIC)
        val t=root.getJSONObject(STYLE)
        return "星砂 ${h.optInt("stars",30)}　默契 ${h.optInt("affinity")}\n"+
            "音乐 ${JSONArray(m.optString("tracks","[]")).length()} 首　主题 ${JSONArray(t.optString("themes","[]")).length()} 套\n"+
            "对话 ${readLines(h.optString("talk","[]")).size/2} 轮　资源 $count 个"
    }
    fun apply(ctx:Context){
        check(theme==null && !retained)
        val prefs=sections.associateWith {ctx.getSharedPreferences(it,0)}
        val old=prefs.mapValues {it.value.all.toMap()}
        fun set(g:String,data:Map<String,*>) {
            val e=prefs.getValue(g).edit()
            old.getValue(g).keys.forEach {k->
                if(k !in setOf("catalog","actor"))e.remove(k)
            }
            prefs.getValue(g).all.keys.filter {it !in setOf("catalog","actor")}.forEach {e.remove(it)}
            data.forEach {(k,v)->when(v){
                is Boolean->e.putBoolean(k,v)
                is String->e.putString(k,v)
                is Number->when(k) {
                    "x","y"->e.putFloat(k,v.toFloat())
                    "lastMs"->e.putLong(k,v.toLong())
                    else->e.putInt(k,v.toInt())
                }
            }}
            check(e.commit())
        }
        try {
            for(g in sections){
                val o=root.getJSONObject(g)
                set(g,o.keys().asSequence().associateWith {o.get(it)})
            }
            retained=true
        }catch(e:Exception){ old.forEach {(g,v)->runCatching {set(g,v)}};throw e }
    }
}

internal fun prepareStar(ctx:Context,input:InputStream,pack:Boolean=false):PreparedStar {
    val dir=File(ctx.filesDir,"studio-assets/"+UUID.randomUUID())
    val tmp=File.createTempFile("star",".zip",ctx.cacheDir)
    val limit=if(pack) PACK.toLong() else LIMIT
    try {
        input.use {stream->tmp.outputStream().use {stream.copyLimited(it,limit+CONFIG)}}
        ZipFile(tmp).use {zip->
            require(zip.size() in 1..2049)
            val meta=zip.getEntry("manifest.json")!!
            require(meta.size in 1..CONFIG.toLong())
            val bytes=zip.getInputStream(meta).use {it.readNBytesCompat(CONFIG)}
            require(CRC32().apply {update(bytes)}.value==meta.crc)
            val o=JSONObject(bytes.toString(Charsets.UTF_8))
            var total=0L
            val saved=mutableMapOf<String,String>()
            transform(o,pack){link->
                require(link.matches(Regex("content://star-archive/media/[0-9]{1,4}[.][a-z0-9]{1,8}")))
                saved.getOrPut(link) {
                    val name=link.removePrefix("content://star-archive/")
                    val entry=zip.getEntry(name)!!
                    require(entry.size in 1..(limit-total))
                    dir.mkdirs()
                    val f=File(dir,name.substringAfterLast('/'))
                    val crc=CRC32()
                    total+=CheckedInputStream(zip.getInputStream(entry),crc).use {source->
                        f.outputStream().use {source.copyLimited(it,entry.size)}
                    }
                    require(crc.value==entry.crc)
                    StudioAssets.uri(ctx,f).toString()
                }
            }
            require(saved.size+1==zip.size())
            return PreparedStar(o,dir,saved.size)
        }
    }catch(e:Exception){dir.deleteRecursively();throw e}finally {tmp.delete()}
}
