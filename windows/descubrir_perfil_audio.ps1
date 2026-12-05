# SPDX-FileCopyrightText: 2026 David Ruiz Duarte (viajatech) <https://viajatech.com>
# SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
# Agente Isabella · Autor: David Ruiz Duarte (viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
# Modificado para Android Voice Agent (grachos, 2026): versión PowerShell para Windows (ver docs/CAMBIOS.md).
# Descubre las rutas de audio del modo raíz de TU celular y arma un perfil (JSON). SOLO LEE: getprop, `su -c tinymix`,
# /proc/asound. No marca ni cambia mezcladores. Deja los textos y el perfil en herramientas\llamadas\registros\perfil_<hora>\.
# Uso: .\windows\descubrir_perfil_audio.ps1        ($env:CEL='<serie>' si hay varios)
. "$PSScriptRoot\comun.ps1"
$d = Elegir-Celular
$uid = (Adb -s $d shell 'su -c id' | Out-String)
if ($uid -notmatch 'uid=0') { throw 'No hay root (su -c id). Primero el root (AGENTS.md, fase 5).' }
$D = Join-Path $Raiz ("herramientas\llamadas\registros\perfil_" + (Get-Date -Format 'yyyyMMdd_HHmmss'))
New-Item -ItemType Directory -Force $D | Out-Null
$enc = New-Object System.Text.UTF8Encoding($false)
$modelo = @(Adb -s $d shell getprop ro.product.model; Adb -s $d shell getprop ro.board.platform; Adb -s $d shell getprop ro.hardware)
[IO.File]::WriteAllLines("$D\modelo.txt", [string[]]$modelo, $enc)
$mix = @(Adb -s $d shell 'su -c tinymix')
if ($mix.Count -lt 2) { $mix = @(Adb -s $d shell "su -c 'tinymix contents'") }
[IO.File]::WriteAllLines("$D\mixers.txt", [string[]]$mix, $enc)
[IO.File]::WriteAllLines("$D\asound.txt", [string[]]@(Adb -s $d shell "su -c 'cat /proc/asound/pcm; echo ---; cat /proc/asound/cards'"), $enc)
Write-Host "Lecturas guardadas en $D (modelo: $($modelo[0]), plataforma: $($modelo[1]))"
$py = if (Get-Command py -ErrorAction SilentlyContinue) { @('py', '-3') } elseif (Get-Command python -ErrorAction SilentlyContinue) { @('python') } else { throw 'Falta Python 3 (winget install Python.Python.3.12).' }
$gen = Join-Path $Raiz 'herramientas\llamadas\generar_perfil_audio.py'
& $py[0] @($py[1..($py.Count - 1)] | Where-Object { $_ }) -I $gen --dir $D --salida "$D\perfil_audio.json"
if ($LASTEXITCODE) { Write-Host "Sin perfil automático. Revisa $D\mixers.txt y $D\asound.txt, o pide ayuda a tu agente con esos dos archivos."; exit 1 }
Write-Host "Siguiente paso: pruébalo con prueba_0r.sh --perfil $D\perfil_audio.json (Git Bash o WSL, llamada a TU otro teléfono); si pasa, pon PERFIL_AUDIO en mi_config.env y corre configurar_app.ps1"
