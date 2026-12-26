package com.starreader.app.data.repo

/** 徽章定义：5 个档位对应 青铜 / 白银 / 黄金 / 星辉 / 星皇（满级：不间断陪伴一年级别） */
data class BadgeDef(
    val id: String,
    val name: String,
    val description: String,
    val unit: String,
    val tiers: List<Long>
) {
    val maxTier: Int get() = tiers.size
}

data class BadgeProgress(
    val def: BadgeDef,
    val value: Long,
    val tier: Int,
    val nextTarget: Long
) {
    val maxTier: Int get() = def.maxTier
    val isMaxTier: Boolean get() = tier >= def.maxTier

    val tierName: String
        get() = when (tier) {
            1 -> "青铜"
            2 -> "白银"
            3 -> "黄金"
            4 -> "星辉"
            5 -> "星皇"
            else -> "未解锁"
        }
}

object BadgeCatalog {
    /** 五阶硬核长线成就：满级（5 阶「星皇」）以不间断使用满 1 年（365 天 / 52 周）为标尺 */
    val badges: List<BadgeDef> = listOf(
        BadgeDef("streak", "星火不灭", "连续不间断打卡阅读", "天", listOf(7, 30, 90, 180, 365)),
        BadgeDef("listen", "声临其境", "累计听书时长", "小时", listOf(10, 50, 150, 365, 800)),
        BadgeDef("night", "深夜修仙党", "凌晨 1:00~4:59 累计阅读", "小时", listOf(10, 30, 80, 180, 365)),
        BadgeDef("morning", "晨光破晓", "清晨 5:30~8:00 累计阅读", "小时", listOf(10, 30, 80, 180, 365)),
        BadgeDef("daily_words", "一目十行", "单日最高阅读字数", "字", listOf(30_000, 80_000, 150_000, 300_000, 500_000)),
        BadgeDef("total_words", "博览群书", "累计阅读总字数", "字", listOf(1_000_000, 5_000_000, 20_000_000, 50_000_000, 100_000_000)),
        BadgeDef("finished", "完美终章", "累计完读书籍", "本", listOf(3, 12, 36, 80, 150)),
        BadgeDef("notes", "书海拾贝", "累计摘抄笔记", "条", listOf(20, 80, 200, 500, 1_000)),
        BadgeDef("double_track", "全能听读王", "单周眼读与听书均超 2 小时", "周", listOf(4, 12, 26, 40, 52)),
        BadgeDef("reviews", "星阅评鉴家", "累计撰写书评短评", "篇", listOf(3, 12, 36, 80, 150))
    )

    val tierNames: List<String> = listOf("青铜", "白银", "黄金", "星辉", "星皇")

    fun progress(def: BadgeDef, value: Long): BadgeProgress {
        val tier = def.tiers.count { value >= it }
        return BadgeProgress(def, value, tier, def.tiers.getOrElse(tier) { def.tiers.last() })
    }
}
