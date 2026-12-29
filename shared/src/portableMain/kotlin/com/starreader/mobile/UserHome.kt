package com.starreader.mobile

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Rule
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.unit.dp
import com.starreader.app.ui.circle.ProfileWishes
import com.starreader.app.ui.components.StarIndentedDivider
import com.starreader.app.ui.components.StarSectionCard
import com.starreader.app.ui.profile.*
import com.starreader.app.ui.starlight.MascotSprite
import com.starreader.app.ui.starlight.Place
import com.starreader.app.ui.starlight.StarMascot
import com.starreader.app.ui.theme.StarTokens

private const val WATCH_TITLE = "动漫馆"

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun UserHome(a:LibraryState) {
    val identity=a.vault.me
    val joined=a.vault.id.isNotBlank()
    val p=a.prefs
    var showWishes by remember { mutableStateOf(false) }
    var editing by remember{mutableStateOf(false)}
    var backups by rememberSaveable { mutableStateOf(false) }
    if (showWishes && joined) PocketWishShelf(a) { showWishes = false }
    if(editing && joined) Account(a,a.vault){editing=false}
    if (backups) ProfileBackupCenter(a) { backups = false }
    val groups=listOf(
        "阅读与听书" to listOf(
            ProfileOption(Icons.Rounded.Palette,"阅读偏好","阅读模式、显示时间与电量、连续播放",StarTokens.TintPink){a.panel(Panel.SETTINGS)},
            ProfileOption(Icons.Rounded.Headphones,"听书引擎设置","系统朗读 · 语音、语速与对话",StarTokens.TintBlue){a.panel(Panel.SPEECH)},
            ProfileOption(Icons.AutoMirrored.Rounded.Rule,"自定义分章正则","导入 TXT 时使用自己的分章规则",StarTokens.TintIndigo){a.openRules()},
            ProfileOption(Icons.Rounded.AutoFixHigh,"正文净化规则","清除水印、统一译名，保留原文件",StarTokens.TintPink){a.openRules(cleanup=true)},
            ProfileOption(Icons.Rounded.AutoAwesome,"AI 模型与工具","配置模型接口与密钥",StarTokens.TintIndigo){a.panel(Panel.AI)}
        ),
        "数据与缓存" to listOf(
            ProfileOption(Icons.Rounded.Cloud, "数据备份与云同步中心", "云同步、JSON 导入导出与换机说明", StarTokens.TintMint,
                "星光云同步 备份与恢复 导出 JSON 备份 从 JSON 恢复数据 迁移 进度 书签 阅历") { backups = true },
            ProfileOption(Icons.Rounded.Download,"下载管理","小说与漫画 · 下载队列、失败重试和空间清理",StarTokens.TintAmber){a.panel(Panel.DOWNLOADS)},
            ProfileOption(Icons.Rounded.Cached,"图片内存缓存","${a.artBytes/1024} KB · 点击清理",StarTokens.TintAmber){a.clearImages()}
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
                open = { a.panel(Panel.CIRCLE) },
                avatar = {
                    if (joined) Avatar(a, identity, 56)
                    else {
                        val img = artwork(a, null, "@starlight_cat")
                        if (img != null) MascotSprite(img, StarMascot.CAT, 0, Modifier.size(56.dp), portrait = true)
                        else Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Pets, null, tint = StarTokens.TintPurple.foreground)
                        }
                    }
                },
                owner = joined && identity.flag("is_owner")
            ) {
                if (joined) ProfileWishes(a.wishes.size) { showWishes = true }
            }
        },
        studio = { query ->
            ProfileStarSpace(
                visit = ::studio,
                action = { key ->
                    when (key) {
                        "watch" -> a.discover("anime", "")
                        "art" -> a.panel(Panel.ART)
                    }
                },
                onStarBeat = { a.panel(Panel.BEAT) },
                onChat = { a.panel(Panel.CHAT) },
                query = query,
                watchTitle = WATCH_TITLE
            )
        },
        appearancePicker = { LookPicker(p.appearance) { n -> a.settings { it.copy(appearance = n) } } },
        intro = { TourPreview(a) },
        watchTitle = WATCH_TITLE
    )
}

@Composable
private fun ProfileBackupCenter(a: LibraryState, close: () -> Unit) {
    Sheet("数据备份与云同步中心", close) {
        GroupTitle("多设备阅读")
        StarSectionCard {
            ItemRow(Icons.Rounded.Cloud, "星光云同步", "用书圈账号同步进度、书架与阅历", StarTokens.TintMint) {
                close()
                a.panel(Panel.CLOUD)
            }
            StarIndentedDivider()
            ItemRow(Icons.Rounded.Inventory2, "换机与恢复说明", "了解如何导入原书并迁移阅读记录") {
                close()
                a.panel(Panel.BACKUP)
            }
        }
        GroupTitle("阅读数据")
        StarSectionCard {
            ItemRow(Icons.Rounded.SaveAlt, "导出 JSON 备份", "保存进度、分组、书签与阅历", StarTokens.TintIndigo) {
                close()
                a.export(false)
            }
            StarIndentedDivider()
            ItemRow(Icons.Rounded.FileOpen, "从 JSON 恢复数据", "选择备份文件，确认后合并到本机", StarTokens.TintBlue) {
                close()
                a.native("import", json("type" to "backup"))
            }
        }
        PocketMessage(Icons.Rounded.Info, "备份含书签摘录，不含原书文件。换机时请先导入相同的书籍，再恢复记录。")
    }
}
