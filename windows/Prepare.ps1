param([switch]$WithInstaller, [switch]$WithRuntime)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$work = Join-Path $root 'build/windows'
$media = Join-Path $work 'media'
New-Item -ItemType Directory -Force $media,"$work/tools","$work/deps" | Out-Null

function Get-CheckedDependency([string]$File, [string]$Hash, [string]$Url) {
    if (!(Test-Path -LiteralPath $File) -or (Get-FileHash $File -Algorithm SHA256).Hash -ne $Hash) {
        & curl.exe --fail --location --retry 3 --silent --show-error --output "$File.part" $Url
        if ($LASTEXITCODE -ne 0 -or (Get-FileHash "$File.part" -Algorithm SHA256).Hash -ne $Hash) {
            throw "Could not fetch or verify $Url"
        }
        Move-Item -LiteralPath "$File.part" -Destination $File -Force
    }
}
Get-CheckedDependency "$work/deps/pdfbox-app-3.0.6.jar" '28948291A7D6ADDB91A158292F2E9348D2143720E25A9C87C91BBDD4B088475F' 'https://repo.maven.apache.org/maven2/org/apache/pdfbox/pdfbox-app/3.0.6/pdfbox-app-3.0.6.jar'
if ($WithInstaller) {
    Get-CheckedDependency "$work/tools/wix.zip" '6AC824E1642D6F7277D0ED7EA09411A508F6116BA6FAE0AA5F2C7DAA2FF43D31' 'https://github.com/wixtoolset/wix3/releases/download/wix3141rtm/wix314-binaries.zip'
    $toolset = "$work/tools/wix-3.14.1"
    if (!(Test-Path -LiteralPath "$toolset/.ready") -or
        !(Test-Path -LiteralPath "$toolset/light.exe") -or
        !(Test-Path -LiteralPath "$toolset/candle.exe")) {
        [IO.Compression.ZipFile]::ExtractToDirectory("$work/tools/wix.zip", $toolset, $true)
        [IO.File]::WriteAllText("$toolset/.ready", "3.14.1")
    }
}
if ($WithInstaller -or $WithRuntime) {
    Get-CheckedDependency "$work/tools/temurin21.zip" 'BBEBEA1469996B276683C9299C227B294F85C847039C82633218186A4AD4FBF2' 'https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.13.1%2B2/OpenJDK21U-jdk_x64_windows_hotspot_21.0.13.1_2.zip'
    if (!(Test-Path "$work/tools/temurin/jdk-21.0.13.1+2/bin/jlink.exe")) {
        Expand-Archive -LiteralPath "$work/tools/temurin21.zip" -DestinationPath "$work/tools/temurin" -Force
    }
}
# ICO with PNG payloads. Preserve the round Android artwork at high display scales.
Add-Type -AssemblyName System.Drawing
$source = [System.Drawing.Image]::FromFile("$root/shared/media/ic_launcher_round.png")
$sizes = @(16,24,32,48,64,128,256)
$offset = 6 + $sizes.Count * 16
$writer = [System.IO.BinaryWriter]::new([System.IO.File]::Create("$media/StarReader.ico"))
try {
    $writer.Write([uint16]0);$writer.Write([uint16]1);$writer.Write([uint16]$sizes.Count)
    $images = [Collections.Generic.List[byte[]]]::new()
    foreach ($size in $sizes) {
        $bitmap = [Drawing.Bitmap]::new($size,$size)
        $g = [Drawing.Graphics]::FromImage($bitmap)
        $g.InterpolationMode = [Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
        $g.DrawImage($source,0,0,$size,$size)
        $stream = [IO.MemoryStream]::new()
        $bitmap.Save($stream,[Drawing.Imaging.ImageFormat]::Png)
        $bytes = $stream.ToArray()
        $images.Add($bytes)
        $writer.Write([byte]($size%256));$writer.Write([byte]($size%256))
        $writer.Write([uint16]0);$writer.Write([uint16]1);$writer.Write([uint16]32)
        $writer.Write([uint32]$bytes.Length);$writer.Write([uint32]$offset)
        $offset += $bytes.Length
        $stream.Dispose();$g.Dispose();$bitmap.Dispose()
    }
    foreach ($bytes in $images) { $writer.Write($bytes) }
} finally { $writer.Dispose();$source.Dispose() }
Copy-Item "$root/shared/media/sprites/*.png" -Destination $media -Force
New-Item -ItemType Directory -Force "$media/samples" | Out-Null
Copy-Item "$PSScriptRoot/samples/*.txt" -Destination "$media/samples" -Force
Copy-Item -LiteralPath "$root/shared/media/ic_launcher_round.png","$root/shared/media/res/drawable-nodpi/star_tour.jpg" -Destination $media -Force
$version = (Select-String -Path "$root/mobile-version.xcconfig" -Pattern '^MARKETING_VERSION\s*=\s*([0-9.]+)').Matches[0].Groups[1].Value
if ($version -notmatch '^\d{1,3}\.\d{1,3}\.\d{1,5}$' -or ([version]$version).Major -gt 255 -or
    ([version]$version).Minor -gt 255 -or ([version]$version).Build -gt 65535) { throw 'Invalid Windows Installer version' }
[IO.File]::WriteAllText("$media/version.txt",$version)
# Match the MSI and the native launcher. The CLR requires a four-part assembly version.
$metadata=[IO.Path]::GetFullPath("$work/StarReader.Version.cs")
[IO.File]::WriteAllText($metadata,@"
using System.Reflection;
[assembly: AssemblyTitle("星阅 Windows 播放与朗读")]
[assembly: AssemblyDescription("StarReader media and speech bridge")]
[assembly: AssemblyCompany("S1lencelll")]
[assembly: AssemblyCopyright("Copyright 2026 S1lencelll")]
[assembly: AssemblyProduct("StarReader")]
[assembly: AssemblyVersion("$version.0")]
[assembly: AssemblyFileVersion("$version.0")]
[assembly: AssemblyInformationalVersion("$version")]
"@, [Text.UTF8Encoding]::new($true))
foreach ($name in @('loft_cafe','loft_fire','loft_rain','loft_shore','stellar_letter','stellar_moon','sb_dawn')) {
    $audio = Get-Item "$root/app/src/main/res/raw/$name.ogg"
    if (!(Test-Path "$media/$name.wav") -or (Get-Item "$media/$name.wav").LastWriteTime -lt $audio.LastWriteTime) {
        & ffmpeg.exe -hide_banner -loglevel error -y -i $audio.FullName -map_metadata -1 -acodec pcm_s16le "$media/$name.wav"
        if ($LASTEXITCODE -ne 0) { throw "Audio conversion failed for $name" }
    }
}
$fx = "$env:WINDIR\Microsoft.NET\Framework64\v4.0.30319"
& "$fx\csc.exe" /nologo /optimize+ /target:winexe /platform:x64 /codepage:65001 "/resource:$PSScriptRoot\native\Slider.xaml,StarReader.Slider.xaml" "/win32icon:$media\StarReader.ico" "/out:$media\StarReader.Windows.exe" $metadata /reference:System.Web.Extensions.dll,System.Security.dll,System.Xaml.dll "/lib:$fx\WPF" /reference:System.Speech.dll,WindowsBase.dll,PresentationFramework.dll,PresentationCore.dll "$PSScriptRoot\native\StarReader.Windows.cs" "$PSScriptRoot\native\Cinema.cs"
if ($LASTEXITCODE -ne 0) { throw "Native helper build failed" }
