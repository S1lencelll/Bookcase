@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.starreader.app.ui.components.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Font
import com.starreader.app.ui.starlight.*
import com.starreader.app.ui.profile.LookPicker
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString

@Composable internal expect fun MovingPaper(path: String, alpha: Float)

@Composable
internal fun workshopType(a: LibraryState, skin: WorkshopSkin?): Typography {
    val style = skin?.style ?: return StarTypography
    val id = style.typeUri
    val family by produceState<FontFamily?>(null,id) {
        value = null
        if (id.isNotEmpty()) {
            try {
                val bytes = withContext(Dispatchers.Default) {
                    a.store.fs.limited(a.store.root/"shelf-artwork"/id,12L shl 20)
                }
                value = FontFamily(Font("workshop-$id", { bytes }))
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { value = null }
        }
    }
    return remember(style.font,style.scale,family) {
        val fallback = listOf(FontFamily.Default,FontFamily.Serif,FontFamily.SansSerif,FontFamily.Monospace)
        scaledType(style,StarTypography,family ?: fallback[style.font])
    }
}

private fun ImageBitmap.palette(): Pair<Int,Int> {
    val pixels=toPixelMap()
    val colors=mutableMapOf<Int,Int>()
    val step=(maxOf(width,height)/72).coerceAtLeast(1)
    for (x in 0 until width step step) for (y in 0 until height step step) {
        val p=pixels[x,y].toArgb()
        if(p ushr 24<128) continue
        val c=(p and 0x00e0e0e0) or 0x101010
        colors[c]=1+(colors[c] ?: 0)
    }
    val a=colors.maxByOrNull{it.value}?.key ?: problem("壁纸中没有可提取的颜色")
    fun delta(v:Int)=listOf(16,8,0).sumOf { kotlin.math.abs((a shr it and 255)-(v shr it and 255)) }
    return a to colors.keys.maxByOrNull { delta(it)*kotlin.math.sqrt(colors.getValue(it).toDouble()) }!!
}

@Composable
internal fun Workshop(a: LibraryState) {
    val active=LocalSkin.current
    val h=remember { com.starreader.app.ui.starlight.History(active ?: originalTheme) }
    val d=h.value
    val style=d.style
    val p=a.prefs
    val saved=remember(p.savedSkins) { p.themes }
    var exchange by remember { mutableStateOf(false) }
    if(exchange) PocketThemeExchange(a,d,h::change){exchange=false}
    fun select(kind: String) {
        a.launch {
            val file=when(kind) {
                "icon", "wall" -> a.bridge.call("photo",json("wallpaper" to (kind=="wall")))
                else -> a.bridge.call("styleFile",json("kind" to kind))
            }.str("name")
            if(file.isBlank()) return@launch
            when(kind) {
                "theme" -> {
                    val item=withContext(Dispatchers.Default) { a.store.readWorkshop(file) }
                    h.change(item)
                    a.tell("已载入预览，确认后再应用")
                }
                "wall" -> h.change(d.copy(wall=file,style=style.copy(video=false)))
                "font" -> h.change(d.copy(style=style.copy(typeUri=file)))
                "icon" -> h.change(d.copy(style=style.copy(iconUri=file)))
                "video" -> h.change(d.copy(wall=file,style=style.copy(video=true)))
            }
        }
    }
    fun apply(value: WorkshopSkin?) {
        val selected=value?.takeUnless { it==originalTheme }
        if(selected==null) h.change(originalTheme)
        a.settings { it.applyTheme(selected) }
        a.tell(if(selected==null) "已恢复星阅默认主题" else "已应用「${selected.name}」")
    }
    WorkshopBody(h,saved,a::back,p.pauseScenes && p.sceneSkins.isNotEmpty(),
        resume={a.settings {it.copy(pauseScenes=false)}},applySkin=::apply,tell=a::tell,
        store={ list -> a.settings { it.copy(savedSkins=list.map { skin -> skin.wire(true) }) } },
        load={select("theme")}, export={a.launch { a.shareWorkshop(d,false,false) }}, wallpaper={select("wall")},
        exchange={ exchange=true },
        appearance={ LookPicker(p.appearance) { index -> a.settings { it.copy(appearance=index) } } },
        tune={
            StyleMixer(h,saved,assets={
                FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    TextButton({select("font")}){Text(if(style.typeUri=="") "导入字体" else "更换字体")}
                    TextButton({select("icon")}){Text("我的图标")}
                    if(style.iconUri!="") TextButton({h.change(d.copy(style=style.copy(iconUri="")))}){Text("清除")}
                }
            },wall={
                FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    TextButton({select("video")}){Text("静音视频壁纸")}
                    TextButton({
                        a.launch {
                            val image=a.image(null,"@shelf/"+d.wall,false)
                            val pair=withContext(Dispatchers.Default){ image.palette() }
                            if(h.value==d)h.change(d.copy(main=pair.first,accent=pair.second))
                        }
                    },enabled=d.wall.isNotEmpty() && !style.video){Text("从壁纸取色")}
                }
            },books={a.data.books.map { it.id to it.title }},sceneSelection={p.sceneSkins[it].orEmpty()},
                bind={key,value -> a.settings { it.copy(sceneSkins=if(value.isNullOrBlank()) it.sceneSkins-key
                    else it.sceneSkins+(key to value)) } })
        },extras={Option("星光动效",p.stars){v->a.settings{it.copy(stars=v)}}})
}

@Composable
private fun PocketThemeExchange(a: LibraryState, value: WorkshopSkin, preview: (WorkshopSkin)->Unit, close:()->Unit) {
    val api=a.vault
    val scope=rememberCoroutineScope()
    fun run(block:suspend ()->Unit) {
        scope.launch {
            try { block() }
            catch(e:CancellationException){ throw e }
            catch(e:Exception){ a.tell(e.notice()) }
        }
    }
    suspend fun open(file:String) {
        val candidate=withContext(Dispatchers.Default) { a.store.readWorkshop(file) }
        preview(candidate)
        close()
        a.tell("已载入预览，确认后再应用")
    }
    ThemeMarket(value,close,open={ run {
        val name=a.bridge.call("styleFile",json("kind" to "theme")).str("name")
        if(name.isNotEmpty())open(name)
    } },export={include->run { a.shareWorkshop(value,true,include) }},
        list={sort,query->
            api.starlight("market",json("sort" to sort,"search" to query)).rows("items").map {
                ThemeListing(it.str("id"),it.str("name"),it.str("author"),it.int("version"),it.int("likes"),
                    it.int("fav")==1,it.int("mine")==1)
            }
        },favorite={id,like->api.starlight("star",json("theme" to id,"like" to like))},
        download={id->
            val encoded=api.starlight("download",json("theme" to id)).str("pack")
            val file="${freshId()}.zip"
            withContext(Dispatchers.Default) {
                val bytes=requireNotNull(encoded.decodeBase64())
                require(bytes.size in 1..(6 shl 20))
                val folder=a.store.root/"theme-inbox"
                a.store.fs.createDirectories(folder)
                a.store.fs.write(folder/file) { write(bytes) }
            }
            open(file)
        },publish={include->
            val encoded=withContext(Dispatchers.Default) { a.store.workshopPack(value,include).toByteString().base64() }
            api.starlight("publish",json("name" to value.name,"pack" to encoded))
        },remove={id->api.starlight("remove",json("theme" to id))},explain={it.notice()})
}
