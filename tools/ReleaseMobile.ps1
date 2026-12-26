# 此文件由发版台和命令行共用。令牌只通过匿名标准输入管道传递。
function Start-MobileProcess {
    param([ValidateSet('status','download','screens','check','release')][string]$Action, [hashtable]$InputData)
    $helper = Join-Path $PSScriptRoot 'mobile\release_mobile.py'
    if (![IO.File]::Exists($helper)) { throw '缺少 tools/mobile/release_mobile.py，请更新完整发版工具。' }
    $python = Get-Command python.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    $prefix = ''
    if (!$python -or $python.Source -like '*\WindowsApps\*') {
        $python = Get-Command py.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
        $prefix = '-3 '
    }
    if (!$python) { throw '双端功能需要 Python 3.10 或更高版本。仍可单独打包 Android。' }
    $start = [Diagnostics.ProcessStartInfo]::new()
    $start.FileName = $python.Source
    $start.Arguments = $prefix + '-I -X utf8 -B -u "' + $helper + '" ' + $Action
    $start.UseShellExecute = $false
    $start.CreateNoWindow = $true
    $start.RedirectStandardInput = $start.RedirectStandardOutput = $start.RedirectStandardError = $true
    $start.StandardOutputEncoding = $start.StandardErrorEncoding = [Text.UTF8Encoding]::new($false)
    $start.EnvironmentVariables.Remove('GITHUB_TOKEN')
    $proc = [Diagnostics.Process]::Start($start)
    try {
        $inputBytes = [Text.Encoding]::UTF8.GetBytes(($InputData | ConvertTo-Json -Compress -Depth 3))
        $proc.StandardInput.BaseStream.Write($inputBytes, 0, $inputBytes.Length)
        $proc.StandardInput.Close()
        return [pscustomobject]@{ Process = $proc; Errors = $proc.StandardError.ReadToEndAsync() }
    } catch {
        if (!$proc.HasExited) { $proc.Kill() }
        $proc.Dispose()
        throw '无法启动双端任务，请检查 Python 环境。'
    }
}

function Invoke-MobileReleaseStep([string]$Action, [hashtable]$InputData) {
    $task = Start-MobileProcess $Action $InputData
    $proc = $task.Process
    $base = ''
    try {
        while ($null -ne ($line = $proc.StandardOutput.ReadLine())) {
            if ($Action -eq 'check' -and $line -cmatch '^[0-9a-f]{40}$') { $base = $line }
            else { Write-Host $line }
        }
        $proc.WaitForExit()
        if ($proc.ExitCode -ne 0 -or ($Action -eq 'check' -and !$base)) {
            if ($task.Errors.Result) { Write-Warning '双端脚本执行异常，请检查 Python 3.10+ 环境及工具文件。' }
            throw '双端任务未完成。已保留更新日志，请查看上方原因。'
        }
        if ($Action -eq 'check') { return $base }
    } finally {
        $proc.Dispose()
    }
}
