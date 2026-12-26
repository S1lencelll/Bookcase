package com.starreader.mobile

import com.starreader.app.ui.theme.WorkshopSkin
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import okio.*
import okio.Path.Companion.toPath

private const val PACK_BYTES = 6L * 1024 * 1024
private const val PREFIX = "content://star-archive/"
private const val FORMAT = "StarReader.Pack/1"

private val crcTable = IntArray(256) { value ->
    var bits=value
    repeat(8) { bits = (bits ushr 1) xor (if(bits and 1 != 0) 0xedb88320.toInt() else 0) }
    bits
}

private fun ByteArray.crc(): Int {
    var code = -1
    for (b in this) code=crcTable[(code xor b.toInt()) and 255] xor (code ushr 8)
    return code.inv()
}

// Android's ZipFile and iOS both read stored entries. Names and dates are generated locally,
// so the original path, Photos file name and modification time are never part of the packet.
internal fun storeThemeZip(entries: Map<String,ByteArray>): ByteArray {
    val output=Buffer()
    val index=Buffer()
    require(entries.size in 1..4)
    for ((name,bytes) in entries) {
        require(name=="manifest.json" || name.matches(Regex("media/[0-9]{1,4}[.][a-z0-9]{1,8}")))
        require(bytes.isNotEmpty() && bytes.size+output.size<=PACK_BYTES)
        val crc=bytes.crc()
        val position=output.size.toInt()
        output.writeIntLe(0x04034b50)
        index.writeIntLe(0x02014b50).writeShortLe(20)
        for (buffer in listOf(output,index)) {
            buffer.writeShortLe(20).writeShortLe(0).writeShortLe(0).writeShortLe(0).writeShortLe(33)
                .writeIntLe(crc).writeIntLe(bytes.size).writeIntLe(bytes.size)
                .writeShortLe(name.length).writeShortLe(0)
        }
        output.writeUtf8(name).write(bytes)
        index.writeShortLe(0).writeShortLe(0).writeShortLe(0).writeIntLe(0).writeIntLe(position).writeUtf8(name)
    }
    val offset=output.size.toInt()
    val size=index.size.toInt()
    output.writeAll(index)
    output.writeIntLe(0x06054b50).writeShortLe(0).writeShortLe(0)
        .writeShortLe(entries.size).writeShortLe(entries.size)
        .writeIntLe(size).writeIntLe(offset).writeShortLe(0)
    require(output.size<=PACK_BYTES)
    return output.readByteArray()
}

internal fun ShelfStore.workshopPack(skin:WorkshopSkin, include:Boolean):ByteArray {
    readSkin(skin.wire()) // Validate the name and palette before producing a shareable pack.
    val files=linkedMapOf<String,ByteArray>()
    var budget=PACK_BYTES
    fun asset(local:String):String {
        if(!include || local.isBlank()) return ""
        require(local.matches(Regex("[a-zA-Z0-9-]{1,64}[.](jpg|mp4|m4v|mov|ttf|otf)")))
        val name="media/${files.size}."+local.substringAfterLast('.')
        val bytes=fs.limited(root/"shelf-artwork"/local,budget)
        budget-=bytes.size
        files[name]=bytes
        return PREFIX+name
    }
    val theme = if(!include) skin.wire() else skin.copy(wall=asset(skin.wall),
        style=skin.style.copy(typeUri=asset(skin.style.typeUri),iconUri=asset(skin.style.iconUri))).wire(true)
    files["manifest.json"]=json("format" to FORMAT,"created" to now(),"theme" to theme).toString().encodeToByteArray()
    return storeThemeZip(files)
}

internal fun ShelfStore.readWorkshop(file:String):WorkshopSkin {
    require(file.matches(Regex("[0-9A-Za-z-]{1,64}[.](json|zip)")))
    val path=root/"theme-inbox"/file
    try {
        if(file.endsWith(".json"))return readSkin(read(path,16384).removePrefix("\uFEFF"))
        return unpackWorkshop(path)
    } finally { fs.delete(path,false) }
}

private fun ShelfStore.unpackWorkshop(path:Path):WorkshopSkin {
    require((fs.metadata(path).size ?: 0L) in 1..PACK_BYTES)
    val zip=fs.openZip(path)
    val manifest=zip.limited("/manifest.json".toPath(),64L*1024)
    val obj=codec.parseToJsonElement(manifest.decodeToString()).jsonObject
    require(obj.str("format")==FORMAT)
    val raw=obj.str("theme")
    val style=readSkin(raw)
    val theme=codec.parseToJsonElement(raw).jsonObject
    val finish=theme.child("finish")
    val media=mutableMapOf<String,ByteArray>()
    var limit=PACK_BYTES
    fun asset(link:String, type:String):String {
        if(link.isEmpty())return ""
        require(link.startsWith(PREFIX))
        val name=link.removePrefix(PREFIX)
        require(name.matches(Regex("media/[0-9]{1,4}[.][a-z0-9]{1,8}")))
        val bytes=zip.limited(("/"+name).toPath(),limit)
        limit-=bytes.size
        fun tag(i:Int,n:Int)=bytes.copyOfRange(i,i+n).decodeToString()
        // Only media whose signature matches its intended use can be adopted. A .bin from
        // Android's document picker is common for embedded fonts and JPEG photos.
        require(bytes.size>=12)
        val extension=when(type) {
            "font" -> when {
                tag(0,4)=="OTTO" -> "otf"
                tag(0,4)=="\u0000\u0001\u0000\u0000" -> "ttf"
                else -> return ""
            }
            "video" -> if(tag(4,4)=="ftyp") "mp4" else return ""
            else -> when {
                bytes[0].toInt()==-1 && bytes[1].toInt()==-40 -> "jpg"
                tag(1,3)=="PNG" || tag(8,4)=="WEBP" -> "jpg" // The image reader detects by content.
                else -> return ""
            }
        }
        val id="${freshId()}.$extension"
        media[id]=bytes
        return id
    }
    val video=finish.flag("video")
    val wall=asset(theme.str("wall"),if(video)"video" else "image")
    val font=asset(finish.str("typeUri"),"font")
    val icon=asset(finish.str("iconUri"),"image")
    if(media.isNotEmpty()) fs.createDirectories(root/"shelf-artwork")
    val saved=mutableListOf<Path>()
    try {
        for((name,bytes) in media) {
            val dest=root/"shelf-artwork"/name
            require(!fs.exists(dest))
            saved+=dest
            fs.write(dest,mustCreate=true) { write(bytes) }
        }
    } catch(e:Exception) {
        saved.forEach { fs.delete(it,false) }
        throw e
    }
    return style.copy(wall=wall,style=style.style.copy(video=video && wall.isNotBlank(),typeUri=font,iconUri=icon))
}

internal suspend fun LibraryState.shareWorkshop(value:WorkshopSkin,pack:Boolean,include:Boolean) {
    val name="StarReader-Theme-${freshId()}." + if(pack)"zip" else "json"
    withContext(Dispatchers.Default) {
        val path=store.exports/name
        if(pack) {
            val bytes=store.workshopPack(value,include)
            store.fs.createDirectories(store.exports)
            store.fs.write(path) { write(bytes) }
        } else {
            val encoded=value.wire()
            readSkin(encoded)
            store.write(path,encoded)
        }
    }
    bridge.call("share",json("file" to name))
}
