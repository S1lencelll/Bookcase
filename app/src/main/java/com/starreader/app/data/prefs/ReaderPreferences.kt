package com.starreader.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

/** 翻页方式 */
enum class PageMode(val label: String) {
    SCROLL("上下滚动"),
    PAGE("左右平移"),
    CURL("仿真翻页"),
    COVER("覆盖翻页"),
    NONE("无动画")
}

/** 行距三档 */
enum class LineSpacing(val multiplier: Float, val label: String) {
    COMPACT(1.3f, "紧凑"),
    NORMAL(1.65f, "适中"),
    LOOSE(1.95f, "宽松")
}

/** 内置精选阅读字体风格 */
enum class ReaderFontPreset(val label: String) {
    DEFAULT("系统默认"),
    SERIF("雅致宋体"),
    SANS("现代黑体"),
    LIGHT("纤细轻盈"),
    MEDIUM("温润中黑"),
    KAI("楷书韵味"),
    MONO("等宽字距")
}

/** 阅读器护眼色系 */
data class ReaderTheme(
    val label: String,
    val backgroundArgb: Long,
    val textArgb: Long,
    val isDark: Boolean
)

object ReaderThemes {
    val all: List<ReaderTheme> = listOf(
        ReaderTheme("纸白", 0xFFFAF9F6, 0xFF2C2C2C, false),
        ReaderTheme("羊皮纸", 0xFFF4ECD8, 0xFF3B3126, false),
        ReaderTheme("豆沙绿", 0xFFCCE8CF, 0xFF233325, false),
        ReaderTheme("深邃夜", 0xFF18181A, 0xFFA6A6AE, true),
        ReaderTheme("纯黑", 0xFF000000, 0xFF9898A0, true)
    )

    fun of(index: Int): ReaderTheme = all.getOrElse(index) { all.first() }
}

/** 全部阅读偏好 */
data class ReaderSettings(
    val fontSize: Int = 18,
    val lineSpacing: LineSpacing = LineSpacing.NORMAL,
    val themeIndex: Int = 0,
    val pageMode: PageMode = PageMode.CURL,
    /** 段间距（dp），范围 4..24 */
    val paragraphSpacingDp: Int = 14,
    /** 左右页边距（dp），范围 12..36 */
    val horizontalPaddingDp: Int = 22,
    /** 首行缩进两个全角空格 */
    val firstLineIndent: Boolean = true,
    /** 独立亮度：-1f 表示跟随系统，否则 0.02f..1.0f */
    val brightness: Float = -1f,
    /** 阅读时保持屏幕常亮 */
    val keepScreenOn: Boolean = false,
    /** 跟随系统深色模式自动切换夜间主题 */
    val followSystemDark: Boolean = false,
    /** 音量键翻页（听书播放时自动让给系统音量） */
    val volumeKeyTurnPage: Boolean = true,
    /** 内置精选字体预设 */
    val fontPreset: ReaderFontPreset = ReaderFontPreset.DEFAULT,
    /** 自定义字体本地路径（非空时优先于内置预设） */
    val customFontPath: String = ""
) {
    val theme: ReaderTheme get() = ReaderThemes.of(themeIndex)

    fun effectiveTheme(systemDark: Boolean): ReaderTheme {
        return if (followSystemDark && systemDark && !theme.isDark) {
            ReaderThemes.of(3)
        } else {
            theme
        }
    }
}

internal val Context.readerDataStore: DataStore<Preferences> by preferencesDataStore(name = "reader_settings")

/** 听书引擎类型 */
enum class TtsEngineKind { EDGE, SYSTEM }

/** 听书偏好 */
data class TtsSettings(
    val voice: String = "zh-CN-XiaoxiaoNeural",
    /** 1.0f = 正常语速，范围 0.5f ~ 2.0f */
    val speed: Float = 1.0f,
    /** 音调偏移，单位 Hz，范围 -10 ~ +15 */
    val pitchHz: Int = 0,
    val engine: TtsEngineKind = TtsEngineKind.EDGE
)

class ReaderPreferences(context: Context) {

    private val store = context.applicationContext.readerDataStore

    val settings: Flow<ReaderSettings> = store.data.map { prefs ->
        ReaderSettings(
            fontSize = prefs[KEY_FONT_SIZE] ?: 18,
            lineSpacing = LineSpacing.entries.getOrElse(prefs[KEY_LINE_SPACING] ?: 1) { LineSpacing.NORMAL },
            themeIndex = (prefs[KEY_THEME] ?: 0).coerceIn(0, ReaderThemes.all.lastIndex),
            pageMode = PageMode.entries.getOrElse(prefs[KEY_PAGE_MODE] ?: PageMode.CURL.ordinal) { PageMode.CURL },
            paragraphSpacingDp = (prefs[KEY_PARAGRAPH_SPACING] ?: 14).coerceIn(MIN_PARA_SPACING, MAX_PARA_SPACING),
            horizontalPaddingDp = (prefs[KEY_HORIZONTAL_PADDING] ?: 22).coerceIn(MIN_H_PADDING, MAX_H_PADDING),
            firstLineIndent = prefs[KEY_FIRST_LINE_INDENT] ?: true,
            brightness = prefs[KEY_BRIGHTNESS] ?: -1f,
            keepScreenOn = prefs[KEY_KEEP_SCREEN_ON] ?: false,
            followSystemDark = prefs[KEY_FOLLOW_SYSTEM_DARK] ?: false,
            volumeKeyTurnPage = prefs[KEY_VOLUME_KEY_TURN] ?: true,
            fontPreset = ReaderFontPreset.entries.getOrElse(prefs[KEY_FONT_PRESET] ?: 0) { ReaderFontPreset.DEFAULT },
            customFontPath = prefs[KEY_CUSTOM_FONT_PATH] ?: ""
        )
    }

    suspend fun setFontSize(size: Int) {
        store.edit { it[KEY_FONT_SIZE] = size.coerceIn(MIN_FONT, MAX_FONT) }
    }

    suspend fun setLineSpacing(spacing: LineSpacing) {
        store.edit { it[KEY_LINE_SPACING] = spacing.ordinal }
    }

    suspend fun setTheme(index: Int) {
        store.edit { it[KEY_THEME] = index.coerceIn(0, ReaderThemes.all.size - 1) }
    }

    suspend fun setPageMode(mode: PageMode) {
        store.edit { it[KEY_PAGE_MODE] = mode.ordinal }
    }

    suspend fun setParagraphSpacing(dp: Int) {
        store.edit { it[KEY_PARAGRAPH_SPACING] = dp.coerceIn(MIN_PARA_SPACING, MAX_PARA_SPACING) }
    }

    suspend fun setHorizontalPadding(dp: Int) {
        store.edit { it[KEY_HORIZONTAL_PADDING] = dp.coerceIn(MIN_H_PADDING, MAX_H_PADDING) }
    }

    suspend fun setFirstLineIndent(enabled: Boolean) {
        store.edit { it[KEY_FIRST_LINE_INDENT] = enabled }
    }

    suspend fun setBrightness(value: Float) {
        store.edit {
            it[KEY_BRIGHTNESS] = if (value < 0f) -1f else value.coerceIn(0.02f, 1f)
        }
    }

    suspend fun setKeepScreenOn(enabled: Boolean) {
        store.edit { it[KEY_KEEP_SCREEN_ON] = enabled }
    }

    suspend fun setFollowSystemDark(enabled: Boolean) {
        store.edit { it[KEY_FOLLOW_SYSTEM_DARK] = enabled }
    }

    suspend fun setVolumeKeyTurnPage(enabled: Boolean) {
        store.edit { it[KEY_VOLUME_KEY_TURN] = enabled }
    }

    suspend fun setFontPreset(preset: ReaderFontPreset) {
        store.edit {
            it[KEY_FONT_PRESET] = preset.ordinal
            it[KEY_CUSTOM_FONT_PATH] = ""
        }
    }

    suspend fun setCustomFontPath(path: String) {
        store.edit { it[KEY_CUSTOM_FONT_PATH] = path }
    }

    // ---- 听书偏好 ----

    val ttsSettings: Flow<TtsSettings> = store.data.map { prefs ->
        TtsSettings(
            voice = prefs[KEY_TTS_VOICE] ?: DEFAULT_VOICE,
            speed = (prefs[KEY_TTS_SPEED] ?: 100) / 100f,
            pitchHz = prefs[KEY_TTS_PITCH] ?: 0,
            engine = if ((prefs[KEY_TTS_ENGINE] ?: 0) == 1) TtsEngineKind.SYSTEM else TtsEngineKind.EDGE
        )
    }

    suspend fun setTtsVoice(voice: String) {
        store.edit { it[KEY_TTS_VOICE] = voice }
    }

    suspend fun setTtsSpeed(speed: Float) {
        store.edit { it[KEY_TTS_SPEED] = (speed * 100f).roundToInt().coerceIn(50, 200) }
    }

    suspend fun setTtsPitch(hz: Int) {
        store.edit { it[KEY_TTS_PITCH] = hz.coerceIn(-10, 15) }
    }

    suspend fun setTtsEngine(kind: TtsEngineKind) {
        store.edit { it[KEY_TTS_ENGINE] = if (kind == TtsEngineKind.SYSTEM) 1 else 0 }
    }

    companion object {
        const val MIN_FONT = 14
        const val MAX_FONT = 28
        const val MIN_PARA_SPACING = 4
        const val MAX_PARA_SPACING = 24
        const val MIN_H_PADDING = 12
        const val MAX_H_PADDING = 36
        const val DEFAULT_VOICE = "zh-CN-XiaoxiaoNeural"
        private val KEY_FONT_SIZE = intPreferencesKey("font_size")
        private val KEY_LINE_SPACING = intPreferencesKey("line_spacing")
        private val KEY_THEME = intPreferencesKey("theme_index")
        private val KEY_PAGE_MODE = intPreferencesKey("page_mode")
        private val KEY_PARAGRAPH_SPACING = intPreferencesKey("paragraph_spacing")
        private val KEY_HORIZONTAL_PADDING = intPreferencesKey("horizontal_padding")
        private val KEY_FIRST_LINE_INDENT = booleanPreferencesKey("first_line_indent")
        private val KEY_BRIGHTNESS = floatPreferencesKey("brightness")
        private val KEY_KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        private val KEY_FOLLOW_SYSTEM_DARK = booleanPreferencesKey("follow_system_dark")
        private val KEY_VOLUME_KEY_TURN = booleanPreferencesKey("volume_key_turn")
        private val KEY_FONT_PRESET = intPreferencesKey("font_preset")
        private val KEY_CUSTOM_FONT_PATH = stringPreferencesKey("custom_font_path")
        private val KEY_TTS_VOICE = stringPreferencesKey("tts_voice")
        private val KEY_TTS_SPEED = intPreferencesKey("tts_speed")
        private val KEY_TTS_PITCH = intPreferencesKey("tts_pitch")
        private val KEY_TTS_ENGINE = intPreferencesKey("tts_engine")
    }
}
