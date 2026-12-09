package com.starreader.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.starreader.app.data.model.ChapterRule

/**
 * 自定义分章规则。
 *
 * 内置规则由 App 首次启动时预写入（[isBuiltIn] = true），用户不可删除，但可以停用；
 * 内置规则也可以通过「另存为」派生出自定义规则再改。
 */
@Entity(tableName = "regex_rules")
data class RegexRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val pattern: String,
    val maxTitleLength: Int = 40,
    val isBuiltIn: Boolean = false,
    val isEnabled: Boolean = true,
    val sortOrder: Int = 0
) {
    fun toRule(): ChapterRule = ChapterRule(
        name = name,
        pattern = pattern,
        maxTitleLength = maxTitleLength
    )

    companion object {
        /** 首次启动写入的内置预设 */
        fun builtInPresets(): List<RegexRuleEntity> = listOf(
            RegexRuleEntity(
                name = "常规网文（第X章）",
                pattern = "^[\\s\\u3000]*第[\\s\\u3000]*[零一二三四五六七八九十百千万两〇0-9]+[\\s\\u3000]*[章回节卷集部篇话].*",
                maxTitleLength = 45,
                isBuiltIn = true,
                isEnabled = true,
                sortOrder = 0
            ),
            RegexRuleEntity(
                name = "轻小说 / 特殊章节",
                pattern = "^[\\s\\u3000]*(序章|楔子|引子|幕间|间章|番外|后记|终章|尾声)([\\s\\u3000]|$|[:：\\-—·]).*",
                maxTitleLength = 45,
                isBuiltIn = true,
                isEnabled = true,
                sortOrder = 1
            ),
            RegexRuleEntity(
                name = "英文 / 数字序号",
                pattern = "^[\\s\\u3000]*(Chapter[\\s\\u3000]+\\d+|Prologue|Epilogue|\\d{1,4}[\\.、][\\s\\u3000]*\\S+).*",
                maxTitleLength = 45,
                isBuiltIn = true,
                isEnabled = true,
                sortOrder = 2
            ),
            RegexRuleEntity(
                name = "Markdown / 符号分割",
                pattern = "^[\\s\\u3000]*(#{1,3}[\\s\\u3000]+\\S+|===+.*===+).*",
                maxTitleLength = 45,
                isBuiltIn = true,
                isEnabled = true,
                sortOrder = 3
            ),
            RegexRuleEntity(
                name = "纯括号标题（按需开启）",
                pattern = "^[\\s\\u3000]*(【[^】]{1,30}】|\\[[^\\]]{1,30}\\]).*",
                maxTitleLength = 40,
                isBuiltIn = true,
                isEnabled = false,
                sortOrder = 4
            )
        )
    }
}
