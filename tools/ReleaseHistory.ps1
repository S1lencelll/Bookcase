# History page and QR dialog. Dot sourced in ReleaseTool.ps1 after loading the view.
function Update-Comparison {
    $selected = $lstVersions.SelectedItem
    $base = $cmbBase.SelectedItem
    $iosView = [bool]$historyIos.IsChecked
    $btnHistoryQr.IsEnabled = if ($iosView) { Test-IpaLink $selected.Url $txtRepo.Text.Trim() $selected.Tag }
        else { Test-ApkLink $selected.Url $txtRepo.Text.Trim() }
    $btnHistoryQr.Content = if ($iosView) { 'IPA 下载码' } else { '安装二维码' }
    $cmbBase.IsEnabled = $cmbBase.Items.Count -gt 0
    $txtSelected.Text = '暂无版本'
    $txtLeftHeading.Text = '对比版'
    $txtRightHeading.Text = '选中版'
    $txtSelected.ToolTip = $txtSizeDelta.ToolTip = $txtCountDelta.ToolTip = $null
    $txtSizeDelta.Text = '—'
    $txtCountDelta.Text = '—'
    $txtBaseNotes.Text = '暂无可对比版本'
    $txtReleaseNotes.Text = '归档正式包或刷新 GitHub 后可查看版本记录。'
    $txtStatsHint.Text = '仅已发布的 GitHub APK 可生成安装二维码。'
    if ($iosView) {
        $txtStatsHint.Text = '统计已公开的真机 IPA 下载次数。安装和更新需要个人签名。'
        $txtReleaseNotes.Text = '暂无已发布的 iOS 版本。刷新 GitHub 获取最新记录，测试包请前往「双端构建」。'
    }
    if (!$selected) { return }
    $txtSelected.Text = "$($selected.Tag)  ·  $($selected.DateLabel)"
    $txtSelected.ToolTip = "$($selected.Asset) · $($selected.Origin)"
    $txtRightHeading.Text = "$($selected.Tag)   当前选择"
    $txtReleaseNotes.Text = if ($selected.Notes) { $selected.Notes } else { '未找到本版更新说明' }
    $txtSizeDelta.Text = Format-ApkSize $selected.Bytes
    $txtCountDelta.Text = Format-Downloads $selected.Count
    if ($base) {
        $txtLeftHeading.Text = "$($base.Tag)   对比版本"
        $txtBaseNotes.Text = if ($base.Notes) { $base.Notes } else { '未找到本版更新说明' }
        $bytes = $selected.Bytes - $base.Bytes
        $delta = if ([math]::Abs($bytes) -ge 1MB) { '{0:+0.00;-0.00;0} MB' -f ($bytes / 1MB) }
            elseif ([math]::Abs($bytes) -ge 1KB) { '{0:+0.#;-0.#;0} KB' -f ($bytes / 1KB) }
            else { '{0:+0;-0;0} B' -f $bytes }
        $txtSizeDelta.Text = '{0:N2}   →   {1:N2}    ({2})' -f ($base.Bytes / 1MB), ($selected.Bytes / 1MB), $delta
        $txtCountDelta.Text = "$($base.DownloadsLabel)   →   $($selected.DownloadsLabel)"
        if ($null -ne $selected.Count -and $null -ne $base.Count) {
            $txtCountDelta.Text += '    ' + ('({0:+#,0;-#,0;±0})' -f ($selected.Count - $base.Count))
        }
        $txtSizeDelta.ToolTip = "$($base.Tag)  $($base.SizeLabel)  →  $($selected.Tag)  $($selected.SizeLabel)"
        $txtCountDelta.ToolTip = "$($base.Tag)  $($base.DownloadsLabel)  →  $($selected.Tag)  $($selected.DownloadsLabel)"
    }
    foreach ($pair in @(@($selected,$txtRightHeading),@($base,$txtLeftHeading))) {
        if ($pair[0] -and $pair[0].Code) { $pair[1].Text += "  ·  code $($pair[0].Code)" }
    }
    $txtBaseNotes.ScrollToHome()
    $txtReleaseNotes.ScrollToHome()
    if ($iosView) { return }
    $txtStatsHint.Text = if (!$btnHistoryQr.IsEnabled) {
        '未确认此版有可下载的 APK。请刷新 GitHub，缺少统计时用「—」显示。'
    } else { '从对比版到所选版，括号内为差值。下载次数合计全部 APK，二维码对应主安装包。' }
}

function Set-CompareOptions([string]$Preferred = '') {
    $selected = $lstVersions.SelectedItem
    $choices = @($lstVersions.ItemsSource | Where-Object { $_.Tag -ne $selected.Tag })
    $cmbBase.ItemsSource = $choices
    if ($choices.Count) {
        # The next row is normally the preceding release. The oldest uses its nearest neighbour.
        $index = [Math]::Min([int]$lstVersions.SelectedIndex, [int]($choices.Count - 1))
        if ($Preferred) {
            for ($i = 0; $i -lt $choices.Count; $i++) {
                if ($choices[$i].Tag -eq $Preferred) { $index = $i; break }
            }
        }
        $cmbBase.SelectedIndex = $index
    }
    Update-Comparison
}

function Show-HistoryData($Stats, [string]$SelectTag = '') {
    $repo = $txtRepo.Text.Trim()
    if ($Stats -and $Stats.Repo -ne $repo) { $Stats = $null }
    $iosView = [bool]$historyIos.IsChecked
    $totalLabel.Text = if ($iosView) { '累计 IPA 下载' } else { '累计 APK 下载' }
    if ($iosView -and $Stats -and !($Stats.PSObject.Properties.Name -contains 'IosRows')) { $Stats = $null }
    $rows = @(Get-ReleaseHistory $script:releaseDir $repo $Stats -Ios:$iosView)
    $online = @($rows | Where-Object { $null -ne $_.Count })
    $txtVersions.Text = "全部版本  ·  $($rows.Count)"
    $txtTotal.Text = $txtRecent.Text = $txtTop.Text = '—'
    $txtRecentHint.Text = $txtTopHint.Text = '尚无统计'
    $txtTotalHint.Text = '刷新 GitHub 获取下载量'
    $txtSync.Text = "$repo  ·  本地归档"
    if ($iosView) { $txtSync.Text = "$repo  ·  请刷新 GitHub 获取 IPA 下载量" }
    if ($Stats) {
        $asOf = ([datetime]$Stats.AsOf).ToLocalTime().ToString('yyyy-MM-dd HH:mm')
        $txtSync.Text = "$repo  ·  更新于 $asOf"
        $txtTotalHint.Text = "$($online.Count) 个发布版本  ·  非安装人数"
        $txtTotal.Text = '0'
        if ($online.Count) {
            $total = 0L
            foreach ($row in $online) { $total += $row.Count }
            $txtTotal.Text = Format-Downloads $total
            $recent = $online | Sort-Object { [datetime]$_.Date } -Descending | Select-Object -First 1
            $top = $online | Sort-Object Count -Descending | Select-Object -First 1
            $txtRecent.Text = $recent.Tag
            $txtRecentHint.Text = "$($recent.DownloadsLabel) 次下载  ·  $($recent.DateLabel)"
            $txtTop.Text = $top.Tag
            $txtTopHint.Text = "$($top.DownloadsLabel) 次下载  ·  $($top.SizeLabel)"
        }
    }
    if (!$SelectTag) { $SelectTag = $lstVersions.SelectedItem.Tag }
    $compareTag = $cmbBase.SelectedItem.Tag
    $script:settingRows = $true
    try {
        $lstVersions.ItemsSource = $rows
        $choice = $rows | Where-Object { $_.Tag -eq $SelectTag } | Select-Object -First 1
        if ($choice) { $lstVersions.SelectedItem = $choice }
        elseif ($rows.Count) { $lstVersions.SelectedIndex = 0 }
        Set-CompareOptions $compareTag
        if ($lstVersions.SelectedItem) { $lstVersions.ScrollIntoView($lstVersions.SelectedItem) }
    } finally { $script:settingRows = $false }
    if ($script:statsWork) { $txtSync.Text = '正在从 GitHub 读取历史版本与下载量…' }
}

function Read-History {
    $cacheFile = Get-StatsPath $script:releaseDir $txtRepo.Text.Trim()
    $stats = if ($cacheFile) { Read-ReleaseJson $cacheFile }
    try { Show-HistoryData $stats }
    catch {
        Show-HistoryData $null
        $txtSync.Text = '统计缓存无法读取，已显示本地记录，请刷新 GitHub。'
    }
}

function Start-HistoryRefresh {
    if ($script:statsWork -or $CheckUi) { return }
    $repo = $txtRepo.Text.Trim()
    if (!(Test-ReleaseRepo $repo)) { $txtSync.Text = '请先在发版设置里填写 owner/repo。'; return }
    $btnRefreshStats.IsEnabled = $false
    $script:previousSync = $txtSync.Text -replace '^刷新失败.+?  ·  ',''
    $txtSync.Text = '正在从 GitHub 读取历史版本与下载量…'
    $script:statsRepo = $repo
    $script:statsWork = [PowerShell]::Create()
    $script:statsTimer = [Windows.Threading.DispatcherTimer]::new()
    $script:statsTimer.Interval = [TimeSpan]::FromMilliseconds(200)
    $script:statsTimer.Add_Tick({
        if (!$script:statsAsync.IsCompleted) { return }
        $script:statsTimer.Stop()
        $ok = $false
        $reason = '请检查网络或仓库权限'
        try {
            $output = $script:statsWork.EndInvoke($script:statsAsync)
            if ($output.Count -eq 1) {
                $reason = switch ([string]$output[0]) {
                    '401' { '请检查令牌是否有效' }
                    '403' { '访问受限，请检查权限或稍后再试' }
                    '404' { '未找到仓库，请检查地址和权限' }
                    '429' { '请求过多，请稍后刷新' }
                    'cache' { '无法写入缓存，请检查文件权限' }
                    default { $reason }
                }
            }
            $ok = !$script:statsWork.HadErrors -and $output.Count -eq 1 -and $output[0] -eq 'saved'
        } catch { $ok = $false }
        finally {
            $script:statsWork.Dispose()
            $script:statsWork = $null
            $btnRefreshStats.IsEnabled = $true
        }
        if ($script:statsRepo -ne $txtRepo.Text.Trim()) { return }
        if ($ok) { Read-History }
        else { $txtSync.Text = "刷新失败，$reason  ·  " + $script:previousSync }
    })
    try {
        $token = if ($env:GITHUB_TOKEN) { $env:GITHUB_TOKEN } else { $txtToken.Password.Trim() }
        [void]$script:statsWork.AddScript({
            param($dataScript, $dir, $repo, $token)
            $ErrorActionPreference = 'Stop'
            . $dataScript
            try { $data = Get-GitHubStats $repo $token }
            catch {
                if ($_.Exception.Message -match '^HTTP (\d{3})$') { return $Matches[1] }
                return 'network'
            }
            try {
                $cache = Get-StatsPath $dir $repo
                [void][IO.Directory]::CreateDirectory([IO.Path]::GetDirectoryName($cache))
                Write-ReleaseFile $cache ($data | ConvertTo-Json -Depth 5)
                'saved'
            } catch { 'cache' }
        }).AddArgument($script:dataScript).AddArgument($script:releaseDir).AddArgument($repo).AddArgument($token)
        $script:statsAsync = $script:statsWork.BeginInvoke()
        $script:statsTimer.Start()
    } catch {
        $script:statsWork.Dispose()
        $script:statsWork = $null
        $btnRefreshStats.IsEnabled = $true
        $txtSync.Text = '无法启动刷新，请重试。'
    }
}

function Save-Png($Bitmap, [string]$Path) {
    $encoder = [Windows.Media.Imaging.PngBitmapEncoder]::new()
    $encoder.Frames.Add([Windows.Media.Imaging.BitmapFrame]::Create($Bitmap))
    $stream = [IO.File]::Create($Path)
    try { $encoder.Save($stream) } finally { $stream.Dispose() }
}

function Show-InstallQr([string]$Url, [string]$Tag, [string]$Repo) {
    try {
        $ipa = Test-IpaLink $Url $Repo $Tag
        if (!$ipa -and !(Test-ApkLink $Url $Repo)) { throw 'Missing asset URL' }
        if (!('StarReader.ReleaseQr' -as [type])) { Add-Type -Path (Join-Path $ScriptDir 'ReleaseQr.cs') }
        $width = 0
        $pixels = [StarReader.ReleaseQr]::Pixels(([Uri]$Url).AbsoluteUri, 8, [ref]$width)
        $image = [Windows.Media.Imaging.BitmapSource]::Create($width,$width,96,96,[Windows.Media.PixelFormats]::Gray8,$null,$pixels,$width)
        $image.Freeze()
        $qrImage.Source = $image
        $modules = $width / 8
        $qrImage.Width = $qrImage.Height = [Math]::Floor(285 / $modules) * $modules
        $txtQrTitle.Text = if ($ipa) { "星阅  $Tag  ·  iOS 下载" } else { "星阅  $Tag  ·  安装二维码" }
        $txtQrHint.Text = if ($ipa) { '扫码下载 IPA · 需个人签名后安装' } else { '使用手机扫码下载 APK' }
        $txtQrUrl.Text = ([Uri]$Url).AbsoluteUri
        $txtQrInfo.Text = "GitHub  ·  $Repo"
        $script:qrName = 'StarReader-' + ($Tag -replace '[^a-zA-Z0-9_.-]', '_') + '-QR.png'
        if ($ipa) { $script:qrName = 'StarReader-' + $Tag + '-IPA-QR.png' }
        $pnlQr.Visibility = 'Visible'
        $workspace.IsEnabled = $false
        [void]$btnCloseQr.Focus()
    } catch {
        if ($CheckUi) { throw }
        [Windows.MessageBox]::Show('该链接暂不能生成二维码，请刷新 GitHub 后重试或在发布页复制直链。','安装二维码') | Out-Null
    }
}

function Close-InstallQr {
    $pnlQr.Visibility = 'Collapsed'
    $workspace.IsEnabled = $true
}

$historyApk.Add_Checked({ Read-History })
$historyIos.Add_Checked({ Read-History })
$navHistory.Add_Checked({
    $releasePage.Visibility = 'Collapsed'
    $historyPage.Visibility = 'Visible'
    Read-History
})
$navRelease.Add_Checked({
    $releasePage.Visibility = 'Visible'
    $historyPage.Visibility = 'Collapsed'
})
$lstVersions.Add_SelectionChanged({ if (!$script:settingRows) { Set-CompareOptions } })
$cmbBase.Add_SelectionChanged({ if (!$script:settingRows) { Update-Comparison } })
$btnRefreshStats.Add_Click({ Start-HistoryRefresh })
$btnHistoryQr.Add_Click({ Show-InstallQr $lstVersions.SelectedItem.Url $lstVersions.SelectedItem.Tag $txtRepo.Text.Trim() })
$btnIpaSuccessQr.Add_Click({ Show-InstallQr $script:lastIpaUrl "v$($script:activeVersion)" $script:activeRepo })
$btnSuccessQr.Add_Click({ Show-InstallQr $script:lastApkUrl "v$($script:activeVersion)" $script:activeRepo })
$btnCloseQr.Add_Click({ Close-InstallQr })
$btnQrLink.Add_Click({
    try { [Windows.Clipboard]::SetText($txtQrUrl.Text); $txtQrInfo.Text = '下载直链已复制' }
    catch { $txtQrInfo.Text = '剪贴板正忙，请重试' }
})
$btnCopyQr.Add_Click({
    try { [Windows.Clipboard]::SetImage($qrImage.Source); $txtQrInfo.Text = '二维码图片已复制' }
    catch { $txtQrInfo.Text = '剪贴板正忙，请重试或保存图片' }
})
$btnSaveQr.Add_Click({
    $dialog = [Microsoft.Win32.SaveFileDialog]::new()
    $dialog.Filter = 'PNG 图片|*.png'
    $dialog.FileName = $script:qrName
    if ($dialog.ShowDialog($window)) {
        try { Save-Png $qrImage.Source $dialog.FileName; $txtQrInfo.Text = '二维码已保存' }
        catch { $txtQrInfo.Text = '保存失败，请换一个目录' }
    }
})
