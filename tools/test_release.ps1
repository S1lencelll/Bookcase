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
$gradle = Join-Path $dir 'app\build.gradle.kts'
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
    $src = Get-Content (Join-Path $PSScriptRoot 'release.ps1') -Encoding UTF8 -Raw
    $cut = $src.IndexOf('# ---------- 上传 ----------')
    Assert-Test ($cut -gt 0) 'Cannot isolate upload stage'
    Set-Content $scriptPath -Encoding UTF8 -Value ($src.Substring(0, $cut) + 'Write-Output "ready-$Upload"')
    Set-Content $stub -Value 'param($p, $task) $global:LASTEXITCODE = 0'
    Set-Content $gradle -Value @("versionCode = $($code-1)", 'versionName = "0.0.1"')
    $params = @{Version=$version; GradlePath=$stub; GitHubToken='mock'; Notes='fixture'}
    $result = & $scriptPath @params -Upload github
    Assert-Test ($result -eq 'ready-github') 'First publish failed before upload'
    $meta = Get-Content $json -Encoding UTF8 -Raw | ConvertFrom-Json
    Assert-Test ($meta.versionCode -eq $code -and $meta.versionName -eq $version -and
        $meta.sha256 -eq (Get-FileHash $built).Hash -and $meta.sha256 -eq (Get-FileHash $apk).Hash) 'Invalid archive'
    $gradleHash = (Get-FileHash $gradle).Hash
    $result = & $scriptPath @params -Upload github -SkipBuild
    Assert-Test ($result -eq 'ready-github') 'Retry failed'
    [IO.File]::AppendAllText($apk, 'broken')
    Assert-Blocked { & $scriptPath @params -Upload github -SkipBuild } '不匹配'
    $result = & $scriptPath @params -Upload local -ArchiveOnly
    Assert-Test ($result -eq 'ready-local' -and (Get-FileHash $gradle).Hash -eq $gradleHash) 'Recovery changed version'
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
