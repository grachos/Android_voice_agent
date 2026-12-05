# SPDX-FileCopyrightText: 2026 grachos (obra derivada de Agente Isabella, de David Ruiz Duarte (viajatech))
# SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
# Android Voice Agent · obra derivada de Agente Isabella (David Ruiz Duarte, viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
# Arranca en el cel el AYUDANTE SIN ROOT del audio de llamadas (versión Windows de iniciar_ayudante.sh). Sin root hay que
# repetirlo cada vez que se reinicia el cel. Solo sube el .jar y lo arranca.
# Uso: .\windows\iniciar_ayudante.ps1        ($env:CEL='<serie>' si hay dos cels;  -Parar  para apagarlo)
param([switch]$Parar)
. "$PSScriptRoot\comun.ps1"
$d = Elegir-Celular
$jar = Join-Path $Raiz 'herramientas\sondeo_llamada\sondeo.jar'
if (-not (Test-Path $jar)) { throw "Falta $jar" }
# [s] evita que pkill se mate a sí mismo al leer su propia línea de comandos
Adb -s $d shell "pkill -f '[s]ondeo.Ayudante'" 2>$null | Out-Null
if ($Parar) { Write-Host '✓ Ayudante apagado.'; return }
Adb -s $d push $jar /data/local/tmp/sondeo.jar | Out-Null
Adb -s $d shell "CLASSPATH=/data/local/tmp/sondeo.jar setsid nohup app_process /system/bin sondeo.Ayudante </dev/null >/data/local/tmp/ayudante.log 2>&1 &" | Out-Null
Start-Sleep -Seconds 2
$log = (Adb -s $d shell cat /data/local/tmp/ayudante.log) -join "`n"
if ($log -match 'escuchando') { Write-Host '✓ Ayudante sin root listo (127.0.0.1:47653). Ahora: llamar con --es ayudante 1 (ver README).'; Write-Host '  Ojo: si conectas o desconectas el cable USB después de esto, el ayudante muere. Mejor: por Wi-Fi (adb tcpip 5555 + adb connect IP:5555), cable fuera, y recién entonces este script.' }
else { Write-Host '✗ El ayudante no confirmó que esté escuchando. Su bitácora:'; Write-Host $log; exit 1 }
