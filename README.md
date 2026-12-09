# ✨ 星阅 · S1lence 的书屋（StarReader）

一款纯原生 Android 小说阅读器（Kotlin + Jetpack Compose + Material 3），集 **本地 TXT / EPUB 阅读、真 3D 卷曲仿真翻页、Edge-TTS 云端/离线听书、AI 伴读、精装书封与多线路自动更新** 于一体。

> 📥 **直接下载体验**：前往 [Releases 页面](https://github.com/S1lencelll/Bookcase/releases/latest) 下载最新签名正式版 `StarReader-v*.apk`（约 3.3 MB）。

---

## ✨ 核心特性

- **多格式导入与秒开解析**
  - 支持 **TXT / EPUB / 网页小说链接** 导入，也支持直接从 **QQ / 微信 / 文件管理**「用其他应用打开」或分享导入。
  - 自动探测编码（UTF-8 / BOM / GB18030 / UTF-16），按字节偏移流式分章，几十 MB 大文件照样秒开。
  - 支持本地目录扫描（多选导入）与自定义分章正则表达式、书籍分组、批量全选管理。
- **沉浸式全屏阅读与真 3D 仿真翻页**
  - **仿真翻页**：集成 MIT 开源 3D 卷曲网格引擎（`PTQFlipper`），整屏页眉/正文/页脚同步卷曲，带真实弧面透字纸背与柔和投影。
  - **覆盖翻页 / 滚动阅读 / 无动画瞬切** 多种模式自由切换，支持音量键翻页与三区点按。
  - **7 套内置字体风格** + 自定义导入 `.ttf / .otf` 字体，支持护眼/羊皮纸/深色星空等多主题、字号与行距精细调节。
- **精装典藏书架**
  - 8 套布面烫金与宣纸/青瓷书封配色 + 4 种艺术底纹 + 立体书脊折痕与衬线排版。
  - 支持长按书籍 **从相册自定义更换封面** 或一键恢复默认精装封面；EPUB 自动提取原书封面与插画浏览。
- **云端 Edge-TTS & 离线听书**
  - 直连微软 Edge-TTS（多音色、语速与音调实时调节，改设置即刻生效），网络不可用时自动平滑降级系统离线 TTS。
  - 前台媒体服务 + `MediaSession` 锁屏/通知栏播放控制、朗读进度高亮跟随与自动翻章。
- **AI 伴读与阅历统计**
  - 支持章节摘要、角色卡整理、AI 问答伴读（兼容 OpenAI 接口格式）。
  - 今日阅读时长、连续打卡天数、近 7 天柱状图与全书签汇总。
- **内置极速自动更新**
  - 内置 GitHub Releases 更新源，下载时并发测速优选最快线路（GitHub 直连 + 多加速镜像自动竞速）+ 低速自动切线。
  - 支持系统通知栏下载进度条、SHA-256 校验与安装包签名一致性校验。

---

## 🛠️ 本地编译

环境要求：
- **JDK 17 / 21**
- **Android SDK 35**（`compileSdk = 35`，`minSdk = 26`）
- **Gradle 8.9+**

```bash
# 编译调试包
./gradlew assembleDebug

# 编译正式包（如需正式签名，复制 keystore.properties.example 为 keystore.properties 并填入签名配置）
./gradlew assembleRelease
```

编译产物位于 `app/build/outputs/apk/`（自动命名为 `StarReader-v<version>.apk`）。

---

## 📦 一键发版工具（Windows）

项目自带图形化发版工具 `tools/启动发版工具.bat`（底层脚本 `tools/release.ps1`）：
1. 自动递增 `versionCode` 与 `versionName`；
2. 自动编译签名 Release APK 并本地留档至 `releases/`；
3. 通过 GitHub REST API 一键创建/更新 Release 并上传 APK 与 `version.json`。

---

## 📂 项目结构

```text
├── app/src/main/java/
│   ├── com/starreader/app/
│   │   ├── data/          # Room 数据库、TXT/EPUB/网页解析、DataStore 偏好、更新管理器
│   │   ├── net/           # AI 客户端、WebView 抓取
│   │   ├── tts/           # Edge-TTS WebSocket 引擎、缓存与前台听书服务
│   │   └── ui/            # 书架、阅历、我的、阅读页、翻页与各类面板
│   └── ptq/mpga/ptqbookpageview/widget/   # 3D 卷曲仿真翻页引擎（PTQFlipper, MIT）
├── tools/                 # Windows 图形化一键发版工具
└── third_party/           # 第三方开源许可声明
```

---

## 🙏 致谢与开源协议

- 仿真翻页核心网格引擎基于 [PTQFlipper](third_party/PTQFlipper/LICENSE)（MIT License）。
- 本项目采用 [MIT License](LICENSE) 开源。
