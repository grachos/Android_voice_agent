# SPDX-FileCopyrightText: 2026 David Ruiz Duarte (viajatech) <https://viajatech.com>
# SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
# Agente Isabella · Autor: David Ruiz Duarte (viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
# Modificado para Android Voice Agent (grachos, 2026): versión PowerShell para Windows (ver docs/CAMBIOS.md).
# Instala o actualiza una app de Android Voice Agent en el celular (PowerShell). Uso: .\windows\instalar.ps1 voiceagent
# (con dos celulares: $env:CEL='<serie>'; .\windows\instalar.ps1 voiceagent)
param([Parameter(Mandatory)][string]$App)
. "$PSScriptRoot\comun.ps1"
$Apk = Join-Path $Raiz "apps\$App\build\$App.apk"
if (-not (Test-Path $Apk)) { throw "Falta $Apk : corre primero .\windows\compilar.ps1 $App" }
$d = Elegir-Celular
$modelo = (Adb -s $d shell getprop ro.product.model | Select-Object -First 1)
Adb -s $d install -r $Apk | ForEach-Object { Write-Host $_ }
# despues_de_instalar.sh (si existe) usa comandos de adb: se pasa a Git Bash/WSL si hay bash; si no, se avisa.
$post = Join-Path $Raiz "apps\$App\despues_de_instalar.sh"
if (Test-Path $post) {
    $bash = Get-Command bash -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($bash) { $env:ADB = "$(Adb-Exe) -s $d"; & bash ($post -replace '\\', '/'); $env:ADB = $null }
    else { Write-Host "Aviso: no hay bash (Git Bash/WSL) para correr despues_de_instalar.sh; mira ese archivo y repite sus comandos de adb a mano." }
}
Write-Host "Instalada: $App en $modelo ($d)"
Write-Host 'Siguiente paso: permisos especiales y configuración (AGENTS.md, fase 6): .\windows\configurar_app.ps1'
