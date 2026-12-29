# Requires 64-bit PowerShell 7, Gradle 8.9, Java 21, ffmpeg and the Windows .NET Framework.
# The only end-user output is the Windows Installer package. Never bundle the workspace itself.
param(
    [string]$Gradle = 'gradle.bat',
    [switch]$Offline,
    [switch]$OfflineValidation,
    [switch]$LocalSigning,
    [string]$SigningThumbprint=$env:STARREADER_WINDOWS_SIGNING_THUMBPRINT,
    [string]$TimestampUrl,
    [switch]$PackageOnly,
    [switch]$ImageOnly
)
$ErrorActionPreference = 'Stop'
if (!$IsWindows -or ![Environment]::Is64BitProcess) { throw "Use 64-bit PowerShell 7 on Windows." }
$root = Split-Path -Parent $PSScriptRoot
$work = Join-Path $root 'build/windows'
$media = Join-Path $work 'media'
. "$PSScriptRoot/Signing.ps1"
$signer=Get-ReaderSigningCertificate -LocalSigning:$LocalSigning -SigningThumbprint $SigningThumbprint
if (!$signer) {Write-Warning 'No signing certificate configured. Use -LocalSigning for a local test build.'}
& "$PSScriptRoot/Prepare.ps1" -WithRuntime -WithInstaller:(!$ImageOnly)
$version = [IO.File]::ReadAllText("$media/version.txt").Trim()
$jdk = "$work/tools/temurin/jdk-21.0.13.1+2"
if (!$PackageOnly) {
    if (!$env:JAVA_HOME -or !(Test-Path "$env:JAVA_HOME/bin/java.exe")) { $env:JAVA_HOME=$jdk }
    $flags = @('-p',"$root/shared",'--console=plain','-PstarreaderWindows=true','windowsRuntime','desktopTest')
    if ($Offline) { $flags += '--offline' }
    & $Gradle @flags
    if ($LASTEXITCODE -ne 0) { throw 'Desktop compilation or tests failed' }
}
if (!(Test-Path "$work/input/StarReaderKit-desktop.jar")) { throw "Compile windowsRuntime first" }
$runtime = "$work/runtime-21.0.13.1"
if (!(Test-Path "$runtime/release")) {
    $modules = 'java.base,java.desktop,java.net.http,java.management,java.logging,java.naming,java.prefs,java.sql,java.xml,java.security.jgss,jdk.crypto.ec,jdk.charsets,jdk.unsupported,jdk.localedata,jdk.zipfs,jdk.accessibility,java.scripting,java.xml.crypto,jdk.naming.dns'
    & "$jdk/bin/jlink.exe" --module-path "$jdk/jmods" --add-modules $modules --strip-debug --no-header-files --no-man-pages --compress=zip-6 --output $runtime
    if ($LASTEXITCODE -ne 0) { throw "Runtime creation failed" }
}
$dest = Join-Path $work ("image-" + [Guid]::NewGuid().ToString('N').Substring(0,10))
$image = Join-Path $dest "StarReader"
New-Item -ItemType Directory -Path "$image/app" -Force | Out-Null
Copy-Item -LiteralPath $runtime -Destination "$image/runtime" -Recurse
Get-ChildItem -LiteralPath "$work/input" -File -Filter '*.jar' | Copy-Item -Destination "$image/app"
& "$PSScriptRoot/Launcher.ps1" -Image $image -Jdk $jdk -Icon "$media/StarReader.ico" -Version $version
$target = "$image/app/media"
New-Item -ItemType Directory -Force "$target/licenses" | Out-Null
# Copy only the allowlisted product files, never Gradle configuration or user data.
$files = @("ic_launcher_round.png","starlight_home.png","starlight_cat.png","starlight_dragon.png","star_empty.png","star_tour.jpg","StarReader.Windows.exe","version.txt","sb_dawn.wav","loft_cafe.wav","loft_rain.wav","loft_fire.wav","loft_shore.wav","stellar_letter.wav","stellar_moon.wav")
foreach ($file in $files) {Copy-Item -LiteralPath "$media/$file" -Destination $target}
Copy-Item -LiteralPath "$media/samples" -Destination $target -Recurse
Copy-Item -LiteralPath "$root/LICENSE" -Destination "$target/licenses/StarReader.txt"
Copy-Item -LiteralPath "$PSScriptRoot/PRIVACY.txt" -Destination "$target/隐私说明.txt"
Copy-Item -LiteralPath "$PSScriptRoot/USAGE.txt" -Destination "$target/使用说明.txt"
Copy-Item -LiteralPath "$PSScriptRoot/NOTICE.txt" -Destination "$target/licenses/ThirdParty.txt"
# Retain the dependency notices in the jars and expose PDFBox's notices alongside the application license.
$archive=[IO.Compression.ZipFile]::OpenRead("$work/input/pdfbox-app-3.0.6.jar")
try {
    foreach ($item in $archive.Entries) {
        if($item.FullName -match '^META-INF/(LICENSE|NOTICE)(\.txt)?$') {
            [IO.Compression.ZipFileExtensions]::ExtractToFile($item,"$target/licenses/PDFBox-$($item.Name).txt",$true)
        }
    }
} finally { $archive.Dispose() }
foreach ($binary in @("$image/StarReader.exe","$target/StarReader.Windows.exe")) {
    $info=(Get-Item -LiteralPath $binary).VersionInfo
    if ($info.ProductName -cne 'StarReader' -or $info.ProductVersion -cne $version) {
        throw "Unexpected product metadata in $binary"
    }
    if ($signer) {
        Invoke-ReaderSignature -File $binary -Certificate $signer -TimestampUrl $TimestampUrl
    }
}
[IO.File]::WriteAllText("$work/image-location.txt",$image)
if (!$ImageOnly) {
    & "$PSScriptRoot/Installer.ps1" -ImagePath $image -Version $version -OfflineValidation:$OfflineValidation -Certificate $signer -TimestampUrl $TimestampUrl
}
