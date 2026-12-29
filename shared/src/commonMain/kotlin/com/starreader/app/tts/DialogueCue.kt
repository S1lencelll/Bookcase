package com.starreader.app.tts

/** A bounded attribution next to a quotation. The listener after 对/向 isn't the speaker. */
internal data class DialogueCue(val name: String, val words: String, val subject: String)

/** Keep the tag grammar small. In particular, neither an arbitrary colon nor a quoted book title is a turn. */
internal object DialogueCues {
    private const val direction = "(?:轻声|低声|高声|小声|大声|厉声|沉声|冷声|压低声音|颤声|轻轻|默默|缓缓|淡淡|突然|连忙|激动|兴奋|开心|高兴|惊喜|欣喜|雀跃|愤怒|大怒|悲伤|哽咽|含泪|哭着|笑着|笑了笑|微笑着|苦笑着|叹了口气|不禁|急忙|悄悄|温柔|严厉|认真|开口)"
    private const val verb = "(?:回答|答道|回应|反问|追问|发问|质问|笑道|喝道|喊道|吼道|怒道|叹道|说道|问道|叫道|哭道|低语|嘀咕|呢喃|喃喃|耳语|咆哮|怒吼|大喊|大笑|欢呼|说|问|喊|吼|道|答|叫|叹)"
    private val speechTag = Regex("(?:$direction(?:地|着)?){0,2}$verb(?:道|着|了)?[：:，,。！？!?… ]*$")
    private val tail = Regex("^[，,。 ]*[^“”「」『』\"‘’。！？!?：:，,\\n]{0,16}?$verb(?:道|着|了)?(?=[，,。！？!?：:… ]|$)")
    private val subjectText = Regex("""[一-鿿]{1,5}|[A-Za-z]{2,12}""")
    private val titles = setOf(
        "他", "她", "我", "你", "它", "他们", "她们", "众人", "有人", "大家", "一个人", "对方",
        "少女", "女孩", "小姐", "公主", "姑娘", "妹妹", "夫人", "皇后", "姐姐", "母亲", "女士",
        "老人", "老者", "父亲", "大叔", "长老", "将军", "少年", "男子", "青年", "公子", "哥哥", "男孩"
    )
    private val leading = listOf("随后", "这时", "接着", "于是", "只听", "只见", "忽然", "突然")
    private val nonNames = setOf("没有", "比如", "心想", "只好", "这样", "如此", "好像", "似乎", "不知道", "听说")
    private val labels = setOf("章节", "章名", "作者", "书名", "说明", "时间", "日期", "地址", "天气", "来源",
        "注释", "位置", "提示", "状态", "备注", "网址", "姓名", "年龄", "性别", "电话", "地点", "标题", "目录")
    private const val surnames = "赵钱孙李周吴郑王冯陈褚卫蒋沈韩杨朱秦尤许何吕施张孔曹严华金魏陶姜戚谢邹喻柏水窦章云苏潘葛范彭郎鲁韦昌马苗凤花方任袁柳唐罗薛雷贺倪汤滕殷毕郝邬安常乐于傅皮卞齐康伍余元顾孟平黄穆萧尹姚邵湛汪祁毛禹狄米贝明计成戴宋茅庞熊纪舒项祝董梁杜阮蓝闵季贾路江童颜郭梅盛林钟徐高夏蔡田白叶陆卓温程洛楚易凌顾墨龙萧段霍沈景谢慕尉迟欧阳上官司马诸葛南宫"

    fun after(text: String): String {
        val match = tail.find(text) ?: return ""
        // “走！”她喊道：“快走！” — the colon introduces the following line.
        return if (text.getOrNull(match.range.last + 1) in listOf('：', ':')) "" else match.value
    }

    private fun parse(raw: String, allowLabel: Boolean): DialogueCue? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val tag = speechTag.find(text)
        if (tag == null && (!allowLabel || text.last() !in "：:")) return null
        var subject = text.substring(0, tag?.range?.first ?: text.lastIndex).trim()
            .substringAfterLast('，').substringAfterLast(',').trim()
        leading.firstOrNull { subject.startsWith(it) }?.let { subject = subject.removePrefix(it) }
        val to = subject.indexOfAny(charArrayOf('对','向','朝','跟'), startIndex = 1)
        if (to > 0) subject = subject.take(to).trimEnd()
        val plausible = subjectText.matches(subject)
        val title = subject in titles
        if (tag == null && !title && !(plausible && subject.length in 2..4 && subject !in labels &&
                (subject.first() in surnames || subject.first() in "阿小老"))) return null
        val name = if (plausible && !title && subject.length >= 2 &&
            subject !in nonNames &&
            !subject.startsWith("他") && !subject.startsWith("她")) subject else ""
        return DialogueCue(name, text, subject)
    }

    fun identify(before: String, after: String): DialogueCue? =
        parse(before, allowLabel = true) ?: parse(after, allowLabel = false)

    fun continuedLead(paragraph: String): String {
        val end = paragraph.takeLast(25).trimEnd()
        if (end.lastOrNull() != '：' && end.lastOrNull() != ':') return ""
        return end.takeLastWhile { it !in "。！？!?”“「」" }.takeIf { parse(it, allowLabel = true) != null }.orEmpty()
    }

    /** Only handle a short lead followed by real speech. The colon itself remains in the original narration. */
    fun unquotedColon(text: String): Int {
        val first = text.take(26).indexOfAny(charArrayOf('：', ':'))
        if (first < 1 || first >= text.lastIndex || text[first + 1] == '/') return -1
        val lead = text.substring(0, first + 1)
        return if (parse(lead, allowLabel = true) != null) first else -1
    }
}
