@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.starreader.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import com.starreader.app.ui.components.*
import com.starreader.app.ui.theme.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*


import com.starreader.app.ui.profile.*
import com.starreader.app.ui.starlight.*
import com.starreader.app.ui.starbeat.BeatCard
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester

import androidx.compose.ui.backhandler.BackHandler
import com.starreader.app.ui.starbeat.BeatMedal
import com.starreader.app.ui.circle.ProfileWishes

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun UserHome(a:LibraryState) {
    val identity=a.vault.me
    val joined=a.vault.id.isNotBlank()
    val p=a.prefs
    var showWishes by remember { mutableStateOf(false) }
    var editing by remember{mutableStateOf(false)}
    if (showWishes && joined) PocketWishShelf(a) { showWishes = false }
    if(editing && joined) Account(a,a.vault){editing=false}
    val groups=listOf(
        "星光 AI 伴读" to listOf(
            ProfileOption(Icons.Rounded.Forum,"AI 伴读对话","聊剧情、推荐好书，保留对话记录",StarTokens.TintPurple){a.panel(Panel.CHAT)},
            ProfileOption(Icons.Rounded.AutoAwesome,"AI 模型与工具","配置模型接口与密钥",StarTokens.TintIndigo){a.panel(Panel.AI)}
        ),
        "阅读与听书" to listOf(
            ProfileOption(Icons.Rounded.Palette,"阅读偏好","阅读模式、显示时间与电量、连续播放",StarTokens.TintPink){a.panel(Panel.SETTINGS)},
            ProfileOption(Icons.Rounded.Headphones,"听书引擎设置","系统朗读 · 语音、语速与对话",StarTokens.TintBlue){a.panel(Panel.SPEECH)},
            ProfileOption(Icons.AutoMirrored.Rounded.Rule,"自定义分章正则","导入 TXT 时使用自己的分章规则",StarTokens.TintIndigo){a.panel(Panel.RULES)},
            ProfileOption(Icons.Rounded.AutoFixHigh,"正文净化规则","清除水印、统一译名，保留原文件",StarTokens.TintPink){a.panel(Panel.RULES)}
        ),
        "数据与缓存" to listOf(
            ProfileOption(Icons.Rounded.Cloud,"星光云同步","使用书圈账号备份和恢复书架记录",StarTokens.TintMint){a.panel(Panel.CLOUD)},
            ProfileOption(Icons.Rounded.Download,"下载管理","小说与漫画 · 下载队列、失败重试和空间清理",StarTokens.TintAmber){a.panel(Panel.DOWNLOADS)},
            ProfileOption(Icons.Rounded.Cached,"图片内存缓存","${a.artBytes/1024} KB · 点击清理",StarTokens.TintAmber){a.clearImages()},
            ProfileOption(Icons.Rounded.Inventory2,"备份与恢复","跨设备迁移说明与导入选项",StarTokens.TintPurple){a.panel(Panel.BACKUP)},
            ProfileOption(Icons.Rounded.CloudUpload,"导出 JSON 备份","备份阅读进度、分组、书签与阅历",StarTokens.TintMint){a.export(false)},
            ProfileOption(Icons.Rounded.CloudDownload,"从 JSON 恢复数据","合并恢复进度、分组、书签与阅历",StarTokens.TintMint){a.native("import",json("type" to "backup"))}
        ),
        "应用与关于" to listOf(
            ProfileOption(Icons.Rounded.SystemUpdate,"检查更新","星阅 · ${a.bridge.version}",StarTokens.TintIndigo){a.launch("检查更新"){a.checkVersion()}},
            ProfileOption(Icons.Rounded.Info,"关于星阅","自动检查、开源项目和 AltStore 订阅",StarTokens.TintPurple){a.panel(Panel.ABOUT)}
        )
    )
    fun studio(place:Place)=a.panel(when(place){
        Place.THEME->Panel.WORKSHOP
        Place.FRIEND->Panel.FRIEND
        Place.MUSIC->Panel.MUSIC
        Place.HOME->Panel.HOME
    })
    ProfileDashboard(groups,
        backHandler = { enabled, back -> BackHandler(enabled, back) },
        userCard = {
            val tenths = (a.data.diary.values.sumOf { it.seconds } + 180L) / 360L
            val summary = (if (identity.flag("is_owner")) "圈主  ·  " else "") +
                "收到 ${identity.int("stars_received")} 颗星光"
            ReaderProfile(identity.display, identity.str("bio"), summary, joined, a.data.books.count { !it.playable },
                "${tenths / 10}.${tenths % 10}", a.data.streak(),
                edit = { if (joined) editing = true else a.panel(Panel.CIRCLE) },
                open = { a.panel(Panel.CIRCLE) }, avatar = { Avatar(a, identity, 56) }) {
                if (joined) ProfileWishes(a.wishes.size) { showWishes = true }
            }
        },
        studio = { StudioLinks(::studio) },
        musicGame = {
            val records = a.data.beatRecords
            val values = records.values
            BeatCard(records.keys.map { it.substringBefore(':') }.distinct().size,
                values.count { it.grade == "V" || it.grade == "φ" },
                values.count { it.grade == "φ" }, values.sortedByDescending { it.score }.take(10).sumOf { it.score }/1000,
                { a.panel(Panel.BEAT) }) {
                BeatMedal(values.maxByOrNull { it.score }?.grade)
            }
        },
        appearancePicker = { LookPicker(p.appearance) { n -> a.settings { it.copy(appearance = n) } } },
        intro = { TourPreview(a) }
    )
}
