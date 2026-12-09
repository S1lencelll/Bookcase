package com.starreader.app.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** 爬虫限速档位 */
enum class CrawlerSpeed(val label: String, val minDelayMs: Long, val maxDelayMs: Long, val concurrency: Int) {
    SAFE("安全慢速", 1500L, 3000L, 1),
    BALANCED("均衡", 600L, 1500L, 2),
    FAST("快速", 200L, 600L, 3)
}

/** 阅读手账相关偏好 */
data class StatsSettings(
    val dailyGoalMinutes: Int = 30,
    /** 0=深邃星光紫 1=温暖羊皮纸 2=极简暗夜黑 */
    val posterTemplate: Int = 0,
    val crawlerSpeed: Int = 1
) {
    val crawlerSpeedLevel: CrawlerSpeed
        get() = CrawlerSpeed.entries.getOrElse(crawlerSpeed) { CrawlerSpeed.BALANCED }
}

class StatsPreferences(context: Context) {

    private val store = context.applicationContext.readerDataStore

    val settings: Flow<StatsSettings> = store.data.map { prefs ->
        StatsSettings(
            dailyGoalMinutes = (prefs[KEY_DAILY_GOAL] ?: 30).coerceIn(5, 600),
            posterTemplate = (prefs[KEY_POSTER_TEMPLATE] ?: 0).coerceIn(0, 2),
            crawlerSpeed = (prefs[KEY_CRAWLER_SPEED] ?: 1).coerceIn(0, 2)
        )
    }

    suspend fun setDailyGoal(minutes: Int) {
        store.edit { it[KEY_DAILY_GOAL] = minutes.coerceIn(5, 600) }
    }

    suspend fun setPosterTemplate(index: Int) {
        store.edit { it[KEY_POSTER_TEMPLATE] = index.coerceIn(0, 2) }
    }

    suspend fun setCrawlerSpeed(index: Int) {
        store.edit { it[KEY_CRAWLER_SPEED] = index.coerceIn(0, 2) }
    }

    companion object {
        private val KEY_DAILY_GOAL = intPreferencesKey("stats_daily_goal_minutes")
        private val KEY_POSTER_TEMPLATE = intPreferencesKey("stats_poster_template")
        private val KEY_CRAWLER_SPEED = intPreferencesKey("stats_crawler_speed")
    }
}
