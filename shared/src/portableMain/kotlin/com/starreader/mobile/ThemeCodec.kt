package com.starreader.mobile

import com.starreader.app.ui.theme.*
import kotlinx.serialization.json.*

private val imageName = Regex("[A-Za-z0-9-]{1,64}\\.jpg")
private val videoName = Regex("[A-Za-z0-9-]{1,64}\\.(mov|m4v|mp4)")
private val fontName = Regex("[A-Za-z0-9-]{1,64}\\.(ttf|otf)")
internal fun Int.sixDigits() = (this and 0xffffff).toString(16).uppercase().padStart(6,'0')

/** StarReader.Theme/1. Local assets never travel with the exported color scheme. */
internal fun WorkshopSkin.wire(local:Boolean=false):String {
    val appearance=with(style) {
        val keys=json("font" to font,"scale" to scale,"nav" to nav,"columns" to columns,"ratio" to ratio,
            "glass" to glass,"edge" to edge,"depth" to depth,"particles" to particles,
            "profile" to profile,"reader" to reader,"music" to music)
        if(!local) keys else JsonObject(keys+json("typeUri" to typeUri,"iconUri" to iconUri,"video" to video))
    }
    val keys=json("format" to "StarReader.Theme/1","name" to name,"main" to main.sixDigits(),
        "accent" to accent.sixDigits(),"tint" to tint,"round" to round,"opacity" to opacity,"finish" to appearance)
    return if(local)JsonObject(keys+json("wall" to wall)).toString() else keys.toString()
}

internal fun readSkin(raw:String, local:Boolean=false):WorkshopSkin {
    require(raw.length<=16000) { "主题文件过大" }
    val row=codec.parseToJsonElement(raw).jsonObject
    require(row.str("format")=="StarReader.Theme/1")
    val name=row.str("name").trim().filterNot { it.isISOControl() }
    require(name.length in 1..20)
    fun color(key:String)=row.str(key).also { require(it.matches(Regex("[0-9a-fA-F]{6}"))) }.toInt(16)
    val f=row.child("finish")
    fun n(key:String,default:Int,max:Int,min:Int=0)=f.int(key,default).coerceIn(min,max)
    fun asset(value:String,pattern:Regex)=value.takeIf{ local && it.matches(pattern) }.orEmpty()
    val video=local && f.flag("video") && row.str("wall").matches(videoName)
    return WorkshopSkin(name,color("main"),color("accent"),row.int("tint",8).coerceIn(2,18),row.int("round",20).coerceIn(4,28),
        asset(row.str("wall"),if(video)videoName else imageName),row.int("opacity",18).coerceIn(5,35),
        Finish(n("font",0,3),n("scale",100,120,90),n("nav",0,2),n("columns",3,5,2),n("ratio",72,100,55),
            n("glass",100,100,65),n("edge",0,2),n("depth",0,12),n("particles",0,3),video,
            !f.contains("profile") || f.flag("profile"), !f.contains("music") || f.flag("music"), f.flag("reader"),
            asset(f.str("typeUri"),fontName),asset(f.str("iconUri"),imageName)))
}

internal val Preferences.themes get() = savedSkins.mapNotNull { runCatching{readSkin(it,true)}.getOrNull() }
internal fun Preferences.themeFor(book:Long?,weather:Int,hour:Int):WorkshopSkin? {
    val chosen=if(customSkin.isBlank())shades.getOrNull(skin)?.takeUnless{skin==0}
        else runCatching{readSkin(customSkin,true)}.getOrNull()
    if(pauseScenes || sceneSkins.isEmpty())return chosen
    val saved=themes
    return listOfNotNull(book?.let{"scene.book.$it"},when(weather){1->"scene.2";2->"scene.3";else->null},
        if(hour in 6..17)"scene.0" else "scene.1")
        .firstNotNullOfOrNull { key->saved.find { it.name==sceneSkins[key] } } ?: chosen
}
internal fun Preferences.applyTheme(selection:WorkshopSkin?):Preferences {
    val value=selection?.takeUnless { it==originalTheme }
    val index=shades.indexOf(value)
    return copy(skin=index.coerceAtLeast(0),customSkin=if(value==null || index>=0)"" else value.wire(true),
        pauseScenes=if(value==null) true else pauseScenes)
}
