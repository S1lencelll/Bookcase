# WPF 只负责读取状态、下载已校验的真机包。发布动作始终走 release.ps1。
. (Join-Path $PSScriptRoot 'ReleaseMobile.ps1')
$script:mobileWork = $null
$script:mobileResult = $null
$script:mobileTimer = [Windows.Threading.DispatcherTimer]::new()
$script:mobileTimer.Interval = [TimeSpan]::FromMilliseconds(250)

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

function Show-MobileSnapshot($Info) {
    $script:mobileResult = $Info
    $short = ([string]$Info.revision).Substring(0, 8)
    $txtMobileBuild.Text = "v$($Info.versionName)   ·   构建 $($Info.versionCode)"
    $txtMobileRepo.Text = $Info.repo
    $txtMobileCommit.Text = "提交 $short   /   本地 v$script:currentVersionName ($script:currentVersionCode)"
    $txtMobileCommit.ToolTip = $Info.revision
    $txtMobileTime.Text = '查询于 ' + (Get-Date -Format 'HH:mm:ss')
    Set-MobileJob $stateAndroid $dotAndroid $Info.android
    Set-MobileJob $stateIos $dotIos $Info.ios
    Set-MobileJob $statePair $dotPair $Info.paired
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
    elseif ($Info.state -in 'cancelled','timed_out','failure','action_required' -or $Info.android -eq 'failure' -or $Info.ios -eq 'failure') {
        '本次构建未通过。请查看 Actions 日志，修复后重新运行。'
    } else { '还在等待双端校验。稍后点击「刷新状态」，通过后即可下载。' }
}

function Set-MobileFailure([string]$Message) {
    if (!$script:mobileResult) {
        $txtMobileBuild.Text = '暂时无法查询'
        $txtMobileCommit.Text = "本地 v$script:currentVersionName ($script:currentVersionCode)"
        Set-MobileJob $stateAndroid $dotAndroid 'error'
        Set-MobileJob $stateIos $dotIos 'error'
        Set-MobileJob $statePair $dotPair 'error'
    }
    $txtMobileHint.Text = $Message
}

function Start-MobileQuery([switch]$Download) {
    if ($CheckUi -or $script:mobileWork) { return }
    $repo = $txtRepo.Text.Trim()
    if (!(Test-ReleaseRepo $repo)) { Set-MobileFailure '请先在发版设置中填写仓库。'; return }
    $token = $txtToken.Password.Trim()
    if (!$token) { $token = $env:GITHUB_TOKEN }
    $params = @{ repo = $repo; token = [string]$token }
    $txtMobileRepo.Text = $repo
    if ($Download) {
        if ($script:running -or !$script:mobileResult.ready -or $script:mobileResult.repo -ne $repo) { return }
        $params.revision = $script:mobileResult.revision
        $params.runId = $script:mobileResult.runId
        $op = 'download'
        $txtMobileHint.Text = '正在下载 IPA 并校验版本和摘要，请稍候…'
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
        Set-MobileJob $stateIos $dotIos 'starting'
        Set-MobileJob $statePair $dotPair 'starting'
    }
    try {
        $worker = Start-MobileProcess $op $params
        $script:mobileWork = [pscustomobject]@{
            Child = $worker.Process; Output = $worker.Process.StandardOutput.ReadToEndAsync()
            Errors = $worker.Errors; Repo = $repo; Operation = $op
        }
        $btnMobileRefresh.IsEnabled = $btnMobileDownload.IsEnabled = $false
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
            Show-MobileSnapshot $info
        }
    } catch { Set-MobileFailure '无法解析构建状态，请重试。' }
    finally {
        Stop-MobileQuery
        $btnMobileRefresh.IsEnabled = $true
        $btnMobileDownload.IsEnabled = !$script:running -and $script:mobileResult.ready -and $script:mobileResult.repo -eq $txtRepo.Text.Trim()
    }
})

$navMobile.Add_Checked({
    $releasePage.Visibility = $historyPage.Visibility = 'Collapsed'
    $mobilePage.Visibility = 'Visible'
    if (!$script:mobileResult -or $script:mobileResult.repo -ne $txtRepo.Text.Trim()) { Start-MobileQuery }
})
$navRelease.Add_Checked({ $mobilePage.Visibility = 'Collapsed' })
$navHistory.Add_Checked({ $mobilePage.Visibility = 'Collapsed' })
$btnMobileRefresh.Add_Click({ Start-MobileQuery })
$btnMobileDownload.Add_Click({ Start-MobileQuery -Download })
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
