# 星阅双端开发

Android 和 iOS 使用仓库根目录的 `mobile-version.xcconfig`。Android 的 `versionName` 与 iOS 的 `CFBundleShortVersionString` 取自 `MARKETING_VERSION`。两个平台的内部构建号都取自 `CURRENT_PROJECT_VERSION`。发版工具修改这一份文件，同一个提交的构建任务会比对两个安装包的实际版本。

## 从 Windows 查看 iPhone 版本

1. 在 GitHub 的 **Actions → 星阅 · Android 与 iOS** 打开对应提交，确认 Android、iOS 和双端校验均已通过。也可以在主分支点击 **Run workflow**。只跑构建时保留默认选项。
2. 下载 `iphone-screens-提交号` 查看模拟器里的书架、发现、书圈、阅历、我的和主题工坊。截图使用模拟书库，未连接真实书圈。`ios-提交号` 包含模拟器应用、版本清单和 `StarReader-unsigned.ipa`。
3. iPhone 需要自签真机 IPA。自己保管签名资料，更新时保持签名团队和应用标识符一致。卸载前先备份书架。GitHub 上的安装包无法静默覆盖 iPhone 上的应用。
4. 构建附件保留 7 天。CI 默认不发布到 Releases，不使用个人证书、账号、书圈地址或签名口令。

维护者可选用附件发布。仓库变量 `PUBLISH_IOS` 设为 `true`，在主分支手动运行并选中 `attach_ipa`。任务要求同一提交的版本标签、非草稿 Release、对应版本的安卓 APK 及匹配的双端校验记录。条件满足时仅新增未签名 IPA。默认不会写入 Release 或覆盖旧附件。

## 在本地验证

Windows 下把 `./gradlew` 换成 `.\gradlew.bat`。Android 需要 JDK 21 和 Android SDK 35，纯共享测试使用 JDK 21。

```bash
python3 tools/mobile/check.py
./gradlew -p shared compileCommonMainKotlinMetadata desktopTest
./gradlew :app:testDebugUnitTest :app:assembleDebug
python3 tools/mobile/check.py --android app/build/outputs/apk/debug
```

用 `STAR_READER_HIRES=1` 运行 `desktopTest` 后，将 `tools/mobile/preview.html` 复制到 `shared/build/reports/retina/index.html` 打开，可浏览桌面离屏渲染。默认倍率的图片在 `shared/build/reports/screens`。这里不含手机系统状态栏，字体渲染也取决于宿主。用 iPhone 模拟器的截图做最终核对。

在装有 Xcode 和 iOS 模拟器的 Apple Silicon Mac 上，从仓库根目录运行 `bash tools/mobile/verify-ios.sh`。也可打开 `iosApp/StarReader.xcodeproj`，选择 StarReader 方案。脚本会生成测试用书库、执行模拟器测试并编译真机包，产物位于 `build/mobile`。测试包使用临时资料目录，正式设备构建会检查测试书库未被打包。

## 维护约定

- `shared/src/commonMain` 同时编入 Android 和 Compose Multiplatform。涉及两端的布局、筛选、排序或格式化，先改这里。书架、分组、名片、发现页控件、书圈卡片、阅历与工坊在这里共用。
- `shared/src/portableMain` 将移动端状态、文件系统和网络结果接到共享组件。`shared/src/iosMain` 与 `iosApp/StarReader` 负责 UIKit、文件选择器、钥匙串、系统语音、媒体播放等平台接入。
- Android 使用 Room、DataStore、Media3 等原有实现。iOS 使用应用沙盒、AVFoundation 与系统语音，后台限制、语音引擎、书源兼容范围及部分扩展功能仍有平台差异。共用版本号不代表数据会自动跨设备同步。
- 新增平台素材时核对原始文件、许可范围和 Xcode 资源列表。更新随包自有音效后可执行 `python3 tools/mobile/convert-audio.py`，使用 ffmpeg 为 Apple 设备重新编码。
- 调整书架时运行 `python3 tools/test_chapter_visits.py` 和 `python3 tools/test_shelf_migration.py`。检查跳章、重开、未读筛选、旧书架和分组迁移。修改 UI 后同时比较浅色、深色、大字、小屏与平板布局。
