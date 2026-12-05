# SPDX-FileCopyrightText: 2026 David Ruiz Duarte (viajatech) <https://viajatech.com>
# SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
# Agente Isabella · Autor: David Ruiz Duarte (viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
# Modificado para Android Voice Agent (grachos, 2026): versión PowerShell para Windows (ver docs/CAMBIOS.md).
# Compila una app SIN Gradle ni Android Studio: aapt2 → javac → d8 → zipalign → apksigner (PowerShell).
# Uso: .\windows\compilar.ps1 voiceagent
param([Parameter(Mandatory)][string]$App)
. "$PSScriptRoot\comun.ps1"
Add-Type -AssemblyName System.IO.Compression, System.IO.Compression.FileSystem

$Dir = Join-Path $Raiz "apps\$App"
if (-not (Test-Path "$Dir\app.conf")) { throw "No existe $Dir\app.conf" }
$conf = @{}; foreach ($l in Get-Content "$Dir\app.conf" -Encoding UTF8) { if ($l -match '^\s*([A-Z_]+)="?([^"]*)"?') { $conf[$Matches[1]] = $Matches[2] } }

$Java = Ruta-Java; $env:JAVA_HOME = $Java; $env:PATH = "$Java\bin;$env:PATH"
$Sdk = Ruta-Sdk
$BT = Join-Path $Sdk 'build-tools\35.0.0'; if (-not (Test-Path $BT)) { $BT = Join-Path $Sdk 'build-tools\34.0.0' }
$AndroidJar = Join-Path $Sdk 'platforms\android-34\android.jar'
foreach ($f in @("$BT\aapt2.exe", $AndroidJar)) { if (-not (Test-Path $f)) { throw "Falta $f : corre .\windows\preparar_windows.ps1 -AceptoLicencia" } }

# Llave de firma: es TUYA, se crea una vez en llaves\. Su contraseña va cifrada con DPAPI (solo TU usuario de Windows en
# ESTA máquina puede leerla): si cambias de equipo copia llaves\ y vuelve a guardar la contraseña. Nunca se imprime.
$Llave = Join-Path $Raiz 'llaves\android-voice-agent.jks'; $Alias = 'android-voice-agent'
$PassArchivo = Join-Path $Raiz 'llaves\keystore.pass.dpapi'
function Contrasena-Llave {
    if ($env:KS_PASS) { return $env:KS_PASS }
    if (-not (Test-Path $PassArchivo)) { return $null }
    $seguro = Get-Content $PassArchivo | ConvertTo-SecureString
    $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($seguro)
    try { return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr) } finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr) }
}
if (-not (Test-Path $Llave)) {
    New-Item -ItemType Directory -Force (Split-Path $Llave) | Out-Null
    Proteger-Ruta (Split-Path $Llave)
    if (-not (Contrasena-Llave)) {
        $bytes = New-Object byte[] 24; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
        ConvertTo-SecureString ([Convert]::ToBase64String($bytes)) -AsPlainText -Force | ConvertFrom-SecureString | Set-Content $PassArchivo
    }
    $env:KS_PASS = Contrasena-Llave
    & keytool -genkeypair -keystore $Llave -alias $Alias -keyalg RSA -keysize 4096 -validity 36500 `
        -dname 'CN=Android Voice Agent, OU=Basado en Android Voice Agent de David Ruiz Duarte - viajatech, C=MX' `
        -storepass:env KS_PASS -keypass:env KS_PASS
    if ($LASTEXITCODE) { throw 'keytool falló' }
    Write-Host "Llave nueva (tuya): $Llave — respáldala junto con keystore.pass.dpapi (esa contraseña SOLO la abre tu usuario en este equipo)."
}
$env:KS_PASS = Contrasena-Llave
if (-not $env:KS_PASS) { throw "No encuentro la contraseña de la llave ($PassArchivo). Pon `$env:KS_PASS o regenera la llave." }

$T = Join-Path ([IO.Path]::GetTempPath()) ("android-voice-agent-$App." + [Guid]::NewGuid().ToString('N').Substring(0, 8))
foreach ($s in 'gen', 'clases', 'dex') { New-Item -ItemType Directory -Force "$T\$s" | Out-Null }
New-Item -ItemType Directory -Force "$Dir\build" | Out-Null
$VersionCodigo = [int]([DateTimeOffset]::UtcNow.ToUnixTimeSeconds() / 60)

function Ejecuta { param($Exe, [string[]]$Argumentos) & $Exe @Argumentos; if ($LASTEXITCODE) { throw "$Exe falló ($LASTEXITCODE)" } }

Ejecuta "$BT\aapt2.exe" @('compile', '--dir', "$Dir\res", '-o', "$T\res.zip")
# El ayudante sin root (sondeo.jar) viaja dentro de la app: así la app puede arrancarlo sola (ADB local) sin computadora.
New-Item -ItemType Directory -Force "$T\assets" | Out-Null
if ($App -eq 'voiceagent') {
    $jarAyudante = Join-Path $Raiz 'herramientas\sondeo_llamada\sondeo.jar'
    if (-not (Test-Path $jarAyudante)) { throw "Falta $jarAyudante" }
    Copy-Item $jarAyudante "$T\assets\sondeo.jar"
}
Ejecuta "$BT\aapt2.exe" @('link', '-o', "$T\base.apk", '-I', $AndroidJar, '-A', "$T\assets", '--manifest', "$Dir\AndroidManifest.xml", '-R', "$T\res.zip",
    '--java', "$T\gen", '--auto-add-overlay', '--min-sdk-version', '34', '--target-sdk-version', '34',
    '--version-code', "$VersionCodigo", '--version-name', $conf['VERSION_NOMBRE'])

# javac lee la lista de fuentes de un archivo; cada ruta entre comillas y con «/».
$fuentes = @(Get-ChildItem "$Dir\src", "$T\gen" -Recurse -Filter *.java | ForEach-Object { '"' + ($_.FullName -replace '\\', '/') + '"' })
[IO.File]::WriteAllLines("$T\fuentes.txt", $fuentes, (New-Object System.Text.UTF8Encoding($false)))
Ejecuta 'javac' @('-encoding', 'UTF-8', '-source', '8', '-target', '8', '-Xlint:-options', '-bootclasspath', "$AndroidJar;$BT\core-lambda-stubs.jar",
    '-d', "$T\clases", "@$T\fuentes.txt")
Ejecuta 'jar' @('cf', "$T\clases.jar", '-C', "$T\clases", '.')
Ejecuta "$BT\d8.bat" @('--release', '--min-api', '34', '--lib', $AndroidJar, '--output', "$T\dex", "$T\clases.jar")

# classes.dex al APK base (un APK es un zip).
$zip = [IO.Compression.ZipFile]::Open("$T\base.apk", 'Update')
try { [void][IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, "$T\dex\classes.dex", 'classes.dex') } finally { $zip.Dispose() }

Ejecuta "$BT\zipalign.exe" @('-f', '-p', '4', "$T\base.apk", "$T\alineado.apk")
Ejecuta "$BT\apksigner.bat" @('sign', '--ks', $Llave, '--ks-key-alias', $Alias, '--ks-pass', 'env:KS_PASS', '--out', "$Dir\build\$App.apk", "$T\alineado.apk")
$env:KS_PASS = $null
Write-Host "Listo: $Dir\build\$App.apk ($($conf['NOMBRE']) $($conf['VERSION_NOMBRE']), código $VersionCodigo)"
