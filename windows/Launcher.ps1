# Build our own launcher, keeping the executable, its version metadata and the jar list reviewable.
param(
    [Parameter(Mandatory)][string]$Image,
    [Parameter(Mandatory)][string]$Jdk,
    [Parameter(Mandatory)][string]$Icon,
    [Parameter(Mandatory)][ValidatePattern('^\d+\.\d+\.\d+$')][string]$Version
)
$ErrorActionPreference = 'Stop'
$finder = "${env:ProgramFiles(x86)}\Microsoft Visual Studio\Installer\vswhere.exe"
if (!(Test-Path -LiteralPath $finder)) { throw 'Install Visual Studio Build Tools with Desktop development with C++.' }
$vs = & $finder -latest -products '*' -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath
if (!$vs) { throw 'MSVC x64 tools are required.' }
$vc = (Get-ChildItem "$vs\VC\Tools\MSVC" -Directory | Where-Object { Test-Path "$($_.FullName)\bin\Hostx64\x64\cl.exe" } |
    Sort-Object { [version]$_.Name } -Descending | Select-Object -First 1).FullName
$sdk = (Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Windows Kits\Installed Roots').KitsRoot10
$ver = (Get-ChildItem "$sdk\Include" -Directory | Where-Object {
    $_.Name -match '^10\.0\.\d+\.\d+$' -and (Test-Path "$sdk\bin\$($_.Name)\x64\rc.exe") -and
    (Test-Path "$sdk\Lib\$($_.Name)\um\x64\kernel32.lib")
} | Sort-Object { [version]$_.Name } -Descending | Select-Object -First 1).Name
if (!$vc -or !$ver) { throw 'Install MSVC and the x64 Windows SDK.' }

$dir = (New-Item -ItemType Directory -Path (Join-Path (Split-Path -Parent $Image) 'compile') -Force).FullName
$jars = @(Get-ChildItem -LiteralPath "$Image/app" -File -Filter '*.jar' | Select-Object -ExpandProperty Name)
if ('StarReaderKit-desktop.jar' -cnotin $jars -or !($jars -like 'pdfbox-app-*') -or
    !($jars -like 'skiko-awt-runtime-windows-x64-*')) { throw 'Incomplete launcher input' }
if ($jars | Where-Object { $_ -cnotmatch '^[a-zA-Z0-9_.+-]+\.jar$' }) { throw 'Unexpected classpath entry' }
[Array]::Sort($jars, [StringComparer]::Ordinal)
$classpath = (@('StarReaderKit-desktop.jar') + @($jars | Where-Object { $_ -ne 'StarReaderKit-desktop.jar' }) |
    ForEach-Object { "app/$_" }) -join ';'
[IO.File]::WriteAllText("$dir/ReaderClasspath.h",'#define READER_CLASS_PATH "-Djava.class.path=' + $classpath + '"' + [Environment]::NewLine)
Copy-Item -LiteralPath $Icon -Destination "$dir/StarReader.ico"
Copy-Item -LiteralPath "$PSScriptRoot/native/StarReader.manifest" -Destination $dir
$numeric = $Version.Replace('.',',')
[IO.File]::WriteAllText("$dir/Reader.rc", @"
#pragma code_page(65001)
1 ICON "StarReader.ico"
1 24 "StarReader.manifest"
1 VERSIONINFO
FILEVERSION $numeric,0
PRODUCTVERSION $numeric,0
FILEOS 0x40004L
FILETYPE 1
BEGIN
    BLOCK "StringFileInfo"
    BEGIN
        BLOCK "080404B0"
        BEGIN
            VALUE "CompanyName", "S1lencelll\0"
            VALUE "FileDescription", "星阅 Windows 版\0"
            VALUE "FileVersion", "$Version.0\0"
            VALUE "InternalName", "StarReader\0"
            VALUE "OriginalFilename", "StarReader.exe\0"
            VALUE "ProductName", "StarReader\0"
            VALUE "ProductVersion", "$Version\0"
            VALUE "LegalCopyright", "Copyright 2026 S1lencelll\0"
        END
    END
    BLOCK "VarFileInfo"
    BEGIN
        VALUE "Translation", 0x0804, 1200
    END
END
"@, [Text.UTF8Encoding]::new($false))
$oldPath,$oldInclude,$oldLib = $env:PATH,$env:INCLUDE,$env:LIB
Push-Location -LiteralPath $dir
try {
    $env:PATH="$vc\bin\Hostx64\x64;$sdk\bin\$ver\x64;$oldPath"
    $env:INCLUDE="$vc\include;$sdk\Include\$ver\ucrt;$sdk\Include\$ver\um;$sdk\Include\$ver\shared;$Jdk\include;$Jdk\include\win32"
    $env:LIB="$vc\lib\x64;$sdk\Lib\$ver\ucrt\x64;$sdk\Lib\$ver\um\x64"
    & "$sdk\bin\$ver\x64\rc.exe" /nologo /foReader.res Reader.rc
    if ($LASTEXITCODE) { throw 'Could not compile launcher resources' }
    & "$vc\bin\Hostx64\x64\cl.exe" /nologo /utf-8 /std:c++17 /W3 /O2 /MT /EHsc /guard:cf /I. /DUNICODE /D_UNICODE "/Fe:$Image\StarReader.exe" "$PSScriptRoot\native\Launcher.cpp" Reader.res /link /SUBSYSTEM:WINDOWS /MANIFEST:NO /DYNAMICBASE /NXCOMPAT /HIGHENTROPYVA /STACK:4194304 /Brepro user32.lib shell32.lib
    if ($LASTEXITCODE) { throw 'Could not compile the StarReader launcher' }
} finally {
    $env:PATH,$env:INCLUDE,$env:LIB = $oldPath,$oldInclude,$oldLib
    Pop-Location
}
