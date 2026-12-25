#Requires -Version 7.0
# Local Windows release owner only. No key creation, export to CI or replacement.
[CmdletBinding(DefaultParameterSetName='Verify')]
param(
    [string]$KeyDirectory = (Join-Path (Get-Location).Path '.gow3-signing\android-port-v2'),
    [Parameter(Mandatory,ParameterSetName='Sign')][string]$AndroidV3Request,
    [Parameter(Mandatory,ParameterSetName='Sign')][string]$RequestHash,
    [Parameter(Mandatory,ParameterSetName='Backup')][string]$BackupPath
)
Set-StrictMode -Version Latest
$ErrorActionPreference='Stop'
$pin='3c80d0e7c1c1d15de4f80899faef4728e03bb21b470bc43fcf26c3abc92bd574'
$pubFile=Join-Path $KeyDirectory 'android-port.cer'
if((Get-FileHash -LiteralPath $pubFile -Algorithm SHA256).Hash -ne $pin){throw 'Public certificate mismatch. Do not generate a new key.'}
if((Get-Content -LiteralPath (Join-Path $KeyDirectory 'certificate.sha256') -Raw).Trim() -ne $pin){throw 'Unexpected signing identity'}
$sealed=[IO.File]::ReadAllBytes((Join-Path $KeyDirectory 'android-port.pfx.dpapi'))
$pfx=[Security.Cryptography.ProtectedData]::Unprotect($sealed,$null,[Security.Cryptography.DataProtectionScope]::CurrentUser)
try {
    $cert=[Security.Cryptography.X509Certificates.X509Certificate2]::new($pfx,[string]::Empty,[Security.Cryptography.X509Certificates.X509KeyStorageFlags]::EphemeralKeySet -bor [Security.Cryptography.X509Certificates.X509KeyStorageFlags]::Exportable)
} finally { [Array]::Clear($pfx,0,$pfx.Length) }
try {
    if(!$cert.HasPrivateKey -or $cert.GetCertHashString('SHA256') -ne $pin -or $cert.NotAfter -lt (Get-Date)){throw 'Unexpected release key'}
    $key=[Security.Cryptography.X509Certificates.RSACertificateExtensions]::GetRSAPrivateKey($cert)
    $pub=[Security.Cryptography.X509Certificates.RSACertificateExtensions]::GetRSAPublicKey($cert)
    if($key.KeySize -ne 3072){throw 'Unexpected key size'}
    $hash=[Security.Cryptography.HashAlgorithmName]::SHA256
    $padding=[Security.Cryptography.RSASignaturePadding]::Pkcs1
    $challenge=[Security.Cryptography.RandomNumberGenerator]::GetBytes(64)
    $proof=$key.SignData($challenge,$hash,$padding)
    if(!$pub.VerifyData($challenge,$proof,$hash,$padding)){throw 'Signing self-test failed'}
    if($PSCmdlet.ParameterSetName -eq 'Sign') {
        $message=[Convert]::FromBase64String($AndroidV3Request)
        if([Convert]::ToHexString([Security.Cryptography.SHA256]::HashData($message)) -ne $RequestHash){throw 'Unapproved signing request'}
        # Only one Android v3 digest and this exact certificate. Android SDK algorithm RSA SHA-256.
        $stream=[IO.MemoryStream]::new($message,$false)
        $r=[IO.BinaryReader]::new($stream)
        try {
            if($message.Length -lt 1000 -or $message.Length -gt 4096 -or
               $r.ReadUInt32() -ne 44 -or $r.ReadUInt32() -ne 40 -or
               $r.ReadUInt32() -ne 0x103 -or $r.ReadUInt32() -ne 32){throw 'Unexpected Android v3 signing format'}
            [void]$r.ReadBytes(32)
            $count=$cert.RawData.Length
            if($r.ReadUInt32() -ne ($count+4) -or $r.ReadUInt32() -ne $count -or
               [Convert]::ToBase64String($r.ReadBytes($count)) -cne [Convert]::ToBase64String($cert.RawData)){throw 'Signing certificate mismatch'}
            $sdkMin=$r.ReadUInt32()
            $sdkMax=$r.ReadUInt32()
            if($sdkMin -gt 30 -or $sdkMax -ne 2147483647 -or $r.ReadUInt32() -ne 0 -or $stream.Position -ne $message.Length){throw 'Unexpected Android SDK limits or attributes'}
        } finally { $r.Dispose(); $stream.Dispose() }
        $signed=$key.SignData($message,$hash,$padding)
        if(!$pub.VerifyData($message,$signed,$hash,$padding)){throw 'Signature self-test failed'}
        [Convert]::ToBase64String($signed)
    } elseif($PSCmdlet.ParameterSetName -eq 'Backup') {
        if([IO.Path]::GetExtension($BackupPath) -notin '.p12','.pfx'){throw 'Use a new private .p12 or .pfx on an offline drive'}
        $pass=Read-Host 'New offline backup passphrase (keep it in a password manager)' -AsSecureString
        if($pass.Length -lt 16){throw 'Use a strong passphrase of at least 16 characters'}
        $protectedCopy=$cert.Export([Security.Cryptography.X509Certificates.X509ContentType]::Pfx,$pass)
        try {
            $check=[Security.Cryptography.X509Certificates.X509Certificate2]::new($protectedCopy,$pass,[Security.Cryptography.X509Certificates.X509KeyStorageFlags]::EphemeralKeySet)
            try {if(!$check.HasPrivateKey -or $check.GetCertHashString('SHA256') -ne $pin){throw 'Backup verification failed'}} finally {$check.Dispose()}
            $f=[IO.File]::Open([IO.Path]::GetFullPath($BackupPath),[IO.FileMode]::CreateNew,[IO.FileAccess]::Write,[IO.FileShare]::None)
            try {$f.Write($protectedCopy,0,$protectedCopy.Length); $f.Flush($true)} finally {$f.Dispose()}
        } finally {$pass.Dispose(); [Array]::Clear($protectedCopy,0,$protectedCopy.Length)}
        "Encrypted portable backup verified $pin"
    } else { "Verified Android signing identity $pin" }
} finally {
    if(Get-Variable 'pub' -ErrorAction Ignore){$pub.Dispose()}
    if(Get-Variable 'key' -ErrorAction Ignore){$key.Dispose()}
    $cert.Dispose()
}
