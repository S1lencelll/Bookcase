# Build a per-user MSI with an embedded cabinet. Only the explicitly staged image enters the package.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$ImagePath,
    [Parameter(Mandatory)][ValidatePattern('^\d+\.\d+\.\d+$')][string]$Version,
    [switch]$OfflineValidation,
    $Certificate,
    [string]$TimestampUrl,
    [string]$OutputDirectory = (Join-Path $PSScriptRoot '../releases/windows')
)
$ErrorActionPreference='Stop'
$root=Split-Path -Parent $PSScriptRoot
$work=Join-Path $root 'build/windows'
$tools=Join-Path $work 'tools/wix-3.14.1'
. "$PSScriptRoot/Signing.ps1"
$image=(Get-Item -LiteralPath $ImagePath).FullName
if (!($image.StartsWith("$work\image-",[StringComparison]::OrdinalIgnoreCase)) -or
    !(Test-Path -LiteralPath "$image/StarReader.exe") -or
    !(Test-Path -LiteralPath "$image/runtime/bin/server/jvm.dll") -or
    [IO.File]::ReadAllText("$image/app/media/version.txt").Trim() -ne $Version) {
    throw "Missing or invalid StarReader image for $Version"
}
$build=Join-Path $work ("msi-" + [Guid]::NewGuid().ToString('N').Substring(0,10))
New-Item -ItemType Directory -Path $build -Force | Out-Null
$outDir=(New-Item -ItemType Directory -Path $OutputDirectory -Force).FullName
$fileName="星阅-$Version-Windows-x64.msi"

function Get-SetupHash([string]$Name) {
    $bytes=[Text.Encoding]::UTF8.GetBytes("StarReader/Windows/x64/" + $Name.ToLowerInvariant())
    return [Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($bytes)).Substring(0,32)
}
function ConvertTo-SetupXml([string]$Value) { return [Security.SecurityElement]::Escape($Value) }
$files=[Text.StringBuilder]::new()
$extensions=[Text.StringBuilder]::new()
$program=Get-Item -LiteralPath $image
function Add-SetupFolder([IO.DirectoryInfo]$Folder) {
    $relative=[IO.Path]::GetRelativePath($image,$Folder.FullName)
    $token=Get-SetupHash "folder/$relative"
    $id=if ($relative -eq '.') {'INSTALLFOLDER'} else { "D$token" }
    $guid=[Guid]::ParseExact($token,'N').ToString('B')
    $label=ConvertTo-SetupXml $Folder.Name
    [void]$files.AppendLine(@"
      <Directory Id="$id" Name="$label">
        <Component Id="C$token" Guid="$guid" Win64="yes">
          <RegistryValue Root="HKCU" Key="Software\StarReader\Setup\Folders" Name="$id" Value="$Version" Type="string" KeyPath="yes" />
          <RemoveFolder Id="R$token" On="uninstall"/>
"@)
    foreach ($file in (Get-ChildItem -LiteralPath $Folder.FullName -File -Force | Sort-Object Name)) {
        $path=[IO.Path]::GetRelativePath($image,$file.FullName)
        if ($file.LinkType -or $file.Name -match '\.(jks|keystore|pfx|pem)$|^(\.env|release-config\.json|local\.properties)$') {
            throw "Unexpected file in product image"
        }
        $fid=if ($path -eq 'StarReader.exe') { 'AppLauncher' } else { 'F'+(Get-SetupHash $path) }
        $source=ConvertTo-SetupXml $file.FullName
        [void]$files.AppendLine("          <File Id='$fid' Source='$source'/>")
    }
    [void]$files.AppendLine("        </Component>")
    foreach ($sub in (Get-ChildItem -LiteralPath $Folder.FullName -Directory -Force | Sort-Object Name)) {
        if ($sub.LinkType) { throw "Unexpected link in image" }
        Add-SetupFolder $sub
    }
    [void]$files.AppendLine("      </Directory>")
}
Add-SetupFolder $program
foreach ($ext in @('txt','md','epub','cbz','pdf','zip')) {
    [void]$extensions.AppendLine(@"
      <RegistryValue Root="HKCU" Key="Software\Classes\Applications\StarReader.exe\SupportedTypes" Name=".$ext" Type="string" Value="" />
      <RegistryValue Root="HKCU" Key="Software\Classes\.$ext\OpenWithProgids" Name="StarReader.Book" Type="string" Value="" />
"@)
}
# Windows Installer reads this with RichEdit. Explicit UTF-16 escapes also work on a non-Chinese Windows install.
function ConvertTo-ReaderRtf([string]$Text) {
    $sb=[Text.StringBuilder]::new()
    foreach ($c in $Text.ToCharArray()) {
        $n=[int]$c
        if ($n -eq 13) {continue}
        if ($n -eq 10) {[void]$sb.Append('\par ');continue}
        if ($n -gt 126) {
            if ($n -gt 32767) {$n-=65536}
            [void]$sb.Append("\u${n}?")
        } else {
            if ($c -in @('\','{','}')) { [void]$sb.Append('\') }
            [void]$sb.Append($c)
        }
    }
    return $sb.ToString()
}
$privacy=ConvertTo-ReaderRtf ([IO.File]::ReadAllText("$PSScriptRoot/PRIVACY.txt").Trim())
$license=ConvertTo-ReaderRtf ([IO.File]::ReadAllText("$root/LICENSE").Trim())
$heading=ConvertTo-ReaderRtf '星阅 Windows 版 · 安装须知'
$instructions=ConvertTo-ReaderRtf '仅安装到当前用户的应用目录。在开始菜单和文件「打开方式」中添加星阅，保留默认程序。可通过 Windows 设置中的「应用」卸载 StarReader，卸载时保留个人书架。初次使用默认离线，首次联网前可选择仅在本机使用。'
$notice='{\rtf1\ansi\uc1\deff0{\fonttbl{\f0 Segoe UI;}{\f1 Microsoft YaHei;}}\f1\fs22\b '+$heading+'\b0\par\fs19 '+$instructions+'\par\par '+$privacy+'\par\par\f0 '+$license+'}'
[IO.File]::WriteAllText("$build/license.rtf",$notice,[Text.Encoding]::ASCII)
$rtf=ConvertTo-SetupXml "$build/license.rtf"
$icon=ConvertTo-SetupXml "$work/media/StarReader.ico"
# Only OpenWithProgids and SupportedTypes. Do not set defaults or write UserChoice.
$xml=@"
<?xml version="1.0" encoding="UTF-8"?>
<Wix xmlns="http://schemas.microsoft.com/wix/2006/wi">
  <Product Id="*" Name="StarReader" Manufacturer="S1lencelll" Language="2052" Codepage="936"
           Version="$Version" UpgradeCode="{DE80D7A2-3E22-4B45-A0E2-93C6D59311AE}">
    <Package InstallerVersion="500" Compressed="yes" InstallScope="perUser"
             InstallPrivileges="limited" SummaryCodepage="936" Description="星阅 Windows 版" />
    <MajorUpgrade AllowSameVersionUpgrades="yes" Schedule="afterInstallInitialize"
                  DowngradeErrorMessage="电脑上已有更新版本的星阅。" />
    <!-- Most of the image is already compressed (JARs, jlink and artwork). -->
    <MediaTemplate EmbedCab="yes" CompressionLevel="mszip"/>
    <Icon Id="Reader.ico" SourceFile="$icon"/>
    <Property Id="ARPPRODUCTICON" Value="Reader.ico"/>
    <Property Id="ARPURLINFOABOUT" Value="https://github.com/S1lencelll/Bookcase"/>
    <Property Id="ARPCONTACT" Value="S1lencelll"/>
    <Condition Message="星阅需要 64 位 Windows。">Installed OR VersionNT64</Condition>
    <Directory Id="TARGETDIR" Name="SourceDir">
      <Directory Id="LocalAppDataFolder">
        <Directory Id="UserPrograms" Name="Programs">
$files
        </Directory>
      </Directory>
      <Directory Id="ProgramMenuFolder">
        <Component Id="ReaderLinks" Guid="{D6DCC830-B433-4F96-B0A3-6BA8A3EBA6F1}" Win64="yes">
          <Shortcut Id="ReaderStart" Name="星阅" Icon="Reader.ico" WorkingDirectory="INSTALLFOLDER"
                    Target="[#AppLauncher]" Description="打开星阅书架" />
          <RegistryValue Root="HKCU" Key="Software\StarReader\Setup" Name="Version" Type="string" Value="$Version" KeyPath="yes"/>
          <RegistryValue Root="HKCU" Key="Software\Classes\Applications\StarReader.exe" Name="FriendlyAppName" Type="string" Value="星阅"/>
          <RegistryValue Root="HKCU" Key="Software\Classes\Applications\StarReader.exe\shell\open\command" Type="string"
                         Value="&quot;[#AppLauncher]&quot; &quot;%1&quot;"/>
          <RegistryValue Root="HKCU" Key="Software\Classes\StarReader.Book" Type="string" Value="星阅文档"/>
          <RegistryValue Root="HKCU" Key="Software\Classes\StarReader.Book\DefaultIcon" Type="string" Value="&quot;[#AppLauncher]&quot;,0"/>
          <RegistryValue Root="HKCU" Key="Software\Classes\StarReader.Book\shell\open\command" Type="string"
                         Value="&quot;[#AppLauncher]&quot; &quot;%1&quot;"/>
$extensions
        </Component>
      </Directory>
    </Directory>
    <Feature Id="StarReader" Title="星阅" Level="1" Absent="disallow">
      <ComponentRef Id="ReaderLinks"/>
$((([regex]::Matches($files.ToString(),'<Component Id="([^"]+)"')) | ForEach-Object { "      <ComponentRef Id='" + $_.Groups[1].Value + "'/>" }) -join [Environment]::NewLine)
    </Feature>
    <WixVariable Id="WixUILicenseRtf" Value="$rtf"/>
    <UIRef Id="WixUI_Minimal"/>
    <Property Id="WIXUI_EXITDIALOGOPTIONALCHECKBOXTEXT" Value="启动星阅"/>
    <Property Id="WIXUI_EXITDIALOGOPTIONALCHECKBOX" Value="1"/>
    <Property Id="WixShellExecTarget" Value="[#AppLauncher]"/>
    <CustomAction Id="LaunchReader" BinaryKey="WixCA" DllEntry="WixShellExec" Impersonate="yes"/>
    <UI>
      <Publish Dialog="ExitDialog" Control="Finish" Event="DoAction" Value="LaunchReader" Order="1">
        WIXUI_EXITDIALOGOPTIONALCHECKBOX = 1 AND NOT Installed
      </Publish>
    </UI>
  </Product>
</Wix>
"@
[IO.File]::WriteAllText("$build/StarReader.wxs",$xml,[Text.UTF8Encoding]::new($true))
$priorTemp,$priorTmp=$env:TEMP,$env:TMP
try {
    $env:TEMP=$env:TMP=$build
    & "$tools/candle.exe" -nologo -arch x64 -out "$build/StarReader.wixobj" "$build/StarReader.wxs"
    if ($LASTEXITCODE -ne 0) { throw 'WiX compilation failed' }
    $validationFlags = @()
    if ($OfflineValidation) {
        Write-Warning 'Offline verification selected. ICE requires the Windows Installer service.'
        $validationFlags += '-sval'
    }
    & "$tools/light.exe" -nologo -spdb -ext WixUIExtension -ext WixUtilExtension -cultures:zh-cn @validationFlags -out "$build/$fileName" "$build/StarReader.wixobj"
    if ($LASTEXITCODE -ne 0) { throw 'MSI linking or validation failed' }
    if ($Certificate) {
        Invoke-ReaderSignature -File "$build/$fileName" -Certificate $Certificate -TimestampUrl $TimestampUrl
    }
} finally {
    $env:TEMP=$priorTemp
    $env:TMP=$priorTmp
}
if ($OfflineValidation) {
    & "$PSScriptRoot/tests/InstalledReader.ps1" -ImagePath $image -Installer "$build/$fileName" -NoLaunch
}
Copy-Item -LiteralPath "$build/$fileName" -Destination "$outDir/$fileName" -Force
Write-Host "Installer ready: $outDir/$fileName"
