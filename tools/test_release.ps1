# Run with Windows PowerShell after assembleRelease. Only a temporary project is modified.
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$output = 'app\build\outputs\apk\release'
$entry = (Get-Content (Join-Path $root "$output\output-metadata.json") -Raw -Encoding UTF8 | ConvertFrom-Json).elements[0]
$version = $entry.versionName
$code = [int]$entry.versionCode
$name = "StarReader-v$version.apk"
$temp = [IO.Path]::GetFullPath([IO.Path]::GetTempPath()).TrimEnd('\')
$id = 'StarReader-test-' + [guid]::NewGuid().ToString('N')
$dir = Join-Path $temp $id
$scriptPath = Join-Path $dir 'tools\release.ps1'
$versionFile = Join-Path $dir 'mobile-version.xcconfig'
$stub = Join-Path $dir 'gradle.ps1'
$apk = Join-Path $dir "releases\$name"
$json = Join-Path $dir 'releases\version.json'
$built = Join-Path $dir "$output\$name"

function Assert-Test($ok, $message) { if (!$ok) { throw $message } }
function Assert-Blocked([scriptblock]$action, [string]$reason) {
    try { & $action } catch {
        if ($_.Exception.Message -notlike "*$reason*") { throw }
        return
    }
    throw "Expected rejection for $reason"
}

try {
    New-Item -ItemType Directory -Path (Join-Path $dir 'tools'), (Join-Path $dir $output) | Out-Null
    $sdk = Get-Content (Join-Path $root 'local.properties') | Where-Object { $_ -match '^sdk\.dir=' } | Select-Object -First 1
    Set-Content (Join-Path $dir 'local.properties') -Value $sdk -Encoding UTF8
    Copy-Item -LiteralPath (Join-Path $root "$output\$($entry.outputFile)") -Destination $built
    # Stop the script immediately before upload. No networking, git, cleanup of real drafts or credentials.
    Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'ReleaseData.ps1') -Destination (Join-Path $dir 'tools')
    $src = Get-Content (Join-Path $PSScriptRoot 'release.ps1') -Encoding UTF8 -Raw
    $cut = $src.IndexOf('# ---------- 上传 ----------')
    Assert-Test ($cut -gt 0) 'Cannot isolate upload stage'
    Set-Content $scriptPath -Encoding UTF8 -Value ($src.Substring(0, $cut) + 'Write-Output "ready-$Upload"')
    Set-Content $stub -Value 'param($p, $task) $global:LASTEXITCODE = 0'
    Set-Content $versionFile -Value @("CURRENT_PROJECT_VERSION = $($code-1)", 'MARKETING_VERSION = 0.0.1')
    $params = @{Version=$version; GradlePath=$stub; GitHubToken='mock'; Notes='fixture'}
    $original = (Get-FileHash $versionFile).Hash
    & $scriptPath -Version $version -BuildType debug -Upload local -GradlePath $stub -CheckOnly
    Assert-Test ((Get-FileHash $versionFile).Hash -eq $original -and !(Test-Path $json)) 'Preflight mutated project'
    Set-Content $stub -Value 'param($p, $task) $global:LASTEXITCODE = 27'
    Assert-Blocked { & $scriptPath @params -Upload local -RunTests } '单元测试未通过'
    Assert-Test ((Get-FileHash $versionFile).Hash -eq $original) 'Test failure did not restore exact project file'
    Assert-Blocked { & $scriptPath @params -Upload local } 'Gradle 构建失败'
    Assert-Test ((Get-FileHash $versionFile).Hash -eq $original) 'Build failure did not restore exact project file'
    Set-Content $stub -Value 'param($p, $task) $global:LASTEXITCODE = 0'
    $result = & $scriptPath @params -Upload github
    Assert-Test ($result -eq 'ready-github') 'First publish failed before upload'
    $meta = Get-Content $json -Encoding UTF8 -Raw | ConvertFrom-Json
    Assert-Test ($meta.versionCode -eq $code -and $meta.versionName -eq $version -and
        $meta.sha256 -eq (Get-FileHash $built).Hash -and $meta.sha256 -eq (Get-FileHash $apk).Hash) 'Invalid archive'
    $snapshot = Get-Content -Raw -Encoding UTF8 (Join-Path $dir "releases\history\v$version.json") | ConvertFrom-Json
    Assert-Test ($snapshot.versionName -eq $version -and !$snapshot.apkUrl -and $snapshot.releaseNotes -eq 'fixture') 'Archive history missing or exposed an unpublished URL'
    $versionFileHash = (Get-FileHash $versionFile).Hash
    $archiveHash = (Get-FileHash $json).Hash
    & $scriptPath -Version $version -SkipBuild -Upload local -CheckOnly -Notes 'dry run'
    Assert-Test ((Get-FileHash $json).Hash -eq $archiveHash) 'Preflight overwrote archive'
    $result = & $scriptPath @params -Upload github -SkipBuild
    Assert-Test ($result -eq 'ready-github') 'Retry failed'
    # Exercise the real retry and retirement code, without any network transport.
    $mockMobile = Join-Path $dir 'tools\ReleaseMobile.ps1'
    $mock = @'
function Invoke-MobileReleaseStep([string]$Action, [hashtable]$InputData) {
    if ($Action -eq 'check') { return ('b' * 40) }
    if ($Action -ne 'release' -or !$InputData.resume -or $InputData.base -ne ('b' * 40) -or
        $InputData.sha256 -ne (Get-FileHash -LiteralPath $localApk).Hash) { throw 'Bad dual input' }
    if (Test-Path -LiteralPath (Join-Path $PSScriptRoot 'interrupt')) { throw 'Mock interrupted' }
    Write-Output 'ready-dual'
}
'@
    Set-Content $mockMobile -Encoding UTF8 -Value $mock
    $sim = Join-Path $dir 'tools\mock-dual.ps1'
    $legacy = $src.IndexOf('switch ($Upload) {', $cut)
    $cleanup = $src.IndexOf('if ($Upload -eq ''github'') { Save-ArchiveSnapshot', $legacy)
    Assert-Test ($legacy -gt $cut -and $cleanup -gt $legacy) 'Cannot isolate paired publish phase'
    $safe = $src.Substring(0, $legacy) + "throw 'Mock must use paired mode'`n}`n" + $src.Substring($cleanup)
    Assert-Test ($safe -notmatch 'gh release create|Invoke-RestMethod|Invoke-WebRequest') 'Unexpected network code'
    Set-Content $sim -Encoding UTF8 -Value $safe
    $fail = Join-Path $dir 'tools\interrupt'
    $cfg = Join-Path $dir 'tools\release-config.json'
    $draftPath = Join-Path $dir 'tools\release-notes.txt'
    $draft = "fixture`r`nnext draft"
    [IO.File]::WriteAllText($draftPath, $draft)
    [IO.File]::WriteAllText($cfg, (@{releaseNotes=$draft;untouched=42} | ConvertTo-Json))
    $dual = @{Version=$version;NotesFile=$draftPath;Upload='github';Dual=$true;GitHubToken='mock';SkipBuild=$true;ForceUpdate=$true}
    $frozen = (Get-FileHash $json).Hash
    [IO.File]::WriteAllText($fail, 'test')
    Assert-Blocked { & $sim @dual } 'Mock interrupted'
    Assert-Test ([IO.File]::ReadAllText($draftPath) -eq $draft -and (Get-FileHash $json).Hash -eq $frozen) 'Interruption changed draft or package'
    Remove-Item -LiteralPath $fail
    $result = & $sim @dual
    $remaining = [IO.File]::ReadAllText($cfg) | ConvertFrom-Json
    Assert-Test ($result -eq 'ready-dual' -and $remaining.untouched -eq 42 -and $remaining.releaseNotes -eq 'next draft' -and
        [IO.File]::ReadAllText($draftPath) -eq 'next draft' -and (Get-FileHash $json).Hash -eq $frozen) 'Dual retry replaced archived notes or retired new edits'
    [IO.File]::AppendAllText($apk, 'broken')
    Assert-Blocked { & $scriptPath @params -Upload github -SkipBuild } '不匹配'
    $result = & $scriptPath @params -Upload local -ArchiveOnly
    Assert-Test ($result -eq 'ready-local' -and (Get-FileHash $versionFile).Hash -eq $versionFileHash) 'Recovery changed version'
    $meta.versionCode = $code + 1
    Set-Content $json -Encoding UTF8 -Value ($meta | ConvertTo-Json)
    Assert-Blocked { & $scriptPath @params -Upload github -SkipBuild } 'APK 实际版本'
    Assert-Blocked { & $scriptPath @params -Upload github -ArchiveOnly } '补归档只支持'
    $debug = Get-ChildItem (Join-Path $root 'app\build\outputs\apk\debug\*.apk') -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($debug) {
        Copy-Item -LiteralPath $debug.FullName -Destination $built -Force
        Assert-Blocked { & $scriptPath @params -Upload local -ArchiveOnly } '签名与已发布的星阅签名不一致'
    }
    Remove-Item -LiteralPath $built
    Assert-Blocked { & $scriptPath @params -Upload local -ArchiveOnly } '找不到 APK'
    Write-Host 'Release regression checks passed.'
} finally {
    $resolved = (Resolve-Path -LiteralPath $dir -ErrorAction SilentlyContinue).ProviderPath
    if ($resolved -and (Split-Path $resolved -Parent) -eq $temp -and (Split-Path $resolved -Leaf) -eq $id) {
        Remove-Item -LiteralPath $resolved -Recurse -Force
    }
}
