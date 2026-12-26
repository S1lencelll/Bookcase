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
import kotlinx.coroutines.flow.combine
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

/** 阅读器护眼色系（含背景色、正文色与页眉页脚次要文字色） */
data class ReaderTheme(
    val label: String,
    val backgroundArgb: Long,
    val textArgb: Long,
    val secondaryTextArgb: Long,
    val isDark: Boolean,
    val starlight: Boolean = false
)

object ReaderThemes {
    const val DEFAULT_LIGHT_INDEX = 0
    const val DEFAULT_DARK_INDEX = 6

    val all: List<ReaderTheme> = listOf(
        ReaderTheme("纸白", 0xFFFFFFFF, 0xFF1E1E22, 0xFF8E8E93, false),
        ReaderTheme("墨水屏灰", 0xFFEAECEF, 0xFF1F2328, 0xFF7A828E, false),
        ReaderTheme("羊皮纸", 0xFFF5EEDB, 0xFF332B1E, 0xFF8C7E6A, false),
        ReaderTheme("复古牛皮", 0xFFE6D7BE, 0xFF36291A, 0xFF85735C, false),
        ReaderTheme("豆沙绿", 0xFFCCE8CF, 0xFF1D3322, 0xFF6A8A71, false),
        ReaderTheme("星光浅紫", 0xFFF3EFFB, 0xFF251F33, 0xFF857BA0, false),
        ReaderTheme("深邃星夜", 0xFF161929, 0xFFD6DCF0, 0xFF7E86A6, true),
        ReaderTheme("OLED纯黑", 0xFF000000, 0xFFC8C8CC, 0xFF66666C, true),
        ReaderTheme("星光", 0xFF1C1932, 0xFFE4DFF5, 0xFFAAA4C8, true, starlight = true)
    )

    fun of(index: Int): ReaderTheme = all.getOrElse(index) { all.first() }

    /** Older installations may only have theme_index. Never use a light palette at night. */
    internal fun rememberedIndex(dark: Boolean, saved: Int?, previous: Int): Int =
        saved?.takeIf { all.getOrNull(it)?.isDark == dark }
            ?: previous.takeIf { all.getOrNull(it)?.isDark == dark }
            ?: if (dark) DEFAULT_DARK_INDEX else DEFAULT_LIGHT_INDEX
}

enum class ChineseConvertMode(val label: String) { NONE("原样"), T2S("繁转简"), S2T("简转繁") }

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
    /** 跟随星阅实际外观，沿用原有偏好键以保留手动关闭的选择。 */
    val followSystemDark: Boolean = true,
    /** 仿真纸张微纹理（默认开启，仅后台渲染位图时绘制一次，零翻页开销） */
    val paperTextureEnabled: Boolean = true,
    /** 夜间背景，默认深邃星夜 */
    val lastDarkThemeIndex: Int = ReaderThemes.DEFAULT_DARK_INDEX,
    /** 日间背景，默认纸白 */
    val lastLightThemeIndex: Int = ReaderThemes.DEFAULT_LIGHT_INDEX,
    /** 音量键翻页（听书播放时自动让给系统音量） */
    val volumeKeyTurnPage: Boolean = true,
    val showReadingStatus: Boolean = true,
    /** 内置精选字体预设 */
    val fontPreset: ReaderFontPreset = ReaderFontPreset.DEFAULT,
    /** 自定义字体本地路径（非空时优先于内置预设） */
    val customFontPath: String = "",
    val chineseConvertMode: ChineseConvertMode = ChineseConvertMode.NONE,
    val convertTaiwanPhrases: Boolean = true,
    val autoSearchZhConvert: Boolean = true,
    val chineseConvertOverride: ChineseConvertMode? = null
) {
    val theme: ReaderTheme get() = ReaderThemes.of(themeIndex)

    fun effectiveTheme(appDark: Boolean): ReaderTheme {
        if (!followSystemDark) return theme
        val saved = if (appDark) lastDarkThemeIndex else lastLightThemeIndex
        return ReaderThemes.of(ReaderThemes.rememberedIndex(appDark, saved, themeIndex))
    }
}

internal val Context.readerDataStore: DataStore<Preferences> by preferencesDataStore(name = "reader_settings")

/** 听书引擎类型（四引擎统一架构：Edge 在线 / 本地系统 / Sherpa 离线 AI / 自定义云端） */
enum class TtsEngineKind(val label: String) {
    EDGE("Edge-TTS（在线）"),
    SYSTEM("本地系统语音"),
    SHERPA("Sherpa 离线 AI"),
    CUSTOM_HTTP("自定义云端语音");

    companion object {
        val default: TtsEngineKind
            get() = if (com.starreader.app.BuildConfig.EDGE_CLIENT_ID.isBlank()) SYSTEM else EDGE
    }

    fun toEngineType(): com.starreader.app.tts.TtsEngineType = when (this) {
        EDGE -> com.starreader.app.tts.TtsEngineType.EDGE_ONLINE
        SYSTEM -> com.starreader.app.tts.TtsEngineType.SYSTEM_LOCAL
        SHERPA -> com.starreader.app.tts.TtsEngineType.SHERPA_ONNX
        CUSTOM_HTTP -> com.starreader.app.tts.TtsEngineType.CUSTOM_HTTP
    }
}

/** 听书偏好（DataStore 持久化，覆盖四引擎全部声情与多角色参数） */
data class TtsSettings(
    /** Edge 旁白音色 */
    val voice: String = "zh-CN-YunxiNeural",
    /** Edge 对话音色 */
    val dialogueVoice: String = "zh-CN-XiaoyiNeural",
    /** Edge 可选备用 HTTP 转发地址（防微软改协议） */
    val edgeProxyBaseUrl: String = "",
    /** Edge 可选备用 HTTP 转发 API Key */
    val edgeProxyApiKey: String = "",
    /** 1.0f = 正常语速，范围 0.5f ~ 2.0f */
    val speed: Float = 1.0f,
    /** 音调偏移，单位 Hz，范围 -10 ~ +15 */
    val pitchHz: Int = 0,
    val engine: TtsEngineKind = TtsEngineKind.default,
    /** 旁白 / 对话双音色分轨开关（默认开启） */
    val dualRoleEnabled: Boolean = true,
    /** 本地上下文多角色演播开关（默认开启，免 API Key） */
    val multiRoleEnabled: Boolean = true,
    /** 标点情绪韵律与呼吸停顿开关（默认开启） */
    val expressiveProsodyEnabled: Boolean = true,
    /** 本地系统 TTS 引擎包名（空串表示系统默认引擎） */
    val localEnginePackage: String = "",
    /** 本地系统 TTS 旁白音色名 */
    val localNarrationVoice: String = "",
    /** 本地系统 TTS 对话音色名 */
    val localDialogueVoice: String = "",
    /** 本地单音色时的对话音调区分度（默认 +0.06f） */
    val localDialoguePitchBoost: Float = 0.06f,
    /** Sherpa-ONNX 已选离线模型 ID */
    val sherpaModelId: String = "",
    /** Sherpa-ONNX 旁白说话人 ID */
    val sherpaNarrationSid: Int = 0,
    /** Sherpa-ONNX 对话说话人 ID */
    val sherpaDialogueSid: Int = 1,
    /** 自定义云端语音（OpenAI /v1/audio/speech 兼容 BYOK） */
    val customApiBaseUrl: String = "",
    val customApiKey: String = "",
    val customModel: String = "tts-1",
    val customNarrationVoice: String = "zh-CN-YunxiNeural",
    val customMaleVoice: String = "zh-CN-YunjianNeural",
    val customFemaleVoice: String = "zh-CN-XiaoyiNeural"
) {
    fun toPlaybackConfig(): com.starreader.app.tts.ExpressivePlaybackConfig =
        com.starreader.app.tts.ExpressivePlaybackConfig(
            baseSpeed = speed,
            basePitchHz = pitchHz,
            dualRoleEnabled = dualRoleEnabled,
            multiRoleEnabled = multiRoleEnabled,
            expressiveProsodyEnabled = expressiveProsodyEnabled,
            edgeNarrationVoice = voice,
            edgeDialogueVoice = dialogueVoice,
            edgeProxyBaseUrl = edgeProxyBaseUrl,
            edgeProxyApiKey = edgeProxyApiKey,
            localEnginePackage = localEnginePackage,
            localNarrationVoice = localNarrationVoice,
            localDialogueVoice = localDialogueVoice,
            localDialoguePitchBoost = localDialoguePitchBoost,
            sherpaModelId = sherpaModelId,
            sherpaNarrationSid = sherpaNarrationSid,
            sherpaDialogueSid = sherpaDialogueSid,
            customApiBaseUrl = customApiBaseUrl,
            customApiKey = customApiKey,
            customModel = customModel,
            customNarrationVoice = customNarrationVoice,
            customMaleVoice = customMaleVoice,
            customFemaleVoice = customFemaleVoice
        )
}

class ReaderPreferences internal constructor(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(context.applicationContext.readerDataStore)

    val settings: Flow<ReaderSettings> = store.data.map { prefs ->
        val selected = prefs[KEY_THEME]?.takeIf { it in ReaderThemes.all.indices }
            ?: ReaderThemes.DEFAULT_LIGHT_INDEX
        ReaderSettings(
            fontSize = prefs[KEY_FONT_SIZE] ?: 18,
            lineSpacing = LineSpacing.entries.getOrElse(prefs[KEY_LINE_SPACING] ?: 1) { LineSpacing.NORMAL },
            themeIndex = selected,
            pageMode = PageMode.entries.getOrElse(prefs[KEY_PAGE_MODE] ?: PageMode.CURL.ordinal) { PageMode.CURL },
            paragraphSpacingDp = (prefs[KEY_PARAGRAPH_SPACING] ?: 14).coerceIn(MIN_PARA_SPACING, MAX_PARA_SPACING),
            horizontalPaddingDp = (prefs[KEY_HORIZONTAL_PADDING] ?: 22).coerceIn(MIN_H_PADDING, MAX_H_PADDING),
            firstLineIndent = prefs[KEY_FIRST_LINE_INDENT] ?: true,
            brightness = prefs[KEY_BRIGHTNESS] ?: -1f,
            keepScreenOn = prefs[KEY_KEEP_SCREEN_ON] ?: false,
            followSystemDark = prefs[KEY_FOLLOW_SYSTEM_DARK] ?: true,
            paperTextureEnabled = prefs[KEY_PAPER_TEXTURE] ?: true,
            lastDarkThemeIndex = ReaderThemes.rememberedIndex(true, prefs[KEY_LAST_DARK_THEME], selected),
            lastLightThemeIndex = ReaderThemes.rememberedIndex(false, prefs[KEY_LAST_LIGHT_THEME], selected),
            volumeKeyTurnPage = prefs[KEY_VOLUME_KEY_TURN] ?: true,
            showReadingStatus = prefs[KEY_READING_STATUS] ?: true,
            fontPreset = ReaderFontPreset.entries.getOrElse(prefs[KEY_FONT_PRESET] ?: 0) { ReaderFontPreset.DEFAULT },
            customFontPath = prefs[KEY_CUSTOM_FONT_PATH] ?: "",
            chineseConvertMode = ChineseConvertMode.entries.getOrElse(prefs[KEY_CHINESE_MODE] ?: 0) { ChineseConvertMode.NONE },
            convertTaiwanPhrases = prefs[KEY_TAIWAN_PHRASES] ?: true,
            autoSearchZhConvert = prefs[KEY_AUTO_ZH_SEARCH] ?: true
        )
    }

    private fun bookChineseKey(bookId: Long) = stringPreferencesKey("book_chinese_mode_$bookId")

    fun settingsForBook(bookId: Long): Flow<ReaderSettings> {
        val key = bookChineseKey(bookId)
        val overrideMode = store.data.map { prefs ->
            ChineseConvertMode.entries.firstOrNull { it.name == prefs[key] }
        }
        return settings.combine(overrideMode) { global, mode ->
            global.copy(chineseConvertMode = mode ?: global.chineseConvertMode, chineseConvertOverride = mode)
        }
    }

    suspend fun setBookChineseConvertMode(bookId: Long, mode: ChineseConvertMode?) {
        val key = bookChineseKey(bookId)
        store.edit { prefs -> if (mode == null) prefs.remove(key) else prefs[key] = mode.name }
    }

    suspend fun setChineseConvertMode(mode: ChineseConvertMode) {
        store.edit { it[KEY_CHINESE_MODE] = mode.ordinal }
    }
    suspend fun setConvertTaiwanPhrases(enabled: Boolean) {
        store.edit { it[KEY_TAIWAN_PHRASES] = enabled }
    }
    suspend fun setAutoSearchZhConvert(enabled: Boolean) {
        store.edit { it[KEY_AUTO_ZH_SEARCH] = enabled }
    }

    suspend fun setFontSize(size: Int) {
        store.edit { it[KEY_FONT_SIZE] = size.coerceIn(MIN_FONT, MAX_FONT) }
    }

    suspend fun setLineSpacing(spacing: LineSpacing) {
        store.edit { it[KEY_LINE_SPACING] = spacing.ordinal }
    }

    suspend fun setTheme(index: Int, appDark: Boolean) {
        val picked = ReaderThemes.all.getOrNull(index) ?: return
        store.edit { prefs ->
            val previous = prefs[KEY_THEME] ?: ReaderThemes.DEFAULT_LIGHT_INDEX
            val otherKey = if (picked.isDark) KEY_LAST_LIGHT_THEME else KEY_LAST_DARK_THEME
            prefs[otherKey] = ReaderThemes.rememberedIndex(!picked.isDark, prefs[otherKey], previous)
            prefs[if (picked.isDark) KEY_LAST_DARK_THEME else KEY_LAST_LIGHT_THEME] = index
            prefs[KEY_THEME] = index
            // 选了与当前外观相反的颜色时直接使用，避免点了色板却没有变化。
            if (picked.isDark != appDark) prefs[KEY_FOLLOW_SYSTEM_DARK] = false
        }
    }

    suspend fun setPaperTextureEnabled(enabled: Boolean) {
        store.edit { it[KEY_PAPER_TEXTURE] = enabled }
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

    suspend fun setFollowSystemDark(enabled: Boolean, appDark: Boolean) {
        store.edit { prefs ->
            if (!enabled && prefs[KEY_FOLLOW_SYSTEM_DARK] != false) {
                // 关闭时固定屏幕上实际显示的配色，同时保全只有 theme_index 的旧设置。
                val previous = prefs[KEY_THEME] ?: ReaderThemes.DEFAULT_LIGHT_INDEX
                val light = ReaderThemes.rememberedIndex(false, prefs[KEY_LAST_LIGHT_THEME], previous)
                val dark = ReaderThemes.rememberedIndex(true, prefs[KEY_LAST_DARK_THEME], previous)
                prefs[KEY_LAST_LIGHT_THEME] = light
                prefs[KEY_LAST_DARK_THEME] = dark
                prefs[KEY_THEME] = if (appDark) dark else light
            }
            prefs[KEY_FOLLOW_SYSTEM_DARK] = enabled
        }
    }

    suspend fun setShowReadingStatus(enabled: Boolean) {
        store.edit { it[KEY_READING_STATUS] = enabled }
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
        val engineOrdinal = prefs[KEY_TTS_ENGINE] ?: 0
        TtsSettings(
            voice = prefs[KEY_TTS_VOICE] ?: DEFAULT_VOICE,
            dialogueVoice = prefs[KEY_TTS_DIALOGUE_VOICE] ?: DEFAULT_DIALOGUE_VOICE,
            edgeProxyBaseUrl = prefs[KEY_TTS_EDGE_PROXY_URL] ?: "",
            edgeProxyApiKey = prefs[KEY_TTS_EDGE_PROXY_KEY] ?: "",
            speed = (prefs[KEY_TTS_SPEED] ?: 100) / 100f,
            pitchHz = prefs[KEY_TTS_PITCH] ?: 0,
            engine = when (engineOrdinal) {
                1 -> TtsEngineKind.SYSTEM
                2 -> TtsEngineKind.SHERPA
                3 -> TtsEngineKind.CUSTOM_HTTP
                else -> TtsEngineKind.default
            },
            dualRoleEnabled = prefs[KEY_TTS_DUAL_ROLE] ?: true,
            multiRoleEnabled = prefs[KEY_TTS_MULTI_ROLE] ?: true,
            expressiveProsodyEnabled = prefs[KEY_TTS_EXPRESSIVE_PROSODY] ?: true,
            localEnginePackage = prefs[KEY_TTS_LOCAL_ENGINE_PKG] ?: "",
            localNarrationVoice = prefs[KEY_TTS_LOCAL_NARRATION_VOICE] ?: "",
            localDialogueVoice = prefs[KEY_TTS_LOCAL_DIALOGUE_VOICE] ?: "",
            localDialoguePitchBoost = (prefs[KEY_TTS_LOCAL_PITCH_BOOST] ?: 0.06f).coerceIn(0f, 0.25f),
            sherpaModelId = prefs[KEY_TTS_SHERPA_MODEL_ID] ?: "",
            sherpaNarrationSid = (prefs[KEY_TTS_SHERPA_NARRATION_SID] ?: 0).coerceAtLeast(0),
            sherpaDialogueSid = (prefs[KEY_TTS_SHERPA_DIALOGUE_SID] ?: 1).coerceAtLeast(0),
            customApiBaseUrl = prefs[KEY_TTS_CUSTOM_BASE_URL] ?: "",
            customApiKey = prefs[KEY_TTS_CUSTOM_API_KEY] ?: "",
            customModel = prefs[KEY_TTS_CUSTOM_MODEL] ?: "tts-1",
            customNarrationVoice = prefs[KEY_TTS_CUSTOM_NAR_VOICE] ?: "zh-CN-YunxiNeural",
            customMaleVoice = prefs[KEY_TTS_CUSTOM_MALE_VOICE] ?: "zh-CN-YunjianNeural",
            customFemaleVoice = prefs[KEY_TTS_CUSTOM_FEMALE_VOICE] ?: "zh-CN-XiaoyiNeural"
        )
    }

    suspend fun setTtsVoice(voice: String) {
        store.edit { it[KEY_TTS_VOICE] = voice }
    }

    suspend fun setTtsDialogueVoice(voice: String) {
        store.edit { it[KEY_TTS_DIALOGUE_VOICE] = voice }
    }

    suspend fun setEdgeProxyConfig(baseUrl: String, apiKey: String) {
        store.edit {
            it[KEY_TTS_EDGE_PROXY_URL] = baseUrl.trim()
            it[KEY_TTS_EDGE_PROXY_KEY] = apiKey.trim()
        }
    }

    suspend fun applyEdgeScenePreset(narrationVoice: String, dialogueVoice: String) {
        store.edit {
            it[KEY_TTS_VOICE] = narrationVoice
            it[KEY_TTS_DIALOGUE_VOICE] = dialogueVoice
            it[KEY_TTS_DUAL_ROLE] = true
        }
    }

    suspend fun setTtsSpeed(speed: Float) {
        store.edit { it[KEY_TTS_SPEED] = (speed * 100f).roundToInt().coerceIn(50, 200) }
    }

    suspend fun setTtsPitch(hz: Int) {
        store.edit { it[KEY_TTS_PITCH] = hz.coerceIn(-10, 15) }
    }

    suspend fun setTtsEngine(kind: TtsEngineKind) {
        store.edit {
            it[KEY_TTS_ENGINE] = when (kind) {
                TtsEngineKind.EDGE -> 0
                TtsEngineKind.SYSTEM -> 1
                TtsEngineKind.SHERPA -> 2
                TtsEngineKind.CUSTOM_HTTP -> 3
            }
        }
    }

    suspend fun setTtsDualRoleEnabled(enabled: Boolean) {
        store.edit { it[KEY_TTS_DUAL_ROLE] = enabled }
    }

    suspend fun setTtsMultiRoleEnabled(enabled: Boolean) {
        store.edit { it[KEY_TTS_MULTI_ROLE] = enabled }
    }

    suspend fun setTtsExpressiveProsodyEnabled(enabled: Boolean) {
        store.edit { it[KEY_TTS_EXPRESSIVE_PROSODY] = enabled }
    }

    suspend fun setLocalEnginePackage(pkg: String) {
        store.edit { it[KEY_TTS_LOCAL_ENGINE_PKG] = pkg }
    }

    suspend fun setLocalNarrationVoice(voiceName: String) {
        store.edit { it[KEY_TTS_LOCAL_NARRATION_VOICE] = voiceName }
    }

    suspend fun setLocalDialogueVoice(voiceName: String) {
        store.edit { it[KEY_TTS_LOCAL_DIALOGUE_VOICE] = voiceName }
    }

    suspend fun setLocalDialoguePitchBoost(boost: Float) {
        store.edit { it[KEY_TTS_LOCAL_PITCH_BOOST] = boost.coerceIn(0f, 0.25f) }
    }

    suspend fun setSherpaModelId(modelId: String) {
        store.edit { it[KEY_TTS_SHERPA_MODEL_ID] = modelId }
    }

    suspend fun setSherpaNarrationSid(sid: Int) {
        store.edit { it[KEY_TTS_SHERPA_NARRATION_SID] = sid.coerceAtLeast(0) }
    }

    suspend fun setSherpaDialogueSid(sid: Int) {
        store.edit { it[KEY_TTS_SHERPA_DIALOGUE_SID] = sid.coerceAtLeast(0) }
    }

    suspend fun setCustomHttpConfig(
        apiBaseUrl: String,
        apiKey: String,
        model: String,
        narrationVoice: String,
        maleVoice: String,
        femaleVoice: String
    ) {
        store.edit {
            it[KEY_TTS_CUSTOM_BASE_URL] = apiBaseUrl.trim()
            it[KEY_TTS_CUSTOM_API_KEY] = apiKey.trim()
            it[KEY_TTS_CUSTOM_MODEL] = model.trim().ifBlank { "tts-1" }
            it[KEY_TTS_CUSTOM_NAR_VOICE] = narrationVoice.trim()
            it[KEY_TTS_CUSTOM_MALE_VOICE] = maleVoice.trim()
            it[KEY_TTS_CUSTOM_FEMALE_VOICE] = femaleVoice.trim()
        }
    }

    companion object {
        const val MIN_FONT = 14
        const val MAX_FONT = 28
        const val MIN_PARA_SPACING = 4
        const val MAX_PARA_SPACING = 24
        const val MIN_H_PADDING = 12
        const val MAX_H_PADDING = 36
        const val DEFAULT_VOICE = "zh-CN-YunxiNeural"
        const val DEFAULT_DIALOGUE_VOICE = "zh-CN-XiaoyiNeural"
        private val KEY_CHINESE_MODE = intPreferencesKey("chinese_convert_mode")
        private val KEY_TAIWAN_PHRASES = booleanPreferencesKey("convert_taiwan_phrases")
        private val KEY_AUTO_ZH_SEARCH = booleanPreferencesKey("auto_search_zh_convert")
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
        private val KEY_PAPER_TEXTURE = booleanPreferencesKey("paper_texture_enabled")
        private val KEY_LAST_DARK_THEME = intPreferencesKey("last_dark_theme_index")
        private val KEY_LAST_LIGHT_THEME = intPreferencesKey("last_light_theme_index")
        private val KEY_READING_STATUS = booleanPreferencesKey("show_reading_status")
        private val KEY_VOLUME_KEY_TURN = booleanPreferencesKey("volume_key_turn")
        private val KEY_FONT_PRESET = intPreferencesKey("font_preset")
        private val KEY_CUSTOM_FONT_PATH = stringPreferencesKey("custom_font_path")
        private val KEY_TTS_VOICE = stringPreferencesKey("tts_voice")
        private val KEY_TTS_DIALOGUE_VOICE = stringPreferencesKey("tts_dialogue_voice")
        private val KEY_TTS_EDGE_PROXY_URL = stringPreferencesKey("tts_edge_proxy_url")
        private val KEY_TTS_EDGE_PROXY_KEY = stringPreferencesKey("tts_edge_proxy_key")
        private val KEY_TTS_SPEED = intPreferencesKey("tts_speed")
        private val KEY_TTS_PITCH = intPreferencesKey("tts_pitch")
        private val KEY_TTS_ENGINE = intPreferencesKey("tts_engine")
        private val KEY_TTS_DUAL_ROLE = booleanPreferencesKey("tts_dual_role")
        private val KEY_TTS_MULTI_ROLE = booleanPreferencesKey("tts_multi_role")
        private val KEY_TTS_EXPRESSIVE_PROSODY = booleanPreferencesKey("tts_expressive_prosody")
        private val KEY_TTS_LOCAL_ENGINE_PKG = stringPreferencesKey("tts_local_engine_pkg")
        private val KEY_TTS_LOCAL_NARRATION_VOICE = stringPreferencesKey("tts_local_narration_voice")
        private val KEY_TTS_LOCAL_DIALOGUE_VOICE = stringPreferencesKey("tts_local_dialogue_voice")
        private val KEY_TTS_LOCAL_PITCH_BOOST = floatPreferencesKey("tts_local_pitch_boost")
        private val KEY_TTS_SHERPA_MODEL_ID = stringPreferencesKey("tts_sherpa_model_id")
        private val KEY_TTS_SHERPA_NARRATION_SID = intPreferencesKey("tts_sherpa_narration_sid")
        private val KEY_TTS_SHERPA_DIALOGUE_SID = intPreferencesKey("tts_sherpa_dialogue_sid")
        private val KEY_TTS_CUSTOM_BASE_URL = stringPreferencesKey("tts_custom_base_url")
        private val KEY_TTS_CUSTOM_API_KEY = stringPreferencesKey("tts_custom_api_key")
        private val KEY_TTS_CUSTOM_MODEL = stringPreferencesKey("tts_custom_model")
        private val KEY_TTS_CUSTOM_NAR_VOICE = stringPreferencesKey("tts_custom_nar_voice")
        private val KEY_TTS_CUSTOM_MALE_VOICE = stringPreferencesKey("tts_custom_male_voice")
        private val KEY_TTS_CUSTOM_FEMALE_VOICE = stringPreferencesKey("tts_custom_female_voice")
    }
}
