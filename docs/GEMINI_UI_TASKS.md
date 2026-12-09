# 阅读手账 UI 实现任务书（交给 Gemini）

> 这份文档对应项目 `F:\Art\Reader`，阶段 1、2（数据层、书源引擎、爬虫）已经全部完成并编译通过。
> 现在只剩**纯 UI**：所有数据、状态、回调都已就位，只需要把占位区块画出来。

---

## 一、先读这四条

1. **不要改数据层**。以下文件已定稿，改动会破坏迁移与统计逻辑：
   - `data/local/*`（Room 实体与 DAO）
   - `data/repo/LibraryRepository.kt`、`AchievementEngine.kt`、`ReadingSessionTracker.kt`、`CrawlerEngine.kt`、`LegadoRuleEngine.kt`、`LegadoService.kt`
   - `ui/stats/StatsViewModel.kt`、`NoteLibraryViewModel.kt`、`AiReportViewModel.kt`
2. **不要自己算统计**。`StatsUiState` 里每个字段都是算好的，`StatsFormat` 里格式化的函数也都写好了。
3. **占位函数签名不要改**。外部（`StatsContent`、`StatsRoute`）已经按这些签名调用；只替换函数体。
4. **每改完一个文件就跑一次编译**：
   ```powershell
   powershell.exe -NoProfile -ExecutionPolicy Bypass -File "C:\Users\Administrator\Documents\deepseek-harness\default-workspace\android-build.ps1"
   ```
   成功标志：`BUILD SUCCESSFUL`。失败看 `C:\android-build\build.err` 里以 `e: ` 开头的行。

---

## 二、要实现的文件与区块

| 文件 | 占位区块 | 难度 | 说明 |
|---|---|---|---|
| `ui/stats/StatsScreen.kt` | `GoalHeaderCard` | ★★★ | Canvas 发光圆环 + 四个数据格 + 名片按钮 |
| 同上 | `HeatmapCard` | ★★★ | 7×16 网格、5 档配色、横滑、点格子弹明细 |
| 同上 | `DualRingCard` | ★★ | Canvas 双段圆环 + 图例 + 阅读速度 |
| 同上 | `HourCurveCard` | ★★ | Canvas 折线 + 渐变填充 + 峰值标注 |
| 同上 | `TopBooksCard` | ★★ | 渐变横条排行 + 完读预测 |
| 同上 | `BadgeWallCard` | ★★★ | 5×2 徽章网格 + 四档配色 + 点击详情 |
| 同上 | `ContentEntriesCard` | ★ | 四个入口，最省事 |
| `ui/stats/NoteLibraryScreen.kt` | 列表区 | ★★ | 笔记卡片 + 颜色竖条 + 点击回跳 + 长按删除 |
| `ui/stats/LedgerScreens.kt` | `FinishedWallRoute` 网格 | ★★★ | 3 列封面 + 5 星金色边框 + 封神角标 |
| 同上 | `FootprintRoute` 时间轴 | ★★ | 竖线 + 圆点 + 按天分组 |
| `ui/stats/AiReportScreen.kt` | 报告历史列表 | ★★ | 标签 chips + 正文折叠 + 长按删除 |
| `ui/stats/PosterRenderer.kt` | `render()` | ★★★ | 金句海报绘制（3 模板配色已给） |
| 同上 | `renderBookWall()` | ★★★ | 年度书封拼图 |
| `ui/reader/ReaderRoute.kt` | 划线摘抄 | ★★★★ | 正文选区 + 4 色标签 + 下划线渲染 |

---

## 三、每个区块的详细要求

**这些要求已经写在代码注释里**，位置就在对应函数上方，搜 `===== GEMINI 实现要求` 就能跳到。
下面只列关键点，细节以注释为准。

### ① GoalHeaderCard
- 卡片背景必须用 `Brush.linearGradient(StarGradient)`，文字全白（因为底色是深紫粉）
- Canvas 圆环：直径 120.dp，底环白 alpha 0.18 / 10.dp，进度弧扫 `360 * state.goalProgress` 度，外圈再画一条 alpha 0.18、22.dp 的弧做光晕
- 圆心：`StatsFormat.formatDuration(state.todaySeconds)`，18.sp 粗体
- 右侧 2×2：`streakDays` 天 / 累计时长 / `formatWords(totalWords)` / `finishedCount` 本
- 点圆环 → 15/30/45/60/90 分钟选择器 → `onSetDailyGoal(minutes)`

### ② HeatmapCard
- `cells` 是 112 天（16 列 × 7 天），**列优先**：第 i 列 = `cells[i*7 .. i*7+6]`
- 格子 14.dp、间距 3.dp、圆角 3.dp
- 5 档配色用 `cell.level`，`StarViolet` 的 alpha 0.18 / 0.38 / 0.62 / 实色
- 点格子 → 弹层：「12月9日 周二 · 1小时23分」+ `cell.bookTitles`

### ③ DualRingCard
- `state.readRatio` 已算好，直接乘 360
- 眼读 `StarViolet`、听书 `StarGold`，`drawArc(useCenter = false, style = Stroke(14.dp, cap = Round))`
- 速度 0 时显示「数据不足」

### ④ HourCurveCard
- 24 个点，Y 轴取最大值
- 折线 `StarViolet` 2.dp + 闭合填充 `Brush.verticalGradient(alpha 0.35 → 透明)`
- 峰值画圆点 + 标注 `"${hour}:00"`

### ⑤ TopBooksCard
- 横条宽度按「该项时长 / 最大值」比例，`Brush.horizontalGradient(listOf(StarViolet, StarGold))`
- `etaHours != null` 显示「约 N 小时读完」，否则显示 `formatPercent(progress)`

### ⑥ BadgeWallCard
- `BadgeProgress` 字段：`def.name / def.description / def.unit / value / tier / tierName / nextTarget`
- tier 0 全灰、1~4 由暗到亮（紫 → 金）
- 点击弹层展示「当前 3/7 天 → 下一档 7 天」

### ⑦ ContentEntriesCard
- 四个入口分别回调到 `onOpenNotes / onOpenShelfWall / onOpenFootprints / onOpenAiReports`
- 这些页面的 Route 已经建好，直接接进导航即可（`NoteLibraryRoute`、`FinishedWallRoute`、`FootprintRoute`、`AiReportRoute`）

### ⑧ NoteLibraryScreen 列表
- 颜色映射：`STAR_PURPLE`→`StarViolet`、`SOFT_PINK`→`0xFFE8A0BF`、`AMBER`→`StarGold`、`CYAN`→`0xFF7FD1C4`
- 卡片点击 → `onJumpToReader(note.bookId, note.chapterIndex, note.paragraphOffset)`
- 阅读页已支持 `targetCharOffset` 参数，传 `paragraphOffset` 就能定位

### ⑨ FinishedWallRoute 网格
- 3 列封面（100×140.dp，圆角 8.dp）
- `rating == 5` 的画金色流光边框 + 右上「封神」角标

### ⑩ FootprintRoute 时间轴
- 按 `dateKey` 倒序分组，左侧 2.dp 竖线 + 圆点，右侧书名/时长/章节
- `logs` 里已有 `bookId`，点击传给 `onOpenBook`

### ⑪ AiReportScreen 历史列表
- `tasteTagsJson` 用 `JSONArray` 解析成 chips
- 正文折叠 8 行，点击展开
- 生成中直接用 `viewModel.streamText` 渲染（已经是流式文本）

### ⑫ PosterRenderer.render
- 规格 1080×1920，四周留白 96px
- 背景用 `colorsFor(template)` 的两段色做 LinearGradient
- 正文用 `StaticLayout`，40sp，行高 1.6
- 三套模板配色已给，直接取

### ⑬ 阅读页划线（最难，放最后做）
- 需要的 ViewModel 方法已经有了：
  ```kotlin
  viewModel.saveHighlight(quote, offset, color, note, chapterIndex, chapterTitle)
  viewModel.observeChapterHighlights(chapterIndex)   // Flow<List<HighlightNoteEntity>>
  ```
- 选区：推荐 `SelectionContainer` + `TextLayoutResult.getOffsetForPosition`，
  或自己用 `pointerInput` 做长按拖动
- 下划线渲染：`AnnotatedString` + `SpanStyle(textDecoration = TextDecoration.Underline, color = 标签色)`
- 4 色标签文案用 `HighlightNoteEntity.colorLabel(tag)`

---

## 四、可直接用的资源

**主题色**（`ui/theme/`）：
```kotlin
StarGradient   // 紫粉渐变 Brush
StarViolet     // 主紫
StarGold       // 星金
StarNight      // 深夜色
AccentRed      // 强调红（用于「待实现」标记）
```

**格式化**（`ui/stats/StatsFormat.kt`）：
```kotlin
StatsFormat.formatDuration(seconds)   // "1小时23分"
StatsFormat.formatWords(words)        // "1.2万字"
StatsFormat.formatClock(seconds)      // "01:23:45"
StatsFormat.percent(0.68f)            // "68%"
StatsFormat.heatLevel(seconds)        // 0~4
StatsFormat.displayDate("2026-12-09") // "12月9日"
StatsFormat.weekdayLabel("2026-12-09")// "周二"
```

**占位组件**：`StatsPlaceholder(title, requirement, dataHint)` —— 实现完可以留着，也可以删。

---

## 五、验收标准

1. `BUILD SUCCESSFUL`，无 `e:` 开头的错误
2. 每个占位卡片里不再出现「待实现」三个字（除了确实没做的）
3. 切到「阅历」Tab，能滚动看到完整页面，不崩
4. 点热力图格子能弹出当日明细
5. 点徽章能弹出进度详情
6. 切「本周/本月/全部」，图表数据跟着变
7. 生成 AI 报告时能看到文字流式出现

---

## 六、数据结构速查

```kotlin
// ui/stats/StatsViewModel.kt
StatsUiState(
    dailyGoalMinutes, todaySeconds, streakDays, totalReadSeconds, totalListenSeconds,
    totalWords, finishedCount,                    // 顶部卡
    heatmap: List<DayCell>,                       // 热力图
    hours: List<HourBucket>,                      // 24h 曲线
    rangeReadSeconds, rangeListenSeconds,         // 环形图
    avgWordsPerMinute, persona,                   // 速度 + 作息标签
    topBooks: List<TopBookRow>,                   // Top5
    badges: List<BadgeProgress>                   // 徽章
) {
    goalProgress: Float   // 0~1，今日/目标
    readRatio: Float      // 0~1，眼读占比
}

DayCell(dateKey, dateLabel, weekdayLabel, seconds, level, bookTitles)
HourBucket(hour, readSeconds, listenSeconds)
TopBookRow(bookId, title, readSeconds, listenSeconds, progress, etaHours, coverPath)
BadgeProgress(def, value, tier, nextTarget) { tierName }
```

---

有问题先看代码里的注释块，那里写得比这份文档还细。
