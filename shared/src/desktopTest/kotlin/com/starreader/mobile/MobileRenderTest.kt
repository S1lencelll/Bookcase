@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.starreader.mobile

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import java.io.File
import kotlin.test.*
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.encodeToString
import kotlinx.datetime.*
import kotlinx.coroutines.*
import okio.Path.Companion.toOkioPath

/** Offscreen Compose layout check with synthetic, offline data. No network or real account. */
class MobileRenderTest {
    @Test fun phoneAndTabletScreens()=inLibrary { store ->
        runBlocking(Dispatchers.Main) {
            val session=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
            val fixture = File("build/mobile-fixtures").also { it.mkdirs() }
            val poster = File("media/res/drawable-nodpi/star_tour.jpg").copyTo(File(fixture, "star_tour.jpg"),true)
            val sprites = listOf("starlight_dragon", "starlight_home", "starlight_cat", "star_empty")
            for(name in sprites) File("media/sprites/$name.png").copyTo(File(fixture,"$name.png"),true)
            val authors=listOf("南风","星野","九月","青岚","森屿","湖光","清歌","河川","星空","晴天").mapIndexed { i, name ->
                json("id" to "reader$i","display_name" to name, "is_owner" to (i==0),
                    "bio" to "读到喜欢的句子，就停一会儿", "stars_received" to (17-i),
                    "current_book_title" to listOf("","海风邮局","今天，也去看海吧","风的方向")[i%4],
                    "online_until" to if (i<3) now()+90_000L else 0L,
                    "avatar" to if (i==0) "friend.png" else "")
            }
            val posts = listOf(json("id" to "post1", "user_id" to "reader2","author_nickname" to "九月",
                "post_type" to "recommend","book_title" to "海风邮局","book_author" to "星阅",
                "rating" to 5,"book_cover" to "https://readers.example.org/jacket/3",
                "content" to "读完了海边这一卷。最喜欢的是邮局门口等信的那段。","created" to today()+" 09:30:00.000Z"))
            val avatars=java.util.Base64.getEncoder().encodeToString(File(fixture,"starlight_dragon.png").readBytes())
            val covers = ShelfSamples.titles.mapIndexed { index, title -> testJacket(index,title) }
            val shelfHtml = ShelfSamples.titles.mapIndexed { i,name ->
                """<div class="list2"><img src="https://readers.example.org/jacket/$i" />
                <h3><a href="/books/$i.html">$name</a></h3><b itemprop="author">${authors[i%authors.size].display}</b>
                <span itemprop="description">${ShelfSamples.descriptions[i%ShelfSamples.descriptions.size]}</span></div>"""
            }.joinToString("")
            val service = FakeService { action, data ->
                val url = data.str("url")
                when (action) {
                    "request" -> {
                        val response = when {
                            "/auth-with-password" in url -> json("token" to "fixture","record" to authors.first())
                            "/circle_members/" in url -> json("items" to JsonArray(authors))
                            "/circle_posts/" in url -> json("items" to JsonArray(posts))
                            else -> json("items" to JsonArray(emptyList()))
                        }
                        json("text" to if("/c/xuanhuan_1.html" in url) shelfHtml else response.toString())
                    }
                    "image" -> json("data" to if("/jacket/" in url) covers[url.substringAfterLast("/").toInt()] else avatars)
                    else -> json()
                }
            }
            val app=LibraryState(Bridge(service,"2.5.2",""),store,poster.absoluteFile.toOkioPath(),session)
            for(name in sprites) assertTrue(app.image(null,"@$name",false).width > 0)
            val zoom = if(System.getenv("STAR_READER_HIRES")=="1") 2 else 1
            val review = MobileUiReview()
            val output=File(when {
                review.enabled -> "build/reports/ui-review"
                zoom==2 -> "build/reports/retina"
                else -> "build/reports/screens"
            }).also { it.mkdirs() }
            app.loading=false
            app.reduced=true
            app.statsPeriod=1
            app.edit { ShelfSamples.catalog() }
            app.settings { it.copy(appearance=1,skin=shades.lastIndex, goal=600) }
            // One fixture for both render targets. Apple runs it in a separate temporary library,
            // with all requests intercepted before the OS network or keychain can be touched.
            val demo=app.data.copy(preferences=app.prefs.copy(checkUpdate=false,endpoint="https://readers.example.org"))
            val fixtureJson=json(
                "library" to codec.encodeToString(demo), "discovery" to shelfHtml, "members" to JsonArray(authors),
                "posts" to JsonArray(posts), "covers" to JsonArray(covers.map(::JsonPrimitive)))
            File(fixture,"demo-screens.json").writeText(fixtureJson.toString())
            suspend fun capture(label:String,width:Int,height:Int,scale:Float=1f,menu:Boolean=false) {
                val scene=ImageComposeScene(width*zoom,height*zoom,Density(zoom.toFloat(),scale),LayoutDirection.Ltr,Dispatchers.Main.immediate){
                    StarShell(app)
                }
                try{
                    for(i in 0..7){
                        if(menu && i==2) {
                            val point=Offset(width*zoom/2f,height*zoom/2f)
                            scene.sendPointerEvent(PointerEventType.Press,point)
                            scene.sendPointerEvent(PointerEventType.Release,point)
                        }
                        val image=scene.render(i*100_000_000L)
                        if(i==7){
                            image.encodeToData()!!.use { data ->
                                assertEquals(width*zoom,image.width)
                                assertEquals(height*zoom,image.height)
                                assertTrue(data.size>1400,"$label appears empty")
                                File(output,"$label.png").apply { parentFile.mkdirs() }.writeBytes(data.bytes)
                            }
                        }
                        image.close()
                        delay(20)
                    }
                } finally { scene.close() }
            }
            try {
                if (review.enabled) {
                    review.capture(app, output, ::capture)
                    return@runBlocking
                }
                app.page=Panel.CIRCLE
                capture("login",360,736)
                app.vault.connect("https://readers.example.org","fixture","offline")
                checkScreenNavigation(app)
                for(panel in Panel.entries) {
                    app.page=panel
                    capture(panel.name.lowercase(),360,736)
                    if(panel==Panel.DISCOVER) {
                        withTimeout(5000){while(app.browsing.running>0)delay(20)}
                        assertEquals(ShelfSamples.titles,app.browsing.results.map{it.name})
                        capture("discover",360,736)
                    }
                }
                val priorStudio = app.data.studio
                app.studio { it.copy(starCat = true, mood = 3) }
                app.page = Panel.FRIEND
                capture("friend-cat", 360, 736)
                app.page = Panel.HOME
                capture("home-cat", 390, 844)
                app.page = Panel.SHELF
                capture("shelf-cat", 390, 844)
                app.studio { priorStudio }
                app.settings { it.copy(appearance=2,skin=2) }
                app.page=Panel.SHELF
                capture("compact-night",320,640,1.22f)
                app.statsPeriod=1
                app.page=Panel.STATS
                capture("stats-night",390,844)
                app.page=Panel.PROFILE
                capture("profile-wide",834,1000)
                val name="read.txt"
                val story = """
                    车子停在东堤的时候，天还没亮。我把车铃拨了一下，楼上那扇小窗随即推开。一个扎着辫子的姑娘探出头来，手里高举着一只信封。
                    “今天有船吗？”
                    “等风转过来就有了。”
                    她光着脚跑下楼，把信塞进我的邮袋。那只信封很薄，贴着一枚蓝鲸邮票，收信人的地址却只写了四个字，北方的岛。
                    我认得那个地方。十八年前，我第一次跟着父亲出海，就是在那座岛上学会了辨认风的方向。
                    码头尽头的老钟敲了五下，面包房里传来铁盘碰撞的声音。海面渐渐亮起来，一排小渔船在晨雾里露出桅杆。
                    我把手伸到风里，掌心拂过一丝暖意。挂在灯塔上的旗子动了一下，慢慢地朝北舒展开。
                    “赶得上。”我回头朝小窗挥了挥手。
                """.trimIndent()
                val text=(1..10).joinToString("\n"){"第${it}章 风的方向\n"+story}
                store.write(store.staged(name),text)
                val book=store.importDocument(name,"星阅试读.txt")
                app.edit { it.copy(books=it.books+book) }
                app.open(book.id)
                withTimeout(5000){while(app.reader?.content==null)delay(20)}
                capture("reading",390,844)
                capture("reading-menu",390,844,menu=true)
                app.open(book.id,9)
                withTimeout(5000){while(app.reader?.index!=9 || app.reader?.content==null)delay(20)}
                app.settings{it.copy(scroll=false,paper=4)}
                capture("reading-paged",390,844)
                assertEquals(setOf(0,9),app.data.book(book.id)!!.visited)
                app.close()
            } finally {session.cancel()}
        }
    }
}

private object ShelfSamples {
    val titles=listOf("风的方向","逆光的旅人","有你的清晨","海风邮局","今天，也去看海吧","月光漫游指南","平凡的一天","风的来信","无尽长夏","潮汐与月光","在路上","橙花微雨")
    val descriptions=listOf(
        "东堤的风捎来一封无名信。小船开出港口之前，她还有最后一件未完成的事。",
        "在每个日落之前，旅人可以向时间借来一小时，回到记忆里那个最想念的地方。",
        "那间不起眼的书房，总是比清晨的第一班列车早一点醒来。")
    fun catalog():Library{
        val books=titles.mapIndexed { i,name->
            Volume(i+1L,name,"$name.txt",if(i==2)WEB else TXT,120,author="星阅",readAt=now()-86_400_000L*i,chapter=if(i==0)9 else i*12,
                progress=if(i==0).218f else i/14f,group=if(i in 1..4)"睡前书单" else if (i in 5..8) "长篇" else "", fresh=if(i==2)5 else 0,
                visited=setOf(0,9),seconds=300L*(i+1),cached=if(i==2)50 else 0)
        }
        return Library(books=books,folders=listOf(Folder("睡前书单",false),Folder("长篇",false)),diary=(0..13).associate { i ->
                val time=ReadingTime((if(i==0)11160L else 3420L + i*443)-60,60)
                moment().date.minus(i,DateTimeUnit.DAY).toString() to Diary(time.total,60,98700L+874*i,
                    byHour=mapOf((19+i%3) to time),byBook=mapOf((i%12+1L) to time))
            },studio=PocketStudio(mood=1),beatRecords=mapOf("sea:nm" to BestBeat(1000000,"φ"),"rain:hd" to BestBeat(752040,"C")),
            shelfOrders=mapOf("NOVELS" to PocketOrder(looks=mapOf("睡前书单" to FolderFace("MOSAIC",0,2,"")))),
            marks=listOf(Mark(book=1,chapter=9,offset=0,heading="第 10 章",excerpt="海面升起一束柔和的光。",note="读到这里，天刚好亮了。")),
            history=listOf("旅人","海风","月光漫游指南","星光"))
    }
}

// Test-only cover placeholders. Never ship book covers, names or records from connected devices.
private fun testJacket(index:Int,title:String):String {
    val image=java.awt.image.BufferedImage(216,288,java.awt.image.BufferedImage.TYPE_INT_RGB)
    with(image.createGraphics()) {
        val palette=listOf(0x334680,0x984056,0x387469,0x305C72,0x825576,0x6E5888)
        val top=java.awt.Color(palette[index%palette.size])
        paint=java.awt.GradientPaint(0f,0f,top.brighter(),190f,300f,top.darker().darker())
        fillRect(0,0,216,288)
        color=java.awt.Color(255,240,211,48)
        fillOval(84,128,145,145)
        color=java.awt.Color(255,240,211,175)
        fillOval(140,156,32,32)
        color=top.darker()
        fillOval(-14,204,420,332)
        color=top.darker().darker()
        fillOval(-152,191,336,205)
        font=java.awt.Font("Dialog",1,28)
        color=java.awt.Color.WHITE
        title.chunked(6).forEachIndexed { row,text -> drawString(text,20,57+row*40) }
        fillRect(20,114,33,3)
        for(i in 1..16)fillOval((index*2+i*51)%208,(index+i*27)%200+75,2,2)
        dispose()
    }
    return java.io.ByteArrayOutputStream().use { out ->
        javax.imageio.ImageIO.write(image,"png",out)
        java.util.Base64.getEncoder().encodeToString(out.toByteArray())
    }
}
