# Offline fixtures. No APK build, network requests, credentials or writes to the project.
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'ReleaseData.ps1')
function Assert-History($Condition, [string]$Description) {
    if (!$Condition) { throw $Description }
}
$repo = 'example/reader'
$url = "https://github.com/$repo/releases/download/v2.4.10/StarReader-v2.4.10.apk"
$sent = "甲`r`n乙"
Assert-History ((Remove-PublishedNotes "甲`n乙`n丙" $sent) -ceq '丙') 'Retire only sent lines'
Assert-History ((Remove-PublishedNotes "甲改`n乙" $sent) -ceq '甲改') 'Keep edits during publishing'
Assert-History ((Remove-PublishedNotes $sent $sent) -ceq '') 'Clear sent draft'
Assert-History (Test-ApkLink $url $repo) 'Published link'
foreach ($link in @(($url + '?token=x'), $url.Replace('https:', 'http:'), $url.Replace('github.com/','github.com.evil/'), $url.Replace('.apk','.json'))) {
    Assert-History (!(Test-ApkLink $link $repo)) 'Rejected invalid QR link'
}
Assert-History (!(Test-ApkLink $url 'another/project')) 'Separate repositories'
$apk = [pscustomobject]@{name='StarReader-v2.4.10.apk';state='uploaded';size=10;download_count=7;browser_download_url=$url}
$secondary = @{name='secondary.APK';state='uploaded';size=99;download_count=3}
$other = @{name='version.json';state='uploaded';size=20;download_count=900}
$incomplete = @{name='failed.apk';state='starter';size=0;download_count=800}
$ipaUrl = "https://github.com/$repo/releases/download/v2.4.10/StarReader-v2.4.10-unsigned.ipa"
$ipa = @{name='StarReader-v2.4.10-unsigned.ipa';state='uploaded';size=40;download_count=51;browser_download_url=$ipaUrl}
$sample = [pscustomobject]@{id=100;published_at='2025-02-01T12:00:00Z';tag_name='v2.4.10';draft=$false;body='历史日志';assets=@($other,$secondary,$apk,$incomplete,$ipa)}
$stats = Get-GitHubStats $repo '' {
    param($n)
    if ($n -eq 1) {
        $pageOne = @(1..99 | ForEach-Object { @{id=$_;draft=$true} }) + @($sample)
        ConvertTo-Json -InputObject $pageOne -Depth 6 -Compress
    } elseif ($n -eq 2) {
        $second = @{id=101;tag_name='v2.4.9';published_at='2025-01-25T00:00:00Z';assets=@(@{name='old.apk';state='uploaded';size=9;download_count=0})}
        ConvertTo-Json -InputObject @($sample,$second,@{id=102;assets=@($other);tag_name='v3.0.0';published_at='2025-01-25'}) -Depth 6 -Compress
    } else { throw 'Unexpected pagination' }
}
Assert-History ($stats.IosRows.Count -eq 1 -and $stats.IosRows[0].Count -eq 51 -and $stats.IosRows[0].Bytes -eq 40) 'Independent IPA counts'
Assert-History (Test-IpaLink $ipaUrl $repo 'v2.4.10') 'IPA URL'
Assert-History (!(Test-IpaLink ($ipaUrl + '?key=test') $repo 'v2.4.10')) 'Signed URL rejected'
Assert-History (!(Test-IpaLink $ipaUrl $repo 'v2.4.11')) 'Other version rejected'
Assert-History (!(Test-IpaLink $ipaUrl 'other/repo' 'v2.4.10')) 'Other repository rejected'
Assert-History (!(Test-ApkLink $ipaUrl $repo)) 'Platform mismatch rejected'
Assert-History ($stats.Rows.Count -eq 2) 'Pagination or duplicates'
Assert-History ($stats.Rows[0].Count -eq 10 -and $stats.Rows[0].Url -eq $url -and $stats.Rows[0].Bytes -eq 10) 'APK aggregation or main asset'
Assert-History ($stats.Rows[1].Count -eq 0 -and (Format-Downloads $stats.Rows[1].Count) -eq '0') 'Zero downloads must be visible'
Assert-History ((Get-GitHubStats $repo '' { '[]' }).Rows.Count -eq 0) 'Empty API result'
Assert-History ((Get-GitHubStats $repo '' { ConvertTo-Json -InputObject @($sample) -Depth 5 -Compress }).Rows.Count -eq 1) 'Single API release'
$dir = Join-Path ([IO.Path]::GetTempPath()) ('StarReader-history-' + [guid]::NewGuid().ToString('N'))
try {
    [void][IO.Directory]::CreateDirectory($dir)
    $iosRows = @(Get-ReleaseHistory $dir $repo $stats -Ios)
    Assert-History ($iosRows.Count -eq 1 -and $iosRows[0].DownloadsLabel -eq '51' -and $iosRows[0].Url -eq $ipaUrl) 'iOS comparison'
    $file = Join-Path $dir 'StarReader-v2.4.10.apk'
    $versionFile = Join-Path $dir 'version.json'
    [IO.File]::WriteAllBytes($file, [byte[]]::new(10))
    [IO.File]::WriteAllBytes((Join-Path $dir 'StarReader-v2.3.0.apk'), [byte[]]::new(1))
    $meta = [pscustomobject]@{versionName='2.4.10';versionCode=60;apkUrl=$url;apkSizeBytes=10;releaseNotes='本地说明'}
    Write-ReleaseFile $versionFile ($meta | ConvertTo-Json)
    Assert-History ((Get-LocalArchive $dir).versionName -eq '2.4.10') 'Local archive'
    Save-ArchiveSnapshot $dir $meta
    $local = @(Get-ReleaseHistory $dir $repo $null)
    Assert-History ($local.Count -eq 2 -and !$local[0].Url -and $null -eq $local[0].Count -and $local[0].DownloadsLabel -eq '—') 'Unpublished link or fabricated downloads'
    Save-ArchiveSnapshot $dir $meta $repo
    $published = @(Get-ReleaseHistory $dir $repo $null)
    Assert-History ($published[0].Url -eq $url) 'Published offline snapshot'
    $cache = Get-StatsPath $dir $repo
    Write-ReleaseFile $cache ($stats | ConvertTo-Json -Depth 6)
    $merged = @(Get-ReleaseHistory $dir $repo (Read-ReleaseJson $cache))
    Assert-History ($merged.Count -eq 3 -and $merged[0].Tag -eq 'v2.4.10' -and $merged[1].Tag -eq 'v2.4.9') 'Numeric sorting and deduplication'
    Assert-History ($merged[0].Code -eq 60 -and $merged[0].Notes -eq '历史日志') 'Local code and GitHub notes'
    Assert-History (!(Get-ReleaseHistory $dir 'another/project' $stats)[0].Url) 'Wrong repo'
    $deleted = [pscustomobject]@{Repo=$repo;AsOf=[datetime]::UtcNow.AddHours(1);Rows=@()}
    Assert-History (!(Get-ReleaseHistory $dir $repo $deleted)[0].Url) 'Removed asset must lose its QR'
    Write-ReleaseFile $cache 'broken-json'
    Assert-History ($null -eq (Read-ReleaseJson $cache)) 'Damaged cache should fall back to local'
    if (!('StarReader.ReleaseQr' -as [type])) { Add-Type -Path (Join-Path $PSScriptRoot 'ReleaseQr.cs') }
    foreach ($n in 1,106,107,213,214,666) {
        $width = 0
        $pixels = [StarReader.ReleaseQr]::Pixels(('a'*$n),8,[ref]$width)
        $expected = if ($n -le 106) { 392 } elseif ($n -le 213) { 520 } else { 840 }
        Assert-History ($width -eq $expected -and $pixels.Length -eq $width*$width -and $pixels[0] -eq 255) 'QR dimensions and border'
    }
    'Offline history, draft, download count, cache and QR checks passed.'
} finally {
    if ((Split-Path -Parent $dir) -eq [IO.Path]::GetTempPath().TrimEnd('\') -and
        (Split-Path -Leaf $dir) -match '^StarReader-history-[0-9a-f]{32}$') {
        Remove-Item -LiteralPath $dir -Recurse -Force -ErrorAction SilentlyContinue
    }
}
