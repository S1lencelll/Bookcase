<#
.SYNOPSIS
    星阅（S1lence 的书屋）一键发版脚本：改版本号 → 构建签名包 → 生成 version.json → 发布到 GitHub Release

.DESCRIPTION
    1) 自动把 app/build.gradle.kts 里的 versionName 改成指定版本，versionCode 自增 1
    2) 自动探测 JDK 21 与 Gradle 8.9，构建 APK（默认 release 签名包）
    3) 计算 SHA-256 与文件大小，输出到 releases/ 目录并生成 version.json
    4) 通过 GitHub REST API 直接创建/更新 Release 并上传 APK（无需安装 gh CLI）

.EXAMPLE
    .\release.ps1 -Version 1.1.3 -Notes "修复若干问题"

.EXAMPLE
    .\release.ps1 -Version 1.1.3 -Notes "仅本地测试" -Upload local

.EXAMPLE
    .\release.ps1 -Version 1.1.3 -BumpOnly
#>

[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [string]$Version,

    [string]$Notes = "",
    [string]$NotesFile = "",
    [switch]$ForceUpdate,

    [ValidateSet('debug', 'release')]
    [string]$BuildType = 'release',

    [ValidateSet('local', 'webdav', 'github')]
    [string]$Upload = 'github',

    [string]$WebDavUrl = "",
    [string]$WebDavUser = "",
    [string]$WebDavPass = "",

    [string]$BaseUrl = "",
    [string]$Repo = "S1lencelll/Bookcase",
    [string]$GitHubToken = "",

    # 手动指定 gradle.bat 路径；留空则自动探测
    [string]$GradlePath = "",

    [switch]$BumpOnly,
    [switch]$SkipBuild
)

$ErrorActionPreference = 'Stop'

# 统一 UTF-8 输出与 TLS 1.2（Windows PowerShell 5.1 调用 GitHub API 必须开启 TLS 1.2）
[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false)
$OutputEncoding = [System.Text.UTF8Encoding]::new($false)
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

# ---------- 定位项目 ----------
$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$ProjectRoot = Split-Path -Parent $ScriptDir
$GradleFile = Join-Path $ProjectRoot 'app\build.gradle.kts'
$ConfigFile = Join-Path $ScriptDir 'release-config.json'

if (-not (Test-Path $GradleFile)) {
    throw "找不到 app/build.gradle.kts，脚本应放在项目的 tools/ 目录下"
}

# ---------- 校验版本号 ----------
if ($Version -notmatch '^\d+\.\d+(\.\d+)?$') {
    throw "版本号格式应为 1.2 或 1.2.3，收到：$Version"
}

# 读取 GitHub Token（优先参数 > 环境变量 > 本地 release-config.json）
function Resolve-GitHubToken {
    if (-not [string]::IsNullOrWhiteSpace($GitHubToken)) {
        return $GitHubToken.Trim()
    }
    if (-not [string]::IsNullOrWhiteSpace($env:GITHUB_TOKEN)) {
        return $env:GITHUB_TOKEN.Trim()
    }
    if (Test-Path $ConfigFile) {
        try {
            $cfg = Get-Content $ConfigFile -Raw -Encoding UTF8 | ConvertFrom-Json
            if ($cfg.PSObject.Properties.Name -contains 'githubToken' -and -not [string]::IsNullOrWhiteSpace($cfg.githubToken)) {
                return ([string]$cfg.githubToken).Trim()
            }
        } catch { }
    }
    return ""
}

# 如果选了 GitHub 发布，先在构建前校验 Token 是否已填写（避免白等 1 分钟编译完才报错）
$effectiveToken = ""
if (-not $BumpOnly -and $Upload -eq 'github') {
    if ([string]::IsNullOrWhiteSpace($Repo) -or $Repo -notmatch '^[^/\s]+/[^/\s]+$') {
        throw "GitHub 仓库格式应为 owner/repo（例如 S1lencelll/Bookcase），当前：$Repo"
    }
    $effectiveToken = Resolve-GitHubToken
    if ([string]::IsNullOrWhiteSpace($effectiveToken)) {
        $gh = Get-Command gh -ErrorAction SilentlyContinue
        if (-not $gh) {
            throw "未配置 GitHub Token，无法自动上传到 $Repo。请在发版工具界面填入 GitHub Token（填一次即可自动保存），或勾选「仅本地打包」。"
        }
    }
}

$content = Get-Content $GradleFile -Raw -Encoding UTF8

$currentCode = [regex]::Match($content, 'versionCode\s*=\s*(\d+)').Groups[1].Value
$currentName = [regex]::Match($content, 'versionName\s*=\s*"([^"]+)"').Groups[1].Value
$apkFileName = "StarReader-v$Version.apk"
$releaseDir = Join-Path $ProjectRoot 'releases'
$localApk = Join-Path $releaseDir $apkFileName
$localJson = Join-Path $releaseDir 'version.json'

if ($SkipBuild) {
    $newCode = [int]$currentCode
    Write-Host ""
    Write-Host "跳过构建（-SkipBuild），直接发布已生成的 v$Version (code $newCode)" -ForegroundColor Cyan
    if (-not (Test-Path $localApk)) {
        throw "找不到已生成的 APK：$localApk，请先正常构建一次。"
    }
    if ($NotesFile -and (Test-Path $NotesFile)) {
        $Notes = Get-Content $NotesFile -Raw -Encoding UTF8
    }
    if ([string]::IsNullOrWhiteSpace($Notes) -and (Test-Path $localJson)) {
        try {
            $oldMeta = Get-Content $localJson -Raw -Encoding UTF8 | ConvertFrom-Json
            if ($oldMeta.releaseNotes) { $Notes = [string]$oldMeta.releaseNotes }
        } catch { }
    }
    if ([string]::IsNullOrWhiteSpace($Notes)) { $Notes = "版本 $Version" }
    $Notes = $Notes.Trim()
    $apkUrl = "https://github.com/$Repo/releases/download/v$Version/$apkFileName"
} else {
$newCode = [int]$currentCode + 1

Write-Host ""
Write-Host "当前版本: v$currentName (code $currentCode)" -ForegroundColor DarkGray
Write-Host "目标版本: v$Version (code $newCode)" -ForegroundColor Cyan

# ---------- 写入版本号 ----------
$content = [regex]::Replace($content, 'versionCode\s*=\s*\d+', "versionCode = $newCode")
$content = [regex]::Replace($content, 'versionName\s*=\s*"[^"]+"', "versionName = `"$Version`"")
[System.IO.File]::WriteAllText($GradleFile, $content, [System.Text.UTF8Encoding]::new($false))

Write-Host "已更新 app/build.gradle.kts" -ForegroundColor Green

if ($BumpOnly) {
    Write-Host "仅改版本号，未构建（-BumpOnly）" -ForegroundColor Yellow
    exit 0
}

# ---------- 更新日志 ----------
if ($NotesFile -and (Test-Path $NotesFile)) {
    $Notes = Get-Content $NotesFile -Raw -Encoding UTF8
}
if ([string]::IsNullOrWhiteSpace($Notes)) {
    $Notes = "版本 $Version"
}
$Notes = $Notes.Trim()

# ---------- 选择 JDK 与 Gradle ----------
# 优先使用本机已验证可用的 JDK 21，避免系统默认 JDK 25 与 Gradle 8.9 冲突
if (Test-Path 'C:\Program Files\Java\jdk-21\bin\java.exe') {
    $env:JAVA_HOME = 'C:\Program Files\Java\jdk-21'
} elseif (-not $env:JAVA_HOME) {
    $env:JAVA_HOME = 'C:\Program Files\Java\jdk-21'
}

if (Test-Path 'C:\android-build\sdk') {
    $env:ANDROID_HOME = 'C:\android-build\sdk'
} elseif (-not $env:ANDROID_HOME) {
    $env:ANDROID_HOME = 'C:\android-build\sdk'
}
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME

$gradleCmd = $null
$gradlePrefix = @()

if ($GradlePath -and (Test-Path $GradlePath)) {
    $gradleCmd = $GradlePath
    $gradlePrefix = @('-p', $ProjectRoot)
} else {
    $candidates = @(
        'C:\android-build\gradle-8.9\bin\gradle.bat',
        'C:\Gradle\gradle-8.9\bin\gradle.bat'
    )
    foreach ($candidate in $candidates) {
        if (Test-Path $candidate) {
            $gradleCmd = $candidate
            $gradlePrefix = @('-p', $ProjectRoot)
            break
        }
    }
    if (-not $gradleCmd) {
        $wrapper = Join-Path $ProjectRoot 'gradlew.bat'
        if (Test-Path $wrapper) {
            $gradleCmd = $wrapper
            Write-Host "使用项目自带 gradlew（首次会下载 Gradle，网络受限时请改用 -GradlePath）" -ForegroundColor DarkGray
        }
    }
}

if (-not $gradleCmd) {
    throw "找不到可用的 Gradle：请安装 gradle 8.9+，或用 -GradlePath 指定 gradle.bat"
}

# ---------- 构建 APK ----------
$taskName = 'assemble' + $BuildType.Substring(0, 1).ToUpper() + $BuildType.Substring(1)

Write-Host ""
Write-Host "[STAGE:2] 正在编译签名 APK ($BuildType)..." -ForegroundColor Cyan
Write-Host "开始构建 ($BuildType) · $gradleCmd" -ForegroundColor Cyan
Write-Host "JAVA_HOME: $env:JAVA_HOME" -ForegroundColor DarkGray
Push-Location $ProjectRoot
try {
    & $gradleCmd @gradlePrefix $taskName --console=plain
    if ($LASTEXITCODE -ne 0) {
        throw "Gradle 构建失败（exit $LASTEXITCODE）。release 包若提示签名问题，请确认 keystore.properties 与 starreader.jks 存在。"
    }
} finally {
    Pop-Location
}

$apkDir = Join-Path $ProjectRoot "app\build\outputs\apk\$BuildType"
Write-Host "[STAGE:3] 正在校验 SHA-256 并归档到本地 releases\..." -ForegroundColor Cyan
$expectedSuffix = if ($BuildType -eq 'release') { '' } else { "-$BuildType" }
$apkCandidates = @(
    (Join-Path $apkDir "StarReader-v$Version$expectedSuffix.apk"),
    (Join-Path $apkDir "app-$BuildType.apk")
)
$apkPath = $apkCandidates | Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $apkPath -and (Test-Path $apkDir)) {
    $apkPath = Get-ChildItem -Path $apkDir -Filter '*.apk' |
        Sort-Object LastWriteTime -Descending |
        Select-Object -First 1 -ExpandProperty FullName
}
if (-not $apkPath -or -not (Test-Path $apkPath)) {
    throw "构建完成但找不到 APK（目录：$apkDir）"
}

# ---------- 计算校验信息 ----------
$apkBytes = (Get-Item $apkPath).Length
$sha256 = (Get-FileHash -Path $apkPath -Algorithm SHA256).Hash.ToLower()
$sizeMb = [math]::Round($apkBytes / 1MB, 2)

Write-Host ""
Write-Host "构建成功！" -ForegroundColor Green
Write-Host "APK 大小: $sizeMb MB · SHA-256: $sha256" -ForegroundColor DarkGray

# ---------- 决定 APK 的公开地址 ----------
$trimmedBase = $BaseUrl.TrimEnd('/')

switch ($Upload) {
    'webdav' {
        if ([string]::IsNullOrWhiteSpace($WebDavUrl)) { throw "webdav 上传需要 -WebDavUrl" }
        if ([string]::IsNullOrWhiteSpace($trimmedBase)) {
            $trimmedBase = $WebDavUrl.TrimEnd('/')
        }
        $apkUrl = "$trimmedBase/$apkFileName"
    }
    'github' {
        $apkUrl = "https://github.com/$Repo/releases/download/v$Version/$apkFileName"
    }
    default {
        if ([string]::IsNullOrWhiteSpace($trimmedBase)) {
            $trimmedBase = "https://github.com/$Repo/releases/download/v$Version"
        }
        $apkUrl = "$trimmedBase/$apkFileName"
    }
}

# ---------- 生成 version.json ----------
$versionJson = [ordered]@{
    versionCode  = $newCode
    versionName  = $Version
    releaseNotes = $Notes
    apkUrl       = $apkUrl
    sha256       = $sha256
    apkSizeBytes = $apkBytes
    forceUpdate  = [bool]$ForceUpdate
} | ConvertTo-Json -Depth 4

# ---------- 落地到 releases/ ----------
New-Item -ItemType Directory -Force -Path $releaseDir | Out-Null

Copy-Item -Path $apkPath -Destination $localApk -Force
[System.IO.File]::WriteAllText($localJson, $versionJson, [System.Text.UTF8Encoding]::new($false))

Write-Host ""
Write-Host "已生成本地发版产物：" -ForegroundColor Cyan
Write-Host "  $localApk"
Write-Host "  $localJson"
}

# ---------- 辅助：解析 WebException 详情 ----------
function Get-HttpErrorDetail($errRecord) {
    $statusCode = $null
    $respBody = ""
    try {
        if ($errRecord.ErrorDetails -and $errRecord.ErrorDetails.Message) {
            $respBody = $errRecord.ErrorDetails.Message
        }
        $ex = $errRecord.Exception
        if ($ex.Response) {
            $statusCode = [int]$ex.Response.StatusCode
            if ([string]::IsNullOrWhiteSpace($respBody)) {
                $stream = $ex.Response.GetResponseStream()
                if ($stream) {
                    $reader = New-Object System.IO.StreamReader($stream, [Text.Encoding]::UTF8)
                    $respBody = $reader.ReadToEnd()
                    $reader.Close()
                }
            }
        }
    } catch { }
    return [pscustomobject]@{
        StatusCode = $statusCode
        Body       = $respBody
        Message    = $errRecord.Exception.Message
    }
}

# ---------- 上传 ----------
switch ($Upload) {
    'local' {
        Write-Host ""
        Write-Host "本地打包完成！APK 保存在 releases\$apkFileName" -ForegroundColor Green
    }

    'webdav' {
        Write-Host ""
        Write-Host "上传到 WebDAV..." -ForegroundColor Cyan
        $pair = "$($WebDavUser):$($WebDavPass)"
        $auth = "Basic " + [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($pair))
        $targetApk = "$($WebDavUrl.TrimEnd('/'))/$apkFileName"
        $targetJson = "$($WebDavUrl.TrimEnd('/'))/version.json"

        Invoke-WebRequest -Uri $targetApk -Method Put -InFile $localApk `
            -Headers @{ Authorization = $auth } -TimeoutSec 300 -UseBasicParsing | Out-Null
        Write-Host "  APK 已上传" -ForegroundColor Green

        Invoke-WebRequest -Uri $targetJson -Method Put -InFile $localJson `
            -Headers @{ Authorization = $auth } -TimeoutSec 60 -UseBasicParsing | Out-Null
        Write-Host "  version.json 已上传" -ForegroundColor Green
    }

    'github' {
        Write-Host ""
        Write-Host "[STAGE:4] 正在发布到 GitHub Release ($Repo · v$Version)..." -ForegroundColor Cyan
        Write-Host "正在发布到 GitHub Release ($Repo · v$Version)..." -ForegroundColor Cyan

        if (-not [string]::IsNullOrWhiteSpace($effectiveToken)) {
            $tagName = "v$Version"
            $apiBase = "https://api.github.com/repos/$Repo"
            $headers = @{
                Authorization          = "Bearer $effectiveToken"
                Accept                 = "application/vnd.github+json"
                'X-GitHub-Api-Version' = '2022-11-28'
                'User-Agent'           = 'StarReader-ReleaseTool/1.0'
            }

            $releaseObj = $null

            # 0) 若仓库为空（0 个分支/提交），自动初始化一个 README.md，避免创建 Release 时报 422
            try {
                $rawBranches = Invoke-RestMethod -Uri "$apiBase/branches" -Method Get -Headers $headers -TimeoutSec 30
                $branches = @($rawBranches | Where-Object { $_ -and $_.name })
                if ($branches.Count -eq 0) {
                    Write-Host "检测到仓库 $Repo 尚为空仓库，正在自动初始化 README.md..." -ForegroundColor Yellow
                    $readmeText = "# StarReader（S1lence 的书屋）`n`n星阅小说阅读器官方更新发布仓库。`n"
                    $readmeB64 = [Convert]::ToBase64String([System.Text.Encoding]::UTF8.GetBytes($readmeText))
                    $initBody = @{
                        message = "chore: initialize repository for releases"
                        content = $readmeB64
                    } | ConvertTo-Json -Depth 4
                    $initBytes = [System.Text.Encoding]::UTF8.GetBytes($initBody)
                    Invoke-RestMethod -Uri "$apiBase/contents/README.md" `
                        -Method Put -Headers $headers -Body $initBytes `
                        -ContentType "application/json; charset=utf-8" -TimeoutSec 30 | Out-Null
                    Write-Host "  已自动初始化仓库（创建 README.md）" -ForegroundColor Green
                    Start-Sleep -Seconds 2
                }
            } catch {
                $bDetail = Get-HttpErrorDetail $_
                if ($bDetail.StatusCode -eq 401) {
                    throw "GitHub 鉴权失败 [HTTP 401]：Token 无效或已过期，请重新生成并填入。"
                } elseif ($bDetail.StatusCode -eq 403) {
                    throw "GitHub 权限不足 [HTTP 403]：请确认 Token 拥有 repo（或 Contents 读写）权限。"
                } elseif ($bDetail.StatusCode -eq 404) {
                    throw "找不到仓库 $Repo [HTTP 404]：请检查仓库名或 Token 权限。"
                }
            }

            # 通用 GitHub API 重试包装：自动应对 502/503/504 网关超时与瞬时网络波动
            function Invoke-GitHubWithRetry {
                param(
                    [scriptblock]$Action,
                    [string]$Label = "GitHub 请求",
                    [int]$MaxAttempts = 4
                )
                for ($attempt = 1; $attempt -le $MaxAttempts; $attempt++) {
                    try {
                        return (& $Action)
                    } catch {
                        $errDetail = Get-HttpErrorDetail $_
                        $sc = $errDetail.StatusCode
                        $isTransient = ($sc -eq 0 -or $sc -eq 408 -or $sc -eq 429 -or ($sc -ge 500 -and $sc -le 599))
                        if ($isTransient -and $attempt -lt $MaxAttempts) {
                            $waitSec = $attempt * 3
                            Write-Host "  $Label 遇到临时故障 [HTTP $sc]，${waitSec}s 后自动重试 ($attempt/$MaxAttempts)..." -ForegroundColor Yellow
                            Start-Sleep -Seconds $waitSec
                            continue
                        }
                        throw
                    }
                }
            }

            # 1) 检查该 tag 的 Release 是否已存在（重复发同一版本时自动覆盖更新，不报 422）
            $releaseObj = $null
            try {
                $releaseObj = Invoke-GitHubWithRetry -Label "查询 Release ($tagName)" -Action {
                    Invoke-RestMethod -Uri "$apiBase/releases/tags/$tagName" `
                        -Method Get -Headers $headers -TimeoutSec 45
                }
                Write-Host "检测到已有 Release ($tagName)，正在更新发布说明..." -ForegroundColor Yellow

                $patchBody = @{
                    name = $tagName
                    body = $Notes
                } | ConvertTo-Json -Depth 4
                $patchBytes = [System.Text.Encoding]::UTF8.GetBytes($patchBody)
                $releaseObj = Invoke-GitHubWithRetry -Label "更新 Release 说明" -Action {
                    Invoke-RestMethod -Uri "$apiBase/releases/$($releaseObj.id)" `
                        -Method Patch -Headers $headers -Body $patchBytes `
                        -ContentType "application/json; charset=utf-8" -TimeoutSec 45
                }
            } catch {
                $detail = Get-HttpErrorDetail $_
                if ($detail.StatusCode -eq 404) {
                    # 2) 不存在则新建 Release（若遇到 504 网关超时，先查是否已实际创建成功再重试）
                    Write-Host "正在创建新 Release: $tagName ..." -ForegroundColor Cyan
                    $createBody = @{
                        tag_name   = $tagName
                        name       = $tagName
                        body       = $Notes
                        draft      = $false
                        prerelease = $false
                    } | ConvertTo-Json -Depth 4
                    $createBytes = [System.Text.Encoding]::UTF8.GetBytes($createBody)
                    try {
                        $releaseObj = Invoke-GitHubWithRetry -Label "创建 Release ($tagName)" -Action {
                            # 重试前先探测该 tag 是否已在上一次 504 中创建成功
                            try {
                                $existingRel = Invoke-RestMethod -Uri "$apiBase/releases/tags/$tagName" `
                                    -Method Get -Headers $headers -TimeoutSec 30
                                if ($existingRel -and $existingRel.id) {
                                    Write-Host "  检测到 $tagName 已在 GitHub 端创建成功，继续上传附件..." -ForegroundColor Green
                                    return $existingRel
                                }
                            } catch {
                                # 404 说明确实还没创建，正常走 POST
                            }
                            Invoke-RestMethod -Uri "$apiBase/releases" `
                                -Method Post -Headers $headers -Body $createBytes `
                                -ContentType "application/json; charset=utf-8" -TimeoutSec 60
                        }
                    } catch {
                        $cDetail = Get-HttpErrorDetail $_
                        $hint = ""
                        if ($cDetail.StatusCode -eq 401) {
                            $hint = "（GitHub Token 无效或已过期，请重新生成并粘贴）"
                        } elseif ($cDetail.StatusCode -eq 403) {
                            $hint = "（GitHub Token 权限不足，请勾选 repo 权限）"
                        } elseif ($cDetail.StatusCode -eq 404) {
                            $hint = "（找不到仓库 $Repo，或 Token 无权访问该仓库）"
                        } elseif ($cDetail.StatusCode -ge 500) {
                            $hint = "（GitHub 网关暂时拥堵，已自动重试仍超时；本地安装包已保存在 releases/，稍后直接点「仅上传」或重发即可）"
                        } elseif ($cDetail.Body -match 'empty') {
                            $hint = "（仓库目前为空，请先在 GitHub 网页创建一个 README 文件初始化仓库）"
                        }
                        throw "创建 GitHub Release 失败 [HTTP $($cDetail.StatusCode)]$hint：$($cDetail.Message) $($cDetail.Body)"
                    }
                } elseif ($detail.StatusCode -eq 401) {
                    throw "GitHub 鉴权失败 [HTTP 401]：Token 无效或已过期，请重新生成并填入。"
                } elseif ($detail.StatusCode -eq 403) {
                    throw "GitHub 权限不足 [HTTP 403]：请确认 Token 拥有 repo（或 Contents 读写）权限。"
                } else {
                    throw "连接 GitHub API 失败 [HTTP $($detail.StatusCode)]：$($detail.Message)（若国内直连超时，请开启代理后重试；本地包已保存在 releases/）"
                }
            }

            # 3) 若 Release 下已有同名附件，先删除旧附件再上传（带临时故障自动重试）
            $uploadBase = ($releaseObj.upload_url -replace '\{\?name,label\}$', '')
            $filesToUpload = @(
                @{ Path = $localApk;  Name = $apkFileName;   ContentType = 'application/vnd.android.package-archive' }
                @{ Path = $localJson; Name = 'version.json'; ContentType = 'application/json' }
            )

            foreach ($item in $filesToUpload) {
                $uploadUri = "${uploadBase}?name=$([uri]::EscapeDataString($item.Name))"
                Write-Host "正在上传 $($item.Name) ..." -ForegroundColor Cyan
                try {
                    Invoke-GitHubWithRetry -Label "上传 $($item.Name)" -MaxAttempts 3 -Action {
                        # 每次上传前刷新一下已有附件列表，清理同名旧附件（防止半截失败残留报 422）
                        $latestRel = Invoke-RestMethod -Uri "$apiBase/releases/$($releaseObj.id)" `
                            -Method Get -Headers $headers -TimeoutSec 30
                        if ($latestRel.assets) {
                            $existing = $latestRel.assets | Where-Object { $_.name -eq $item.Name } | Select-Object -First 1
                            if ($existing) {
                                Write-Host "  清理旧附件: $($item.Name)..." -ForegroundColor DarkGray
                                Invoke-RestMethod -Uri "$apiBase/releases/assets/$($existing.id)" `
                                    -Method Delete -Headers $headers -TimeoutSec 30 | Out-Null
                            }
                        }
                        Invoke-RestMethod -Uri $uploadUri -Method Post -Headers $headers `
                            -InFile $item.Path -ContentType $item.ContentType -TimeoutSec 300 | Out-Null
                    }
                    Write-Host "  已上传: $($item.Name)" -ForegroundColor Green
                } catch {
                    $uDetail = Get-HttpErrorDetail $_
                    throw "上传附件 $($item.Name) 失败 [HTTP $($uDetail.StatusCode)]：$($uDetail.Message) $($uDetail.Body)"
                }
            }

            Write-Host ""
            Write-Host "GitHub Release 发布成功！" -ForegroundColor Green
            Write-Host "发布页面：$($releaseObj.html_url)" -ForegroundColor Cyan
            Write-Host "APK 地址：$apkUrl" -ForegroundColor DarkGray
            Write-Host "[APK_URL:$apkUrl]"
            Write-Host "[RELEASE_URL:$($releaseObj.html_url)]"
            Write-Host "App 用户打开「我的 → 检查更新」或冷启动进入 App 即可自动收到 v$Version！" -ForegroundColor Green
        } else {
            # 备用：若用户装了 gh CLI 且未填 Token
            Push-Location $ProjectRoot
            try {
                gh release create "v$Version" $localApk $localJson --repo $Repo --title "v$Version" --notes $Notes
                if ($LASTEXITCODE -ne 0) {
                    throw "gh release 返回非零退出码：$LASTEXITCODE"
                }
                Write-Host "GitHub Release 发布成功！" -ForegroundColor Green
                Write-Host "发布页面：https://github.com/$Repo/releases/tag/v$Version" -ForegroundColor Cyan
            } finally {
                Pop-Location
            }
        }
    }
}

Write-Host ""
Write-Host "完成：v$Version (code $newCode)" -ForegroundColor Green
