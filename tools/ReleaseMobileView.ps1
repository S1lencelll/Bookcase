# WPF 只负责读取状态、预览截图、下载已校验的真机包。发布动作始终走 release.ps1。
. (Join-Path $PSScriptRoot 'ReleaseMobile.ps1')
$script:mobileWork = $null
$script:mobileResult = $null
$script:mobileTimer = [Windows.Threading.DispatcherTimer]::new()
$script:mobileTimer.Interval = [TimeSpan]::FromMilliseconds(250)

# 只在双端页面可见且构建未结束时刷新。无令牌时按 GitHub 匿名配额降低频率。
$script:mobileRefresh = [Windows.Threading.DispatcherTimer]::new()
$script:mobileRefresh.Add_Tick({
    $script:mobileRefresh.Stop()
    if ($navMobile.IsChecked -and $window.IsVisible -and $window.WindowState -ne 'Minimized' -and
        !$script:mobileWork -and $pnlSettings.Visibility -ne 'Visible') { Start-MobileQuery -Quiet }
})

function Set-MobileJob($Label, $Dot, [string]$State) {
    $Label.Text = switch ($State) {
        'success'     { '已通过' }
        'failure'     { '未通过' }
        'cancelled'   { '已取消' }
        'timed_out'   { '已超时' }
        'skipped'     { '已跳过' }
        'in_progress' { '进行中' }
        'queued'      { '排队中' }
        'pending'     { '排队中' }
        'starting'    { '正在查询' }
        'error'       { '查询失败' }
        default       { '等待运行' }
    }
    $color = if ($State -eq 'success') { '#128466' }
        elseif ($State -in 'failure','timed_out','error') { '#BB385E' }
        elseif ($State -in 'queued','pending','in_progress','starting') { '#6748D8' }
        else { '#74768F' }
    $Label.Foreground = $Dot.Fill = $color
}

function Format-MobileDuration([long]$Seconds) {
    if ($Seconds -lt 60) { return "$Seconds 秒" }
    return ('{0} 分 {1:00} 秒' -f [math]::Floor($Seconds / 60), ($Seconds % 60))
}

function Format-AppleJob($Job, [string]$Label, [switch]$Detailed) {
    $phase = switch ($Job.ios) {
        'in_progress' { if ($Job.iosStep) { $Job.iosStep } else { '准备中' } }
        'success' { '已通过' }
        'failure' { '未通过' }
        'timed_out' { '已超时' }
        'cancelled' { '已取消' }
        'skipped' { '已跳过' }
        default { '排队中' }
    }
    if ($phase -eq '编译并校验真机包') { $phase = '编译和校验中' }
    if ($phase -eq '启动 iPhone 模拟器') { $phase = '启动中' }
    $line = "$Label $phase"
    if ($Detailed) {
        if ($null -ne $Job.macWait) { $line += '   排队 ' + (Format-MobileDuration $Job.macWait) }
        if ($null -ne $Job.macRun) { $line += '   运行 ' + (Format-MobileDuration $Job.macRun) }
        if ($null -ne $Job.iosStepSeconds) { $line += '   当前步骤 ' + (Format-MobileDuration $Job.iosStepSeconds) }
    }
    return $line
}

function Show-MobileSnapshot($Info) {
    $script:mobileRefresh.Stop()
    $script:mobileResult = $Info
    $script:mobileCheckedAt = [datetime]::UtcNow
    $short = ([string]$Info.revision).Substring(0, 8)
    $txtMobileBuild.Text = "v$($Info.versionName)   ·   构建 $($Info.versionCode)"
    $txtMobileRepo.Text = $Info.repo
    $txtMobileCommit.Text = "提交 $short   /   本地 v$script:currentVersionName ($script:currentVersionCode)"
    $txtMobileCommit.ToolTip = $Info.revision
    $txtMobileTime.Text = '查询于 ' + (Get-Date -Format 'HH:mm:ss')
    Set-MobileJob $stateAndroid $dotAndroid $Info.android
    Set-MobileJob $stateIos $dotIos $Info.ios
    $awaitingMac = $Info.ios -in 'queued','pending','waiting' -and $Info.runId -and $null -eq $Info.macRun
    $macTimes = @()
    if ($null -ne $Info.macWait) { $macTimes += '排队 ' + (Format-MobileDuration $Info.macWait) }
    if ($null -ne $Info.macRun) { $macTimes += '运行 ' + (Format-MobileDuration $Info.macRun) }
    $txtIosStep.ToolTip = $macTimes -join '   /   '
    $txtIosStep.Text = if ($Info.macUnassigned) { '未分配到 Mac' }
        elseif ($awaitingMac) { '等待 GitHub 分配 Mac' }
        elseif ($Info.iosStep) { $Info.iosStep }
        elseif ($Info.ios -eq 'success' -and $macTimes.Count) { $macTimes -join '  ·  ' }
        else { '模拟器测试 · 真机编译' }
    if ($Info.iosStep -and $null -ne $Info.iosStepSeconds) {
        $txtIosStep.Text += '  ·  ' + (Format-MobileDuration $Info.iosStepSeconds)
    }
    if ($awaitingMac -and $null -ne $Info.macWait) { $txtIosStep.Text += '  ·  ' + (Format-MobileDuration $Info.macWait) }
    if ($Info.iosParts) {
        $sim = $Info.iosParts.simulator
        $dev = $Info.iosParts.device
        $txtIosStep.ToolTip = (Format-AppleJob $sim '模拟器' -Detailed) + "`n" + (Format-AppleJob $dev '真机包' -Detailed)
        if ($Info.ios -eq 'success') {
            $txtIosStep.Text = "模拟器 $(Format-MobileDuration $sim.macRun)  ·  真机包 $(Format-MobileDuration $dev.macRun)"
        } elseif ($awaitingMac) {
            $which = if ($Info.iosFocus -eq 'device') { '真机包' } else { '模拟器' }
            $txtIosStep.Text = "$which 排队中"
            if ($null -ne $Info.macWait) { $txtIosStep.Text += '  ·  ' + (Format-MobileDuration $Info.macWait) }
        }
    }
    Set-MobileJob $statePair $dotPair $Info.paired
    $btnMobileScreens.IsEnabled = [bool]$Info.hasScreens -and !$script:running
    $btnMobileDownload.IsEnabled = [bool]$Info.ready -and !$script:running
    $btnMobileFolder.Visibility = 'Collapsed'
    $txtMobileFile.Text = ''
    $txtMobileFile.ToolTip = $null
    $txtMobileHint.Text = if ($Info.file) {
        $btnMobileFolder.Visibility = 'Visible'
        $txtMobileFile.Text = 'SHA-256   ' + $Info.sha256
        $txtMobileFile.ToolTip = $Info.sha256
        '真机包已保存。应用标识、双端版本和 SHA-256 均已核对。'
    } elseif ($Info.ready) { '构建已通过。可下载这个提交的未签名 IPA，GitHub 构建附件保留 7 天。' }
    elseif ($Info.state -eq 'expired') { '未找到有效的构建附件。请在 Actions 中重新运行双端构建。' }
    elseif ($Info.state -eq 'missing') { '当前提交还没有构建记录。可在 Actions 手动运行双端构建。' }
    elseif ($Info.macUnassigned) { '本次任务在获得 Mac 前已取消。请在 Actions 的 Run workflow 中切换 Mac 环境，重新运行主分支。' }
    elseif ($Info.iosFailure) { $Info.iosFailure }
    elseif ($Info.state -in 'cancelled','timed_out','failure','action_required' -or $Info.android -eq 'failure' -or $Info.ios -eq 'failure') {
        '本次构建未通过。请查看 Actions 日志，修复后重新运行。'
    } elseif ($Info.iosParts -and $Info.ios -ne 'success') {
        $progress = (Format-AppleJob $sim '模拟器') + '   /   ' + (Format-AppleJob $dev '真机包')
        if ($Info.hasScreens) { $progress + '。可以先查看 iPhone 截图。' }
        elseif ($Info.iosStep -eq '启动 iPhone 模拟器') { $progress + '。启动异常时自动重试一次。' }
        else { $progress + '。两项均通过后执行双端校验。' }
    } elseif ($awaitingMac) { 'iOS 还在排队，尚未开始编译。本页会自动刷新，无需重新提交。' }
    elseif ($Info.iosStep -eq '启动 iPhone 模拟器') { '正在初始化云端模拟器，首次启动需要几分钟。启动超时会自动重试一次。' }
    elseif ($Info.hasScreens) { '模拟器截图已就绪，等待双端校验时可以先查看界面。' }
    else { '正在等待双端校验。本页会自动刷新，通过后即可下载。' }
    if (!$CheckUi -and $navMobile.IsChecked -and $Info.state -in 'queued','in_progress','waiting','pending','requested') {
        $seconds = if ($env:GITHUB_TOKEN -or $txtToken.SecurePassword.Length) { 45 } else { 360 }
        $script:mobileRefresh.Interval = [TimeSpan]::FromSeconds($seconds)
        $script:mobileRefresh.Start()
    }
}

function Set-MobileFailure([string]$Message) {
    if (!$script:mobileResult) {
        $txtMobileBuild.Text = '暂时无法查询'
        $txtMobileCommit.Text = "本地 v$script:currentVersionName ($script:currentVersionCode)"
        Set-MobileJob $stateAndroid $dotAndroid 'error'
        Set-MobileJob $stateIos $dotIos 'error'
        Set-MobileJob $statePair $dotPair 'error'
    }
    $txtMobileTime.Text = '刷新失败'
    $txtMobileHint.Text = $Message
}

function Start-MobileQuery([switch]$Download, [switch]$Screens, [switch]$Quiet) {
    if ($CheckUi -or $script:mobileWork) { return }
    $script:mobileRefresh.Stop()
    $repo = $txtRepo.Text.Trim()
    if (!(Test-ReleaseRepo $repo)) { Set-MobileFailure '请先在发版设置中填写仓库。'; return }
    $token = if ($env:GITHUB_TOKEN) { $env:GITHUB_TOKEN } else { $txtToken.Password.Trim() }
    $params = @{ repo = $repo; token = [string]$token }
    $txtMobileRepo.Text = $repo
    if ($Download -or $Screens) {
        if ($script:running -or $script:mobileResult.repo -ne $repo -or
            ($Download -and !$script:mobileResult.ready) -or ($Screens -and !$script:mobileResult.hasScreens)) { return }
        $params.revision = $script:mobileResult.revision
        $params.runId = $script:mobileResult.runId
        if ($Screens) {
            $op = 'screens'
            $txtMobileHint.Text = '正在获取这次构建的 iPhone 模拟器截图…'
        } else {
            $op = 'download'
            $txtMobileHint.Text = '正在下载 IPA 并校验版本和摘要，请稍候…'
        }
    } elseif ($Quiet) {
        $op = 'status'
        $txtMobileTime.Text = '正在刷新…'
    } else {
        $op = 'status'
        $script:mobileResult = $null
        $txtMobileBuild.Text = '读取主分支构建'
        $txtMobileCommit.Text = "本地 v$script:currentVersionName ($script:currentVersionCode)"
        $txtMobileCommit.ToolTip = $null
        $txtMobileTime.Text = ''
        $txtMobileFile.Text = ''
        $btnMobileFolder.Visibility = 'Collapsed'
        $txtMobileHint.Text = '正在从 GitHub 读取版本、提交和构建状态…'
        Set-MobileJob $stateAndroid $dotAndroid 'starting'
        $txtIosStep.Text = '模拟器测试 · 真机编译'
        Set-MobileJob $stateIos $dotIos 'starting'
        Set-MobileJob $statePair $dotPair 'starting'
    }
    try {
        $worker = Start-MobileProcess $op $params
        $script:mobileWork = [pscustomobject]@{
            Child = $worker.Process; Output = $worker.Process.StandardOutput.ReadToEndAsync()
            Errors = $worker.Errors; Repo = $repo; Operation = $op
        }
        $btnMobileRefresh.IsEnabled = $btnMobileScreens.IsEnabled = $btnMobileDownload.IsEnabled = $false
        $script:mobileTimer.Start()
    } catch { Set-MobileFailure $_.Exception.Message }
}

function Stop-MobileQuery {
    $script:mobileTimer.Stop()
    if ($script:mobileWork) {
        try { if (!$script:mobileWork.Child.HasExited) { $script:mobileWork.Child.Kill() } } catch {}
        $script:mobileWork.Child.Dispose()
        $script:mobileWork = $null
    }
}

$script:mobileTimer.Add_Tick({
    $work = $script:mobileWork
    if (!$work -or !$work.Child.HasExited -or !$work.Output.IsCompleted) { return }
    try {
        if ($txtRepo.Text.Trim() -ne $work.Repo) { Set-MobileFailure '仓库已切换，请刷新状态。'; return }
        $message = $work.Output.Result.Trim()
        if ($work.Child.ExitCode -ne 0) {
            if (!$message.StartsWith('双端任务未完成')) { $message = '运行失败，请检查 Python 3.10+ 和工具文件。' }
            Set-MobileFailure $message
        } else {
            $info = $message | ConvertFrom-Json
            if ($info.repo -ne $work.Repo -or $info.revision -cnotmatch '^[a-f0-9]{40}$') { throw '结果校验失败' }
            if ($work.Operation -eq 'screens' -and $script:mobileResult.file -and
                $script:mobileResult.revision -eq $info.revision -and $script:mobileResult.runId -eq $info.runId) {
                Add-Member -InputObject $info -NotePropertyName file -NotePropertyValue $script:mobileResult.file
                Add-Member -InputObject $info -NotePropertyName sha256 -NotePropertyValue $script:mobileResult.sha256
            }
            Show-MobileSnapshot $info
            if ($work.Operation -eq 'screens') {
                $index = Join-Path $ProjectRoot "releases\ios\$($info.revision)\screens\index.html"
                if ($index -ne $info.gallery -or ![IO.File]::Exists($index)) { throw '截图位置不符' }
                try { Start-Process -FilePath $index }
                catch { $txtMobileHint.Text = "请使用浏览器打开 $index" }
            }
        }
    } catch { Set-MobileFailure '无法解析构建状态，请重试。' }
    finally {
        Stop-MobileQuery
        $btnMobileRefresh.IsEnabled = $true
        $btnMobileScreens.IsEnabled = !$script:running -and $script:mobileResult.hasScreens -and $script:mobileResult.repo -eq $txtRepo.Text.Trim()
        $btnMobileDownload.IsEnabled = !$script:running -and $script:mobileResult.ready -and $script:mobileResult.repo -eq $txtRepo.Text.Trim()
    }
})

$navMobile.Add_Checked({
    $releasePage.Visibility = $historyPage.Visibility = 'Collapsed'
    $mobilePage.Visibility = 'Visible'
    if (!$script:mobileResult -or $script:mobileResult.repo -ne $txtRepo.Text.Trim()) { Start-MobileQuery }
    elseif ($script:mobileResult.state -in 'queued','pending','in_progress','waiting','requested') {
        if (([datetime]::UtcNow - $script:mobileCheckedAt).TotalSeconds -ge 45) { Start-MobileQuery -Quiet }
        elseif (!$CheckUi) { $script:mobileRefresh.Start() }
    }
})
$navRelease.Add_Checked({ $script:mobileRefresh.Stop(); $mobilePage.Visibility = 'Collapsed' })
$navHistory.Add_Checked({ $script:mobileRefresh.Stop(); $mobilePage.Visibility = 'Collapsed' })
$window.Add_StateChanged({
    if (!$CheckUi -and $navMobile.IsChecked -and $window.WindowState -ne 'Minimized' -and
        $script:mobileResult.state -in 'queued','pending','in_progress','waiting','requested') {
        $script:mobileRefresh.Start()
    }
})
$btnMobileRefresh.Add_Click({ Start-MobileQuery })
$btnMobileDownload.Add_Click({ Start-MobileQuery -Download })
$btnMobileScreens.Add_Click({ Start-MobileQuery -Screens })
$btnMobileActions.Add_Click({
    $repo = $txtRepo.Text.Trim()
    if (!(Test-ReleaseRepo $repo)) { return }
    $path = 'workflows/mobile.yml'
    if ($script:mobileResult.repo -eq $repo -and [long]$script:mobileResult.runId -gt 0) {
        $path = 'runs/' + [long]$script:mobileResult.runId
    }
    Start-Process "https://github.com/$repo/actions/$path"
})
$btnMobileFolder.Add_Click({
    $file = $script:mobileResult.file
    if ($file -and [IO.File]::Exists($file)) { Start-Process explorer.exe -ArgumentList ('/select,"' + $file + '"') }
    else { $txtMobileHint.Text = '文件已被移动，可重新下载。' }
})
$chkDual.Add_Checked({ Update-ModeState })
$chkDual.Add_Unchecked({ Update-ModeState })
