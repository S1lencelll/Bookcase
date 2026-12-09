# 星阅（S1lence 的书屋）· 项目交接总结

> 项目路径：`F:\Art\Reader`
> 包名：`com.starreader.app`　版本：1.1.7（versionCode 随发版脚本递增）
> 技术栈：Kotlin 2.0.21 + Jetpack Compose + Material 3 + Room 2.6.1(KSP) + DataStore + OkHttp + Jsoup + Coil + MediaSession
> 当前状态：**功能层 100% 完成并编译通过，仅剩「阅历手账」的视觉实现**

---

## 一、已经完成的部分（不用再做）

### 1. 数据层（Room v7）

数据库 `star_reader.db`，版本 **7**，迁移链 `1→2→3→4→5→6→7`，全部是 `ADD COLUMN` + 建新表，**已有书架、进度、书签零损失**。

**已有表（16 张）**

| 表 | 用途 |
|---|---|
| `books` | 书架（含 `sourceType` / `tocUrl` / `originSourceUrl` / `originSourceName` / `bookInfoUrl` / `intro` / `author` / `coverImagePath`） |
| `chapters` | 章节（含 `chapterUrl` / `cachedContent` / `polishedContent` / `imagePathsJson` / `downloadStatus`） |
| `bookmarks` | 书签 |
| `regex_rules` | 分章正则 |
| `reading_stats` | 每日总时长（旧统计，兼容保留） |
| `ai_sessions` / `ai_messages` | AI 对话 |
| `web_rules` | 通用网页书源规则 |
| `character_cards` | AI 人物卡 |
| `replace_rules` | 正文净化规则 |
| `legado_sources` | **Legado 书源**（主键 `bookSourceUrl`，四段规则 JSON 原样存） |
| `reading_logs` | **阅读时长明细**（`dateKey` + `hourOfDay` + `bookId` 复合索引，分眼读/听书） |
| `highlight_notes` | **金句划线与批注**（4 色标签） |
| `book_reviews` | **完读评分短评**（`rating` / `shortReview` / `finishYear`） |
| `achievements` | **成就进度**（`badgeId` + `currentTier` 0~4） |
| `ai_reports` | **AI 周报/月报**（`tasteTagsJson` + `reportContent`） |

> 书源表与书籍表**没有任何外键**，删源/禁用源不影响书架。

### 2. 阅读计时与成就（逻辑层已完成）

- `ReadingSessionTracker`
  - 眼读：180 秒无交互自动暂停，翻页/滑动即恢复
  - 听书：由 `TtsService` 上报播放区间，独立累计
  - 每 60 秒落库；**跨 00:00 自动拆成两条**（前一天 23 时 + 当天 0 时）
- `AchievementEngine`：10 枚徽章 × 4 阶（青铜/白银/黄金/星耀），从 `reading_logs` / `book_reviews` / `highlight_notes` 汇总指标；进入 App 2.5 秒后后台静默评估，晋级弹 Toast

### 3. 发现与书源（模块 2 完成）

- **4 Tab 导航**：书架 / 发现 / 阅历 / 我的
- **`LegadoRuleEngine`**：CSS 选择器、`@css:`、`@text/@html/@href/@src/@attr:`、索引 `[0]/.0/.-1/!0`、`||` 与 `&&` 组合、`##正则##替换`、`{{key}}/{{page}}` 变量；`@js:` / `@XPath` 安全降级为空
- **`LegadoService`**：三端导入（URL / SAF 文件 / 剪贴板，单源或数组，按 `bookSourceUrl` 去重）、聚合搜索、详情、目录、正文（`nextContentUrl` 多页拼接，上限 10 页）、测活、**exploreUrl 分类书单**
- **发现页**：`Semaphore(4)` 并发搜所有启用源 → 按「书名+作者」合并去重；未搜索时显示分类书单（横向切源）；点结果看详情 → 加入书架（落成 `WEB_NOVEL`）
- **书源管理**：分组筛选 chips、启用开关、一键测活（耗时写回）、清理失效、导出分享 JSON、删除
- **一键换源**：阅读页目录抽屉 → 并发搜其他源 → 按章名匹配保留进度

### 4. 爬虫与导出（模块 3 完成）

- **`CrawlerEngine`**
  - 并发档位：安全 1 / 均衡 2 / 快速 3（分批 `async + awaitAll`）
  - 批间随机延迟 600~1500ms（按档位）
  - 单章失败**指数退避重试 2 次**（1s → 2s）
  - 已缓存章节跳过（断点续爬）
  - 连续 5 章失败自动**熔断**并提示
  - **落库前套用正文净化规则**
  - **多书排队**（`enqueue()`，完成自动取下一本）
- **`CrawlerForegroundService`**：通知栏显示书名 + 进度条 + 暂停/继续/取消按钮
- **下载管理中心**：「我的 → 下载」→ 进度、暂停/继续/取消、重试失败章节、清空队列
- **TXT 导出**：`CreateDocument("text/plain")` → UTF-8 流式写入书名+作者+逐章正文
- **自定义区间**：目录抽屉输入起始章 + 章数

### 5. 其它

- 本地固封：`lockOnlineBook()` 把已缓存章节写成 `filesDir/books/locked_{id}.txt` 并转 `LOCAL_TXT`
- 书名清洗：`BookTitleNormalizer` 剥离「作者：xxx」「全本」「精校」「第1-1024章」等
- 完结盖章：进度首次 ≥95% 弹窗（5 星 + 短评）
- 自更新：`AppUpdateManager`（version.json / GitHub Releases 双源）
- 发版工具：`tools/ReleaseTool.ps1`（图形界面）+ `tools/release.ps1`（命令行）

---

## 二、需要你（Gemini）做的部分

**全部是 UI**，框架已经搭好，你只填视觉实现。

### 文件与区块

| 文件 | 区块 | 状态 |
|---|---|---|
| `ui/stats/StatsScreen.kt` | `GoalHeaderCard` 目标大卡 | ⬜ 待实现 |
| 同上 | `HeatmapCard` 16 周热力图 | ⬜ 待实现 |
| 同上 | `DualRingCard` 双轨环形图 | ⬜ 待实现 |
| 同上 | `HourCurveCard` 24h 曲线 | ⬜ 待实现 |
| 同上 | `TopBooksCard` Top5 + 预测 | ⬜ 待实现 |
| 同上 | `BadgeWallCard` 徽章墙 | ⬜ 待实现 |
| 同上 | `ContentEntriesCard` 四个入口 | ⬜ 待实现 |
| `ui/stats/NoteLibraryScreen.kt` | 笔记列表 | ⬜ 待实现 |
| `ui/stats/LedgerScreens.kt` | 完结书墙网格 | ⬜ 待实现 |
| 同上 | 足迹时间轴 | ⬜ 待实现 |
| `ui/stats/AiReportScreen.kt` | 报告历史列表 | ⬜ 待实现 |
| `ui/stats/PosterRenderer.kt` | `render()` 金句海报 | ⬜ 待实现 |
| 同上 | `renderBookWall()` 书封拼图 | ⬜ 待实现 |
| `ui/reader/ReaderRoute.kt` | 正文划线选区 | ⬜ 待实现（最难，最后做） |

每个占位函数上方都有 `===== GEMINI 实现要求 =====` 注释块，写明入参、视觉效果、Canvas 要点、交互、尺寸。

### 已实现好、可直接调用的

```kotlin
// 统计（全部算好，不要重算）
StatsViewModel.state: StateFlow<StatsUiState>
StatsUiState(
    dailyGoalMinutes, todaySeconds, streakDays, totalReadSeconds, totalListenSeconds,
    totalWords, finishedCount,
    heatmap: List<DayCell>,              // 112 天，level 0~4 已算好
    hours: List<HourBucket>,             // 24 点
    rangeReadSeconds, rangeListenSeconds,
    avgWordsPerMinute, persona,
    topBooks: List<TopBookRow>,          // 含 etaHours 预测
    badges: List<BadgeProgress>          // tier 0~4 + tierName
) {
    goalProgress: Float   // 今日/目标，0~1
    readRatio: Float      // 眼读占比，0~1
}

// 格式化
StatsFormat.formatDuration(sec) / formatWords(n) / formatClock(sec)
StatsFormat.percent(0.68f) / heatLevel(sec) / displayDate(key) / weekdayLabel(key)

// 笔记
NoteLibraryViewModel.notes / filter / setColor / setKeyword / deleteNote / buildMarkdown()

// AI 报告（流式）
AiReportViewModel.generate("WEEKLY"|"MONTHLY") / streamText / reports / error

// 划线
ReaderViewModel.saveHighlight(quote, offset, color, note, chapterIndex, chapterTitle)
ReaderViewModel.observeChapterHighlights(chapterIndex): Flow<List<HighlightNoteEntity>>

// 主题色
StarGradient(Brush) / StarViolet / StarGold / StarNight / AccentRed
```

### 绝对不要改的

- `data/local/*`（实体、DAO、迁移）
- `data/repo/*`（Repository、CrawlerEngine、LegadoService、AchievementEngine、ReadingSessionTracker）
- 三个 ViewModel（`StatsViewModel` / `NoteLibraryViewModel` / `AiReportViewModel`）
- 各占位函数的**签名**（外部已按签名调用）

### 编译命令

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "C:\Users\Administrator\Documents\deepseek-harness\default-workspace\android-build.ps1"
```

- 成功：`BUILD SUCCESSFUL`
- 失败：看 `C:\android-build\build.err` 里以 `e: ` 开头的行
- 产出：`app/build/outputs/apk/debug/StarReader-v1.1.7-debug.apk`

### 建议顺序

1. `ContentEntriesCard`（最简单，练手）
2. `TopBooksCard` → `DualRingCard` → `HourCurveCard`（Canvas 入门）
3. `HeatmapCard`（网格 + 点击弹层）
4. `GoalHeaderCard`（渐变卡 + 发光圆环，视觉核心）
5. `BadgeWallCard`（网格 + 四档配色）
6. `NoteLibraryScreen` 列表
7. `FinishedWallRoute` 网格 → `FootprintRoute` 时间轴
8. `AiReportScreen` 列表
9. `PosterRenderer.render()` 海报 → `renderBookWall()` 拼图
10. 阅读页划线（最后，需要处理 Compose 选区）

### 验收清单

- [ ] `BUILD SUCCESSFUL`，无 `e: ` 错误
- [ ] 切到「阅历」Tab 能完整滚动，不崩
- [ ] 点热力图格子 → 弹出当日书目明细
- [ ] 点徽章 → 弹出进度详情
- [ ] 切「本周/本月/全部」→ 图表数据变化
- [ ] 「我的 → 下载」能看到缓存进度
- [ ] 生成 AI 报告时文字流式出现
- [ ] 点笔记能跳回原文对应位置

---

## 三、已知兼容性限制（不用修）

- `@XPath` 规则不支持（Jsoup 无 XPath），返回空
- `@js:` 规则不支持，返回空
- `bookSourceType = 1/2`（音频/图片书源）只按文本处理
- 部分站点有 Cloudflare 五秒盾，会触发熔断提示，需手动用内置浏览器过验证
