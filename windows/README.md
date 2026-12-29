# 星阅 Windows 安装版

Windows x64 版使用 Kotlin 和 Compose Desktop。颜色、图标、书封、选项卡和四芒星滑条沿用共享组件。电脑端有独立的侧栏、书架搜索、阅读双侧栏和键盘操作。

安装包内含 Java 运行时。用户可在开始菜单找到「星阅」，资源管理器可通过「打开方式」选择星阅。安装时保留各类型文件原来的默认程序。个人数据位于 `%LOCALAPPDATA%\StarReader\Data`，和程序文件分开。更多操作见[电脑阅读指南](USAGE.txt)。

支持 TXT、Markdown、EPUB、PDF、CBZ 和图片 ZIP。安装后可拖入文件，也可用 Ctrl + O 选择。按 F1 查看快捷键。书架和读书记录留在当前 Windows 用户的个人目录。首次联网前可选择「仅本地使用」，之后可在「我的与设置」修改。通过 Windows「设置 → 应用」卸载 StarReader 会保留书架。

[Windows 预览版下载](https://github.com/S1lencelll/Bookcase/releases/tag/windows-v2.5.10-preview.1) · [Code signing policy](CODE_SIGNING.md) · [隐私说明](PRIVACY.txt)

## 在本机生成 MSI

构建环境使用 Windows x64、64 位 PowerShell 7、JDK 21、Gradle 8.9、FFmpeg、Visual Studio Build Tools 的 C++ 桌面开发组件（含 x64 Windows SDK）和 Windows 自带的 .NET Framework 4.x 编译工具。将 `JAVA_HOME` 指向 JDK，确保命令行能找到 Gradle 和 FFmpeg。在仓库根目录运行以下命令。

```powershell
pwsh -NoProfile -File .\windows\Build.ps1 -Gradle gradle.bat
```

首次运行会下载并校验 WiX、Temurin 和 PDFBox。脚本用 C++ 和公开的 JNI 接口构建星阅启动器，编译原生播放器、整理应用资源，再执行桌面测试、裁剪运行时和生成安装包。版本号来自 `mobile-version.xcconfig`。对外只需提供 `releases/windows/星阅-版本号-Windows-x64.msi`，其余文件为本地构建产物。脚本只在本机构建，不会上传或发布。依赖的版本和校验值见 [Prepare.ps1](Prepare.ps1)，只读的[自动构建](../.github/workflows/windows.yml)不持有签名凭据。

## 签名与验证

本机预览版可以用下列命令显式启用开发签名。需要 Windows SDK 自带的 SignTool。

```powershell
pwsh -NoProfile -File .\windows\Build.ps1 -Gradle gradle.bat -LocalSigning
```

首次启用会在当前用户的个人证书库中生成不可导出的专用代码签名密钥。此后默认复用同名有效证书。没有此证书且未指定签名身份时生成未签名包。也可用 `-SigningThumbprint` 选择个人证书库里的有效代码签名证书，有需要时传递 `-TimestampUrl` 指定 HTTPS 时间戳服务。

打包时先签两个应用程序，再签 MSI。开发自签包未获系统公信，Windows 可能提示未知发布者。安装器不会修改受信任根证书或安全设置。下载后可用 `Get-FileHash -Algorithm SHA256 -LiteralPath "文件路径"` 核对发布页上的摘要。请勿为消除提示而导入根证书或关闭系统保护。

## 验证安装内容

```powershell
pwsh -NoProfile -STA -File .\windows\tests\NativeSlider.ps1
pwsh -NoProfile -File .\windows\tests\InstalledReader.ps1
```

桌面测试会查询 Windows 音频输出设备。有设备时，测试通过静音播放验证计时、暂停和恢复。无可用输出时，测试会验证播放请求立即返回设备提示，并检查播放器没有进入播放状态。

第一条检查系统播放器滑条在起点、中间和终点的定位。第二条读取安装包表，验证用户范围、快捷方式和文件关联，通过 Windows Installer 管理解包并逐个比对 SHA-256。它还会在隔离目录启动解出的程序，依次打开两份含中文和空格的样书，复查单实例转发、重复导入及退出保存。测试不会注册或卸载应用。

默认由 WiX 运行 ICE 检查。若构建环境无法运行 ICE，但 Windows Installer 可以管理解包，可向构建命令传入 `-OfflineValidation`，改用上述表结构与文件完整性检查。这个选项无法代替 Windows 实机安装、升级和卸载测试。

## 维护界面

桌面专用代码在 [src/main](src/main/kotlin/com/starreader/mobile)，系统朗读和媒体播放桥接在 [native](native)。Windows 源集只在 Gradle 参数 `-PstarreaderWindows=true` 生效时加入。桌面渲染测试生成的 PNG 位于 `build/windows/screens`。调节控件统一使用共享的 [StarSlider](../shared/src/commonMain/kotlin/com/starreader/app/ui/components/StarSlider.kt)，系统播放器模板在 [Slider.xaml](native/Slider.xaml)。
