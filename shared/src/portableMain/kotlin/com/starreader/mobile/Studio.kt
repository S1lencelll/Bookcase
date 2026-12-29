package com.starreader.mobile

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.starreader.app.ui.components.*
import com.starreader.app.ui.starlight.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable
internal fun Studio(a: LibraryState) {
    if (a.page == Panel.MUSIC) {
        Bar(Place.MUSIC.title, a::back) {
            StarAction(Icons.Rounded.LibraryMusic, "导入本地音乐") { a.native("import", json("type" to "music")) }
        }
        Music(a, a.data.studio)
    } else {
        PocketLounge(a, a.data.studio)
    }
}

@Composable internal fun FriendOnShelf(a:LibraryState) {
    val s = a.data.studio
    if (!s.showOnShelf) return
    val minutes = ((a.data.diary[today()]?.seconds ?: 0L)/60).toInt()
    com.starreader.app.ui.starlight.ShelfCompanionRow(moment().hour, minutes,
        a.audio.active?.takeUnless { a.audio.paused }?.title, s.name,
        avatar = { Face(a, s.mood, it) }, onFriend = { a.panel(Panel.FRIEND) },
        onMusic = { a.panel(Panel.MUSIC) }, onHome = { a.panel(Panel.HOME) },
        mascot = s.mascot)
}

internal val PocketStudio.mascot: StarMascot get() = if (starCat) StarMascot.CAT else StarMascot.DRAGON

@Composable internal fun Face(a:LibraryState,index:Int,modifier:Modifier) {
    val mascot = a.data.studio.mascot
    val img = key(mascot) { artwork(a, null, mascot.atlas) }
    if (img == null) Icon(Icons.Rounded.AutoAwesome, null, modifier, tint = colors.primary)
    else MascotSprite(img, mascot, index, modifier, portrait = true)
}

private enum class LoungePanel { MORE, SCENE, CHAT, MIXER, FOCUS, ALBUM, NAME, ROOM_NAME }

private val PocketStudio.bond: String get() = when {
    affinity >= 100 -> "心有灵犀"
    affinity >= 50 -> "朝夕相伴"
    affinity >= 20 -> "默契同桌"
    else -> "初次见面"
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun PocketLounge(a: LibraryState, s: PocketStudio) {
    var panel by remember(a.page) {
        mutableStateOf(if (a.page == Panel.FRIEND) LoungePanel.MORE else null)
    }
    var pure by remember { mutableStateOf(false) }
    var focus by remember { mutableStateOf<PocketFocus?>(null) }
    var response by remember(s.mascot) { mutableIntStateOf(-1) }
    var message by remember(s.mascot) { mutableStateOf("") }
    var clock by remember { mutableStateOf(moment()) }
    LaunchedEffect(a.online) {
        while (a.online && isActive) {
            clock = moment()
            delay(60_000)
        }
    }
    LaunchedEffect(response) {
        if (response >= 0) { delay(2200); response = -1 }
    }
    LaunchedEffect(message) {
        if (message.isNotEmpty()) { delay(5500); message = "" }
    }
    val day = clock.date.toString()
    val minutes = ((a.data.diary[day]?.seconds ?: 0L) / 60).coerceIn(0L, 1440L).toInt()
    val recent = remember(a.data.books) {
        a.data.books.asSequence().filter { it.count > 0 && !it.playable }
            .maxWithOrNull(compareBy<Volume> { it.readAt }.thenBy { it.added })
    }
    val chapter = when {
        recent == null || (recent.readAt == 0L && recent.progress == 0f) -> ""
        recent.sourceType == PDF -> "第${recent.chapter + 1}页"
        recent.isComic -> "第${recent.chapter + 1}话"
        else -> "第${recent.chapter + 1}章"
    }
    val info = LoungeInfo(
        mascot = s.mascot, bond = s.bond, hour = clock.hour, minutes = minutes,
        book = recent?.title.orEmpty(), chapter = chapter,
        song = a.audio.active?.takeUnless { a.audio.paused }?.title.orEmpty(),
        rain = a.audio.ambient == "loft_rain", fire = a.audio.ambient == "loft_fire",
        weather = s.weather.coerceIn(0, 2), daylight = s.daylight.coerceIn(0, 4),
        modern = s.modern, hotspots = s.hotspots, motion = s.loungeMotion && LocalAnimateStars.current,
        pure = pure, response = response, message = message, name = s.name
    )
    val photo = if (s.useLoungeWall && !s.modern && s.loungeWall.isNotBlank()) {
        key(s.loungeWall) { artwork(a, null, "@shelf/" + s.loungeWall) }
    } else null
    val wall: (@Composable () -> Unit)? = if (photo == null) null else {
        { Image(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
    val session = focus
    if (session != null) {
        PocketFocusEffect(a, session, { focus = null }) { result ->
            focus = null
            response = 3
            message = result
        }
    }
    fun back() {
        when {
            session != null -> { session.cancel(); focus = null }
            pure -> pure = false
            else -> a.back()
        }
    }
    BackHandler(panel == null) { back() }
    val timer: (@Composable () -> Unit)? = if (session == null) null else {
        { PocketFocusClock(session) { back() } }
    }
    LoungeStage(
        info = info,
        room = if (s.modern || photo != null) null else artwork(a, null, "@starlight_home"),
        actor = { actor, mood, period, modifier ->
            val image = key(actor) { artwork(a, null, actor.atlas) }
            if (image != null) MascotSprite(image, actor, mood, modifier, room = period,
                animate = info.motion, halfBody = true)
        },
        action = { action ->
            when (action) {
                LoungeAction.BACK -> back()
                LoungeAction.SWITCH -> a.studio { it.copy(starCat = !it.starCat) }
                LoungeAction.PURE -> pure = !pure
                LoungeAction.SCENE -> panel = LoungePanel.SCENE
                LoungeAction.MORE -> panel = LoungePanel.MORE
                LoungeAction.CHAT -> panel = LoungePanel.CHAT
                LoungeAction.READ -> if (recent == null) a.page = Panel.SHELF else a.open(recent.id)
                LoungeAction.BOOKS -> a.page = Panel.SHELF
                LoungeAction.MUSIC -> a.panel(Panel.MUSIC)
                LoungeAction.MIXER -> panel = LoungePanel.MIXER
                LoungeAction.FOCUS -> panel = LoungePanel.FOCUS
            }
        },
        focus = timer, customBackground = wall
    )
    val close = { panel = null }
    when (panel) {
        LoungePanel.MORE -> Sheet("星光伴读阁", close) {
            LoungeSettings(a, s, day, minutes) { panel = it }
        }
        LoungePanel.SCENE -> Sheet("窗景与光影", close) {
            LoungeSceneOptions(info.copy(motion = s.loungeMotion),
                daylight = { n -> a.studio { it.copy(daylight = n) } },
                weather = { n -> a.studio { it.copy(weather = n) } },
                modern = { b -> a.studio { it.copy(modern = b, useLoungeWall = false) } },
                hotspots = { b -> a.studio { it.copy(hotspots = b) } },
                motion = { b -> a.studio { it.copy(loungeMotion = b) } },
                custom = photo != null)
            if (!LocalAnimateStars.current) {
                Text("系统减弱动态效果或关闭全局星光时，场景保持静止。", style = type.bodySmall)
            }
            StarSectionCard {
                if (s.loungeWall.isNotEmpty()) {
                    Setting(Icons.Rounded.Photo, "使用自选背景", s.useLoungeWall) { checked ->
                        a.studio { it.copy(useLoungeWall = checked, modern = false) }
                    }
                    StarIndentedDivider()
                }
                ItemRow(Icons.Rounded.Image, "从相册选择背景", "仅在本机伴读阁中使用") {
                    a.launch {
                        val name = a.bridge.call("photo", json("wallpaper" to true)).str("name")
                        if (name.isBlank()) return@launch
                        a.image(null, "@shelf/" + name, large = false)
                        a.studio { it.copy(loungeWall = name, useLoungeWall = true, modern = false) }
                    }
                }
            }
        }
        LoungePanel.CHAT -> PocketLoungeChat(a, s.mascot, close) { response = it }
        LoungePanel.MIXER -> Sheet("白噪音", close) {
            StarSectionCard {
                nature.forEachIndexed { i, track ->
                    if (i > 0) StarIndentedDivider()
                    val active = a.audio.ambient == track.key
                    ItemRow(if (active) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        track.title, if (active) "播放中 · 点击停止" else track.artist) {
                        a.launch { a.audio.ambience(track.key) }
                    }
                }
            }
            Text("可与音乐一起播放，选择新的环境音会替换上一种。", style = type.bodySmall)
        }
        LoungePanel.FOCUS -> PocketFocusPicker(close) { session -> panel = null; focus = session }
        LoungePanel.ALBUM -> MascotProfile(s.mascot, { entry -> key(entry) { artwork(a, null, entry.atlas) } }) {
            panel = LoungePanel.MORE
        }
        LoungePanel.NAME, LoungePanel.ROOM_NAME -> {
            val room = panel == LoungePanel.ROOM_NAME
            Editor(if (room) "伴读阁名称" else "希望我怎么称呼你", if (room) s.roomName else s.name,
                { panel = LoungePanel.MORE }) { value ->
                val name = value.take(20)
                a.studio { if (room) it.copy(roomName = name) else it.copy(name = name) }
                panel = LoungePanel.MORE
            }
        }
        null -> Unit
    }
}

@Composable
private fun LoungeSettings(a: LibraryState, s: PocketStudio, day: String, minutes: Int, open: (LoungePanel) -> Unit) {
    Text("${s.bond}  ·  星砂 ${s.stars}  ·  亲密度 ${s.affinity}", style = type.titleMedium)
    MascotChoice(s.mascot) { who -> a.studio { it.copy(starCat = who.cat) } }
    StarCaption("每日陪伴 · 已读 $minutes 分钟")
    StarSectionCard {
        Visit.entries.forEachIndexed { i, v ->
            if (i > 0) StarIndentedDivider()
            val claimed = s.claimed[v.name] == day
            val available = !claimed && minutes >= v.minutes
            StarSettingRow(if (claimed) Icons.Rounded.CheckCircle else Icons.Rounded.Stars, v.label, {
                val currentDay = today()
                val actual = (a.data.diary[currentDay]?.seconds ?: 0L) / 60
                a.studio { it.claim(v, currentDay, actual) }
            }, enabled = available, subtitle = "星砂 +${v.reward} · 亲密度 +${v.reward / 5}", trailing = {
                Text(if (claimed) "已领取" else if (available) "领取" else "$minutes/${v.minutes}",
                    style = type.labelLarge, color = if (available) colors.primary else colors.onSurfaceVariant)
            })
        }
    }
    StarCaption("书架表情")
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.SpaceEvenly) {
        listOf("微笑", "闭眼", "害羞", "开心").forEachIndexed { i, label ->
            Face(a, i, Modifier.size(56.dp).clip(CircleShape).semantics { contentDescription = label }
                .selectable(s.mood == i, role = Role.RadioButton) { a.studio { it.copy(mood = i) } }
                .border(2.dp, if (s.mood == i) colors.primary else Color.Transparent, CircleShape).padding(4.dp))
        }
    }
    StarSectionCard {
        Setting(Icons.Rounded.AutoAwesome, "在书架显示看板娘", s.showOnShelf) { b -> a.studio { it.copy(showOnShelf = b) } }
        ItemRow(Icons.Rounded.Collections, "星阅角色图鉴", s.mascot.duty) { open(LoungePanel.ALBUM) }
        ItemRow(Icons.Rounded.Face, "我的称呼", s.name) { open(LoungePanel.NAME) }
        ItemRow(Icons.Rounded.Cottage, "伴读阁名称", s.roomName) { open(LoungePanel.ROOM_NAME) }
        ItemRow(Icons.Rounded.Palette, "窗景与光影") { open(LoungePanel.SCENE) }
        ItemRow(Icons.Rounded.Brush, "主题工坊") { a.panel(Panel.WORKSHOP) }
    }
}
