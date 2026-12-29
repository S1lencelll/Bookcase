package com.starreader.app.data.circle

import androidx.compose.ui.graphics.Color

enum class CircleFeedFilter(val label: String, val postType: CirclePostType?) {
    ALL("全部", null),
    RECOMMEND("推书安利", CirclePostType.RECOMMEND),
    CHAT("剧情吐槽", CirclePostType.CHAT),
    ASK("求书问答", CirclePostType.ASK)
}

data class CircleProfile(
    val userId: String,
    val nickname: String,
    val avatarKey: String = "star_cat",
    val bio: String = "",
    val currentBookTitle: String = "",
    val starsReceived: Int = 0,
    val updatedAt: String = "",
    val recordId: String = "",
    val isOwner: Boolean = false,
    val showcase: ReadingShowcase = ReadingShowcase(),
    val avatarUrl: String = "",
    val accountName: String = "",
    val muted: Boolean = false,
    val removed: Boolean = false,
    val onlineUntil: Long = 0,
    val weekly: String = "",
    val activity: String = ""
) {
    val online: Boolean get() = onlineUntil - circleNow() in 1L..120_000L
    val momentLabel: String get() {
        if (!online || removed) return ""
        return when (activity) {
            "beat" -> "正在打 4K 音游"
            "watch" -> "放映室追番中"
            "home" -> "在伴读阁"
            "music" -> "正在听歌"
            else -> if (activity.startsWith("music:") && activity.length in 7..58 &&
                activity.none { it.isISOControl() }) "在听《${activity.drop(6)}》" else ""
        }
    }
}

data class CirclePost(
    val id: String,
    val userId: String,
    val postType: CirclePostType,
    val bookTitle: String = "",
    val bookAuthor: String = "",
    val bookCover: String = "",
    val rating: Int = 0,
    val tags: List<String> = emptyList(),
    val content: String = "",
    val spoilerText: String = "",
    val likesCount: Int = 0,
    val commentsCount: Int = 0,
    val createdAt: String = "",
    val authorNickname: String = "星光书友",
    val authorAvatarKey: String = "star_cat",
    val authorIsOwner: Boolean = false,
    val isLikedByMe: Boolean = false,
    val images: List<String> = emptyList(),
    val quoteText: String = "",
    val quoteChapter: String = "",
    val isPinned: Boolean = false,
    val pollOptions: List<String> = emptyList(),
    val workKey: String = "",
    val preview: List<CircleComment> = emptyList(),
    val editedAt: String = "",
    val reactions: PostReactions = PostReactions()
)
/** Recognize the four original card prefixes, leaving all reader-authored text intact. */
internal fun String.cardText(): String {
    val marker = when {
        startsWith("🎬 星光放映室 · ") -> "🎬 "
        startsWith("🎮 星光音律 · ") -> "🎮 "
        startsWith("🎧 星光音乐 · ") -> "🎧 "
        startsWith("✨ 今日星签 · ") -> "✨ "
        else -> return this
    }
    return removePrefix(marker)
}

/** Cards are regular chat posts so earlier clients retain a useful plain-text fallback. */
internal val CirclePost.cardTag: String? get() = tags.singleOrNull()?.takeIf {
    postType == CirclePostType.CHAT && when (it) {
        "今日星签" -> content.cardText().startsWith("今日星签 · ")
        "星光联机" -> content.cardText().startsWith("星光音乐 · ") || content.cardText().startsWith("星光音律 · ") ||
            content.cardText().startsWith("星光放映室 · ")
        else -> false
    }
}

data class PostReactions(val counts:Map<String,Int> = emptyMap(), val mine:String?=null)
internal val reactionLabels = linkedMapOf("star" to "星光", "fire" to "神作", "laugh" to "笑死", "tear" to "泪目")

data class CircleComment(
    val id: String,
    val postId: String,
    val userId: String,
    val replyToNickname: String = "",
    val replyCommentId: String = "",
    val replyUserId: String = "",
    val content: String = "",
    val createdAt: String = "",
    val authorNickname: String = "星光书友",
    val authorAvatarKey: String = "star_cat",
    val authorIsOwner: Boolean = false
)

data class CircleIdentity(
    val userId: String = "",
    val authToken: String = "",
    val nickname: String = "",
    val avatarKey: String = "star_cat",
    val bio: String = "",
    val isOwner: Boolean = false,
    val isJoined: Boolean = false,
    val shareReadingStatus: Boolean = true,
    val sharePresence: Boolean = true,
    val shareActivity: Boolean = false
)

/**
 * 8 套零流量星光萌系预设头像（渐变圆底 + 手绘动物头像）。
 */
data class CircleAvatarPreset(
    val key: String,
    val name: String,
    val gradientStart: Color,
    val gradientEnd: Color
)

object CircleAvatars {
    val presets: List<CircleAvatarPreset> = listOf(
        CircleAvatarPreset("star_cat", "星光猫", Color(0xFF9C7BFF), Color(0xFFEC84C8)),
        CircleAvatarPreset("moon_rabbit", "月见兔", Color(0xFFB39DFF), Color(0xFF7B61FF)),
        CircleAvatarPreset("nebula_fox", "星云狐", Color(0xFFFFA57A), Color(0xFFF06CA5)),
        CircleAvatarPreset("comet_owl", "彗星鸮", Color(0xFF6B8BFF), Color(0xFF7E57C2)),
        CircleAvatarPreset("aurora_bear", "极光熊", Color(0xFF64C5B1), Color(0xFF6C8CF5)),
        CircleAvatarPreset("crystal_deer", "晶露鹿", Color(0xFFF39C7E), Color(0xFFBA7BF5)),
        CircleAvatarPreset("lavender_whale", "薰衣鲸", Color(0xFF77B6FF), Color(0xFF8C72FF)),
        CircleAvatarPreset("violet_bird", "紫萝雀", Color(0xFFD08BFF), Color(0xFF7E68F5))
    )

    fun resolve(key: String?): CircleAvatarPreset =
        presets.firstOrNull { it.key == key } ?: presets.first()
}

/** 快捷题材标签 */
val CircleQuickTags: List<String> = listOf(
    "漫画", "轻小说", "纯爱", "脑洞", "热血", "日常", "治愈", "智斗", "异世界", "奇幻", "悬疑"
)


data class CircleInvite(val id: String, val value: String)
data class CircleNotification(
    val id: String, val actorName: String, val actorAvatar: String, val type: String,
    val postId: String, val preview: String, val read: Boolean, val created: String,
    val commentId: String="", val actorId: String=""
)
data class CircleReport(val id:String,val target:String,val reason:String,val created:String)
data class DirectThread(val peer:String,val body:String,val created:String,val unread:Int,
                        val incomingId:String = "")
data class VoteSummary(val counts: List<Int>, val choice: Int?)
