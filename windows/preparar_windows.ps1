# SPDX-FileCopyrightText: 2026 David Ruiz Duarte (viajatech) <https://viajatech.com>
# SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
# Agente Isabella · Autor: David Ruiz Duarte (viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
# Modificado para Android Voice Agent (grachos, 2026): versión PowerShell para Windows (ver docs/CAMBIOS.md).
# Prepara una PC con Windows para compilar Android Voice Agent. Se puede correr las veces que sea.
#   .\windows\preparar_windows.ps1 -Verificar          solo revisa, no instala nada
#   .\windows\preparar_windows.ps1 -AceptoLicencia     instala lo que falte; aceptar la licencia del SDK de Android
#                                                      (Google) es decisión del usuario, por eso va como bandera explícita
# Todo se instala a nivel de usuario (sin administrador): JDK en %LOCALAPPDATA%\Programs\temurin-17, SDK en
# %LOCALAPPDATA%\Android\Sdk (o ANDROID_HOME). Node.js y Python se instalan aparte (ver el final).
param([switch]$Verificar, [switch]$AceptoLicencia)
. "$PSScriptRoot\comun.ps1"
if (-not ($Verificar -or $AceptoLicencia)) { Write-Host 'Uso: .\windows\preparar_windows.ps1 -Verificar | -AceptoLicencia'; exit 2 }
$ProgressPreference = 'SilentlyContinue'   # Invoke-WebRequest es lentísimo con la barra de progreso en PS 5.1
$Sdk = Ruta-Sdk
$Jdk = Join-Path $env:LOCALAPPDATA 'Programs\temurin-17'
$Paquetes = @('platform-tools', 'platforms;android-34', 'build-tools;35.0.0', 'build-tools;34.0.0')
$CmdToolsUrl = 'https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip'

function Instalar-Java {
    $info = Invoke-RestMethod 'https://api.adoptium.net/v3/assets/latest/17/hotspot?architecture=x64&image_type=jdk&os=windows&vendor=eclipse'
    $pk = $info[0].binary.package
    $tmp = Join-Path ([IO.Path]::GetTempPath()) ('jdk-' + [Guid]::NewGuid().ToString('N')); New-Item -ItemType Directory $tmp | Out-Null
    $zip = Join-Path $tmp 'jdk.zip'
    Invoke-WebRequest $pk.link -OutFile $zip
    if ((Get-FileHash $zip -Algorithm SHA256).Hash -ne $pk.checksum.ToUpper()) { throw 'El JDK descargado no coincide con su checksum SHA-256: no lo instalo.' }
    Expand-Archive $zip -DestinationPath "$tmp\x"
    New-Item -ItemType Directory -Force (Split-Path $Jdk) | Out-Null
    Move-Item (Get-ChildItem "$tmp\x" -Directory | Select-Object -First 1).FullName $Jdk
}

function Instalar-Sdk {
    $tmp = Join-Path ([IO.Path]::GetTempPath()) ('cmdtools-' + [Guid]::NewGuid().ToString('N')); New-Item -ItemType Directory $tmp | Out-Null
    Invoke-WebRequest $CmdToolsUrl -OutFile "$tmp\ct.zip"
    Expand-Archive "$tmp\ct.zip" -DestinationPath "$tmp\x"
    New-Item -ItemType Directory -Force "$Sdk\cmdline-tools" | Out-Null
    Move-Item "$tmp\x\cmdline-tools" "$Sdk\cmdline-tools\latest"
}

if ($AceptoLicencia) {
    if (-not (Test-Path "$Jdk\bin\javac.exe")) { Instalar-Java }
    $env:JAVA_HOME = $Jdk
    if (-not (Test-Path "$Sdk\cmdline-tools\latest\bin\sdkmanager.bat")) { Instalar-Sdk }
    $sm = "$Sdk\cmdline-tools\latest\bin\sdkmanager.bat"
    1..30 | ForEach-Object { 'y' } | & $sm "--sdk_root=$Sdk" --licenses | Out-Null
    & $sm "--sdk_root=$Sdk" @Paquetes | Out-Null
}

Write-Host '== Verificación'
$falla = $false
function Revisa { param($Texto, [bool]$Ok) if ($Ok) { Write-Host "✓ $Texto" } else { Write-Host "✗ $Texto"; $script:falla = $true } }
$javaOk = (Test-Path "$Jdk\bin\javac.exe") -or ($env:JAVA_HOME -and (Test-Path "$env:JAVA_HOME\bin\javac.exe")) -or [bool](Get-Command javac -ErrorAction SilentlyContinue)
Revisa 'JDK 17 (javac)' $javaOk
Revisa 'adb' ((Test-Path "$Sdk\platform-tools\adb.exe") -or [bool](Get-Command adb.exe -CommandType Application -ErrorAction SilentlyContinue))
Revisa 'Herramientas de línea de comandos del SDK' (Test-Path "$Sdk\cmdline-tools\latest\bin\sdkmanager.bat")
Revisa 'Licencia del SDK aceptada' (Test-Path "$Sdk\licenses\android-sdk-license")
Revisa 'Plataforma Android 14' (Test-Path "$Sdk\platforms\android-34\android.jar")
Revisa 'build-tools (aapt2, d8…)' (((Test-Path "$Sdk\build-tools\35.0.0\aapt2.exe") -or (Test-Path "$Sdk\build-tools\34.0.0\aapt2.exe")))
Revisa 'Node.js (para el Worker): winget install OpenJS.NodeJS.LTS' ([bool](Get-Command npx -ErrorAction SilentlyContinue))
Revisa 'Python 3 (generar el perfil de audio): winget install Python.Python.3.12' ([bool](Get-Command py -ErrorAction SilentlyContinue) -or [bool](Get-Command python -ErrorAction SilentlyContinue))
if (Test-Path (Join-Path $Raiz 'llaves\android-voice-agent.jks')) { Write-Host '✓ Llave de firma (tuya)' }
else { Write-Host '• Sin llave de firma: compilar.ps1 crea una nueva, TUYA, la primera vez (respáldala después)' }
if ($falla) { exit 1 }
