<p align="center">
  <img src="app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png" width="100" height="100" alt="星阅应用图标">
</p>

<h1 align="center">✨ 星阅（StarReader）</h1>

<p align="center">一本读到一半的小说，一话还没看完的漫画，一集暂停的番剧。打开书架，从上次停下的地方继续。</p>

<p align="center">
  <a href="https://github.com/S1lencelll/Bookcase/releases/latest"><strong>下载 Android 安装包</strong></a> ·
  <a href="https://github.com/S1lencelll/Bookcase/actions/workflows/mobile.yml">双端构建与 iPhone 预览</a> ·
  <a href="#本地构建">从源码构建</a> ·
  <a href="https://github.com/S1lencelll/Bookcase/issues">反馈问题</a> ·
  <a href="LICENSE">MIT 许可证</a>
</p>

---

星阅是一款支持 Android 和 iOS 的开源阅读器，使用 Kotlin 和 Compose Multiplatform。可以只用它读手机上的 TXT、EPUB，也可以接入自己的 OPDS 书库、订阅内容源，或用耳机接着听上一章。**读本地书无需注册账号。**

Android 和 iOS 共用书架、发现页组件、书圈、阅历、我的和主题工坊的界面代码。iOS 仍在适配中，文件授权、系统语音、视频播放、后台任务等由各自系统提供。支持范围和构建方法见 [双端开发指南](tools/mobile/README.md)。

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

**iOS**　在 [双端构建](https://github.com/S1lencelll/Bookcase/actions/workflows/mobile.yml) 中打开一次成功的构建，下载 `ios-` 开头的附件。解压后的 `StarReader-unsigned.ipa` 需要自行签名安装，`StarReader-Simulator.zip` 仅供 Mac 模拟器使用。`iphone-screens-` 附件展示同一次构建在模拟器上的实际界面，使用离线示例数据。新版本仍需重新签名安装。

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

构建参数可以从 APK 中读取，**请勿把私钥、管理员令牌或个人 API 密钥写进客户端**。如需为自己的版本签名，请参考 [签名模板](keystore.properties.example)，自行生成并妥善保存密钥。Windows 发版工具默认指向星阅仓库，并校验星阅正式签名。Fork 后请先改为自己的仓库和证书指纹，再使用发版工具。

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
