# 星阅 · 发版台。日常使用双击「启动发版工具.bat」，自检使用 -CheckUi。
param([switch]$CheckUi, [string]$PreviewDir = '')

Add-Type -AssemblyName PresentationFramework, PresentationCore, WindowsBase

$ErrorActionPreference = 'Stop'

$ScriptDir     = Split-Path -Parent $MyInvocation.MyCommand.Path
$ProjectRoot   = Split-Path -Parent $ScriptDir
$ReleaseScript = Join-Path $ScriptDir 'release.ps1'
$ConfigFile    = Join-Path $ScriptDir 'release-config.json'
$MobileVersionFile    = Join-Path $ProjectRoot 'mobile-version.xcconfig'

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
    dualRelease   = $false
}
if (!$CheckUi -and (Test-Path $ConfigFile)) {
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
        if ($loaded.PSObject.Properties.Name -contains 'dualRelease') {
            $config.dualRelease = $loaded.dualRelease -eq $true
        }
    } catch { }
}

# UI and supporting scripts live beside the launcher.
$script:releaseDir = Join-Path $ProjectRoot 'releases'
$script:dataScript = Join-Path $ScriptDir 'ReleaseData.ps1'
. $script:dataScript
[xml]$xaml = [IO.File]::ReadAllText((Join-Path $ScriptDir 'ReleaseTool.xaml'))
$reader = New-Object System.Xml.XmlNodeReader $xaml
$window = [Windows.Markup.XamlReader]::Load($reader)
$ns = 'http://schemas.microsoft.com/winfx/2006/xaml'
foreach ($node in $xaml.SelectNodes('//*[@*]')) {
    $name = $node.GetAttribute('Name', $ns)
    if ($name -and $window.FindName($name)) {
        Set-Variable -Name $name -Value $window.FindName($name) -Scope Script
    }
}
$iconFile = Join-Path $ProjectRoot 'app\src\main\res\mipmap-xxhdpi\ic_launcher_round.png'
if (Test-Path -LiteralPath $iconFile) {
    $brandIcon.Source = [Windows.Media.Imaging.BitmapFrame]::Create([uri]$iconFile,
        [Windows.Media.Imaging.BitmapCreateOptions]::IgnoreImageCache, [Windows.Media.Imaging.BitmapCacheOption]::OnLoad)
    $window.Icon = $brandIcon.Source
} else { $brandIcon.Visibility = 'Collapsed' }
. (Join-Path $ScriptDir 'ReleaseHistory.ps1')
. (Join-Path $ScriptDir 'ReleaseMobileView.ps1')

# ---------------- 状态与工具函数 ----------------
$script:currentVersionName = '1.0.0'
$script:currentVersionCode = 1
$script:proc               = $null
$script:timer              = $null
$script:startTime          = $null
$script:activeVersion      = ''
$script:activeUpload       = 'github'
$script:activeNotesFile    = $null
$script:activeLogFile      = $null
$script:lastApkUrl         = ''
$script:lastIpaUrl         = ''
$script:lastReleaseUrl     = ''
$script:wasCancelled       = $false

function Parse-SemVer([string]$v) {
    $parts = @(($v -replace '[^0-9.]', '').Split('.') | Where-Object { $_ -ne '' })
    if (@($parts | Where-Object { $_.Length -gt 9 }).Count) { return @(0,0,0) }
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
    $retry = $script:chkSkipBuild.IsChecked
    if (!$retry -and $target -match '^\d+\.\d+(\.\d+)?$' -and (Compare-SemVer $target $script:currentVersionName) -le 0) {
        $script:txtVersionWarn.Visibility = 'Visible'
    } else {
        $script:txtVersionWarn.Visibility = 'Collapsed'
    }
}

function Refresh-VersionInfo([switch]$KeepTarget) {
    $mobileVersionContent = Get-Content $MobileVersionFile -Raw -Encoding UTF8
    $script:currentVersionName = [regex]::Match($mobileVersionContent, 'MARKETING_VERSION\s*=\s*([0-9]+(?:\.[0-9]+){1,2})').Groups[1].Value
    $script:currentVersionCode = [int]([regex]::Match($mobileVersionContent, 'CURRENT_PROJECT_VERSION\s*=\s*(\d+)').Groups[1].Value)

    $script:archiveInfo = Get-LocalArchive $script:releaseDir
    $p = Parse-SemVer $script:currentVersionName
    $suggested = "$($p[0]).$($p[1]).$($p[2] + 1)"

    $script:txtCurrent.Text = "当前 v$($script:currentVersionName) · code $($script:currentVersionCode)"
    if (!$KeepTarget) {
        $script:txtVersion.Text = if (!$script:chkSkipBuild.IsChecked) { $suggested }
            elseif ($script:archiveInfo) { $script:archiveInfo.versionName } else { $script:currentVersionName }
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

function Set-EditorPage([string]$Page) {
    $isLog = $Page -eq 'log'
    $preview = $Page -eq 'preview'
    $script:editorPanel.Visibility = if ($Page -eq 'edit') { 'Visible' } else { 'Collapsed' }
    $script:txtLog.Visibility = if ($isLog) { 'Visible' } else { 'Collapsed' }
    $script:previewPanel.Visibility = if ($preview) { 'Visible' } else { 'Collapsed' }
    $script:summaryCard.Visibility = if ($isLog) { 'Collapsed' } else { 'Visible' }
    $script:editorTitle.Text = if ($isLog) { '构建日志' } elseif ($preview) { '发布预览' } else { '更新日志' }
    $script:btnToggleLog.Visibility = $script:draftFooter.Visibility = if ($isLog) { 'Collapsed' } else { 'Visible' }
    $script:btnPreview.Content = if ($Page -eq 'edit') { '发布预览' } else { '返回编辑' }
    $script:btnLoadDraft.Visibility = $script:btnGenNotes.Visibility = $script:editorPanel.Visibility
    if ($preview) { Update-Summary }
    if ($isLog) { $script:txtLog.ScrollToEnd() }
}

function Set-LogExpanded([bool]$expanded) {
    if ($expanded) { Set-EditorPage 'log' } else { Set-EditorPage 'edit' }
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

function Save-Config([switch]$DraftOnly, [string]$Retire = '') {
    if ($CheckUi) { return }
    $script:saveTimer.Stop()
    $script:saving = $true
    try {
        $stored = if ([IO.File]::Exists($ConfigFile)) {
            [IO.File]::ReadAllText($ConfigFile) | ConvertFrom-Json
        } else { [pscustomobject]$config }
        # Preserve text added on disk, without bringing back lines deleted in the UI.
        if ([IO.File]::Exists($draftPath)) {
            $disk = [IO.File]::ReadAllText($draftPath)
            if ($disk -cne $script:lastDiskDraft) {
                $added = Remove-PublishedNotes $disk $script:lastDiskDraft
                if ($added.Trim()) { $txtNotes.Text = Merge-ReleaseDraft $txtNotes.Text $added }
            }
        }
        if ($Retire) { $txtNotes.Text = Remove-PublishedNotes $txtNotes.Text $Retire }
        $data = [ordered]@{}
        foreach ($field in $stored.PSObject.Properties) { $data[$field.Name] = $field.Value }
        if (!$DraftOnly) {
            $data.repo = $txtRepo.Text.Trim()
            $data.githubToken = $txtToken.Password.Trim()
            $data.buildType = Get-BuildTypeValue
            $data.localOnly = [bool]$chkLocalOnly.IsChecked
            $data.autoPushGit = [bool]$chkAutoPush.IsChecked
            $data.dualRelease = [bool]$chkDual.IsChecked
        }
        $data.releaseNotes = $txtNotes.Text
        Write-ReleaseFile $ConfigFile ($data | ConvertTo-Json -Depth 32)
        Write-ReleaseFile $draftPath $txtNotes.Text
        $script:lastDiskDraft = $txtNotes.Text
        $txtSaved.Text = '草稿已保存  ·  ' + (Get-Date -Format 'HH:mm')
        $script:dirty = $false
    } finally {
        $script:saving = $false
    }
}

function Update-Summary {
    $v = $txtVersion.Text.Trim()
    $local = [bool]$chkLocalOnly.IsChecked
    $package = if ((Get-BuildTypeValue) -eq 'debug') { '调试包' } else { '正式包' }
    if ($chkDual.IsChecked -and !$local) { $package = 'APK + IPA' }
    $dest = if ($local) { '仅本地' } else { $txtRepo.Text.Trim() }
    $forceText = if ($chkForce.IsChecked -and $package -ne '调试包') { '强制更新' } else { '常规更新' }
    $code = if ($chkSkipBuild.IsChecked) { $script:archiveInfo.versionCode } else { $script:currentVersionCode + 1 }
    $txtSummary.Text = "v$($script:currentVersionName) → v$v   ·   $package   ·   $forceText   ·   $dest"
    $txtSummary.ToolTip = "版本代码 $code  ·  $dest"
    $txtPreviewTitle.Text = "星阅  v$v  ·  code $code"
    $txtPreview.Text = if ($chkSkipBuild.IsChecked -and $chkDual.IsChecked -and $script:archiveInfo) {
        [string]$script:archiveInfo.releaseNotes
    } elseif ($txtNotes.Text.Trim()) { $txtNotes.Text.Trim() } else { "版本 $v" }
}

function Update-ModeState {
    $debugBuild = (Get-BuildTypeValue) -eq 'debug'
    if ($debugBuild) {
        $chkLocalOnly.IsChecked = $true
        $chkSkipBuild.IsChecked = $false
    }
    $isLocal = [bool]$chkLocalOnly.IsChecked
    $isSkip = [bool]$chkSkipBuild.IsChecked
    $chkGithub.IsEnabled = !$debugBuild
    $chkForce.IsEnabled = !$debugBuild
    $chkSkipBuild.IsEnabled = !$debugBuild
    $chkTests.IsEnabled = !$isSkip
    if ($isLocal -and $chkDual.IsChecked) { $chkDual.IsChecked = $false }
    $dual = !$isLocal -and [bool]$chkDual.IsChecked
    $chkDual.IsEnabled = !$isLocal -and !$debugBuild
    if ($dual -and $isSkip -and $script:archiveInfo) {
        $chkForce.IsEnabled = $false
        $chkForce.IsChecked = [bool]$script:archiveInfo.forceUpdate
    }
    $chkAutoPush.IsEnabled = !$isLocal -and !$dual
    $chkAutoPush.Visibility = if ($dual) { 'Collapsed' } else { 'Visible' }
    $btnMobileScreens.IsEnabled = !$script:running -and !$script:mobileWork -and $script:mobileResult.hasScreens -and $script:mobileResult.repo -eq $txtRepo.Text.Trim()
    $btnMobileDownload.IsEnabled = !$script:running -and !$script:mobileWork -and $script:mobileResult.ready -and $script:mobileResult.repo -eq $txtRepo.Text.Trim()
    $btnPreflight.ToolTip = if ($dual) { '只读核对本机环境、GitHub 主分支和工作流，不提交、不上传' } else { '只检查环境和参数，不改版本、不编译、不上传' }
    $btnBumpOnly.IsEnabled = $txtVersion.IsEnabled = $btnBumpMinor.IsEnabled = $btnBumpMajor.IsEnabled = $btnBumpPatch.IsEnabled = !$isSkip
    $txtBuildLabel.Text = if ($dual) { '双端正式版' } elseif ($debugBuild) { '调试包' } else { '正式包' }
    $txtDestination.Text = if (!$isLocal) { '仓库  ·  ' + $txtRepo.Text.Trim() } elseif ($debugBuild) {
        '输出  ·  app\build\outputs\apk\debug'
    } else { '输出  ·  releases  ·  不上传' }
    $txtDestination.ToolTip = $txtDestination.Text
    $step2.Text = if ($isSkip) { '02   跳过构建' } else { '02   测试与构建' }
    $step4.Text = if ($dual) { '04   双端发布' } elseif ($isLocal) { '04   本地完成' } else { '04   发布' }
    $btnRelease.Content = if ($isLocal -and $isSkip) { '更新归档说明' } elseif ($isLocal) { '本地打包' }
        elseif ($dual -and $isSkip) { '续传双端版本' } elseif ($dual) { '打包并发布双端' }
        elseif ($isSkip) { '上传归档包' } else { '打包并发布' }
    $txtArchive.Text = if ($dual -and !$isSkip) { '先提交版本号，等两端通过后再发布。' }
        elseif ($dual -and $script:archiveInfo) { "续传 v$($script:archiveInfo.versionName) · 沿用归档说明和更新策略" }
        elseif ($debugBuild) { '调试包仅供本地测试' } elseif ($script:archiveInfo) {
        "可重用  ·  v$($script:archiveInfo.versionName)  ·  $(Format-ApkSize $script:archiveInfo.apkSizeBytes)"
    } else { '未找到匹配的归档包，可在设置中补归档' }
    $btnRelease.IsEnabled = !$isSkip -or [bool]$script:archiveInfo
    Update-Summary
}

function Merge-ReleaseDraft([string]$text, [string]$incoming) {
    $lines = [Collections.Generic.List[string]]::new()
    foreach ($line in (($text.Trim() + "`n" + $incoming.Trim()) -split '\r?\n')) {
        if ($line.Trim() -and !$lines.Contains($line.Trim())) { $lines.Add($line.Trim()) }
    }
    return ($lines -join "`r`n")
}

function Set-OperationState([bool]$active) {
    $script:running = $active
    foreach ($control in @($script:chkDual,$script:btnMobileDownload,$script:btnMobileScreens,$script:btnToggleSettings,$script:chkGithub,$script:btnPreflight,$script:btnArchive,$script:chkSkipBuild,$script:chkLocalOnly,
            $script:chkForce,$script:chkAutoPush,$script:chkTests,$script:txtVersion,$script:cmbBuildType,
            $script:txtRepo,$script:txtToken,$script:btnBumpPatch,$script:btnBumpMinor,$script:btnBumpMajor,
            $script:btnSaveConfig,$script:btnCleanGradle,$script:btnBumpOnly,$script:btnRelease)) {
        $control.IsEnabled = !$active
    }
    if (!$active) {
        Update-ModeState
        if ($script:dirty -and !$CheckUi) { $script:saveTimer.Start() }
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
$script:lastDiskDraft = ''
$txtNotes.Text = $config.releaseNotes
if (!$CheckUi -and (Test-Path -LiteralPath $draftPath)) {
    $fileDraft = [IO.File]::ReadAllText($draftPath)
    $script:lastDiskDraft = $fileDraft
    if ($fileDraft.Trim() -and $fileDraft.Trim().Replace("`r","") -cne $config.releaseNotes.Trim().Replace("`r","")) {
        $txtNotes.Text = Merge-ReleaseDraft $config.releaseNotes $fileDraft
    }
}
$window.FindName('btnLoadDraft').Add_Click({
    if (Test-Path -LiteralPath $draftPath) {
        $txtNotes.Text = Merge-ReleaseDraft $txtNotes.Text ([IO.File]::ReadAllText($draftPath))
        $txtElapsed.Text = '已合并未重复的更新条目'
    }
})
$saveTimer = [Windows.Threading.DispatcherTimer]::new()
$saveTimer.Interval = [TimeSpan]::FromMilliseconds(900)
$saveTimer.Add_Tick({
    $script:saveTimer.Stop()
    if ($script:running) { return }
    try { Save-Config -DraftOnly }
    catch { $txtSaved.Text = '草稿保存失败，请检查文件权限' }
})
function Update-DraftState {
    $n = @($txtNotes.Text -split '\r?\n' | Where-Object { $_.Trim() }).Count
    $txtDraftState.Text = "$n 行  ·  $($txtNotes.Text.Trim().Length) 字"
    $txtHint.Visibility = if (!$txtNotes.Text) { 'Visible' } else { 'Collapsed' }
}
Update-DraftState
$txtNotes.Add_TextChanged({
    Update-DraftState
    Update-Summary
    if ($script:saving -or $CheckUi) { return }
    $script:dirty = $true
    $txtSaved.Text = if ($script:running) { '本次内容已锁定，新编辑将在任务结束后保存' } else { '正在保存…' }
    $script:saveTimer.Stop()
    if (!$script:running) { $script:saveTimer.Start() }
})
$btnPreview.Add_Click({
    if ($editorPanel.Visibility -eq 'Visible') { Set-EditorPage 'preview' } else { Set-EditorPage 'edit' }
})
$btnCloseSuccess.Add_Click({ $pnlSuccess.Visibility = 'Collapsed' })
$chkForce.Add_Checked({ Update-Summary })
$chkForce.Add_Unchecked({ Update-Summary })
Set-Stage 0
Update-ModeState

function Open-ReleaseSettings {
    if ($pnlSettings.Visibility -eq 'Visible') { return }
    $script:previousRepo = $txtRepo.Text
    $script:previousBuild = $cmbBuildType.SelectedIndex
    $script:previousPassword = $txtToken.SecurePassword.Copy()
    $pnlSettings.Visibility = 'Visible'
    $workspace.IsEnabled = $false
    [void]$txtRepo.Focus()
}
function Close-ReleaseSettings([switch]$Apply) {
    if ($pnlSettings.Visibility -ne 'Visible') { return }
    if (!$Apply) {
        $txtRepo.Text = $script:previousRepo
        $cmbBuildType.SelectedIndex = $script:previousBuild
        $txtToken.Password = [Net.NetworkCredential]::new('', $script:previousPassword).Password
    }
    $script:previousPassword.Dispose()
    $pnlSettings.Visibility = 'Collapsed'
    $workspace.IsEnabled = $true
}

# ---------------- 按钮事件 ----------------
$txtVersion.Add_TextChanged({ Update-VersionWarning; Update-Summary })
$chkSkipBuild.Add_Checked({
    # 上次构建可能已经写入新版本号，不能沿用窗口启动时的旧值。
    Refresh-VersionInfo
    Update-ModeState
})
$chkSkipBuild.Add_Unchecked({
    Refresh-VersionInfo
    Update-ModeState
})

$btnToggleSettings.Add_Click({ Open-ReleaseSettings })
$btnCloseSettings.Add_Click({ Close-ReleaseSettings })
$window.Add_PreviewKeyDown({
    param($sender, $e)
    if ($e.Key -eq 'Escape') {
        if ($pnlQr.Visibility -eq 'Visible') { Close-InstallQr; $e.Handled = $true }
        elseif ($pnlSettings.Visibility -eq 'Visible') { Close-ReleaseSettings; $e.Handled = $true }
        elseif ($releasePage.Visibility -eq 'Visible') { Set-EditorPage 'edit' }
    }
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
    $generated = Generate-NotesFromGit
    if ($generated) { $script:txtNotes.Text = Merge-ReleaseDraft $script:txtNotes.Text $generated }
    else { Add-UiLog '未找到本地版本标签或新提交，保留当前草稿。' }
})

$btnGetToken.Add_Click({
    Start-Process "https://github.com/settings/personal-access-tokens/new"
})

$btnOpenGithub.Add_Click({
    $repo = $script:txtRepo.Text.Trim()
    if ([string]::IsNullOrWhiteSpace($repo)) { $repo = 'S1lencelll/Bookcase' }
    Start-Process "https://github.com/$repo/releases"
})

$btnSaveConfig.Add_Click({
    if (!(Test-ReleaseRepo $txtRepo.Text.Trim())) {
        [Windows.MessageBox]::Show('请填写正确的 GitHub 仓库名，例如 owner/repo。','发版设置') | Out-Null
        return
    }
    try {
        Update-ModeState
        Save-Config
        Close-ReleaseSettings -Apply
        if ($navHistory.IsChecked) { Read-History }
        $script:mobileResult = $null
        if ($navMobile.IsChecked) { Start-MobileQuery }
        $txtElapsed.Text = '配置已保存'
    } catch { [Windows.MessageBox]::Show('未能写入配置，请检查配置文件格式和写入权限。','发版设置') | Out-Null }
})

$btnOpenReleases.Add_Click({
    $dir = Join-Path $ProjectRoot 'releases'
    if (-not (Test-Path $dir)) { New-Item -ItemType Directory -Force -Path $dir | Out-Null }
    Start-Process explorer.exe $dir
})

$btnCleanGradle.Add_Click({
    Close-ReleaseSettings
    $navRelease.IsChecked = $true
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
    $script:txtElapsed.Text = if ((Test-Path $gradleBin) -and $LASTEXITCODE -eq 0) { 'Gradle 已停止' } else { '请检查构建日志' }
})

$btnBumpOnly.Add_Click({
    Close-ReleaseSettings
    $navRelease.IsChecked = $true
    $version = $script:txtVersion.Text.Trim()
    if ($version -notmatch '^\d+\.\d+(\.\d+)?$') {
        [System.Windows.MessageBox]::Show("版本号格式应为 1.2 或 1.2.3", "提示") | Out-Null
        return
    }
    $output = & powershell.exe -NoProfile -ExecutionPolicy Bypass -File $ReleaseScript -Version $version -BumpOnly 2>&1
    $bumpCode = $LASTEXITCODE
    $output | ForEach-Object { Add-UiLog ([string]$_) }
    if ($bumpCode -ne 0) { Set-LogExpanded $true; $script:txtElapsed.Text = '版本号修改失败'; return }
    Refresh-VersionInfo
    Update-ModeState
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

$btnPreflight.Add_Click({ Start-ReleaseTask -CheckOnly })
$btnArchive.Add_Click({
    if ([System.Windows.MessageBox]::Show('将校验当前工程已构建的正式包，写入 releases 目录和 version.json。已有同名归档会被替换。继续吗？','本地补归档','YesNo','Question') -eq 'Yes') {
        Close-ReleaseSettings
        $navRelease.IsChecked = $true
        Start-ReleaseTask -ArchiveOnly
    }
})
$btnRelease.Add_Click({ Start-ReleaseTask })

function Start-ReleaseTask([switch]$CheckOnly, [switch]$ArchiveOnly) {
    if ($script:running) { return }
    if ($script:mobileWork.Operation -eq 'download') {
        [void][Windows.MessageBox]::Show('请等 IPA 下载结束，再启动新的发版任务。','下载中')
        return
    }

    Refresh-VersionInfo -KeepTarget
    $version = if ($ArchiveOnly) { $script:currentVersionName } else { $script:txtVersion.Text.Trim() }
    if ($version -notmatch '^\d+\.\d+(\.\d+)?$') {
        [System.Windows.MessageBox]::Show("版本号格式应为 1.2 或 1.2.3", "提示") | Out-Null
        return
    }

    $isLocal = $ArchiveOnly -or [bool]$script:chkLocalOnly.IsChecked
    $upload = if ($isLocal) { 'local' } else { 'github' }
    $buildType = if ($ArchiveOnly) { 'release' } else { Get-BuildTypeValue }
    if (!$isLocal -and $buildType -ne 'release') {
        [System.Windows.MessageBox]::Show("调试包仅限本地测试。发布更新请选择 release 正式签名包。", "已停止发布") | Out-Null
        return
    }
    $repo = $script:txtRepo.Text.Trim()
    if (!(Test-ReleaseRepo $repo)) {
        if ($isLocal) { $repo = 'S1lencelll/Bookcase' }
        else {
            Open-ReleaseSettings
            [System.Windows.MessageBox]::Show('仓库名应为 owner/repo，只能使用字母、数字、点、下划线和短横线。','检查仓库名') | Out-Null
            return
        }
    }

    if (-not $isLocal) {
        if ([string]::IsNullOrWhiteSpace($script:txtToken.Password) -and !$env:GITHUB_TOKEN -and !(Get-Command gh -ErrorAction SilentlyContinue)) {
            Open-ReleaseSettings
            [System.Windows.MessageBox]::Show("请先在「发版设置」填写 GitHub Token（仅需填一次）", "需要 GitHub Token") | Out-Null
            return
        }
    }

    $dual = !$isLocal -and [bool]$script:chkDual.IsChecked
    if ($dual -and !$CheckOnly) {
        $message = "即将向 $repo 发布 v$version。`n`n工具会提交并推送 mobile-version.xcconfig 到 main，等待两端的 Actions 检查完成，再公开正式 APK、未签名 IPA 和更新清单。`n`n中止本地任务不会撤销已推送的版本提交或已创建的草稿。确定继续吗？"
        if ($script:chkSkipBuild.IsChecked) {
            $message = "继续向 $repo 发布双端 v$version。将沿用上次归档的更新说明和强制更新选项，之后新增的日志会保留。`n`n确认继续吗？"
        }
        if ([Windows.MessageBox]::Show($message, '确认双端发布', 'YesNo','Question','No') -ne 'Yes') { return }
    }
    if (!$CheckOnly) {
        try { Save-Config }
        catch { [Windows.MessageBox]::Show('草稿或配置保存失败，已停止发布。','发版设置') | Out-Null; return }
    }
    $script:activeRepo = $repo
    $script:isCheck = [bool]$CheckOnly
    $script:isArchive = [bool]$ArchiveOnly
    $script:activeBuild = $buildType
    $script:activeDual = $dual
    $script:activePush = (!$dual -and !$isLocal -and !$CheckOnly -and [bool]$script:chkAutoPush.IsChecked)
    $script:publishedDraft = if ($dual -and $script:chkSkipBuild.IsChecked) { [string]$script:archiveInfo.releaseNotes }
        else { $script:txtNotes.Text }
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
    if ($script:chkForce.IsChecked -and $buildType -eq 'release') { $argList += '-ForceUpdate' }
    if ($dual) { $argList += '-Dual' }
    if ($CheckOnly) { $argList += '-CheckOnly' }
    if ($ArchiveOnly) { $argList += '-ArchiveOnly' }
    elseif ($script:chkSkipBuild.IsChecked) { $argList += '-SkipBuild' }
    elseif ($script:chkTests.IsChecked) { $argList += '-RunTests' }

    $script:activeVersion   = $version
    $script:activeUpload    = $upload
    $script:activeNotesFile = $notesFile
    $script:activeLogFile   = $runLogFile
    $script:wasCancelled    = $false
    $script:startTime       = Get-Date
    $script:pnlSuccess.Visibility = 'Collapsed'

    $script:btnIpaSuccessQr.Visibility = 'Collapsed'
    $script:lastIpaUrl = ''

    $script:txtLog.Clear()
    if (!$CheckOnly) { Set-EditorPage 'edit' }
    $task = if ($dual -and $CheckOnly) { '双端预检' } elseif ($dual) { '双端发布' } elseif ($CheckOnly) { '本地预检' } elseif ($ArchiveOnly) { '本地补归档' } else { '开始发版' }
    Add-UiLog "$task · v$version · $buildType · $upload"
    Add-UiLog "----------------------------------------"
    Set-Stage 1 "00:00 · $task…"
    if ($CheckOnly) { Set-LogExpanded $true }

    # Launch the command interpreter directly. File associations for temporary
    # .bat files can otherwise block Start-Process before the timer even starts.
    $command = '/d /v:off /s /c "powershell.exe ' + ($argList -join ' ') + ' > "' + $runLogFile + '" 2>&1"'
    $script:logOffset = 0
    $previousToken = $env:GITHUB_TOKEN
    try {
        if ($CheckOnly -and !$isLocal -and $script:txtToken.Password.Trim()) { $env:GITHUB_TOKEN = $script:txtToken.Password.Trim() }
        $script:proc = Start-Process -FilePath $env:ComSpec -ArgumentList $command -WindowStyle Hidden -PassThru
    } catch {
        Remove-Item -LiteralPath $notesFile -Force -ErrorAction SilentlyContinue
        Set-Stage 0 '启动失败，请检查 PowerShell'
        if ($CheckUi) { throw }
        return
    } finally {
        $env:GITHUB_TOKEN = $previousToken
    }
    Set-OperationState $true

    $script:btnRelease.IsEnabled = $false
    $script:btnBumpOnly.IsEnabled = $false
    $script:btnCleanGradle.IsEnabled = $false
    $script:btnCancel.Visibility = 'Visible'
    $script:btnRelease.Content = "$task…"

    $script:timer = New-Object System.Windows.Threading.DispatcherTimer
    $script:timer.Interval = [TimeSpan]::FromMilliseconds(400)
    $script:timer.Add_Tick({
        $elapsed = (Get-Date) - $script:startTime
        $clock = $elapsed.ToString($(if ($elapsed.TotalHours -ge 1) { "h\:mm\:ss" } else { "mm\:ss" }))

        $content = Read-LogTextShared $script:activeLogFile
        if ($content -and $content.Length -gt $script:logOffset) {
            $newText = $content.Substring($script:logOffset)
            $script:logOffset = $content.Length
            $script:txtLog.AppendText($newText)
            $script:txtLog.ScrollToEnd()

            if ($script:activeDual -and $newText -match '\[STAGE:4\] 等待') {
                Set-Stage 4 "$clock · 等待双端构建…"
                $script:mobileResult = $null
                if ($navMobile.IsChecked) { Start-MobileQuery }
            } elseif ($newText -match '\[STAGE:4\]') { Set-Stage 4 "$clock · 正在上传 GitHub…" }
            elseif ($newText -match '\[STAGE:3\]') { Set-Stage 3 "$clock · 校验归档中…" }
            elseif ($content.LastIndexOf('[STAGE:TEST]') -gt $content.LastIndexOf('[STAGE:2]')) { Set-Stage 2 "$clock · 正在跑单元测试…" }
            elseif ($newText -match '\[STAGE:2\]') { Set-Stage 2 "$clock · Gradle 打包中…" }
        } else {
            $cur = $script:txtElapsed.Text
            $suffix = if ($cur -match '·\s*(.+)$') { $Matches[1] } else { '执行中…' }
            $script:txtElapsed.Text = "$clock · $suffix"
        }

        if (-not $script:proc.HasExited) { return }

        $script:timer.Stop()
        Set-OperationState $false
        $script:btnCancel.Visibility = 'Collapsed'
        Update-ModeState

        $exit = $script:proc.ExitCode
        $allText = Read-LogTextShared $script:activeLogFile
        if ($allText -and $allText.Length -gt $script:logOffset) {
            $script:txtLog.AppendText($allText.Substring($script:logOffset))
            $script:txtLog.ScrollToEnd()
        }

        Remove-Item $script:activeNotesFile -Force -ErrorAction SilentlyContinue
        Remove-Item $script:activeLogFile -Force -ErrorAction SilentlyContinue

        if ($script:wasCancelled) {
            Refresh-VersionInfo -KeepTarget
            Update-ModeState
            Set-Stage 0 "已中止 ($clock)"
            return
        }

        if ($script:isCheck) {
            Set-LogExpanded $true
            if ($exit -eq 0 -and $allText.Contains('[CHECK_OK]')) {
                Set-Stage 0 "预检通过 · $clock"
                $script:prgBuild.Value = 100
            } else { Set-Stage 0 "预检未通过 · 请查看日志" }
            return
        }

        if ($exit -eq 0) {
            Set-Stage 5 "完成 · 耗时 $clock"
            $script:chkSkipBuild.IsChecked = $false
            Refresh-VersionInfo
            Update-ModeState

            if ($script:activePush) {
                try {
                    $branch = & git -C $ProjectRoot branch --show-current
                    if ($LASTEXITCODE -ne 0 -or $branch -ne 'main') { throw '当前分支不是 main，未推送。' }
                    & git -C $ProjectRoot commit --only -m "chore: bump version to v$($script:activeVersion)" -- mobile-version.xcconfig 2>&1 | Out-Null
                    if ($LASTEXITCODE -ne 0) { throw '未生成版本提交。' }
                    & git -C $ProjectRoot push origin main 2>&1 | Out-Null
                    if ($LASTEXITCODE -ne 0) { throw '未推送。' }
                    Add-UiLog "[Git] 已自动推送版本号提交到 origin/main。"
                } catch {
                    Add-UiLog "[Git] 自动推送版本号失败（不影响已发布的 Release）。"
                }
            }

            if ($script:activeUpload -eq 'github') {
                $script:btnCopyMirror.Visibility = 'Visible'
                $script:btnCopyDirect.Visibility = 'Visible'
                $script:btnOpenLastRelease.Visibility = 'Visible'
                try {
                    Save-Config -Retire $script:publishedDraft
                    Add-UiLog '已清理本次发布的条目，保留其他草稿。'
                } catch { Add-UiLog '发布成功，但草稿未能同步，请核对更新日志。' }
                $apkM = [regex]::Match($allText, '\[APK_URL:([^\]]+)\]')
                $relM = [regex]::Match($allText, '\[RELEASE_URL:([^\]]+)\]')
                $script:lastApkUrl = if ($apkM.Success) { $apkM.Groups[1].Value.Trim() } else { '' }
                $script:lastReleaseUrl = if ($relM.Success) { $relM.Groups[1].Value.Trim() } else { "https://github.com/$($script:txtRepo.Text.Trim())/releases" }
                $script:btnSuccessQr.Visibility = if (Test-ApkLink $script:lastApkUrl $script:activeRepo) { 'Visible' } else { 'Collapsed' }
                if ($script:activeDual -and $allText -match '\[IPA_URL:([^\]]+)\]') {
                    $link = $Matches[1].Trim()
                    if (Test-IpaLink $link $script:activeRepo "v$($script:activeVersion)") {
                        $script:lastIpaUrl = $link
                        $script:btnIpaSuccessQr.Visibility = 'Visible'
                    }
                }
                $script:txtSuccessInfo.Text = if ($script:activeDual) { "v$($script:activeVersion) · APK 和 IPA 已发布" }
                    else { "v$($script:activeVersion) 已发布到 GitHub" }
                $script:pnlSuccess.Visibility = 'Visible'
            } else {
                $script:txtSuccessInfo.Text = if ($script:activeBuild -eq 'debug') {
                    "调试包已生成 · app\build\outputs\apk\debug"
                } elseif ($script:isArchive) { "v$($script:activeVersion) 签名已校验，已补归档至 releases\" }
                else { "v$($script:activeVersion) 本地归档已就绪 · releases\" }
                $script:btnSuccessQr.Visibility = 'Collapsed'
                $script:btnCopyMirror.Visibility = 'Collapsed'
                $script:btnCopyDirect.Visibility = 'Collapsed'
                $script:btnOpenLastRelease.Visibility = 'Collapsed'
                $script:pnlSuccess.Visibility = 'Visible'
            }
            if ($navHistory.IsChecked) { Read-History }
            if ($script:activeUpload -eq 'github') { Start-HistoryRefresh }
        } else {
            Refresh-VersionInfo -KeepTarget
            Update-ModeState
            Set-Stage 0 "失败 (exit $exit · $clock)"
            Set-LogExpanded $true
            $advice = if ($script:activeDual -and (Test-Path -LiteralPath (Join-Path $script:releaseDir ".paired-v$($script:activeVersion).json"))) {
                $script:chkSkipBuild.IsChecked = $true
                '双端归档已保留。请在「双端构建」查看进度，修复后可选择「续传双端版本」。'
            } elseif (!$script:activeDual -and $allText.Contains("[ARCHIVED:$($script:activeVersion)]") -and $script:activeUpload -eq 'github') {
                $script:chkSkipBuild.IsChecked = $true
                '正式包已验证。已选中「重用已归档包」，排查网络或仓库权限后可直接重传。'
            } elseif ($allText.Contains('[ROLLBACK]')) { '已还原原版本号，修复构建错误后可重试。' }
            else { '已展开日志。若构建已成功，点击「补归档」可校验本地正式包。' }
            [System.Windows.MessageBox]::Show(
                "操作失败（退出码 $exit）。$advice",
                "发版失败",
                [System.Windows.MessageBoxButton]::OK,
                [System.Windows.MessageBoxImage]::Warning
            ) | Out-Null
        }
    })
    $script:timer.Start()
}

# 关窗保护：构建进行中时防止误关留僵尸进程
$window.Add_Closing({
    param($s, $e)
    if ($CheckUi) { return }
    if ($script:running -and $script:proc.HasExited) { $e.Cancel = $true; return }
    if ($script:running) {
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
    Close-ReleaseSettings
    try { Save-Config } catch {
        if ([Windows.MessageBox]::Show('草稿保存失败，仍要退出吗？','保存草稿','YesNo','Warning') -ne 'Yes') { $e.Cancel = $true; return }
    }
    $script:mobileRefresh.Stop()
    Stop-MobileQuery
    if ($script:statsWork) {
        $script:statsTimer.Stop()
        [void]$script:statsWork.BeginStop($null, $null)
    }
})

$chkLocalOnly.Add_Checked({ Update-ModeState })
$chkLocalOnly.Add_Unchecked({ Update-ModeState })

function Export-UiCheck([string]$Name, [int]$Width = 1044, [int]$Height = 712) {
    if (!$PreviewDir) { return }
    $folder = [IO.Directory]::CreateDirectory($PreviewDir)
    $appRoot.Measure([Windows.Size]::new($Width, $Height))
    $appRoot.Arrange([Windows.Rect]::new(0, 0, $Width, $Height))
    $appRoot.UpdateLayout()
    $window.Dispatcher.Invoke([action]{}, [Windows.Threading.DispatcherPriority]::Background)
    $bitmap = [Windows.Media.Imaging.RenderTargetBitmap]::new($Width, $Height, 96, 96, [Windows.Media.PixelFormats]::Pbgra32)
    $bitmap.Render($appRoot)
    Save-Png $bitmap (Join-Path $folder.FullName "$Name.png")
}

if ($CheckUi) {
    $txtNotes.Text = "1. 书架分组与移至分组支持快速选择。`r`n2. 优化夜间阅读背景与置顶书籍标记。`r`n3. 人物概况汇总已读章节，保留原有阅读进度。"
    Export-UiCheck 'prepare'
    Export-UiCheck 'compact' 894 600
    $chkDual.IsChecked = $true
    if ($chkAutoPush.IsEnabled -or $btnRelease.Content -ne '打包并发布双端') { throw '双端模式冲突' }
    Export-UiCheck 'paired'
    $pnlSuccess.Visibility = $btnIpaSuccessQr.Visibility = 'Visible'
    $txtSuccessInfo.Text = 'v2.6.0 · APK 和 IPA 已发布'
    Export-UiCheck 'paired-success' 894 600
    $pnlSuccess.Visibility = $btnIpaSuccessQr.Visibility = 'Collapsed'
    $navMobile.IsChecked = $true
    Show-MobileSnapshot ([pscustomobject]@{revision='12345678' * 5; repo='example/reader'; versionName='2.6.0';versionCode=70;android='success';ios='in_progress';iosStep='界面测试与截图';paired='waiting';ready=$false})
    if ($btnMobileDownload.IsEnabled -or $btnMobileScreens.IsEnabled -or $releasePage.Visibility -eq 'Visible') { throw '不能下载尚未通过的 IPA' }
    if ($txtIosStep.Text -ne '界面测试与截图') { throw 'iOS 阶段未展示' }
    Export-UiCheck 'mobile-compact' 894 600
    Show-MobileSnapshot ([pscustomobject]@{revision='12345678' * 5; repo='example/reader';runId=10;versionName='2.6.0';versionCode=70;android='success';ios='in_progress';macWait=5;macRun=900;iosStep='启动 iPhone 模拟器';iosStepSeconds=134;paired='waiting';ready=$false})
    if ($txtIosStep.Text -notlike '*2 分 14 秒' -or $txtIosStep.ToolTip -notlike '*15 分*' -or $txtMobileHint.Text -notlike '*自动重试*') { throw '启动与编译计时不应混用' }
    Export-UiCheck 'mac-boot' 894 600
    $parts = [pscustomobject]@{
        simulator=[pscustomobject]@{ios='success';macWait=5;macRun=821}
        device=[pscustomobject]@{ios='in_progress';macWait=11;macRun=904;iosStep='编译并校验真机包';iosStepSeconds=807}
    }
    Show-MobileSnapshot ([pscustomobject]@{revision='12345678' * 5; repo='example/reader';runId=11;versionName='2.6.0';versionCode=70;android='success';ios='in_progress';iosParts=$parts;iosFocus='device';macWait=11;macRun=904;iosStep='编译并校验真机包';iosStepSeconds=807;paired='waiting';ready=$false;hasScreens=$true})
    if ($txtMobileHint.Text -notlike '*模拟器 已通过*真机包 编译*' -or $txtIosStep.ToolTip -notlike '*13 分 41 秒*15 分 04 秒*' -or $btnMobileDownload.IsEnabled -or !$btnMobileScreens.IsEnabled) { throw '两台 Mac 的进度或附件不可混用' }
    Export-UiCheck 'mobile-parallel'
    Show-MobileSnapshot ([pscustomobject]@{revision='12345678' * 5; repo='example/reader';runId=9;versionName='2.6.0';versionCode=70;android='success';ios='queued';macWait=366;paired='waiting';ready=$false})
    if ($txtIosStep.Text -notlike '*6 分 06 秒*' -or $txtMobileHint.Text -notlike '*尚未开始*') { throw '排队被计入了编译时长' }
    Export-UiCheck 'mac-queue' 894 600
    Show-MobileSnapshot ([pscustomobject]@{revision='12345678' * 5; repo='example/reader'; versionName='2.6.0';versionCode=70;android='success';ios='success';macWait=420;macRun=2393;paired='success';ready=$true;hasScreens=$true})
    if (!$btnMobileDownload.IsEnabled -or !$btnMobileScreens.IsEnabled) { throw '双端包或截图状态错误' }
    Export-UiCheck 'mobile'
    $navRelease.IsChecked = $true
    $chkLocalOnly.IsChecked = $true
    if ($chkDual.IsEnabled -or $chkDual.IsChecked) { throw '本地构建不应触发双端发版' }
    $chkGithub.IsChecked = $true
    Open-ReleaseSettings
    Export-UiCheck 'settings'
    Close-ReleaseSettings
    Set-EditorPage 'preview'
    if ($txtPreview.Text -cne $txtNotes.Text -or !$txtSummary.Text.Contains($txtVersion.Text)) { throw '发布预览未同步。' }
    Set-EditorPage 'edit'
    $navHistory.IsChecked = $true
    Export-UiCheck 'history'
    Export-UiCheck 'compare-compact' 894 600
    if ($lstVersions.Items.Count -gt 1 -and $lstVersions.SelectedItem.Tag -eq $cmbBase.SelectedItem.Tag) { throw '历史版本选择错误。' }
    if ($cmbBase.Items.Count -gt 1) {
        $cmbBase.SelectedIndex = $cmbBase.Items.Count - 1
        if (!$txtLeftHeading.Text.StartsWith($cmbBase.SelectedItem.Tag) -or !$txtSizeDelta.Text.Contains('→')) { throw '切换对比版后视图未更新。' }
        $cmbBase.SelectedIndex = 0
    }
    if ($PreviewDir -and $lstVersions.Items.Count -gt 1 -and ($txtReleaseNotes.ActualHeight -lt 60 -or $txtBaseNotes.ActualHeight -lt 60)) {
        throw '紧凑视图没有为更新说明留出空间。'
    }
    if ($btnHistoryQr.IsEnabled) {
        Show-InstallQr $lstVersions.SelectedItem.Url $lstVersions.SelectedItem.Tag $txtRepo.Text
    } else {
        Show-InstallQr 'https://github.com/example/reader/releases/download/v1.0.0/StarReader-v1.0.0.apk' 'v1.0.0' 'example/reader'
    }
    if (!$qrImage.Source -or $pnlQr.Visibility -ne 'Visible') { throw '二维码未生成。' }
    Export-UiCheck 'qr'
    if ($PreviewDir) { Save-Png $qrImage.Source (Join-Path $PreviewDir 'download.png') }
    Close-InstallQr
    $historyIos.IsChecked = $true
    if ($totalLabel.Text -notlike '*IPA*') { throw '历史统计未切换为 iOS' }
    Show-InstallQr 'https://github.com/example/reader/releases/download/v1.0.0/StarReader-v1.0.0-unsigned.ipa' 'v1.0.0' 'example/reader'
    if (!$txtQrHint.Text.Contains('个人签名') -or !$script:qrName.Contains('IPA')) { throw 'iOS 下载码提示缺失' }
    Export-UiCheck 'ipa-qr'
    Close-InstallQr
    $historyApk.IsChecked = $true
    $navRelease.IsChecked = $true
    $txtNotes.Clear()
    if (!$btnPreflight -or !$btnArchive -or !$chkTests) { throw '发版检查控件加载失败。' }
    if ((Merge-ReleaseDraft "已有`n保留" "保留`n新增") -cne "已有`r`n保留`r`n新增") { throw '合并草稿失败。' }
    $cmbBuildType.SelectedIndex = 1
    Update-ModeState
    if (!$chkLocalOnly.IsChecked -or $chkGithub.IsEnabled -or $chkSkipBuild.IsEnabled) { throw '调试版发布限制失效。' }
    $cmbBuildType.SelectedIndex = 0
    Update-ModeState
    $chkGithub.IsChecked = $true
    if ($chkLocalOnly.IsChecked -or !$chkAutoPush.IsEnabled) { throw '发布模式切换失败。' }
    $chkLocalOnly.IsChecked = $true
    $chkSkipBuild.IsChecked = $true
    if ($chkTests.IsEnabled -or $chkAutoPush.IsEnabled -or $txtVersion.Text -ne $(if ($archiveInfo) { $archiveInfo.versionName } else { $currentVersionName })) { throw '重传模式状态错误。' }
    $chkSkipBuild.IsChecked = $false
    if (!$chkTests.IsEnabled -or $txtVersion.Text -eq $currentVersionName) { throw '版本建议错误。' }
    Set-OperationState $true
    if ($btnRelease.IsEnabled -or $txtVersion.IsEnabled -or !$txtNotes.IsEnabled) { throw '运行时控件状态错误。' }
    Set-OperationState $false
    if (!$btnRelease.IsEnabled) { throw '控件未恢复。' }
    $original = (Get-FileHash -LiteralPath $MobileVersionFile).Hash
    Start-ReleaseTask -CheckOnly
    $deadline = [DateTime]::UtcNow.AddMinutes(2)
    while ($script:timer.IsEnabled -and [DateTime]::UtcNow -lt $deadline) {
        $window.Dispatcher.Invoke([action]{}, [System.Windows.Threading.DispatcherPriority]::Background)
        Start-Sleep -Milliseconds 75
    }
    if ($script:timer.IsEnabled -or $script:running -or !$txtElapsed.Text.Contains('预检通过') -or !$txtLog.Text.Contains('[CHECK_OK]') -or !(Get-FileHash -LiteralPath $MobileVersionFile).Hash.Equals($original)) {
        throw '本地预检或异步任务回收失败。'
    }
    Export-UiCheck 'preflight'
    Write-Output 'WPF preview, comparison, QR, release modes, preflight and retry checks passed.'
    return
}
if ($config.dualRelease -and $chkDual.IsEnabled) {
    $chkDual.IsChecked = $true
    if ($script:archiveInfo) {
        $pending = Read-ReleaseJson (Join-Path $script:releaseDir ".paired-v$($script:archiveInfo.versionName).json")
        if ($pending -and !$pending.published -and $pending.repo -eq $config.repo -and
            $pending.version -eq $script:currentVersionName -and $pending.code -eq $script:currentVersionCode -and
            $pending.apk -eq $script:archiveInfo.sha256) {
            $chkSkipBuild.IsChecked = $true
            $txtElapsed.Text = '发现未完成的双端归档，可继续上传'
        }
    }
}
$window.ShowDialog() | Out-Null
