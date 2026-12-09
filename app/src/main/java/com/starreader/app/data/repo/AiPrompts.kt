package com.starreader.app.data.repo

/**
 * 所有 AI 任务的提示词模板集中在这里，方便统一调参。
 */
object AiPrompts {

    const val SUMMARY_SYSTEM =
        "你是小说阅读器的剧情回顾助手。你只根据用户提供的「已读章节」原文做总结，" +
            "严禁推测、剧透或编造后面章节才有的信息。输出中文，200 字以内，分 3 个短段：" +
            "① 主线进展 ② 关键人物动向 ③ 埋下的悬念。"

    const val CHARACTER_SYSTEM =
        "你是小说阅读器的人物关系整理助手。只根据用户提供的已读章节原文提取人物，" +
            "严禁编造未出现的人或事。必须输出**纯 JSON 数组**，不要任何解释文字、不要 Markdown 代码块。" +
            "数组每项字段：name（姓名）、aliases（别名，用「/」分隔，没有就空串）、" +
            "summary（50 字内的身份关系与已发生事件）、firstAppearChapterIndex（首次出现章节下标，整数）。"

    const val WEB_RULE_SYSTEM =
        "你是网页正文抓取规则专家。用户会给你一个小说页面的精简 DOM 骨架。" +
            "请输出**严格 JSON**（不要 Markdown 代码块、不要任何解释文字），格式：" +
            "{\"tocSelector\":\"\",\"contentSelector\":\"\",\"removeSelectors\":\"\",\"nextPageSelector\":\"\",\"useWebView\":false}。" +
            "tocSelector 用于目录页的章节链接容器（如 \".listmain a\"）；contentSelector 用于正文容器（如 \"#content\"）；" +
            "removeSelectors 是广告/推荐区选择器，多个用英文逗号分隔，没有就留空；" +
            "nextPageSelector 用于章节分页的「下一页」链接，没有就留空。选择器必须是标准 CSS，能直接在 Jsoup 里使用。"

    fun webRuleUser(url: String, skeleton: String): String = buildString {
        append("页面地址：").append(url).append("\n\n")
        append("DOM 骨架：\n")
        append(skeleton.take(4000))
        append("\n\n请输出规则 JSON。")
    }

    const val POLISH_PREFIX =
        "你是一位资深中文小说编辑。请对下面的原文做「精校润色」：\n" +
            "1. 保留原意，修正机翻语病、错别字、人称混乱与生硬语序；\n" +
            "2. 让句子更符合中文小说阅读习惯，节奏自然；\n" +
            "3. **严禁**自行删减、扩写剧情，不添加原文没有的内容；\n" +
            "4. 只输出润色后的正文，不要任何解释、不要加标题、不要用 Markdown。\n\n原文：\n"

    val COMPANION_QUICK_PROMPTS = listOf("总结本章", "解释这段话", "讨论剧情")

    fun summaryUser(
        bookTitle: String,
        chapterTitle: String,
        isWebNovel: Boolean,
        recentContent: String
    ): String = buildString {
        append("书名：《").append(bookTitle).append("》\n")
        append("当前读到：").append(chapterTitle).append("\n")
        append("以下是我**已经读过**的最近几章内容（请注意：这就是已知信息的全部边界，之后的情节你不知道）：\n\n")
        append(recentContent.take(12_000))
        append("\n\n请生成这段剧情的「30 秒前情提要」。")
    }

    fun characterUser(
        bookTitle: String,
        upToChapterIndex: Int,
        existingCards: String,
        digest: String
    ): String = buildString {
        append("书名：《").append(bookTitle).append("》\n")
        append("目前已读到第 ").append(upToChapterIndex + 1).append(" 章（含）。\n\n")
        if (existingCards.isNotBlank()) {
            append("已有的人物卡（请在其基础上补充新信息，不要重复造条目）：\n")
            append(existingCards.take(3000))
            append("\n\n")
        }
        append("已读章节原文节选：\n")
        append(digest.take(14_000))
        append("\n\n请输出更新后的人物 JSON 数组（包含所有重要人物）。")
    }

    fun polishUser(chunk: String): String = POLISH_PREFIX + chunk

    /** 阅读页伴读的默认快捷问题 */
    fun quickPrompt(preset: String, bookTitle: String, chapterTitle: String): String = when (preset) {
        "总结本章" -> "请用 150 字以内总结《$bookTitle》「$chapterTitle」这一章的剧情，不要剧透后面。"
        "解释这段话" -> "请解释我选中的这段文字在剧情里的含义与铺垫作用，尽量简洁。"
        "讨论剧情" -> "我们聊聊《$bookTitle》「$chapterTitle」这一章，你觉得作者在这里埋了什么伏笔？"
        else -> preset
    }
}
