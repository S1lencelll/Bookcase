# 星阅双端开发

Android 和 iOS 使用仓库根目录的 `mobile-version.xcconfig`。Android 的 `versionName` 与 iOS 的 `CFBundleShortVersionString` 取自 `MARKETING_VERSION`。两个平台的内部构建号都取自 `CURRENT_PROJECT_VERSION`。发版工具修改这一份文件，同一个提交的构建任务会比对两个安装包的实际版本。

## 只想在 iPhone 上试用

在 GitHub 的 **Actions → 星阅 · iPhone 轻量自签包 → Run workflow** 选择分支，默认使用 Apple 芯片。任务只需要一台 Mac，直接生成 iPhone arm64 包。完成后在 **Artifacts** 下载 `iphone-quick-提交号`，解压可得 `StarReader-quick-unsigned.ipa` 和 `.sha256` 校验文件，构建附件保留 7 天。Windows 可用 `Get-FileHash .\StarReader-quick-unsigned.ipa -Algorithm SHA256` 对照摘要。

这个包保留 Swift Release 和非调试配置，仅关闭真机 Kotlin/Native 的全程序优化，运行速度和体积可能与优化版有差别。脚本会检查架构、设备平台、应用标识、版本和压缩包完整性，不装入模拟器示例书库。它不会运行整套回归测试、生成双端发版凭据或上传到 Release。自签时在自己的设备上操作，更新前先备份，保留原来的签名团队与应用标识符。

### 备用云端与本机打包

- **Codemagic**：在个人账号中添加该仓库，选择包含根目录 `codemagic.yaml` 的分支，在 **Start new build** 里手动选择 `iphone-quick`。从构建附件下载同名 IPA 和摘要。没有配置自动触发、自动发布或签名凭据。启动前确认个人免费额度。
- **本机 Mac**：装好 Xcode 和 JDK 21，在仓库根目录运行 `bash tools/mobile/verify-ios.sh device-quick`。输出在 `build/iphone-quick`，和完整双端打包目录分开。

## 从 Windows 查看 iPhone 版本

1. 在 GitHub 的 **Actions → 星阅 · Android 与 iOS** 打开对应提交，确认 Android、iOS 和双端校验均已通过。也可以在主分支点击 **Run workflow**。只跑构建时保留默认选项。
2. 下载 `iphone-screens-提交号` 查看模拟器里的书架、发现、书圈、阅历、我的和主题工坊。截图使用模拟书库，未连接真实书圈。`ios-提交号` 包含真机版本清单和 `StarReader-unsigned.ipa`。`simulator-app-提交号` 单独存放模拟器应用和版本清单。
3. iPhone 需要自签真机 IPA。自己保管签名资料，更新时保持签名团队和应用标识符一致。卸载前先备份书架。GitHub 上的安装包无法静默覆盖 iPhone 上的应用。
4. 构建附件保留 7 天。CI 默认不发布到 Releases，不使用个人证书、账号、书圈地址或签名口令。

模拟器测试和真机打包并行运行。模拟器默认使用 Apple 芯片，真机包在单独的 Intel Mac 上交叉编译，目标仍为 arm64。真机任务单独设置 9 GiB Java 堆上限和一个 Gradle 工作线程，不改变 Android、本机和模拟器任务的配置。三项构建都成功后才校验版本与文件摘要。个别任务失败时，可在 Actions 选择 **Re-run failed jobs**，复用同次构建已成功任务的附件。附件过期或更换源码后需要完整重跑。

发版台分别统计排队、Mac 运行和当前步骤的耗时。鼠标停在 iOS 阶段可查看两台 Mac 的时间。编译测试代码、运行共享测试、启动完整模拟器和界面测试分步显示。测试程序只在运行测试时链接一次。GitHub 托管的模拟器首次启动超过 7 分钟或出现系统迁移失败时，单独重启该模拟器，再等最多 5 分钟。开发者本机不自动重启模拟器。遇到 GitHub 资源紧张、任务没分配到机器即取消时，在 Actions 打开「星阅 · Android 与 iOS」，选择 Run workflow 和 main 分支，切换到另一种 Mac 构建环境。只验证安装包时保持附加到 Release 的选项关闭。脚本按运行环境选择模拟器架构，真机包始终校验 arm64。

## 在 Windows 上一起发版

双击 [启动发版工具.bat](../启动发版工具.bat)。单独发 Android 或本地打包沿用原来的流程。选择「双端构建」只读取主分支状态，可跳到对应的 Actions 任务，或将已验证的 IPA 下载到本机的 `releases/ios/提交号`。构建期间页面会自动刷新。这里显示的是主分支构建，正式发布记录在「版本历史」中，Android 和 iOS 分别统计。IPA 下载码只用于取文件。

在「双端构建」点「查看 iPhone 截图」，可在 Windows 浏览器查看该提交的六个模拟器页面。截图使用离线示例数据，保存在本机 `releases/ios/<提交号>/screens/index.html`，不需要安装 IPA。截图就绪和双端校验是分开的，真机包通过校验后才能下载。

首次使用双端模式，请准备 Git、Python 3.10+（无额外 Python 依赖）、JDK 21、Android SDK 及本机的正式签名配置。在「发版设置」填写仓库和 GitHub 令牌。查询公开仓库可以不填令牌。下载构建附件需要 Actions 读取权限，正式发布还需要 Contents 读写权限和本机 Git 对 main 的推送权限。发版台的配置保存在本地，请勿分享配置文件。无需上传安卓密钥、Apple ID 或个人证书。

1. 核对准备公开的客户端代码，先自行同步到 main，清空暂存区。发布工具只会提交 `mobile-version.xcconfig`。如果本机有未提交的客户端改动或尚未推送的提交，预检会停止。
2. 在「准备发布」选正式包、发布到 GitHub，勾选「同时发布 iOS」。填递增的版本号和本版说明，点击「发版预检」。双端预检会读取 GitHub，不写版本文件，也不创建 Release。
3. 确认发布后，本地构建并验签 APK，再提交版本号，等待同一次 Actions 的 Android、iOS、双端核验全部成功。工具核对 IPA 的提交、版本、构建号、应用标识、设备平台和摘要。APK 来自本地正式签名构建，Actions 的调试包仅用于测试。
4. 工具将 APK、未签名 IPA 和 `version.json` 上传至同一份 GitHub 草稿，核对三个附件后公开。公开成功才清理对应日志。选择「版本历史 → iOS」查看公开 IPA 的大小、下载量、版本对比和下载码。
5. 网络中断或等待超时时，保留 `releases` 下的归档和隐藏的 `.paired-v*.json`。确认同一提交的 Actions 已通过，勾选「同时发布 iOS」和「重用已归档包」续传，续传会保留原来的发布说明与强制更新选项。工具记住双端选择，重新打开时会匹配未完成的归档，另外填写的说明留给下一次发布。若已更换源码，需要重新构建。中止本地进程不会撤销远端提交或草稿。

也可使用命令行。以下仅做只读预检，移除 `-CheckOnly` 将正式发布。

```powershell
.\tools\release.ps1 -Version 2.6.0 -Dual -NotesFile .\tools\release-notes.txt -CheckOnly
```

<details>
<summary>仅给已有的安卓 Release 补上同一提交的 IPA</summary>

仓库变量 `PUBLISH_IOS` 设为 `true`，在主分支手动运行并选中 `attach_ipa`。任务要求同一提交的版本标签、非草稿 Release、对应版本的安卓 APK 及匹配的双端校验记录。条件满足时仅新增未签名 IPA。默认不会写入 Release 或覆盖旧附件。

</details>

## 在本地验证

Windows 下把 `./gradlew` 换成 `.\gradlew.bat`。Android 需要 JDK 21 和 Android SDK 35，纯共享测试使用 JDK 21。

```bash
python3 tools/mobile/check.py
python3 tools/mobile/test_release_mobile.py
./gradlew -p shared compileCommonMainKotlinMetadata desktopTest
./gradlew :app:testDebugUnitTest :app:assembleDebug
python3 tools/mobile/check.py --android app/build/outputs/apk/debug
```

用 `STAR_READER_HIRES=1` 运行 `desktopTest` 后，将 `tools/mobile/preview.html` 复制到 `shared/build/reports/retina/index.html` 打开，可浏览桌面离屏渲染。默认倍率的图片在 `shared/build/reports/screens`。这里不含手机系统状态栏，字体渲染也取决于宿主。用 iPhone 模拟器的截图做最终核对。

在装有 Xcode 和 iOS 模拟器的 Apple Silicon 或 Intel Mac 上，从仓库根目录运行 `bash tools/mobile/verify-ios.sh`。也可打开 `iosApp/StarReader.xcodeproj`，选择 StarReader 方案。脚本会生成测试用书库、执行模拟器测试并编译真机包，产物位于 `build/mobile`。测试包使用临时资料目录，正式设备构建会检查测试书库未被打包。

## 维护约定

- `shared/src/commonMain` 同时编入 Android 和 Compose Multiplatform。涉及两端的布局、筛选、排序或格式化，先改这里。书架、分组、名片、发现页控件、书圈卡片、阅历与工坊在这里共用。
- `shared/src/portableMain` 将移动端状态、文件系统和网络结果接到共享组件。`shared/src/iosMain` 与 `iosApp/StarReader` 负责 UIKit、文件选择器、钥匙串、系统语音、媒体播放等平台接入。
- Android 使用 Room、DataStore、Media3 等原有实现。iOS 使用应用沙盒、AVFoundation 与系统语音，后台限制、语音引擎、书源兼容范围及部分扩展功能仍有平台差异。共用版本号不代表数据会自动跨设备同步。
- 新增平台素材时核对原始文件、许可范围和 Xcode 资源列表。更新随包自有音效后可执行 `python3 tools/mobile/convert-audio.py`，使用 ffmpeg 为 Apple 设备重新编码。
- 调整书架时运行 `python3 tools/test_chapter_visits.py` 和 `python3 tools/test_shelf_migration.py`。检查跳章、重开、未读筛选、旧书架和分组迁移。修改 UI 后同时比较浅色、深色、大字、小屏与平板布局。
