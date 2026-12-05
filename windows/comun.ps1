# SPDX-FileCopyrightText: 2026 David Ruiz Duarte (viajatech) <https://viajatech.com>
# SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
# Agente Isabella · Autor: David Ruiz Duarte (viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
# Modificado para Android Voice Agent (grachos, 2026): versión PowerShell para Windows (ver docs/CAMBIOS.md).
# Funciones compartidas por los .ps1 de Windows (PowerShell 5.1 o 7). Se carga con:  . "$PSScriptRoot\comun.ps1"
Set-StrictMode -Version 2
$ErrorActionPreference = 'Stop'
$script:Raiz = Split-Path -Parent $PSScriptRoot
$script:Paquete = 'com.grachos.voiceagent'

function Ruta-Sdk {
    if ($env:ANDROID_HOME) { return $env:ANDROID_HOME }
    if ($env:ANDROID_SDK_ROOT) { return $env:ANDROID_SDK_ROOT }
    return (Join-Path $env:LOCALAPPDATA 'Android\Sdk')
}

function Ruta-Java {
    if ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME 'bin\javac.exe'))) { return $env:JAVA_HOME }
    $mio = Join-Path $env:LOCALAPPDATA 'Programs\temurin-17'
    if (Test-Path (Join-Path $mio 'bin\javac.exe')) { return $mio }
    $j = Get-Command javac -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($j) { return (Split-Path -Parent (Split-Path -Parent $j.Source)) }
    throw 'No encuentro javac: corre .\windows\preparar_windows.ps1 -AceptoLicencia o define JAVA_HOME (JDK 17).'
}

function Adb-Exe {
    # Primero el adb del PATH (el mismo que usa la persona a mano): dos adb de versiones distintas se reinician el servidor
    # entre sí y tiran las conexiones Wi-Fi.
    $c = Get-Command adb.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($c) { return [string]$c.Source }
    $p = Join-Path (Ruta-Sdk) 'platform-tools\adb.exe'
    if (Test-Path $p) { return $p }
    throw 'No encuentro adb.exe: corre .\windows\preparar_windows.ps1 -AceptoLicencia.'
}

# Ejecuta adb y devuelve las líneas de salida (sin \r).
# adb escribe mensajes normales («1 file pushed», «Success») por stderr; con 'Stop' PowerShell 5.1 los tomaría por errores.
function Adb {
    param([Parameter(ValueFromRemainingArguments)]$Args_)
    $ErrorActionPreference = 'Continue'
    & (Adb-Exe) @Args_ 2>&1 | ForEach-Object { "$_".TrimEnd("`r") }
}

# Id de adb del celular a usar: con $env:CEL=<serie o IP:puerto> ese; si no, el único conectado.
function Elegir-Celular {
    $lista = @(Adb devices | Select-Object -Skip 1 | ForEach-Object { if ($_ -match '^(\S+)\s+device$') { $Matches[1] } })
    if ($lista.Count -eq 0) { # se cayó el Wi-Fi: reintenta con la última IP usada (:5555)
        $ipf = Join-Path $env:TEMP 'voiceagent_ip.txt'
        $ip = if ($env:CEL -match '^\d+\.\d+\.\d+\.\d+:\d+$') { $env:CEL } elseif (Test-Path $ipf) { ((Get-Content $ipf -TotalCount 1) + '').Trim() + ':5555' } else { '' }
        if ($ip -match '^\d+\.\d+\.\d+\.\d+:\d+$') {
            Adb connect $ip | ForEach-Object { Write-Host $_ }
            $lista = @(Adb devices | Select-Object -Skip 1 | ForEach-Object { if ($_ -match '^(\S+)\s+device$') { $Matches[1] } })
        }
    }
    if ($lista.Count -eq 0) { throw 'No hay celular conectado: prende la Depuración inalámbrica (misma red Wi-Fi) o conecta el cable.' }
    $series = @{}; $preferido = $null
    foreach ($d in $lista) {
        $serie = (Adb -s $d shell getprop ro.serialno | Select-Object -First 1)
        if ($env:CEL) { if ($serie -eq $env:CEL -or $d -eq $env:CEL) { return $d } else { continue } }
        $series[$serie] = $d
        if ($d -match '_adb-tls-connect|:') { $preferido = $d }
    }
    if ($env:CEL) { throw "No encuentro el celular con serie $($env:CEL). Conectados: $($series.Keys -join ' ')" }
    if ($series.Count -gt 1) { throw "Hay varios celulares conectados: $($series.Keys -join ' ') — elige uno: `$env:CEL='<serie>'" }
    if ($preferido) { return $preferido }
    return $lista[0]
}

# Lee mi_config.env (líneas CLAVE="valor") a un hashtable; no ejecuta nada.
function Leer-Config {
    $cfg = @{}
    $f = Join-Path $script:Raiz 'mi_config.env'
    if (-not (Test-Path $f)) { throw 'Falta mi_config.env: copia mi_config.env.example como mi_config.env y llénalo.' }
    foreach ($l in Get-Content $f -Encoding UTF8) {
        if ($l -match '^\s*([A-Za-z_][A-Za-z0-9_]*)=(?:"(.*)"|(\S*))\s*(?:#.*)?$') {
            $cfg[$Matches[1]] = if ($Matches[2] -ne $null -and $Matches[2] -ne '') { $Matches[2] } else { $Matches[3] }
        }
    }
    return $cfg
}

# Deja un archivo/carpeta legible solo por el usuario actual.
function Proteger-Ruta { param($Ruta)
    & icacls $Ruta /inheritance:r /grant:r "$($env:USERNAME):(OI)(CI)F" | Out-Null
}

# Texto → archivo UTF-8 SIN BOM y SIN salto de línea final.
function Escribir-Sin-Bom { param($Ruta, $Texto)
    [System.IO.File]::WriteAllText($Ruta, $Texto, (New-Object System.Text.UTF8Encoding($false)))
}
