# Creates the PlayME release signing key in %USERPROFILE%\keys\play-me-android\.
# Run it once, yourself: it asks for the password, so the password is never written in chat or in the repo.
# Back up the whole folder afterwards. Losing the key means updates can no longer be installed over this app.
$ErrorActionPreference = 'Stop'
$dir = Join-Path $env:USERPROFILE 'keys\play-me-android'
$jks = Join-Path $dir 'play-me-release.jks'
if (Test-Path $jks) { Write-Host "Already exists: $jks"; exit 0 }

$keytool = 'C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe'
if (-not (Test-Path $keytool)) { $keytool = (Get-Command keytool).Source }

$a = Read-Host 'Keystore password (6+ characters)' -AsSecureString
$b = Read-Host 'Same password again' -AsSecureString
$pa = [Runtime.InteropServices.Marshal]::PtrToStringBSTR([Runtime.InteropServices.Marshal]::SecureStringToBSTR($a))
$pb = [Runtime.InteropServices.Marshal]::PtrToStringBSTR([Runtime.InteropServices.Marshal]::SecureStringToBSTR($b))
if ($pa -ne $pb) { throw 'The passwords do not match.' }
if ($pa.Length -lt 6) { throw 'Use at least 6 characters.' }

New-Item -ItemType Directory -Force $dir | Out-Null
# The password goes to keytool through environment variables, not on its command line.
$env:PLAYME_KS_PASS = $pa
try {
    & $keytool -genkeypair -v -keystore $jks -storetype PKCS12 -alias playme -keyalg RSA -keysize 4096 -validity 10000 `
        -dname 'CN=PlayME, O=Beyond Vision' -storepass:env PLAYME_KS_PASS -keypass:env PLAYME_KS_PASS
    if ($LASTEXITCODE -ne 0) { throw 'keytool failed.' }
} finally { Remove-Item Env:PLAYME_KS_PASS }

# Gradle reads this file (see app/build.gradle.kts). PKCS12 uses one password for the store and the key.
@"
storeFile=play-me-release.jks
storePassword=$pa
keyAlias=playme
keyPassword=$pa
"@ | Set-Content -Encoding ascii (Join-Path $dir 'keystore.properties')
Write-Host "Created $jks and keystore.properties. Back up $dir."
