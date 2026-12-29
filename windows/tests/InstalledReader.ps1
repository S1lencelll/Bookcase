# Administrative extraction tests the actual delivered MSI without installing it on the build machine.
# This test never writes to the user's usual book directory or changes the default application.
[CmdletBinding()]
param(
    [string]$Installer,
    [string]$ImagePath,
    [switch]$ImageOnly,
    [switch]$NoLaunch
)
$ErrorActionPreference='Stop'
$root=(Resolve-Path "$PSScriptRoot/../..").Path
$out=Join-Path $root "build/windows"
if (!$ImagePath) { $ImagePath=[IO.File]::ReadAllText("$out/image-location.txt") }
$image=(Get-Item -LiteralPath $ImagePath).FullName
if (!$image.StartsWith("$out\image-",[StringComparison]::OrdinalIgnoreCase)) { throw 'Unrecognized build image' }
$version=[IO.File]::ReadAllText("$image/app/media/version.txt").Trim()
$qa=(New-Item -ItemType Directory -Path (Join-Path $out ('qa-'+[guid]::NewGuid().ToString('N').Substring(0,10)))).FullName
Write-Host "Testing in $qa"
$reader=Join-Path $image 'StarReader.exe'
function Read-InstallerTable($Database, [string]$Table, [string[]]$Columns) {
    $quote=[char]96
    $fields=($Columns | ForEach-Object { "$quote$_$quote" }) -join ','
    $view=$Database.OpenView("SELECT $fields FROM $quote$Table$quote")
    try {
        [void]$view.Execute()
        while ($row=$view.Fetch()) {
            $values=@{}
            for ($i=1; $i -le $Columns.Length; $i++) {
                $values[$Columns[$i - 1]]=$row.StringData($i)
            }
            [pscustomobject]$values
        }
    } finally {
        [void]$view.Close()
    }
}
function Test-InstallerMetadata([string]$Path, [string]$Release) {
    $wi=New-Object -ComObject WindowsInstaller.Installer
    $db=$wi.OpenDatabase($Path,0)
    $properties=@{}
    foreach ($row in Read-InstallerTable $db 'Property' @('Property','Value')) { $properties[$row.Property]=$row.Value }
    $notice=@(Read-InstallerTable $db 'Control' @('Type','Text') | Where-Object {
        $_.Type -eq 'ScrollableText' -and $_.Text.Contains('Windows privacy summary') -and
        $_.Text.Contains('Permission is hereby granted') -and $_.Text.Contains('\u26143')
    })
    if ($notice.Count -lt 1) { throw 'Installer is missing the bilingual privacy notice or license' }
    Write-Host 'Verified the Chinese and English privacy notice and license in the installer dialog.'
    if ($db.SummaryInformation(0).Property(7) -ne 'x64;2052' -or $properties.ProductName -cne 'StarReader' -or
        $properties.ProductVersion -ne $Release -or $properties.ALLUSERS -or
        $properties.UpgradeCode -ne '{DE80D7A2-3E22-4B45-A0E2-93C6D59311AE}') { throw 'Unexpected MSI identity or scope' }
    $directories=@{}
    foreach ($row in Read-InstallerTable $db 'Directory' @('Directory','Directory_Parent','DefaultDir')) {
        $directories[$row.Directory]=$row
    }
    if ($directories.INSTALLFOLDER.Directory_Parent -ne 'UserPrograms' -or
        $directories.UserPrograms.Directory_Parent -ne 'LocalAppDataFolder' -or
        ($directories.INSTALLFOLDER.DefaultDir -split '\|')[-1] -ne 'StarReader') { throw 'Unexpected install directory' }
    $links=@(Read-InstallerTable $db 'Shortcut' @('Directory_','Name','Target'))
    if ($links.Count -ne 1 -or $links[0].Directory_ -ne 'ProgramMenuFolder' -or
        $links[0].Name -ne '星阅' -or $links[0].Target -ne '[#AppLauncher]') { throw 'Missing Start link' }
    $keys=@{}
    $extensions=@()
    $commands=0
    foreach ($entry in Read-InstallerTable $db 'Registry' @('Registry','Root','Key','Name','Value','Component_')) {
        if ($entry.Root -ne '1' -or $entry.Key -notmatch '^Software\\(StarReader\\Setup|Classes\\(Applications\\StarReader\.exe|StarReader\.Book|[.][a-z]+\\OpenWithProgids))(\\|$)' -or
            $entry.Key -match '\\UserChoice(\\|$)') { throw 'Unexpected registry target' }
        $keys[$entry.Registry]=$entry.Component_
        if ($entry.Key -match '\\[.]([a-z]+)\\OpenWithProgids$') {
            $extensions += $Matches[1]
            if ($entry.Name -ne 'StarReader.Book') { throw 'Unexpected file association' }
        }
        if ($entry.Key.EndsWith('\shell\open\command')) {
            if ($entry.Value -ne '"[#AppLauncher]" "%1"') { throw 'Incorrect document command line' }
            $commands++
        }
    }
    if (($extensions | Sort-Object) -join ',' -ne 'cbz,epub,md,pdf,txt,zip' -or $commands -ne 2) { throw 'Missing file association' }
    foreach ($component in Read-InstallerTable $db 'Component' @('Component','Attributes','KeyPath')) {
        if (([int]$component.Attributes -band 260) -ne 260 -or $keys[$component.KeyPath] -ne $component.Component) {
            throw "Missing per-user registry key path on $($component.Component)"
        }
    }
    foreach ($media in Read-InstallerTable $db 'Media' @('DiskId','Cabinet')) {
        if (!$media.Cabinet.StartsWith('#')) { throw 'MSI references an external cabinet' }
    }
    Write-Host 'Verified x64 per-user identity, component keys, Start shortcut, six Open With entries and embedded cabinets.'
}
if (!$ImageOnly) {
    if (!$Installer) { $Installer="$root/releases/windows/星阅-$version-Windows-x64.msi" }
    $msi=(Get-Item -LiteralPath $Installer).FullName
    Test-InstallerMetadata $msi $version
    $extract=Join-Path $qa '安装 校验'
    $log=Join-Path $qa 'extract.log'
    $job=Start-Process -FilePath 'msiexec.exe' -WindowStyle Hidden -Wait -PassThru -ArgumentList @(
        '/a',('"'+$msi+'"'),'/qn','/norestart',('TARGETDIR="'+$extract+'"'),'/L*v',('"'+$log+'"'))
    if ($job.ExitCode -ne 0) { throw "Administrative extraction failed ($($job.ExitCode)), see $log" }
    $targets=@(Get-ChildItem -LiteralPath $extract -Recurse -File -Filter 'StarReader.exe')
    if ($targets.Count -ne 1) { throw 'Expected exactly one launcher in MSI' }
    $reader=$targets[0].FullName
    $installed=$targets[0].Directory.FullName
    $expected=@(Get-ChildItem -LiteralPath $image -Recurse -File -Force)
    if (@(Get-ChildItem -LiteralPath $installed -Recurse -File -Force).Count -ne $expected.Count) { throw 'Incorrect MSI file count' }
    foreach ($source in $expected) {
        $relative=[IO.Path]::GetRelativePath($image,$source.FullName)
        $dest=Get-Item -LiteralPath (Join-Path $installed $relative)
        if ($dest.Length -ne $source.Length -or (Get-FileHash -LiteralPath $source.FullName).Hash -ne (Get-FileHash -LiteralPath $dest.FullName).Hash) {
            throw "MSI file mismatch: $relative"
        }
    }
    Write-Host "Matched all $($expected.Count) files by SHA-256."
    $signature=Get-AuthenticodeSignature -LiteralPath $msi
    if ($signature.Status -ne 'NotSigned') {
        . "$PSScriptRoot/../Signing.ps1"
        if (!$signature.SignerCertificate) { throw 'No signing identity found in MSI' }
        Test-ReaderSignature -File $msi -Certificate $signature.SignerCertificate
    }
    foreach ($exe in @($reader, "$installed/app/media/StarReader.Windows.exe")) {
        $info=(Get-Item -LiteralPath $exe).VersionInfo
        if ($info.ProductName -cne 'StarReader' -or $info.ProductVersion -cne $version) {
            throw "Unexpected EXE metadata: $exe"
        }
        if ($signature.SignerCertificate) {
            Test-ReaderSignature -File $exe -Certificate $signature.SignerCertificate
        }
    }
    if ($signature.SignerCertificate) { Write-Host "Verified Authenticode integrity and the same signer on MSI and both EXEs." }
}
if ($NoLaunch) {return}
$savedHome=$env:STARREADER_HOME
$env:STARREADER_HOME=Join-Path $qa '临时 书架'
$processes=[Collections.Generic.List[Diagnostics.Process]]::new()
function Start-ReaderSample([string]$title) {
    $sample=(Get-Item -Path "$root/windows/samples/$title *.txt").FullName
    $capture=Join-Path $qa ("launch-" + $processes.Count)
    $job=Start-Process -FilePath $reader -WindowStyle Hidden -WorkingDirectory $qa -PassThru -ArgumentList ('"'+$sample+'"') -RedirectStandardOutput "$capture.out" -RedirectStandardError "$capture.err"
    $processes.Add($job)
    $timeout=[DateTime]::UtcNow.AddSeconds(55)
    do {
        $window=Get-Process -Name StarReader -ErrorAction SilentlyContinue | Where-Object {
            $_.Path -eq $reader -and $_.MainWindowTitle.Contains($title)
        } | Select-Object -First 1
        if ($window) {
            if ($window.Id -notin $processes.Id) { $processes.Add($window) }
            Write-Host "Opened $($window.MainWindowTitle) (PID $($window.Id))"
            return $window.Id
        }
        if (Test-Path -LiteralPath "$env:STARREADER_HOME/startup-error.txt") { throw "Startup failed, see $env:STARREADER_HOME/startup-error.txt" }
        if ($job.HasExited -and $job.ExitCode -ne 0) { throw "Launcher exited with code $($job.ExitCode), see $capture.err" }
        Start-Sleep -Milliseconds 300
    } while ([DateTime]::UtcNow -lt $timeout)
    throw "Timed out opening $title"
}
try {
    $first=Start-ReaderSample '赤壁赋'
    $second=Start-ReaderSample '桃花源记'
    $duplicate=Start-ReaderSample '赤壁赋'
    if ($second -ne $first -or $duplicate -ne $first) { throw 'Single instance dispatch failed' }
    $window=Get-Process -Id $first
    if (!$window.CloseMainWindow() -or !$window.WaitForExit(20000)) { throw 'Window did not close cleanly' }
    $index=(Get-ChildItem -LiteralPath $env:STARREADER_HOME -Recurse -File -Filter 'library.json' | Select-Object -First 1).FullName
    $shelf=[IO.File]::ReadAllText($index) | ConvertFrom-Json
    if ($shelf.books.Count -ne 2 -or '赤壁赋' -notin $shelf.books.title -or '桃花源记' -notin $shelf.books.title) {
        throw 'Books were not correctly deduplicated and saved'
    }
    Write-Host 'Verified Unicode Open With, second launch, duplicate open and graceful save.'
} finally {
    $env:STARREADER_HOME=$savedHome
    foreach ($job in $processes) {
        if (!$job.HasExited) {
            [void]$job.CloseMainWindow()
            if (!$job.WaitForExit(8000) -and $job.Path -eq $reader) { $job.Kill() }
        }
        $job.Dispose()
    }
}
