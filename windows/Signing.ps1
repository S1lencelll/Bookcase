# Authenticode signing for the two StarReader executables and their outer installer.
# The local key is scoped to the current user's Personal store. No root/publisher trust is changed.
function Get-ReaderSigningCertificate {
    [CmdletBinding()]
    param([switch]$LocalSigning, [string]$SigningThumbprint)
    if ($LocalSigning -and $SigningThumbprint) { throw 'Choose either local signing or a certificate thumbprint.' }
    $today=Get-Date
    if (!$SigningThumbprint) {
        $name='CN=星阅 StarReader 本地自签'
        $friendly='星阅 Windows 本机构建 · 代码签名'
        $existing=Get-ChildItem -LiteralPath 'Cert:\CurrentUser\My' -CodeSigningCert | Where-Object {
            $_.Subject -eq $name -and $_.Issuer -eq $name -and $_.FriendlyName -eq $friendly -and
            $_.HasPrivateKey -and $_.NotBefore -le $today -and $_.NotAfter -gt $today
        } | Sort-Object NotAfter -Descending | Select-Object -First 1
        if ($existing) { return $existing }
        if (!$LocalSigning) { return }
        $options=@{
            Type='CodeSigningCert'
            Subject=$name
            FriendlyName=$friendly
            CertStoreLocation='Cert:\CurrentUser\My'
            Provider='Microsoft Software Key Storage Provider'
            KeyAlgorithm='RSA'
            KeyLength=3072
            KeyUsage='DigitalSignature'
            KeyExportPolicy='NonExportable'
            HashAlgorithm='SHA256'
            NotAfter=$today.AddYears(3)
        }
        $created=New-SelfSignedCertificate @options -ErrorAction Stop
        return Get-Item -LiteralPath "Cert:\CurrentUser\My\$($created.Thumbprint)"
    }
    $id=$SigningThumbprint.Replace(' ','')
    if ($id -notmatch '^[A-Fa-f0-9]{40}$') { throw 'Invalid signing certificate thumbprint' }
    $cert=Get-Item -LiteralPath "Cert:\CurrentUser\My\$id" -ErrorAction Stop
    if (!$cert.HasPrivateKey -or $cert.NotAfter -le $today -or $cert.NotBefore -gt $today -or
        $cert.EnhancedKeyUsageList.ObjectId -notcontains '1.3.6.1.5.5.7.3.3') {
        throw 'A valid personal code signing certificate with a private key is required.'
    }
    return $cert
}

function Get-ReaderSignTool {
    $sdk=Get-ChildItem -Path "${env:ProgramFiles(x86)}\Windows Kits\10\bin\*\x64\signtool.exe" -ErrorAction SilentlyContinue |
        Sort-Object { [version]$_.Directory.Parent.Name } -Descending | Select-Object -First 1
    if (!$sdk) { throw 'Install the Windows SDK Signing Tools for Desktop Apps.' }
    return $sdk.FullName
}

function Test-ReaderSignature {
    [CmdletBinding()]
    param([Parameter(Mandatory)][string]$File, [Parameter(Mandatory)]$Certificate)
    $path=(Get-Item -LiteralPath $File).FullName
    if (!('StarReader.WindowsFileSignature' -as [type])) {
        Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
namespace StarReader {
    public static class WindowsFileSignature {
        [DllImport("msi.dll", CharSet=CharSet.Unicode, ExactSpelling=true)]
        private static extern int MsiGetFileSignatureInformationW(string path, uint flags,
            out IntPtr signer, byte[] hash, ref uint length);
        [DllImport("crypt32.dll")]
        private static extern bool CertFreeCertificateContext(IntPtr cert);
        public static void CheckIntegrity(string path) {
            IntPtr signer = IntPtr.Zero;
            uint size = 4096;
            try {
                // MSI_INVALID_HASH_IS_FATAL, including when the signer is locally self-issued.
                int result = MsiGetFileSignatureInformationW(path, 1, out signer, new byte[size], ref size);
                if (result != 0 || signer == IntPtr.Zero || size == 0)
                    throw new InvalidOperationException("Authenticode integrity check failed: 0x" + result.ToString("X8"));
            } finally {
                if (signer != IntPtr.Zero) CertFreeCertificateContext(signer);
            }
        }
    }
}
'@
    }
    [StarReader.WindowsFileSignature]::CheckIntegrity($path)
    $signature=Get-AuthenticodeSignature -LiteralPath $path
    if ($signature.SignerCertificate.Thumbprint -ne $Certificate.Thumbprint -or
        $signature.SignatureType -ne 'Authenticode' -or $signature.Status -in @('HashMismatch','NotSigned')) {
        throw "Unexpected signer or invalid file signature on $path"
    }
    if ($Certificate.Subject -ne $Certificate.Issuer) {
        $tool=Get-ReaderSignTool
        & $tool verify /pa /all $path
        if ($LASTEXITCODE -ne 0 -or $signature.Status -ne 'Valid') { throw "Publisher trust failed for $path" }
    }
    Write-Host "Verified embedded signature and file integrity: $([IO.Path]::GetFileName($path))"
}

function Invoke-ReaderSignature {
    [CmdletBinding()]
    param([string]$File, $Certificate, [string]$TimestampUrl)
    $target=Get-Item -LiteralPath $File
    $path=$target.FullName
    $tool=Get-ReaderSignTool
    $options=@('sign','/s','My','/sha1',$Certificate.Thumbprint,'/fd','SHA256','/d','星阅 StarReader')
    if ($TimestampUrl) {
        if ($TimestampUrl -notmatch '^https://[^/\s]+/') { throw 'Use an HTTPS RFC 3161 timestamp service.' }
        $options+=@('/tr',$TimestampUrl,'/td','SHA256')
    }
    # Restore file attributes even when the signing tool exits with an error.
    $restoreReadOnly=$target.IsReadOnly
    try {
        if ($restoreReadOnly) { $target.IsReadOnly=$false }
        & $tool @options $path
        if ($LASTEXITCODE -ne 0) { throw "Signing failed for $path" }
    } finally {
        if ($restoreReadOnly) { (Get-Item -LiteralPath $path).IsReadOnly=$true }
    }
    Test-ReaderSignature -File $path -Certificate $Certificate
}
