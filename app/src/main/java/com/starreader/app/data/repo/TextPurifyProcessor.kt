package com.starreader.app.data.repo

import com.starreader.app.data.local.ReplaceRuleEntity
import java.util.regex.PatternSyntaxException

/**
 * 正文净化处理器。
 *
 * **非破坏性**：只在渲染 / 朗读前对内存里的文本做替换，绝不回写原始文件；
 * 关掉规则立刻恢复原文。
 *
 * 两种规则：
 * - 纯文本替换（清除「求月票」「请记住本站域名」这类广告水印，成本极低）；
 * - 正则替换（统一不同译者的人名译名、清理多余空行等）。
 */
object TextPurifyProcessor {

    data class CompiledRule(
        val name: String,
        val literal: String?,
        val regex: Regex?,
        val replacement: String
    )

    /** 编译规则；非法正则直接跳过，不会让阅读崩掉 */
    fun compile(rules: List<ReplaceRuleEntity>): List<CompiledRule> {
        return rules.mapNotNull { rule ->
            when {
                rule.pattern.isBlank() -> null

                rule.isRegex -> runCatching {
                    CompiledRule(
                        name = rule.name,
                        literal = null,
                        regex = Regex(rule.pattern),
                        replacement = rule.replacement
                    )
                }.getOrNull()

                else -> CompiledRule(
                    name = rule.name,
                    literal = rule.pattern,
                    regex = null,
                    replacement = rule.replacement
                )
            }
        }
    }

    /** 应用全部规则 */
    fun apply(text: String, compiled: List<CompiledRule>): String {
        if (text.isEmpty() || compiled.isEmpty()) return text

        var result = text
        compiled.forEach { rule ->
            result = runCatching {
                if (rule.regex != null) {
                    rule.regex.replace(result, rule.replacement)
                } else {
                    result.replace(rule.literal.orEmpty(), rule.replacement)
                }
            }.getOrDefault(result)
        }
        return result
    }

    /** 校验正则，返回中文错误或 null */
    fun validatePattern(pattern: String, isRegex: Boolean): String? {
        if (pattern.isBlank()) return "查找内容不能为空"
        if (!isRegex) return null
        return try {
            Regex(pattern)
            null
        } catch (e: PatternSyntaxException) {
            "正则语法错误：${e.description ?: "无法解析"}"
        }
    }

    /** 单条规则的测试预览 */
    fun testPreview(
        sample: String,
        pattern: String,
        replacement: String,
        isRegex: Boolean
    ): String {
        val compiled = compile(
            listOf(
                ReplaceRuleEntity(
                    name = "test",
                    pattern = pattern,
                    replacement = replacement,
                    isRegex = isRegex
                )
            )
        )
        return apply(sample, compiled)
    }
}
