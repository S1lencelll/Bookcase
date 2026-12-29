<p align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png" width="100" height="100" alt="星阅应用图标">
</p>

<h1 align="center">✨ 星阅（StarReader）</h1>

<p align="center">读一章书、看一话漫画，或听完回家路上的最后几页。星阅会记住你停在哪里。</p>

<p align="center">
  <a href="https://github.com/S1lencelll/Bookcase/releases/latest"><strong>下载 Android 版</strong></a> ·
  <a href="tools/mobile/README.md">iPhone 试用指南</a> ·
  <a href="https://github.com/S1lencelll/Bookcase/releases/download/v2.5.2/StarReader-Tour.mp4">观看介绍片</a> ·
  <a href="#本地构建">从源码构建</a> ·
  <a href="https://github.com/S1lencelll/Bookcase/issues">反馈问题</a>
</p>

<p align="center">
  <a href="https://github.com/S1lencelll/Bookcase/actions/workflows/mobile.yml"><img alt="Android 与 iOS 构建状态" src="https://github.com/S1lencelll/Bookcase/actions/workflows/mobile.yml/badge.svg?branch=main"></a>
  <a href="LICENSE"><img alt="MIT 许可证" src="https://img.shields.io/badge/license-MIT-575d92"></a>
</p>

星阅是一款开源阅读器。**读本地 TXT 和 EPUB 无需注册。** 书架按小说、漫画和动漫分开，支持分组与置顶。跳到第十章，没翻过的章节仍会保留未读标记。

<p align="center">
  <img src="docs/screens/shelf.png" height="373" alt="书架的分组、阅读进度和继续阅读卡片">
  <img src="docs/screens/reading-menu.png" height="373" alt="夜间阅读、章节跳转和听书入口">
  <img src="docs/screens/stats-night.png" height="373" alt="阅历中的本月统计和阅读日历">
</p>

<p align="center"><sub>书架 · 夜间阅读 · 阅读日历　｜　共用界面的桌面渲染，使用虚构示例数据</sub></p>

## 选择你的平台

| 平台 | 从哪里开始 | 更新方式 |
| --- | --- | --- |
| Android 8.0+ | [正式版 APK](https://github.com/S1lencelll/Bookcase/releases/latest) | 使用同签名安装包覆盖更新 |
| Windows x64 · 预览版 | [下载 MSI 安装包](https://github.com/S1lencelll/Bookcase/releases/tag/windows-v2.5.10-preview.1) · [使用说明](https://github.com/S1lencelll/Bookcase/blob/windows-preview/windows/USAGE.txt) | 本地自签，使用同版本或更高版本覆盖安装，保留个人书架 |
| iOS 16.0+ · 适配中 | [查看双端构建](https://github.com/S1lencelll/Bookcase/actions/workflows/mobile.yml) | 需要下载未签名 IPA 并自行签名，更新后需重新签名 |

Windows 版支持拖入 TXT、Markdown、EPUB、PDF、CBZ 和图片 ZIP，可用快捷键翻页、查找正文、听书并迁移阅读记录。首次联网前可选择仅在本地使用。预览包使用本地开发证书，Windows 可能提示未知发布者。请核对发布页的 SHA-256。

[Windows 源码与构建](https://github.com/S1lencelll/Bookcase/tree/windows-preview/windows) · [Code signing policy](https://github.com/S1lencelll/Bookcase/blob/windows-preview/windows/CODE_SIGNING.md) · [Windows 隐私说明](https://github.com/S1lencelll/Bookcase/blob/windows-preview/windows/PRIVACY.txt)

Android 和 iOS 使用 Kotlin 和 Compose Multiplatform，共用书架、发现、书圈、阅历、我的和主题工坊等界面组件。两端沿用同一版本号，**不会因此自动同步个人数据**。文件授权、听书引擎、视频播放和后台任务由各平台实现，下表以 Android 为例。iOS 的适配范围见[双端开发指南](tools/mobile/README.md)。

## 从书架开始

| 我想做什么 | 在哪里操作 |
| --- | --- |
| 读一本书 | 在「书架」点 **＋** 导入文件、授权扫描文件夹或粘贴网页链接。也可以从其他应用把支持的文件分享给星阅。 |
| 调整阅读体验 | 在阅读页切换仿真翻页、覆盖、滚动或无动画模式，调整字体、行距与配色，也能用音量键翻页。 |
| 看漫画、追番 | 从「发现」选择分类。漫画支持条漫和横屏双页，放映室支持选集、倍速、画中画和断点续播。画质选项取决于片源。 |
| 把喜欢的句子留下来 | 长按正文选取文字，在「阅历」回看金句与批注，导出 Markdown，或生成阅读名片。 |
| 路上听书 | 使用手机的系统语音，或按需下载 Sherpa-ONNX 运行库和离线语音模型。 |
| 和书友聊聊 | 接入兼容的书圈服务后，可以发起共读讨论、分享摘录、参与投票和私聊。 |

## 下载安装

**Android**　前往 [GitHub Releases](https://github.com/S1lencelll/Bookcase/releases/latest)，在附件中下载 `StarReader-v*.apk`。使用 **Android 8.0（API 26）或更高版本**，离线 Sherpa 运行库面向 arm64-v8a 设备。

自己编译的调试包与发布版使用不同签名。切换安装来源前，请先备份书架、进度和笔记。

**iOS**　若 [Releases](https://github.com/S1lencelll/Bookcase/releases) 中有 `StarReader-v*-unsigned.ipa`，可直接下载该文件用于个人签名。若只有 APK，登录 GitHub 后在 [双端构建](https://github.com/S1lencelll/Bookcase/actions/workflows/mobile.yml) 中打开主分支上一次成功的构建，下载 `ios-` 开头的附件。解压后的 `StarReader-unsigned.ipa` 需要自行签名安装，`simulator-app-` 附件中的 `StarReader-Simulator.zip` 仅供 Mac 模拟器使用。`iphone-screens-` 附件展示同一次构建在模拟器上的实际界面，使用离线示例数据。新版本仍需重新签名安装。

## 本地构建

准备 JDK 21 和 Android SDK 35。在 Android Studio 中打开项目，或设置 `ANDROID_HOME` 后使用仓库内的 Gradle 8.9 Wrapper。

```bash
git clone https://github.com/S1lencelll/Bookcase.git
cd Bookcase
./gradlew testDebugUnitTest assembleDebug
```

Windows PowerShell 下最后一步使用 `.\gradlew.bat testDebugUnitTest assembleDebug`。调试包位于 `app/build/outputs/apk/debug/`，无需正式签名文件或线上服务配置。

### 可选服务与数据边界

- **书圈与云端备份**　公开仓库提供 Android 和 iOS 客户端。自行部署兼容的 PocketBase 服务后，复制 [配置模板](starreader.local.properties.example) 为根目录的 `starreader.local.properties`，将 `circleBaseUrl` 设为自己的 HTTPS 服务根地址并重新构建。线上数据库、账号、服务端脚本及运维配置不随源码分发。
- **听书**　未配置在线语音客户端标识时默认使用系统语音。也可以在应用内配置自己的 HTTP 语音服务。在线合成会把朗读文本发送到所选服务。
- **AI 伴读**　在「我的」中配置兼容接口和个人密钥。使用摘要、问答等功能时，相关文本会发送到你选择的服务。请勿提交包含密钥或个人阅读内容的截图和日志。
- **内容来源**　书源、图源和视频规则的可用性取决于对应站点。请只接入有权使用的内容与服务。仓库不分发书籍、漫画或视频文件。

构建参数可以从 APK 中读取，**请勿把私钥、管理员令牌或个人 API 密钥写进客户端**。如需为自己的版本签名，请参考 [签名模板](keystore.properties.example)，自行生成并妥善保存密钥。[Windows 双端发版工具](tools/mobile/README.md#在-windows-上一起发版)默认指向星阅仓库，并校验星阅正式签名。Fork 后请先改为自己的仓库和证书指纹，再使用发版工具。

## 代码导航

| 模块 | 主要内容 |
| --- | --- |
| [双端界面与业务逻辑](shared/src/commonMain/kotlin/com/starreader/app) | 共享主题、阅读控件、书架、书圈、阅历、发现与书源解析 |
| [跨平台客户端](shared/src/portableMain/kotlin/com/starreader/mobile) · [iOS 宿主](iosApp/StarReader) | 阅读状态与存储、系统文件、音视频和网络适配 |
| [阅读器](app/src/main/java/com/starreader/app/ui/reader) · [书架](app/src/main/java/com/starreader/app/ui/bookshelf) | 分页与翻页、阅读设置、分组管理 |
| [数据层](app/src/main/java/com/starreader/app/data) · [网络层](app/src/main/java/com/starreader/app/net) | Room、DataStore、文档解析、内容源与网络请求 |
| [听书](app/src/main/java/com/starreader/app/tts) · [放映室](app/src/main/java/com/starreader/app/ui/anime) | 语音合成、媒体服务、Media3 播放与观看历史 |
| [书圈](app/src/main/java/com/starreader/app/ui/circle) · [阅历](app/src/main/java/com/starreader/app/ui/stats) | 共读互动、书友名片、阅读统计与徽章 |
| [单元测试](app/src/test/java/com/starreader/app) | 章节修复、书源解析、进度恢复、书圈等回归用例 |

## 参与开发

欢迎提交 Issue 或 Pull Request。反馈问题时，请附应用版本、系统及版本号、复现步骤和预期结果。涉及账户、网络或导入问题时，请用虚构样本替换个人信息。

## 许可与致谢

星阅自有代码采用 [MIT License](LICENSE)。以下第三方组件保留各自的许可声明。

- [PTQFlipper](third_party/PTQFlipper/LICENSE) 提供仿真翻页组件，采用 MIT 许可证。
- [KazumiRules](https://github.com/Predidit/KazumiRules) 提供动画规则，详见[随附许可](app/src/main/assets/kazumi/LICENSE.txt)。
- [Sherpa-ONNX](https://github.com/k2-fsa/sherpa-onnx) 提供离线语音能力，详见[随附许可](app/src/main/assets/licenses/sherpa-onnx.txt)。
