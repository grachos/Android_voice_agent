# SPDX-FileCopyrightText: 2026 David Ruiz Duarte (viajatech) <https://viajatech.com>
# SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
# Agente Isabella · Autor: David Ruiz Duarte (viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
# Modificado para Android Voice Agent (grachos, 2026): versión PowerShell para Windows (ver docs/CAMBIOS.md).
# Vincula un celular con esta PC por Wi-Fi (una sola vez por celular). En el cel: Ajustes › Opciones de desarrollador ›
# Depuración inalámbrica › «Vincular dispositivo con código de vinculación». Con esa ventana abierta:
#   .\windows\vincular_cel.ps1 -Codigo 123456 [-IpPuerto 192.168.1.20:37123]
# Si adb no encuentra el cel por mDNS, pasa la IP:puerto de VINCULACIÓN que muestra esa ventana. Después, para volver a
# conectar sin vincular:  .\windows\vincular_cel.ps1 -Conectar 192.168.1.20:41234   (IP:puerto de la pantalla principal)
param([string]$Codigo, [string]$IpPuerto, [string]$Conectar)
. "$PSScriptRoot\comun.ps1"
if ($Conectar) { Adb connect $Conectar | ForEach-Object { Write-Host $_ }; Adb devices -l | ForEach-Object { Write-Host $_ }; return }
if (-not $Codigo) { throw 'Uso: .\windows\vincular_cel.ps1 -Codigo <6 dígitos que muestra el celular> [-IpPuerto IP:PUERTO]' }
if (-not $IpPuerto) {
    $linea = Adb mdns services | Where-Object { $_ -match '_adb-tls-pairing' } | Select-Object -First 1
    if ($linea) { $IpPuerto = ($linea -split '\s+')[-1] }
}
if (-not $IpPuerto) { throw 'No veo ningún celular esperando vinculación. Revisa que cel y PC estén en la misma red Wi-Fi y que la ventana «Vincular dispositivo con código» siga abierta; o pasa -IpPuerto.' }
Adb pair $IpPuerto $Codigo | ForEach-Object { Write-Host $_ }
Start-Sleep -Seconds 3
Adb devices -l | ForEach-Object { Write-Host $_ }
