<#
  星阅 · 一键发版工具（图形界面）
  用法：双击 tools\启动发版工具.bat，或右键本文件「使用 PowerShell 运行」
  填一次 GitHub Token 后，以后每次发版只需填更新日志 → 点「一键打包并发布到 GitHub」。
#>

Add-Type -AssemblyName PresentationFramework, PresentationCore, WindowsBase

$ErrorActionPreference = 'Stop'

$ScriptDir     = Split-Path -Parent $MyInvocation.MyCommand.Path
$ProjectRoot   = Split-Path -Parent $ScriptDir
$ReleaseScript = Join-Path $ScriptDir 'release.ps1'
$ConfigFile    = Join-Path $ScriptDir 'release-config.json'
$GradleFile    = Join-Path $ProjectRoot 'app\build.gradle.kts'

if (-not (Test-Path $ReleaseScript)) {
    [System.Windows.MessageBox]::Show("找不到 release.ps1，工具应放在项目的 tools 目录下。", "错误") | Out-Null
    exit 1
}

# ---------------- 读取上次保存的配置 ----------------
$config = @{
    repo        = 'S1lencelll/Bookcase'
    githubToken = ''
    buildType   = 'release'
    localOnly   = $false
}
if (Test-Path $ConfigFile) {
    try {
        $loaded = Get-Content $ConfigFile -Raw -Encoding UTF8 | ConvertFrom-Json
        if ($loaded.PSObject.Properties.Name -contains 'repo' -and -not [string]::IsNullOrWhiteSpace($loaded.repo)) {
            $config.repo = [string]$loaded.repo
        }
        if ($loaded.PSObject.Properties.Name -contains 'githubToken' -and $loaded.githubToken) {
            $config.githubToken = [string]$loaded.githubToken
        }
        if ($loaded.PSObject.Properties.Name -contains 'buildType' -and $loaded.buildType) {
            $config.buildType = [string]$loaded.buildType
        }
        if ($loaded.PSObject.Properties.Name -contains 'localOnly') {
            $config.localOnly = [bool]$loaded.localOnly
        }
    } catch { }
}

# ---------------- 界面 ----------------
[xml]$xaml = @'
<Window xmlns="http://schemas.microsoft.com/winfx/2006/xaml/presentation"
        xmlns:x="http://schemas.microsoft.com/winfx/2006/xaml"
        Title="星阅 · 一键发版工具" Height="740" Width="740" MinHeight="640" MinWidth="660"
        WindowStartupLocation="CenterScreen" Background="#F6F5FC"
        FontFamily="Microsoft YaHei UI" FontSize="13">
  <Window.Resources>
    <Style TargetType="TextBox">
      <Setter Property="Margin" Value="0,4,0,10"/>
      <Setter Property="Padding" Value="8,6"/>
      <Setter Property="BorderBrush" Value="#DCD8EE"/>
      <Setter Property="Background" Value="White"/>
    </Style>
    <Style TargetType="ComboBox">
      <Setter Property="Margin" Value="0,4,0,10"/>
      <Setter Property="Padding" Value="8,6"/>
    </Style>
    <Style TargetType="TextBlock">
      <Setter Property="Margin" Value="0,2,0,2"/>
      <Setter Property="Foreground" Value="#2D2A3E"/>
    </Style>
    <Style TargetType="Button">
      <Setter Property="Margin" Value="0,0,8,0"/>
      <Setter Property="Padding" Value="13,7"/>
      <Setter Property="Background" Value="White"/>
      <Setter Property="Foreground" Value="#2D2A3E"/>
      <Setter Property="BorderBrush" Value="#D6D1EB"/>
      <Setter Property="Cursor" Value="Hand"/>
    </Style>
  </Window.Resources>

  <Grid Margin="20">
    <Grid.RowDefinitions>
      <RowDefinition Height="Auto"/>
      <RowDefinition Height="Auto"/>
      <RowDefinition Height="*"/>
      <RowDefinition Height="Auto"/>
      <RowDefinition Height="220"/>
    </Grid.RowDefinitions>

    <!-- 顶栏 -->
    <DockPanel Grid.Row="0" Margin="0,0,0,14">
      <StackPanel Orientation="Horizontal" DockPanel.Dock="Left" VerticalAlignment="Center">
        <TextBlock Text="✦ 星阅 · 一键发版工具" FontSize="20" FontWeight="Bold" Foreground="#251F47"/>
        <Border Background="#EAE6FA" CornerRadius="10" Padding="10,3" Margin="12,2,0,0" VerticalAlignment="Center">
          <TextBlock x:Name="txtCurrent" Text="" FontSize="12" Foreground="#5B4BC4" Margin="0"/>
        </Border>
      </StackPanel>
      <Button x:Name="btnOpenGithub" Content="打开 GitHub Releases ↗" DockPanel.Dock="Right"
              Margin="0" Padding="10,5" FontSize="12" Foreground="#5B4BC4"/>
    </DockPanel>

    <!-- 配置卡片 -->
    <Border Grid.Row="1" Background="White" BorderBrush="#E6E2F5" BorderThickness="1" CornerRadius="8" Padding="14,12,14,4" Margin="0,0,0,12">
      <Grid>
        <Grid.ColumnDefinitions>
          <ColumnDefinition Width="*"/>
          <ColumnDefinition Width="18"/>
          <ColumnDefinition Width="*"/>
        </Grid.ColumnDefinitions>

        <StackPanel Grid.Column="0">
          <TextBlock Text="新版本号（如 1.1.3，自动递增）" FontWeight="SemiBold"/>
          <TextBox x:Name="txtVersion"/>

          <TextBlock Text="构建类型" FontWeight="SemiBold"/>
          <ComboBox x:Name="cmbBuildType">
            <ComboBoxItem Content="release（正式签名包 · 推荐）"/>
            <ComboBoxItem Content="debug（调试包）"/>
          </ComboBox>
        </StackPanel>

        <StackPanel Grid.Column="2">
          <TextBlock Text="GitHub 仓库（owner/repo）" FontWeight="SemiBold"/>
          <TextBox x:Name="txtRepo"/>

          <DockPanel LastChildFill="False">
            <TextBlock Text="GitHub Token（仅存本机，填一次即可）" FontWeight="SemiBold" DockPanel.Dock="Left"/>
            <Button x:Name="btnGetToken" Content="获取 Token ↗" DockPanel.Dock="Right"
                    Margin="0,0,0,2" Padding="7,1" FontSize="11" Foreground="#5B4BC4"
                    BorderBrush="#DCD6F7" Background="#F6F4FF"/>
          </DockPanel>
          <PasswordBox x:Name="txtToken" Margin="0,4,0,10" Padding="8,6" BorderBrush="#DCD8EE"/>
        </StackPanel>
      </Grid>
    </Border>

    <!-- 更新日志 -->
    <Grid Grid.Row="2" Margin="0,0,0,10">
      <Grid.RowDefinitions>
        <RowDefinition Height="Auto"/>
        <RowDefinition Height="*"/>
      </Grid.RowDefinitions>
      <TextBlock Grid.Row="0" Text="更新日志（会显示在 GitHub Release 页面与用户 App 更新弹窗里）" FontWeight="SemiBold"/>
      <TextBox Grid.Row="1" x:Name="txtNotes" AcceptsReturn="True" TextWrapping="Wrap"
               VerticalScrollBarVisibility="Auto" Margin="0,4,0,0"/>
    </Grid>

    <!-- 选项 + 操作按钮 -->
    <StackPanel Grid.Row="3" Margin="0,0,0,10">
      <StackPanel Orientation="Horizontal" Margin="0,0,0,8">
        <CheckBox x:Name="chkLocalOnly" Content="仅本地打包（不上传 GitHub）" VerticalAlignment="Center" Margin="0,0,18,0"/>
        <CheckBox x:Name="chkForce" Content="强制更新（用户不能跳过）" VerticalAlignment="Center"/>
      </StackPanel>

      <TextBlock x:Name="tips" Foreground="#6A5ACD" FontSize="12" TextWrapping="Wrap" Margin="0,0,0,8"/>

      <StackPanel Orientation="Horizontal">
        <Button x:Name="btnRelease" Content="一键打包并发布到 GitHub" FontWeight="Bold"
                Background="#7C6CF2" Foreground="White" BorderBrush="#7C6CF2" Padding="18,8"/>
        <Button x:Name="btnBump" Content="仅改版本号"/>
        <Button x:Name="btnOpenReleases" Content="打开发布目录"/>
        <Button x:Name="btnSaveConfig" Content="保存配置"/>
      </StackPanel>
    </StackPanel>

    <!-- 实时日志 -->
    <TextBox Grid.Row="4" x:Name="txtLog" IsReadOnly="True" AcceptsReturn="True" TextWrapping="Wrap"
             FontFamily="Consolas" FontSize="11.5" VerticalScrollBarVisibility="Auto"
             Background="#181824" Foreground="#E4E4F0" BorderThickness="0" Padding="10"/>
  </Grid>
</Window>
'@

$reader = New-Object System.Xml.XmlNodeReader $xaml
$window = [Windows.Markup.XamlReader]::Load($reader)

$txtCurrent      = $window.FindName('txtCurrent')
$txtVersion      = $window.FindName('txtVersion')
$cmbBuildType    = $window.FindName('cmbBuildType')
$txtRepo         = $window.FindName('txtRepo')
$txtToken        = $window.FindName('txtToken')
$txtNotes        = $window.FindName('txtNotes')
$txtLog          = $window.FindName('txtLog')
$btnRelease      = $window.FindName('btnRelease')
$btnBump         = $window.FindName('btnBump')
$btnOpenReleases = $window.FindName('btnOpenReleases')
$btnOpenGithub   = $window.FindName('btnOpenGithub')
$btnGetToken     = $window.FindName('btnGetToken')
$btnSaveConfig   = $window.FindName('btnSaveConfig')
$chkLocalOnly    = $window.FindName('chkLocalOnly')
$chkForce        = $window.FindName('chkForce')
$tips            = $window.FindName('tips')

# ---------------- 读取并刷新版本号 ----------------
function Refresh-VersionInfo {
    $gradleContent = Get-Content $GradleFile -Raw -Encoding UTF8
    $currentName = [regex]::Match($gradleContent, 'versionName\s*=\s*"([^"]+)"').Groups[1].Value
    $currentCode = [regex]::Match($gradleContent, 'versionCode\s*=\s*(\d+)').Groups[1].Value

    $parts = $currentName.Split('.')
    if ($parts.Count -ge 2) {
        $last = 0
        [void][int]::TryParse($parts[$parts.Count - 1], [ref]$last)
        $parts[$parts.Count - 1] = [string]($last + 1)
        $suggested = $parts -join '.'
    } else {
        $suggested = "$currentName.1"
    }

    $script:txtCurrent.Text = "当前 v$currentName (code $currentCode)"
    $script:txtVersion.Text = $suggested
}

Refresh-VersionInfo

$txtRepo.Text           = $config.repo
$txtToken.Password      = $config.githubToken
$chkLocalOnly.IsChecked = [bool]$config.localOnly
$txtNotes.Text          = "1. 修复已知问题`r`n2. 优化阅读与听书体验"

$cmbBuildType.SelectedIndex = if ($config.buildType -eq 'debug') { 1 } else { 0 }

# ---------------- 状态与辅助函数 ----------------
$script:proc = $null
$script:timer = $null
$script:activeVersion = ''
$script:activeUpload = 'github'
$script:activeBatFile = $null
$script:activeNotesFile = $null
$script:activeLogFile = $null

function Add-UiLog([string]$text) {
    $script:txtLog.AppendText($text + "`r`n")
    $script:txtLog.ScrollToEnd()
}

function Read-LogTextShared([string]$path) {
    if (-not (Test-Path $path)) { return '' }
    $fs = $null
    $sr = $null
    try {
        $fs = [System.IO.FileStream]::new(
            $path,
            [System.IO.FileMode]::Open,
            [System.IO.FileAccess]::Read,
            [System.IO.FileShare]::ReadWrite
        )
        $sr = [System.IO.StreamReader]::new($fs, [System.Text.Encoding]::UTF8)
        return $sr.ReadToEnd()
    } catch {
        return ''
    } finally {
        if ($sr) { $sr.Close() }
        if ($fs) { $fs.Close() }
    }
}

function Get-BuildTypeValue {
    if ($script:cmbBuildType.SelectedIndex -eq 1) { return 'debug' }
    return 'release'
}

function Update-ModeState {
    $isLocal = [bool]$script:chkLocalOnly.IsChecked
    $script:txtRepo.IsEnabled = -not $isLocal
    $script:txtToken.IsEnabled = -not $isLocal
    $script:btnGetToken.IsEnabled = -not $isLocal

    if ($isLocal) {
        $script:btnRelease.Content = "一键本地打包"
        $script:tips.Text = "本地模式：仅在 releases\ 目录生成签名 APK 与 version.json，不上传 GitHub。"
    } else {
        $script:btnRelease.Content = "一键打包并发布到 GitHub"
        $hasToken = -not [string]::IsNullOrWhiteSpace($script:txtToken.Password)
        if ($hasToken) {
            $script:tips.Text = "已配置 GitHub Token：点击下方按钮即可自动编译正式包并发布到 GitHub，App 内置自动更新将自动生效。"
        } else {
            $script:tips.Text = "首次使用请先点右上角「获取 Token ↗」勾选 repo 生成 Token 并粘贴到上方（仅保存在本机，填一次即可）。"
        }
    }
}

function Save-Config {
    $data = [ordered]@{
        repo        = $script:txtRepo.Text.Trim()
        githubToken = $script:txtToken.Password.Trim()
        buildType   = (Get-BuildTypeValue)
        localOnly   = [bool]$script:chkLocalOnly.IsChecked
    }
    $json = $data | ConvertTo-Json -Depth 4
    [System.IO.File]::WriteAllText($ConfigFile, $json, [System.Text.UTF8Encoding]::new($false))
}

# ---------------- 按钮事件 ----------------
$btnGetToken.Add_Click({
    Start-Process "https://github.com/settings/tokens/new?scopes=repo&description=StarReader-Release"
})

$btnOpenGithub.Add_Click({
    $repo = $script:txtRepo.Text.Trim()
    if ([string]::IsNullOrWhiteSpace($repo)) { $repo = 'S1lencelll/Bookcase' }
    Start-Process "https://github.com/$repo/releases"
})

$btnSaveConfig.Add_Click({
    Save-Config
    Update-ModeState
    Add-UiLog "[配置] 已保存到 tools\release-config.json（已在 .gitignore 中忽略，不会泄露 Token）"
})

$btnOpenReleases.Add_Click({
    $dir = Join-Path $ProjectRoot 'releases'
    if (-not (Test-Path $dir)) { New-Item -ItemType Directory -Force -Path $dir | Out-Null }
    Start-Process explorer.exe $dir
})

$btnBump.Add_Click({
    $version = $script:txtVersion.Text.Trim()
    if ($version -notmatch '^\d+\.\d+(\.\d+)?$') {
        [System.Windows.MessageBox]::Show("版本号格式应为 1.2 或 1.2.3", "提示") | Out-Null
        return
    }
    $output = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File $ReleaseScript -Version $version -BumpOnly 2>&1
    $output | ForEach-Object { Add-UiLog ([string]$_) }
    Refresh-VersionInfo
    [System.Windows.MessageBox]::Show("已把版本号改为 v$version（versionCode 自动 +1）", "完成") | Out-Null
})

$btnRelease.Add_Click({
    if ($script:proc -and -not $script:proc.HasExited) { return }

    $version = $script:txtVersion.Text.Trim()
    if ($version -notmatch '^\d+\.\d+(\.\d+)?$') {
        [System.Windows.MessageBox]::Show("版本号格式应为 1.2 或 1.2.3", "提示") | Out-Null
        return
    }

    $isLocal = [bool]$script:chkLocalOnly.IsChecked
    $upload = if ($isLocal) { 'local' } else { 'github' }
    $buildType = Get-BuildTypeValue
    $repo = $script:txtRepo.Text.Trim()

    if (-not $isLocal) {
        if ([string]::IsNullOrWhiteSpace($repo) -or $repo -notmatch '^[^/\s]+/[^/\s]+$') {
            [System.Windows.MessageBox]::Show("请填写正确的 GitHub 仓库名，格式为 owner/repo（例如 S1lencelll/Bookcase）", "提示") | Out-Null
            return
        }
        if ([string]::IsNullOrWhiteSpace($script:txtToken.Password)) {
            $ans = [System.Windows.MessageBox]::Show(
                "还没有填写 GitHub Token，无法自动上传到 GitHub。`n`n是否现在打开浏览器生成 Token？（勾选 repo 权限后复制粘贴进来即可，只需填一次）",
                "需要 GitHub Token",
                [System.Windows.MessageBoxButton]::YesNo,
                [System.Windows.MessageBoxImage]::Information
            )
            if ($ans -eq [System.Windows.MessageBoxResult]::Yes) {
                Start-Process "https://github.com/settings/tokens/new?scopes=repo&description=StarReader-Release"
            }
            return
        }
    }

    # 先保存配置，release.ps1 会直接从 release-config.json 读取 Token（不暴露在命令行）
    Save-Config

    # 每次运行使用独立临时日志文件，避免 Gradle Daemon 后台常驻占用固定日志文件导致二次发版失败
    $runId = [guid]::NewGuid().ToString('N')
    $notesFile = Join-Path $env:TEMP "starreader-notes-$runId.txt"
    $runLogFile = Join-Path $env:TEMP "starreader-log-$runId.txt"
    [System.IO.File]::WriteAllText($notesFile, $script:txtNotes.Text, [System.Text.UTF8Encoding]::new($false))

    $argList = @(
        '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', "`"$ReleaseScript`"",
        '-Version', "`"$version`"",
        '-NotesFile', "`"$notesFile`"",
        '-BuildType', $buildType,
        '-Upload', $upload,
        '-Repo', "`"$repo`""
    )
    if ($script:chkForce.IsChecked) { $argList += '-ForceUpdate' }

    $script:activeVersion = $version
    $script:activeUpload = $upload
    $script:activeNotesFile = $notesFile
    $script:activeLogFile = $runLogFile

    $script:txtLog.Clear()
    Add-UiLog "开始发版：v$version · $buildType · $upload"
    Add-UiLog "----------------------------------------"

    # 用临时 bat + UTF-8 重定向启动，避免中文乱码和管道阻塞
    $batFile = Join-Path $env:TEMP "starreader-release-$runId.bat"
    $batContent = "@echo off`r`n" +
        "chcp 65001 >nul`r`n" +
        "powershell.exe " + ($argList -join ' ') + " > `"$runLogFile`" 2>&1`r`n" +
        "exit /b %ERRORLEVEL%`r`n"
    [System.IO.File]::WriteAllText($batFile, $batContent, [System.Text.UTF8Encoding]::new($false))
    $script:activeBatFile = $batFile

    $script:logOffset = 0
    $script:proc = Start-Process -FilePath $batFile -WindowStyle Hidden -PassThru

    $script:btnRelease.IsEnabled = $false
    $script:btnBump.IsEnabled = $false
    $script:btnRelease.Content = "正在打包发布中，请稍候..."

    $script:timer = New-Object System.Windows.Threading.DispatcherTimer
    $script:timer.Interval = [TimeSpan]::FromMilliseconds(450)
    $script:timer.Add_Tick({
        $content = Read-LogTextShared $script:activeLogFile
        if ($content -and $content.Length -gt $script:logOffset) {
            $newText = $content.Substring($script:logOffset)
            $script:logOffset = $content.Length
            $script:txtLog.AppendText($newText)
            $script:txtLog.ScrollToEnd()
        }

        if (-not $script:proc.HasExited) { return }

        $script:timer.Stop()
        $script:btnRelease.IsEnabled = $true
        $script:btnBump.IsEnabled = $true
        Update-ModeState

        $exit = $script:proc.ExitCode
        $allText = Read-LogTextShared $script:activeLogFile
        if ($allText -and $allText.Length -gt $script:logOffset) {
            $script:txtLog.AppendText($allText.Substring($script:logOffset))
            $script:txtLog.ScrollToEnd()
        }

        Remove-Item $script:activeBatFile -Force -ErrorAction SilentlyContinue
        Remove-Item $script:activeNotesFile -Force -ErrorAction SilentlyContinue
        Remove-Item $script:activeLogFile -Force -ErrorAction SilentlyContinue

        if ($exit -eq 0) {
            Refresh-VersionInfo
            if ($script:activeUpload -eq 'github') {
                $urlLine = ($allText -split "`r?`n" | Where-Object { $_ -like '*发布页面：*' } | Select-Object -Last 1)
                $releaseUrl = if ($urlLine) { ($urlLine -replace '.*发布页面：', '').Trim() } else { "https://github.com/$($script:txtRepo.Text.Trim())/releases" }
                $ans = [System.Windows.MessageBox]::Show(
                    "发版成功！v$($script:activeVersion) 已自动上传到 GitHub Release。`n`nApp 用户打开「我的 → 检查更新」即可收到新版推送！`n`n发布地址：$releaseUrl`n`n是否立即在浏览器打开查看？",
                    "发版成功",
                    [System.Windows.MessageBoxButton]::YesNo,
                    [System.Windows.MessageBoxImage]::Information
                )
                if ($ans -eq [System.Windows.MessageBoxResult]::Yes) {
                    Start-Process $releaseUrl
                }
            } else {
                [System.Windows.MessageBox]::Show(
                    "本地打包完成：v$($script:activeVersion)`n`nAPK 与 version.json 已生成在 releases\ 目录。",
                    "打包完成"
                ) | Out-Null
            }
        } else {
            [System.Windows.MessageBox]::Show(
                "打包或上传失败（退出码 $exit）`n`n请查看下方日志中的红色/错误提示排查原因。",
                "发版失败",
                [System.Windows.MessageBoxButton]::OK,
                [System.Windows.MessageBoxImage]::Warning
            ) | Out-Null
        }
    })
    $script:timer.Start()
})

$chkLocalOnly.Add_Checked({ Update-ModeState })
$chkLocalOnly.Add_Unchecked({ Update-ModeState })
$txtToken.Add_PasswordChanged({ Update-ModeState })
Update-ModeState

$window.ShowDialog() | Out-Null
