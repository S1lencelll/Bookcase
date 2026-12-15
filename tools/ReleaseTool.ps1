<#
  星阅 · 一键发版器 2.0（WPF 图形界面）
  用法：双击 tools\启动发版工具.bat，或右键本文件「使用 PowerShell 运行」
  升级特性：
  1. 4 步可视化阶段进度条 + 实时耗时 + 折叠式日志抽屉（出错自动展开）；
  2. 支持随时「中止发版」（干净杀掉整个进程树）、关窗保护与「清理 Gradle 锁」急救钮；
  3. 版本号三档快捷递增（+0.0.1 / +0.1.0 / +1.0.0）+ 同号防呆提醒；
  4. 一键从 Git 提交记录自动生成中文更新日志；
  5. 折叠低频仓库/Token配置，主界面清爽聚焦；
  6. 发版成功后快捷复制直链 / 国内加速链接，并支持顺手推送版本号提交到 Git。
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
    repo          = 'S1lencelll/Bookcase'
    githubToken   = ''
    buildType     = 'release'
    localOnly     = $false
    releaseNotes  = ''
    autoPushGit   = $false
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
        if ($loaded.PSObject.Properties.Name -contains 'releaseNotes') {
            $config.releaseNotes = [string]$loaded.releaseNotes
        }
        if ($loaded.PSObject.Properties.Name -contains 'autoPushGit') {
            $config.autoPushGit = [bool]$loaded.autoPushGit
        }
    } catch { }
}

# ---------------- 界面 XAML ----------------
[xml]$xaml = @'
<Window xmlns="http://schemas.microsoft.com/winfx/2006/xaml/presentation"
        xmlns:x="http://schemas.microsoft.com/winfx/2006/xaml"
        Title="星阅 · 一键发版器 2.0" Height="640" Width="760" MinHeight="560" MinWidth="680"
        WindowStartupLocation="CenterScreen" Background="#F6F5FC"
        FontFamily="Microsoft YaHei UI" FontSize="13">
  <Window.Resources>
    <Style TargetType="TextBox">
      <Setter Property="Padding" Value="9,6"/>
      <Setter Property="BorderBrush" Value="#DCD8EE"/>
      <Setter Property="Background" Value="White"/>
      <Setter Property="Foreground" Value="#251F47"/>
    </Style>
    <Style TargetType="ComboBox">
      <Setter Property="Padding" Value="8,6"/>
    </Style>
    <Style TargetType="TextBlock">
      <Setter Property="Foreground" Value="#2D2A3E"/>
    </Style>
    <Style TargetType="Button">
      <Setter Property="Padding" Value="12,6"/>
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
      <RowDefinition Height="Auto"/>
      <RowDefinition Height="Auto"/>
      <RowDefinition Height="Auto"/>
    </Grid.RowDefinitions>

    <!-- 0. 顶栏 -->
    <DockPanel Grid.Row="0" Margin="0,0,0,12">
      <StackPanel Orientation="Horizontal" DockPanel.Dock="Left" VerticalAlignment="Center">
        <TextBlock Text="✦ 星阅 · 一键发版器 2.0" FontSize="20" FontWeight="Bold" Foreground="#251F47"/>
        <Border Background="#EAE6FA" CornerRadius="10" Padding="10,3" Margin="10,2,0,0" VerticalAlignment="Center">
          <TextBlock x:Name="txtCurrent" Text="" FontSize="12" Foreground="#5B4BC4"/>
        </Border>
      </StackPanel>
      <StackPanel Orientation="Horizontal" DockPanel.Dock="Right" VerticalAlignment="Center">
        <Button x:Name="btnToggleSettings" Content="⚙ 发版配置" Margin="0,0,8,0" Padding="10,5" FontSize="12" Foreground="#5B4BC4"/>
        <Button x:Name="btnCleanGradle" Content="🧹 清理卡死锁" Margin="0,0,8,0" Padding="10,5" FontSize="12" Foreground="#6B657E" ToolTip="停止残留的后台 Gradle 进程（gradle --stop）"/>
        <Button x:Name="btnOpenGithub" Content="GitHub Releases ↗" Padding="10,5" FontSize="12" Foreground="#5B4BC4"/>
      </StackPanel>
    </DockPanel>

    <!-- 1. 可折叠的低频配置卡片（仓库 / Token / 构建类型） -->
    <Border x:Name="pnlSettings" Grid.Row="1" Visibility="Collapsed"
            Background="White" BorderBrush="#E2DDF5" BorderThickness="1" CornerRadius="10" Padding="14,12" Margin="0,0,0,12">
      <Grid>
        <Grid.ColumnDefinitions>
          <ColumnDefinition Width="*"/>
          <ColumnDefinition Width="16"/>
          <ColumnDefinition Width="*"/>
        </Grid.ColumnDefinitions>
        <StackPanel Grid.Column="0">
          <TextBlock Text="GitHub 仓库（owner/repo）" FontWeight="SemiBold" Margin="0,0,0,4"/>
          <TextBox x:Name="txtRepo" Margin="0,0,0,10"/>
          <TextBlock Text="构建类型" FontWeight="SemiBold" Margin="0,0,0,4"/>
          <ComboBox x:Name="cmbBuildType">
            <ComboBoxItem Content="release（正式签名包 · 推荐）"/>
            <ComboBoxItem Content="debug（仅本地测试）"/>
          </ComboBox>
        </StackPanel>
        <StackPanel Grid.Column="2">
          <DockPanel LastChildFill="False" Margin="0,0,0,4">
            <TextBlock Text="GitHub Token（仅存本机）" FontWeight="SemiBold" DockPanel.Dock="Left"/>
            <Button x:Name="btnGetToken" Content="获取 Token ↗" DockPanel.Dock="Right"
                    Padding="7,1" FontSize="11" Foreground="#5B4BC4" BorderBrush="#DCD6F7" Background="#F6F4FF"/>
          </DockPanel>
          <PasswordBox x:Name="txtToken" Padding="8,6" BorderBrush="#DCD8EE" Margin="0,0,0,10"/>
          <Button x:Name="btnSaveConfig" Content="保存配置" HorizontalAlignment="Right" Padding="14,5" FontSize="12" Foreground="#5B4BC4"/>
        </StackPanel>
      </Grid>
    </Border>

    <!-- 2. 主卡片：版本号快捷递增 + 更新日志 -->
    <Border Grid.Row="2" Background="White" BorderBrush="#E6E2F5" BorderThickness="1" CornerRadius="10" Padding="14,12" Margin="0,0,0,10">
      <Grid>
        <Grid.RowDefinitions>
          <RowDefinition Height="Auto"/>
          <RowDefinition Height="Auto"/>
          <RowDefinition Height="Auto"/>
          <RowDefinition Height="*"/>
        </Grid.RowDefinitions>

        <!-- 版本号与三档快捷按钮 -->
        <DockPanel Grid.Row="0" Margin="0,0,0,4">
          <TextBlock Text="目标版本号" FontWeight="SemiBold" VerticalAlignment="Center" Margin="0,0,10,0"/>
          <TextBox x:Name="txtVersion" Width="130" FontWeight="Bold" FontSize="14" VerticalContentAlignment="Center" Margin="0,0,10,0"/>
          <Button x:Name="btnBumpPatch" Content="+0.0.1 修Bug" Margin="0,0,6,0" Padding="9,4" FontSize="11.5" Background="#F6F4FF" Foreground="#5B4BC4" BorderBrush="#DCD6F7"/>
          <Button x:Name="btnBumpMinor" Content="+0.1.0 新功能" Margin="0,0,6,0" Padding="9,4" FontSize="11.5" Background="#F6F4FF" Foreground="#5B4BC4" BorderBrush="#DCD6F7"/>
          <Button x:Name="btnBumpMajor" Content="+1.0.0 大版本" Margin="0,0,6,0" Padding="9,4" FontSize="11.5" Background="#FFF3F8" Foreground="#C84688" BorderBrush="#F5CBE0"/>
          <Button x:Name="btnBumpOnly" Content="仅改版本号" DockPanel.Dock="Right" Padding="10,4" FontSize="11.5"/>
        </DockPanel>

        <!-- 防重号提示 -->
        <TextBlock x:Name="txtVersionWarn" Grid.Row="1" Visibility="Collapsed"
                   Foreground="#D9534F" FontSize="11.5" Margin="0,2,0,6"
                   Text="⚠ 目标版本号小于或等于当前版本，旧手机打开 App 不会弹出自动更新提示！建议点击上方 +0.0.1。"/>

        <!-- 更新日志标题行 -->
        <DockPanel Grid.Row="2" Margin="0,6,0,4">
          <Button x:Name="btnPreview" DockPanel.Dock="Right" Content="预览" Padding="10,3" Margin="6,0,0,0"/>
          <TextBlock x:Name="txtDraftState" DockPanel.Dock="Left" Margin="0,0,12,0" FontWeight="SemiBold" VerticalAlignment="Center"/>
          <Button x:Name="btnGenNotes" Content="✨ 从 Git 自动生成" DockPanel.Dock="Right"
                  Padding="10,3" FontSize="11.5" Background="#F3EEFF" Foreground="#6A4CE5" BorderBrush="#D6C8FF"/>
        </DockPanel>

        <TextBox Grid.Row="3" x:Name="txtNotes" AcceptsReturn="True" TextWrapping="Wrap"
                 VerticalScrollBarVisibility="Auto" MinHeight="88"/>
      </Grid>
    </Border>

    <!-- 3. 4 步可视化进度条 + 实时计时 -->
    <Border Grid.Row="3" Background="White" BorderBrush="#E6E2F5" BorderThickness="1" CornerRadius="10" Padding="14,10" Margin="0,0,0,10">
      <StackPanel>
        <DockPanel Margin="0,0,0,6">
          <StackPanel Orientation="Horizontal" DockPanel.Dock="Left">
            <TextBlock x:Name="step1" Text="① 版本号" FontSize="12" Foreground="#8C85A6" Margin="0,0,14,0"/>
            <TextBlock x:Name="step2" Text="② Gradle 打包" FontSize="12" Foreground="#8C85A6" Margin="0,0,14,0"/>
            <TextBlock x:Name="step3" Text="③ 校验归档" FontSize="12" Foreground="#8C85A6" Margin="0,0,14,0"/>
            <TextBlock x:Name="step4" Text="④ 上传发布" FontSize="12" Foreground="#8C85A6"/>
          </StackPanel>
          <TextBlock x:Name="txtElapsed" Text="就绪" FontSize="12" Foreground="#5B4BC4" FontWeight="SemiBold" DockPanel.Dock="Right"/>
        </DockPanel>
        <ProgressBar x:Name="prgBuild" Height="6" Minimum="0" Maximum="100" Value="0"
                     Foreground="#7C6CF2" Background="#EDEAF8" BorderThickness="0"/>
      </StackPanel>
    </Border>

    <!-- 4. 选项与主操作栏 -->
    <StackPanel Grid.Row="4" Margin="0,0,0,8">
      <StackPanel Orientation="Horizontal" Margin="0,0,0,8">
        <CheckBox x:Name="chkSkipBuild" Content="跳过编译（仅重传本地包）" VerticalAlignment="Center" Margin="0,0,14,0"/>
        <CheckBox x:Name="chkLocalOnly" Content="仅本地打包" VerticalAlignment="Center" Margin="0,0,14,0"/>
        <CheckBox x:Name="chkForce" Content="强制更新" VerticalAlignment="Center" Margin="0,0,14,0"/>
        <CheckBox x:Name="chkAutoPush" Content="发完推送版本号到 Git" VerticalAlignment="Center"/>
      </StackPanel>

      <DockPanel>
        <StackPanel Orientation="Horizontal" DockPanel.Dock="Left">
          <Button x:Name="btnRelease" Content="🚀 一键打包并发布到 GitHub" FontWeight="Bold"
                  Background="#7C6CF2" Foreground="White" BorderBrush="#7C6CF2" Padding="20,9" Margin="0,0,10,0"/>
          <Button x:Name="btnCancel" Content="⏹ 中止发版" Visibility="Collapsed" FontWeight="Bold"
                  Background="#E05263" Foreground="White" BorderBrush="#E05263" Padding="14,9" Margin="0,0,10,0"/>
          <Button x:Name="btnOpenReleases" Content="📂 打开发布目录" Padding="12,8"/>
        </StackPanel>
        <Button x:Name="btnToggleLog" Content="▸ 展开构建日志" DockPanel.Dock="Right" Padding="10,7" FontSize="12" Foreground="#6B657E"/>
      </DockPanel>
    </StackPanel>

    <!-- 5. 发版成功快捷分享条 -->
    <Border x:Name="pnlSuccess" Grid.Row="5" Visibility="Collapsed"
            Background="#EFFBF4" BorderBrush="#BDE8CE" BorderThickness="1" CornerRadius="10" Padding="12,8" Margin="0,0,0,8">
      <DockPanel>
        <TextBlock x:Name="txtSuccessInfo" Text="✅ 发布成功！" Foreground="#1F7A46" FontWeight="SemiBold" VerticalAlignment="Center"/>
        <StackPanel Orientation="Horizontal" DockPanel.Dock="Right">
          <Button x:Name="btnCopyMirror" Content="📋 复制国内加速下载链" Margin="0,0,6,0" Padding="10,4" FontSize="11.5" Background="#1F7A46" Foreground="White" BorderBrush="#1F7A46"/>
          <Button x:Name="btnCopyDirect" Content="复制直链" Margin="0,0,6,0" Padding="9,4" FontSize="11.5"/>
          <Button x:Name="btnOpenLastRelease" Content="查看 Release ↗" Padding="9,4" FontSize="11.5" Foreground="#5B4BC4"/>
        </StackPanel>
      </DockPanel>
    </Border>

    <!-- 6. 可折叠终端日志抽屉 -->
    <TextBox Grid.Row="6" x:Name="txtLog" Visibility="Collapsed" Height="185"
             IsReadOnly="True" AcceptsReturn="True" TextWrapping="Wrap"
             FontFamily="Consolas" FontSize="11.5" VerticalScrollBarVisibility="Auto"
             Background="#181824" Foreground="#E4E4F0" BorderThickness="0" Padding="10"/>
  </Grid>
</Window>
'@

$reader = New-Object System.Xml.XmlNodeReader $xaml
$window = [Windows.Markup.XamlReader]::Load($reader)

$txtCurrent        = $window.FindName('txtCurrent')
$txtVersion        = $window.FindName('txtVersion')
$txtVersionWarn    = $window.FindName('txtVersionWarn')
$cmbBuildType      = $window.FindName('cmbBuildType')
$txtRepo           = $window.FindName('txtRepo')
$txtToken          = $window.FindName('txtToken')
$txtNotes          = $window.FindName('txtNotes')
$txtLog            = $window.FindName('txtLog')
$pnlSettings       = $window.FindName('pnlSettings')
$pnlSuccess        = $window.FindName('pnlSuccess')
$txtSuccessInfo    = $window.FindName('txtSuccessInfo')
$btnToggleSettings = $window.FindName('btnToggleSettings')
$btnCleanGradle    = $window.FindName('btnCleanGradle')
$btnOpenGithub     = $window.FindName('btnOpenGithub')
$btnGetToken       = $window.FindName('btnGetToken')
$btnSaveConfig     = $window.FindName('btnSaveConfig')
$btnBumpPatch      = $window.FindName('btnBumpPatch')
$btnBumpMinor      = $window.FindName('btnBumpMinor')
$btnBumpMajor      = $window.FindName('btnBumpMajor')
$btnBumpOnly       = $window.FindName('btnBumpOnly')
$btnGenNotes       = $window.FindName('btnGenNotes')
$btnRelease        = $window.FindName('btnRelease')
$btnCancel         = $window.FindName('btnCancel')
$btnOpenReleases   = $window.FindName('btnOpenReleases')
$btnToggleLog      = $window.FindName('btnToggleLog')
$btnCopyMirror     = $window.FindName('btnCopyMirror')
$btnCopyDirect     = $window.FindName('btnCopyDirect')
$btnOpenLastRelease= $window.FindName('btnOpenLastRelease')
$chkSkipBuild      = $window.FindName('chkSkipBuild')
$chkLocalOnly      = $window.FindName('chkLocalOnly')
$chkForce          = $window.FindName('chkForce')
$chkAutoPush       = $window.FindName('chkAutoPush')
$prgBuild          = $window.FindName('prgBuild')
$txtElapsed        = $window.FindName('txtElapsed')
$step1             = $window.FindName('step1')
$step2             = $window.FindName('step2')
$step3             = $window.FindName('step3')
$step4             = $window.FindName('step4')

# ---------------- 状态与工具函数 ----------------
$script:currentVersionName = '1.0.0'
$script:currentVersionCode = 1
$script:proc               = $null
$script:timer              = $null
$script:startTime          = $null
$script:activeVersion      = ''
$script:activeUpload       = 'github'
$script:activeBatFile      = $null
$script:activeNotesFile    = $null
$script:activeLogFile      = $null
$script:lastApkUrl         = ''
$script:lastReleaseUrl     = ''
$script:wasCancelled       = $false

function Parse-SemVer([string]$v) {
    $parts = ($v -replace '[^0-9.]', '').Split('.') | Where-Object { $_ -ne '' }
    $maj = if ($parts.Count -ge 1) { [int]$parts[0] } else { 0 }
    $min = if ($parts.Count -ge 2) { [int]$parts[1] } else { 0 }
    $pat = if ($parts.Count -ge 3) { [int]$parts[2] } else { 0 }
    return @($maj, $min, $pat)
}

function Compare-SemVer([string]$a, [string]$b) {
    $pa = Parse-SemVer $a
    $pb = Parse-SemVer $b
    for ($i = 0; $i -lt 3; $i++) {
        if ($pa[$i] -ne $pb[$i]) { return $pa[$i] - $pb[$i] }
    }
    return 0
}

function Update-VersionWarning {
    $target = $script:txtVersion.Text.Trim()
    $retry = $script:chkSkipBuild.IsChecked -and $target -eq $script:currentVersionName
    if (!$retry -and $target -match '^\d+\.\d+(\.\d+)?$' -and (Compare-SemVer $target $script:currentVersionName) -le 0) {
        $script:txtVersionWarn.Visibility = 'Visible'
    } else {
        $script:txtVersionWarn.Visibility = 'Collapsed'
    }
}

function Refresh-VersionInfo([switch]$KeepTarget) {
    $gradleContent = Get-Content $GradleFile -Raw -Encoding UTF8
    $script:currentVersionName = [regex]::Match($gradleContent, 'versionName\s*=\s*"([^"]+)"').Groups[1].Value
    $script:currentVersionCode = [int]([regex]::Match($gradleContent, 'versionCode\s*=\s*(\d+)').Groups[1].Value)

    $p = Parse-SemVer $script:currentVersionName
    $suggested = "$($p[0]).$($p[1]).$($p[2] + 1)"

    $script:txtCurrent.Text = "当前 v$($script:currentVersionName) · code $($script:currentVersionCode)"
    if (!$KeepTarget) {
        $script:txtVersion.Text = if ($script:chkSkipBuild.IsChecked) { $script:currentVersionName } else { $suggested }
    }
    Update-VersionWarning
}

function Set-Stage([int]$stage, [string]$statusText = '') {
    $steps = @($script:step1, $script:step2, $script:step3, $script:step4)
    $activeBrush = [System.Windows.Media.BrushConverter]::new().ConvertFromString('#6A4CE5')
    $doneBrush   = [System.Windows.Media.BrushConverter]::new().ConvertFromString('#1F7A46')
    $idleBrush   = [System.Windows.Media.BrushConverter]::new().ConvertFromString('#9A94B2')

    for ($i = 0; $i -lt 4; $i++) {
        $num = $i + 1
        if ($stage -eq 0) {
            $steps[$i].Foreground = $idleBrush
            $steps[$i].FontWeight = 'Normal'
        } elseif ($num -lt $stage -or $stage -ge 5) {
            $steps[$i].Foreground = $doneBrush
            $steps[$i].FontWeight = 'SemiBold'
        } elseif ($num -eq $stage) {
            $steps[$i].Foreground = $activeBrush
            $steps[$i].FontWeight = 'Bold'
        } else {
            $steps[$i].Foreground = $idleBrush
            $steps[$i].FontWeight = 'Normal'
        }
    }

    switch ($stage) {
        0 { $script:prgBuild.IsIndeterminate = $false; $script:prgBuild.Value = 0 }
        1 { $script:prgBuild.IsIndeterminate = $false; $script:prgBuild.Value = 15 }
        2 { $script:prgBuild.IsIndeterminate = $true }
        3 { $script:prgBuild.IsIndeterminate = $false; $script:prgBuild.Value = 78 }
        4 { $script:prgBuild.IsIndeterminate = $true }
        5 { $script:prgBuild.IsIndeterminate = $false; $script:prgBuild.Value = 100 }
    }
    if ($statusText) { $script:txtElapsed.Text = $statusText }
}

function Set-LogExpanded([bool]$expanded) {
    if ($expanded) {
        $script:txtLog.Visibility = 'Visible'
        $script:btnToggleLog.Content = '▾ 收起构建日志'
        if ($script:window.Height -lt 740) { $script:window.Height = 760 }
    } else {
        $script:txtLog.Visibility = 'Collapsed'
        $script:btnToggleLog.Content = '▸ 展开构建日志'
    }
}

function Add-UiLog([string]$text) {
    $script:txtLog.AppendText($text + "`r`n")
    $script:txtLog.ScrollToEnd()
}

function Read-LogTextShared([string]$path) {
    if (-not (Test-Path $path)) { return '' }
    $fs = $null; $sr = $null
    try {
        $fs = [System.IO.FileStream]::new($path, [System.IO.FileMode]::Open, [System.IO.FileAccess]::Read, [System.IO.FileShare]::ReadWrite)
        $sr = [System.IO.StreamReader]::new($fs, [System.Text.Encoding]::UTF8)
        return $sr.ReadToEnd()
    } catch { return '' }
    finally {
        if ($sr) { $sr.Close() }
        if ($fs) { $fs.Close() }
    }
}

function Get-BuildTypeValue {
    if ($script:cmbBuildType.SelectedIndex -eq 1) { return 'debug' }
    return 'release'
}

function Save-Config {
    $data = [ordered]@{
        repo        = $script:txtRepo.Text.Trim()
        githubToken = $script:txtToken.Password.Trim()
        buildType   = (Get-BuildTypeValue)
        localOnly   = [bool]$script:chkLocalOnly.IsChecked
        releaseNotes = $script:txtNotes.Text
        autoPushGit = [bool]$script:chkAutoPush.IsChecked
    }
    if (Test-Path $ConfigFile) {
        $stored = Get-Content $ConfigFile -Raw -Encoding UTF8 | ConvertFrom-Json
        foreach ($field in $stored.PSObject.Properties) {
            if (!$data.Contains($field.Name)) { $data[$field.Name] = $field.Value }
        }
    }
    $json = $data | ConvertTo-Json -Depth 32
    [System.IO.File]::WriteAllText($ConfigFile, $json, [System.Text.UTF8Encoding]::new($false))
}

function Update-ModeState {
    $isLocal = [bool]$script:chkLocalOnly.IsChecked
    $isSkip  = [bool]$script:chkSkipBuild.IsChecked
    if ($isLocal) {
        $script:btnRelease.Content = "📦 一键本地打包"
    } elseif ($isSkip) {
        $script:btnRelease.Content = "☁️ 仅上传本地包到 GitHub"
    } else {
        $script:btnRelease.Content = "🚀 一键打包并发布到 GitHub"
    }
}

function Generate-NotesFromGit {
    try {
        $prevEncoding = [Console]::OutputEncoding
        [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
        $base = & git -C $ProjectRoot describe --tags --abbrev=0 --match "v[0-9]*" 2>$null
        if (!$base) { return '' }
        $raw = & git -C $ProjectRoot log "$base..HEAD" --pretty=format:"%s" 2>$null
        [Console]::OutputEncoding = $prevEncoding
        $lines = @($raw | Where-Object { $_ -and $_ -notmatch '^chore:\s*bump' } | Select-Object -First 6)
        if ($lines.Count -eq 0) {
            return ''
        }
        $i = 1
        $out = foreach ($l in $lines) {
            $clean = ($l -replace '^(feat|fix|perf|refactor|ui|chore)(\([^)]*\))?:\s*', '').Trim()
            "$i. $clean"
            $i++
        }
        return ($out -join "`r`n")
    } catch {
        return ''
    } finally {
        if ($prevEncoding) { [Console]::OutputEncoding = $prevEncoding }
    }
}

function Stop-RunningProcessTree {
    if ($script:proc -and -not $script:proc.HasExited) {
        $script:wasCancelled = $true
        try {
            & taskkill.exe /PID $script:proc.Id /T /F 2>&1 | Out-Null
        } catch {
            try { $script:proc.Kill() } catch { }
        }
    }
}

# ---------------- 初始化控件状态 ----------------
Refresh-VersionInfo
$txtRepo.Text           = $config.repo
$txtToken.Password      = $config.githubToken
$chkLocalOnly.IsChecked = [bool]$config.localOnly
$chkAutoPush.IsChecked  = [bool]$config.autoPushGit
$cmbBuildType.SelectedIndex = if ($config.buildType -eq 'debug') { 1 } else { 0 }
$draftPath = Join-Path $ScriptDir 'release-notes.txt'
$txtDraftState = $window.FindName('txtDraftState')
$txtNotes.Text = $config.releaseNotes
function Update-DraftState {
    $script:txtDraftState.Text = "本版日志 · $($script:txtNotes.Text.Trim().Length) 字 · 发布成功自动清空"
}
Update-DraftState
$txtNotes.Add_TextChanged({ Update-DraftState })
$window.FindName('btnPreview').Add_Click({
    $mode = if ($script:chkLocalOnly.IsChecked) { '仅本地打包' } else { "GitHub · $($script:txtRepo.Text.Trim())" }
    $summary = "星阅 v$($script:txtVersion.Text.Trim()) · $(Get-BuildTypeValue)`n$mode`n`n$($script:txtNotes.Text.Trim())"
    [System.Windows.MessageBox]::Show($summary, '发布预览') | Out-Null
})

# 若尚未配置 Token 且非本地模式，自动展开配置面板方便首次填写
if ([string]::IsNullOrWhiteSpace($config.githubToken) -and -not $config.localOnly) {
    $pnlSettings.Visibility = 'Visible'
}
Update-ModeState

# ---------------- 按钮事件 ----------------
$txtVersion.Add_TextChanged({ Update-VersionWarning })
$chkSkipBuild.Add_Checked({
    # 上次构建可能已经写入新版本号，不能沿用窗口启动时的旧值。
    Refresh-VersionInfo
    Update-ModeState
})
$chkSkipBuild.Add_Unchecked({
    Refresh-VersionInfo
    Update-ModeState
})

$btnToggleSettings.Add_Click({
    $pnlSettings.Visibility = if ($pnlSettings.Visibility -eq 'Visible') { 'Collapsed' } else { 'Visible' }
})

$btnToggleLog.Add_Click({
    Set-LogExpanded ($script:txtLog.Visibility -ne 'Visible')
})

$btnBumpPatch.Add_Click({
    $p = Parse-SemVer $script:currentVersionName
    $script:txtVersion.Text = "$($p[0]).$($p[1]).$($p[2] + 1)"
})
$btnBumpMinor.Add_Click({
    $p = Parse-SemVer $script:currentVersionName
    $script:txtVersion.Text = "$($p[0]).$($p[1] + 1).0"
})
$btnBumpMajor.Add_Click({
    $p = Parse-SemVer $script:currentVersionName
    $script:txtVersion.Text = "$($p[0] + 1).0.0"
})

$btnGenNotes.Add_Click({
    if ($script:txtNotes.Text.Trim() -and [System.Windows.MessageBox]::Show(
        '要用 Git 提交记录替换本版草稿吗？','生成日志','YesNo','Question') -ne 'Yes') { return }
    $generated = Generate-NotesFromGit
    if ($generated) { $script:txtNotes.Text = $generated }
    else { Add-UiLog '未找到本地版本标签或新提交，保留当前草稿。' }
})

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
    $pnlSettings.Visibility = 'Collapsed'
    $script:txtElapsed.Text = '配置已保存 ✓'
})

$btnOpenReleases.Add_Click({
    $dir = Join-Path $ProjectRoot 'releases'
    if (-not (Test-Path $dir)) { New-Item -ItemType Directory -Force -Path $dir | Out-Null }
    Start-Process explorer.exe $dir
})

$btnCleanGradle.Add_Click({
    $script:txtElapsed.Text = '正在清理 Gradle 进程…'
    Set-LogExpanded $true
    Add-UiLog "[维护] 正在执行 gradle --stop 释放后台文件锁..."
    $gradleBin = 'C:\android-build\gradle-8.9\bin\gradle.bat'
    if (Test-Path $gradleBin) {
        $out = & $gradleBin --stop 2>&1
        $out | ForEach-Object { Add-UiLog ([string]$_) }
    } else {
        Add-UiLog "[维护] 未找到 $gradleBin，跳过。"
    }
    $script:txtElapsed.Text = 'Gradle 锁已清理 ✓'
})

$btnBumpOnly.Add_Click({
    $version = $script:txtVersion.Text.Trim()
    if ($version -notmatch '^\d+\.\d+(\.\d+)?$') {
        [System.Windows.MessageBox]::Show("版本号格式应为 1.2 或 1.2.3", "提示") | Out-Null
        return
    }
    $output = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File $ReleaseScript -Version $version -BumpOnly 2>&1
    $output | ForEach-Object { Add-UiLog ([string]$_) }
    Refresh-VersionInfo
    $script:txtElapsed.Text = "版本号已更新为 v$version ✓"
})

$btnCancel.Add_Click({
    $ans = [System.Windows.MessageBox]::Show(
        "确定要立即中止当前发版并清理后台子进程吗？",
        "中止发版",
        [System.Windows.MessageBoxButton]::YesNo,
        [System.Windows.MessageBoxImage]::Question
    )
    if ($ans -eq [System.Windows.MessageBoxResult]::Yes) {
        Stop-RunningProcessTree
        Add-UiLog "`r`n[用户中止] 已停止发版进程树。"
    }
})

$btnCopyMirror.Add_Click({
    if ($script:lastApkUrl) {
        $mirror = "https://gh-proxy.com/$($script:lastApkUrl)"
        [System.Windows.Clipboard]::SetText($mirror)
        $script:txtElapsed.Text = '已复制国内加速下载链 ✓'
    }
})

$btnCopyDirect.Add_Click({
    if ($script:lastApkUrl) {
        [System.Windows.Clipboard]::SetText($script:lastApkUrl)
        $script:txtElapsed.Text = '已复制 GitHub 直链 ✓'
    }
})

$btnOpenLastRelease.Add_Click({
    if ($script:lastReleaseUrl) { Start-Process $script:lastReleaseUrl }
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
    if (!$isLocal -and $buildType -ne 'release') {
        [System.Windows.MessageBox]::Show("调试包仅限本地测试。发布更新请选择 release 正式签名包。", "已停止发布") | Out-Null
        return
    }
    $repo = $script:txtRepo.Text.Trim()

    if (-not $isLocal) {
        if ([string]::IsNullOrWhiteSpace($repo) -or $repo -notmatch '^[^/\s]+/[^/\s]+$') {
            $pnlSettings.Visibility = 'Visible'
            [System.Windows.MessageBox]::Show("请先在「⚙ 发版配置」填写正确的 GitHub 仓库名（例如 S1lencelll/Bookcase）", "提示") | Out-Null
            return
        }
        if ([string]::IsNullOrWhiteSpace($script:txtToken.Password)) {
            $pnlSettings.Visibility = 'Visible'
            [System.Windows.MessageBox]::Show("请先在「⚙ 发版配置」填写 GitHub Token（仅需填一次）", "需要 GitHub Token") | Out-Null
            return
        }
    }

    Save-Config

    $script:publishedDraft = $script:txtNotes.Text
    [System.IO.File]::WriteAllText($draftPath, $script:publishedDraft, [System.Text.UTF8Encoding]::new($false))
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
    if ($script:chkSkipBuild.IsChecked) { $argList += '-SkipBuild' }

    $script:activeVersion   = $version
    $script:activeUpload    = $upload
    $script:activeNotesFile = $notesFile
    $script:activeLogFile   = $runLogFile
    $script:wasCancelled    = $false
    $script:startTime       = Get-Date
    $script:pnlSuccess.Visibility = 'Collapsed'

    $script:txtLog.Clear()
    Add-UiLog "开始发版：v$version · $buildType · $upload"
    Add-UiLog "----------------------------------------"
    Set-Stage 1 "00:00 · 更新版本号…"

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
    $script:btnBumpOnly.IsEnabled = $false
    $script:btnCleanGradle.IsEnabled = $false
    $script:btnCancel.Visibility = 'Visible'
    $script:btnRelease.Content = "打包发布中…"

    $script:timer = New-Object System.Windows.Threading.DispatcherTimer
    $script:timer.Interval = [TimeSpan]::FromMilliseconds(400)
    $script:timer.Add_Tick({
        $elapsed = (Get-Date) - $script:startTime
        $clock = "{0:mm\:ss}" -f $elapsed

        $content = Read-LogTextShared $script:activeLogFile
        if ($content -and $content.Length -gt $script:logOffset) {
            $newText = $content.Substring($script:logOffset)
            $script:logOffset = $content.Length
            $script:txtLog.AppendText($newText)
            $script:txtLog.ScrollToEnd()

            if ($newText -match '\[STAGE:4\]') { Set-Stage 4 "$clock · 正在上传 GitHub…" }
            elseif ($newText -match '\[STAGE:3\]') { Set-Stage 3 "$clock · 校验归档中…" }
            elseif ($newText -match '\[STAGE:2\]') { Set-Stage 2 "$clock · Gradle 打包中…" }
        } else {
            $cur = $script:txtElapsed.Text
            $suffix = if ($cur -match '·\s*(.+)$') { $Matches[1] } else { '执行中…' }
            $script:txtElapsed.Text = "$clock · $suffix"
        }

        if (-not $script:proc.HasExited) { return }

        $script:timer.Stop()
        $script:btnRelease.IsEnabled = $true
        $script:btnBumpOnly.IsEnabled = $true
        $script:btnCleanGradle.IsEnabled = $true
        $script:btnCancel.Visibility = 'Collapsed'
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

        if ($script:wasCancelled) {
            Set-Stage 0 "已中止 ($clock)"
            return
        }

        if ($exit -eq 0) {
            Set-Stage 5 "完成 · 耗时 $clock"
            $script:chkSkipBuild.IsChecked = $false
            Refresh-VersionInfo

            if ($script:chkAutoPush.IsChecked) {
                try {
                    & git -C $ProjectRoot add app/build.gradle.kts 2>&1 | Out-Null
                    & git -C $ProjectRoot commit -m "chore: bump version to v$($script:activeVersion)" 2>&1 | Out-Null
                    & git -C $ProjectRoot push origin main 2>&1 | Out-Null
                    Add-UiLog "[Git] 已自动推送版本号提交到 origin/main。"
                } catch {
                    Add-UiLog "[Git] 自动推送版本号失败（不影响已发布的 Release）。"
                }
            }

            if ($script:activeUpload -eq 'github') {
                if ($script:txtNotes.Text -ceq $script:publishedDraft) {
                    $script:txtNotes.Clear()
                    Add-UiLog '本版日志已发布并清空。'
                } else {
                    Add-UiLog '已保留打包期间修改的草稿。'
                }
                Save-Config
                [System.IO.File]::WriteAllText($draftPath, $script:txtNotes.Text, [System.Text.UTF8Encoding]::new($false))
                $apkM = [regex]::Match($allText, '\[APK_URL:([^\]]+)\]')
                $relM = [regex]::Match($allText, '\[RELEASE_URL:([^\]]+)\]')
                $script:lastApkUrl = if ($apkM.Success) { $apkM.Groups[1].Value.Trim() } else { '' }
                $script:lastReleaseUrl = if ($relM.Success) { $relM.Groups[1].Value.Trim() } else { "https://github.com/$($script:txtRepo.Text.Trim())/releases" }
                $script:txtSuccessInfo.Text = "✅ v$($script:activeVersion) 已发布到 GitHub！旧版手机重开即可弹窗更新"
                $script:pnlSuccess.Visibility = 'Visible'
            } else {
                $script:txtSuccessInfo.Text = "✅ v$($script:activeVersion) 本地打包完成（已保存在 releases\）"
                $script:btnCopyMirror.Visibility = 'Collapsed'
                $script:btnCopyDirect.Visibility = 'Collapsed'
                $script:btnOpenLastRelease.Visibility = 'Collapsed'
                $script:pnlSuccess.Visibility = 'Visible'
            }
        } else {
            Refresh-VersionInfo -KeepTarget
            Set-Stage 0 "失败 (exit $exit · $clock)"
            Set-LogExpanded $true
            [System.Windows.MessageBox]::Show(
                "打包或上传失败（退出码 $exit），已自动展开下方日志供排查。",
                "发版失败",
                [System.Windows.MessageBoxButton]::OK,
                [System.Windows.MessageBoxImage]::Warning
            ) | Out-Null
        }
    })
    $script:timer.Start()
})

# 关窗保护：构建进行中时防止误关留僵尸进程
$window.Add_Closing({
    param($s, $e)
    if ($script:proc -and -not $script:proc.HasExited) {
        $ans = [System.Windows.MessageBox]::Show(
            "发版仍在进行中，直接关闭将中止构建并清理后台进程。`n`n确定要退出吗？",
            "正在发版中",
            [System.Windows.MessageBoxButton]::YesNo,
            [System.Windows.MessageBoxImage]::Warning
        )
        if ($ans -ne [System.Windows.MessageBoxResult]::Yes) {
            $e.Cancel = $true
            return
        }
        Stop-RunningProcessTree
    }
    Save-Config
    [System.IO.File]::WriteAllText($draftPath, $script:txtNotes.Text, [System.Text.UTF8Encoding]::new($false))
})

$chkLocalOnly.Add_Checked({ Update-ModeState })
$chkLocalOnly.Add_Unchecked({ Update-ModeState })

$window.ShowDialog() | Out-Null
