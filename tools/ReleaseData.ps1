# Shared by the CLI and the WPF client. All history files are local to releases/.
function Remove-PublishedNotes([string]$Draft, [string]$Sent) {
    if (!$Sent.Trim() -or !$Draft.Trim()) { return $Draft }
    $published = [Collections.Generic.HashSet[string]]::new([StringComparer]::Ordinal)
    foreach ($line in ($Sent -split '\r?\n')) {
        if ($line.Trim()) { [void]$published.Add($line.Trim()) }
    }
    $matched = $false
    $keep = foreach ($line in ($Draft -split '\r?\n')) {
        if ($published.Contains($line.Trim())) { $matched = $true } else { $line }
    }
    if (!$matched) { return $Draft }
    return ($keep -join "`r`n").Trim()
}

function Write-ReleaseFile([string]$Path, [string]$Text) {
    # Replace in one operation, so a background reader never sees half a JSON file.
    $tmp = "$Path.$([guid]::NewGuid().ToString('N')).tmp"
    try {
        [IO.File]::WriteAllText($tmp, $Text, [Text.UTF8Encoding]::new($false))
        if ([IO.File]::Exists($Path)) { [IO.File]::Replace($tmp, $Path, [NullString]::Value) }
        else { [IO.File]::Move($tmp, $Path) }
    } finally {
        if ([IO.File]::Exists($tmp)) { [IO.File]::Delete($tmp) }
    }
}

function Test-ReleaseRepo([string]$Repo) {
    return $Repo -match '^[a-z0-9-]+/(?!\.\.?$)[a-z0-9_.-]+$'
}

function Test-ApkLink([string]$Link, [string]$Repo) {
    # QR codes must never carry a token, an arbitrary host, a local path or a redirect URL.
    if (!(Test-ReleaseRepo $Repo)) { return $false }
    return $Link -match ('^https://github\.com/' + [regex]::Escape($Repo) +
        '/releases/download/(?!\.\.?/)[a-z0-9._~%+-]+/[^/?#\\\s]+\.apk\z')
}

function Test-IpaLink([string]$Link, [string]$Repo, [string]$Tag) {
    if (!(Test-ReleaseRepo $Repo) -or $Tag -cnotmatch '^v[0-9]+\.[0-9]+(\.[0-9]+)?\z') { return $false }
    return $Link -ceq "https://github.com/$Repo/releases/download/$Tag/StarReader-$Tag-unsigned.ipa"
}

function Save-ArchiveSnapshot($Directory, $Meta, [string]$PublishedRepo = '') {
    try {
        $dir = Join-Path $Directory 'history'
        [void][IO.Directory]::CreateDirectory($dir)
        $v = [string]$Meta.versionName
        if ($v -notmatch '^\d+\.\d+(\.\d+)?$') { throw 'Invalid version' }
        # Keep private WebDAV URLs and any unrelated configuration out of history.
        $snapshot = [ordered]@{
            versionName = $v
            versionCode = [int]$Meta.versionCode
            releaseNotes = [string]$Meta.releaseNotes
            apkSizeBytes = [long]$Meta.apkSizeBytes
            sha256 = [string]$Meta.sha256
            forceUpdate = [bool]$Meta.forceUpdate
        }
        if ($PublishedRepo -and (Test-ApkLink $Meta.apkUrl $PublishedRepo)) {
            $snapshot.publishedRepo = $PublishedRepo
            $snapshot.apkUrl = $Meta.apkUrl
            $snapshot.publishedAt = [DateTime]::UtcNow.ToString('o')
        }
        Write-ReleaseFile (Join-Path $dir "v$v.json") ($snapshot | ConvertTo-Json)
    } catch { Write-Warning '未能保存版本历史快照，已保留原发版产物。' }
}

function Read-ReleaseJson([string]$Path) {
    if ([IO.File]::Exists($Path)) {
        try { return ([IO.File]::ReadAllText($Path) | ConvertFrom-Json) }
        catch { return $null }
    }
}

function Get-LocalArchive([string]$Directory) {
    $meta = Read-ReleaseJson (Join-Path $Directory 'version.json')
    if ($meta.versionName -notmatch '^\d+\.\d+(\.\d+)?$' -or !$meta.versionCode) { return }
    $file = [IO.FileInfo]::new((Join-Path $Directory "StarReader-v$($meta.versionName).apk"))
    if ($file.Exists -and $file.Length -eq $meta.apkSizeBytes) { return $meta }
}

function Get-StatsPath($Directory, [string]$Repo) {
    if (Test-ReleaseRepo $Repo) {
        return (Join-Path $Directory ('history\github-' + $Repo.Replace('/','!') + '.json'))
    }
}

function ConvertTo-ReleaseRow($Item, [string]$Repo) {
    if ($Item.draft -or !$Item.tag_name -or !$Item.published_at) { return }
    $apks = @($Item.assets | Where-Object { $_.state -eq 'uploaded' -and $_.name -match '\.apk$' })
    if (!$apks.Count) { return }
    $v = [string]$Item.tag_name -replace '^v(?=\d)',''
    $main = $apks | Where-Object { $_.name -eq "StarReader-v$v.apk" } | Select-Object -First 1
    if (!$main) { $main = $apks[0] }
    $url = ''
    if (Test-ApkLink $main.browser_download_url $Repo) { $url = $main.browser_download_url }
    $count = 0L
    foreach ($apk in $apks) { $count += [long]$apk.download_count }
    [pscustomobject]@{
        Version = $v; Date = ([datetime]$Item.published_at).ToUniversalTime().ToString('o')
        Bytes = [long]$main.size; Count = $count; Notes = [string]$Item.body
        Url = $url; Tag = [string]$Item.tag_name; Asset = [string]$main.name
    }
}

function ConvertTo-IpaRow($Item, [string]$Repo) {
    if ($Item.draft -or !$Item.published_at) { return }
    $tag = [string]$Item.tag_name
    $items = @($Item.assets | Where-Object {
        $_.state -eq 'uploaded' -and $_.size -gt 0 -and $_.name -ceq "StarReader-$tag-unsigned.ipa" -and
        (Test-IpaLink $_.browser_download_url $Repo $tag)
    })
    if ($items.Count -ne 1) { return }
    $asset = $items[0]
    [pscustomobject]@{
        Version = $tag.Substring(1); Date = ([datetime]$Item.published_at).ToUniversalTime().ToString('o')
        Bytes = [long]$asset.size; Count = [long]$asset.download_count; Notes = [string]$Item.body
        Url = $asset.browser_download_url; Tag = $tag; Asset = [string]$asset.name
    }
}

function Get-GitHubStats([string]$Repo, [string]$Token, [scriptblock]$ReadPage) {
    if (!(Test-ReleaseRepo $Repo)) { throw '仓库格式应为 owner/repo。' }
    $client = $null
    try {
        if (!$ReadPage) {
            Add-Type -AssemblyName System.Net.Http
            [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
            $handler = [Net.Http.HttpClientHandler]::new()
            $handler.AllowAutoRedirect = $false
            $client = [Net.Http.HttpClient]::new($handler)
            $client.Timeout = [TimeSpan]::FromSeconds(15)
            $client.DefaultRequestHeaders.UserAgent.ParseAdd('StarReader-ReleaseTool/3.0')
            $client.DefaultRequestHeaders.Accept.ParseAdd('application/vnd.github+json')
            if ($Token) { $client.DefaultRequestHeaders.Authorization = [Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer', $Token) }
            $ReadPage = {
                param($page)
                $uri = "https://api.github.com/repos/$Repo/releases?per_page=100&page=$page"
                for ($attempt = 1; $attempt -le 2; $attempt++) {
                    $response = $null
                    try {
                        $response = $client.GetAsync($uri).GetAwaiter().GetResult()
                        if ($response.IsSuccessStatusCode) {
                            return $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
                        }
                        throw "HTTP $([int]$response.StatusCode)"
                    } catch {
                        if ($attempt -eq 2 -or ($response -and [int]$response.StatusCode -lt 500)) { throw }
                        Start-Sleep -Milliseconds 700
                    } finally {
                        if ($response) { $response.Dispose() }
                    }
                }
            }
        }
        $rows = [Collections.Generic.List[object]]::new()
        $ios = [Collections.Generic.List[object]]::new()
        $seen = @{}
        $page = 0
        do {
            $page++
            $raw = & $ReadPage $page
            if (!$raw -or !$raw.TrimStart().StartsWith('[')) { throw 'GitHub 响应格式有误。' }
            $items = $raw | ConvertFrom-Json
            $n = 0
            foreach ($item in $items) {
                $n++
                if ($seen.ContainsKey($item.id)) { continue }
                $seen[$item.id] = $true
                $row = ConvertTo-ReleaseRow $item $Repo
                if ($row) { $rows.Add($row) }
                $ipa = ConvertTo-IpaRow $item $Repo
                if ($ipa) { $ios.Add($ipa) }
            }
        } while ($n -eq 100)
        [pscustomobject]@{Repo=$Repo; AsOf=[datetime]::UtcNow.ToString('o'); Rows=$rows.ToArray(); IosRows=$ios.ToArray()}
    } finally {
        if ($client) { $client.Dispose() }
    }
}

function Format-ApkSize($Bytes) {
    if (!$Bytes) { return '—' }
    return ('{0:N2} MB' -f ($Bytes / 1MB))
}

function Format-Downloads($Count) {
    if ($null -eq $Count) { return '—' }
    return ('{0:N0}' -f $Count)
}

function Get-ReleaseHistory([string]$Directory, [string]$Repo, $Stats, [switch]$Ios) {
    $remote = @{}
    $result = [Collections.Generic.List[object]]::new()
    if ($Stats -and $Stats.Repo -eq $Repo) {
        $source = if ($Ios) { $Stats.IosRows } else { $Stats.Rows }
        foreach ($row in $source) {
            $result.Add($row)
            $remote[$row.Version] = $row
        }
    }
    if (!$Ios) {
    $latest = Read-ReleaseJson (Join-Path $Directory 'version.json')
    foreach ($file in (Get-ChildItem -LiteralPath $Directory -File -Filter 'StarReader-v*.apk' -ErrorAction SilentlyContinue)) {
        if ($file.Name -notmatch '^StarReader-v(\d+\.\d+(?:\.\d+)?)\.apk$') { continue }
        $v = $Matches[1]
        $meta = Read-ReleaseJson (Join-Path $Directory "history\v$v.json")
        if (!$meta -and $latest.versionName -eq $v) { $meta = $latest }
        if ($meta -and ($meta.versionName -ne $v -or $meta.apkSizeBytes -ne $file.Length)) { $meta = $null }
        $row = $remote[$v]
        if (!$row) {
            $url = ''
            # A fresh GitHub list supersedes older snapshots, e.g. a deleted asset.
            if ($meta.publishedRepo -eq $Repo -and (Test-ApkLink $meta.apkUrl $Repo) -and
                (!$Stats -or [datetimeoffset]$meta.publishedAt -gt [datetimeoffset]$Stats.AsOf)) { $url = $meta.apkUrl }
            $row = [pscustomobject]@{Version=$v;Bytes=$file.Length;Date=$file.LastWriteTimeUtc.ToString('o')
                Tag="v$v";Notes=[string]$meta.releaseNotes;Count=$null;Url=$url;Asset=$file.Name}
            $result.Add($row)
        }
        if ($meta -and $file.Length -eq $row.Bytes) {
            $row | Add-Member NoteProperty Code $meta.versionCode -Force
            if (!$row.Notes) { $row.Notes = $meta.releaseNotes }
        }
    }
    }
    $peak = 0L
    foreach ($row in $result) { if ($row.Count -gt $peak) { $peak = $row.Count } }
    foreach ($row in $result) {
        $kind = if ($null -ne $row.Count -or $row.Url) { 'GitHub' } else { '本地' }
        $row | Add-Member NoteProperty Origin $kind -Force
        $row | Add-Member NoteProperty SizeLabel (Format-ApkSize $row.Bytes) -Force
        $row | Add-Member NoteProperty DownloadsLabel (Format-Downloads $row.Count) -Force
        $row | Add-Member NoteProperty BarWidth $(if ($peak) { 58.0 * $row.Count / $peak } else { 0.0 }) -Force
        $row | Add-Member NoteProperty DateLabel (([datetime]$row.Date).ToLocalTime().ToString('yyyy-MM-dd')) -Force
    }
    $result | Sort-Object @{Expression={try { [version]$_.Version } catch { [version]'0.0' }};Descending=$true}, @{Expression={[datetime]$_.Date};Descending=$true}
}
