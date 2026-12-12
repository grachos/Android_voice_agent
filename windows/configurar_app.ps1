# SPDX-FileCopyrightText: 2026 David Ruiz Duarte (viajatech) <https://viajatech.com>
# SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
# Agente Isabella · Autor: David Ruiz Duarte (viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
# Modificado para Android Voice Agent (grachos, 2026): versión PowerShell para Windows (ver docs/CAMBIOS.md).
# Configura Android Voice Agent en el cel (fase 6 de AGENTS.md), versión Windows. Nunca imprime secretos.
# Lo mismo que configurar_app.sh: secreto del aparato → Worker → app; URL del Worker, techo y modo; perfil de audio (opcional).
# Los archivos viajan con `adb push` y las redirecciones de cmd.exe (la tubería de PowerShell 5.1 estropea los bytes).
# Uso: .\windows\configurar_app.ps1        (lee mi_config.env; $env:CEL='<serie>' si hay dos cels)
. "$PSScriptRoot\comun.ps1"
$cfg = Leer-Config
$worker = "$($cfg['WORKER_URL'])"
if ($worker -eq '' -or $worker -match 'TU-SUBDOMINIO') { throw 'Pon tu WORKER_URL real en mi_config.env (https://…workers.dev/token).' }
if ($worker -notmatch '^https://') { throw 'WORKER_URL debe empezar con https://' }
$P = $script:Paquete; $S = "$P/.LlamadaService"
$d = Elegir-Celular
if (-not (Adb -s $d shell pm path $P | Where-Object { $_ -match '^package:' })) { throw 'La app no está instalada: .\windows\compilar.ps1 voiceagent; .\windows\instalar.ps1 voiceagent' }
$files = "/sdcard/Android/data/$P/files"
function Servicio { param([string[]]$Extras) Adb -s $d shell am start-foreground-service -n $S @Extras | Out-Null }

$dirSecretos = Join-Path $Raiz 'secretos'; $secreto = Join-Path $dirSecretos 'device_secret.txt'
if (-not (Test-Path $dirSecretos)) { New-Item -ItemType Directory $dirSecretos | Out-Null; Proteger-Ruta $dirSecretos }
if (-not (Test-Path $secreto) -or (Get-Item $secreto).Length -eq 0) {
    $b = New-Object byte[] 32; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b)
    Escribir-Sin-Bom $secreto (([Convert]::ToBase64String($b)).TrimEnd('=').Replace('+', '-').Replace('/', '_'))
    Write-Host '✓ Secreto del aparato nuevo en secretos\ (no se muestra).'
}

if ("$($cfg['SUBIR_AL_WORKER'])" -ne '0') {
    Write-Host '→ Subiendo el secreto al Worker (LAB_DEVICE_SECRET)…'
    Push-Location (Join-Path $Raiz 'token-worker')
    try { & cmd.exe /c "npx wrangler secret put LAB_DEVICE_SECRET < `"$secreto`" > NUL"; if ($LASTEXITCODE) { throw 'wrangler falló' } } finally { Pop-Location }
    Write-Host '✓ Secreto en el Worker.'
}

Write-Host '→ Importando el secreto a la app…'
Servicio @('--es', 'cmd', 'estado'); Start-Sleep 2          # crea la carpeta files\ de la app
Adb -s $d push $secreto "$files/secreto.txt" | Out-Null
Servicio @('--es', 'cmd', 'importar_secreto'); Start-Sleep 2
$tam = (Adb -s $d shell stat -c %s "$files/secreto.txt" | Select-Object -First 1)
if ($tam -eq '0') { Write-Host '✓ Secreto importado (el archivo quedó en 0 bytes).' } else { Write-Host '⚠️  Revisa la bitácora: adb logcat -d -s VoiceAgent' }

if ("$($cfg['PERFIL_AUDIO'])" -ne '') {
    $perfil = $cfg['PERFIL_AUDIO']; if (-not [IO.Path]::IsPathRooted($perfil)) { $perfil = Join-Path $Raiz $perfil }
    if (-not (Test-Path $perfil)) { throw "No existe PERFIL_AUDIO=$perfil" }
    Write-Host '→ Importando el perfil de audio…'
    Adb -s $d push $perfil "$files/perfil_audio.json" | Out-Null
    Servicio @('--es', 'cmd', 'importar_perfil_audio'); Start-Sleep 2
    $tp = (Adb -s $d shell stat -c %s "$files/perfil_audio.json" | Select-Object -First 1)
    if ($tp -eq '0') { Write-Host '✓ Perfil de audio importado (mira la bitácora: «Perfil de audio guardado»).' } else { Write-Host '⚠️  Revisa la bitácora: adb logcat -d -s VoiceAgent' }
}

$techo = if ($cfg['TECHO_MIN']) { $cfg['TECHO_MIN'] } else { '3' }
$modo = if ($cfg['MODO']) { $cfg['MODO'] } else { 'servicios' }
Servicio @('--es', 'cmd', 'config', '--es', 'tokenurl', $worker, '--es', 'maxmin', $techo, '--es', 'max_timbre_s', '20', '--es', 'modo', $modo)
Adb -s $d shell pm grant $P android.permission.WRITE_SECURE_SETTINGS 2>&1 | Out-Null
Adb -s $d shell cmd notification allow_listener "$P/$P.NotificacionesWa" 2>&1 | Out-Null
Adb -s $d shell pm grant $P android.permission.READ_CONTACTS 2>&1 | Out-Null
Adb -s $d shell appops set $P MANAGE_ONGOING_CALLS allow | Out-Null
Adb -s $d shell svc power stayon usb | Out-Null
Write-Host "✓ Worker, techo ($techo min) y modo ($modo) guardados; permiso de llamadas concedido."
Write-Host "Prueba sin llamada:  adb shell am start-foreground-service -n $S --es cmd persona"
Write-Host 'Recuerda: cada instalar quita el permiso de llamadas → vuelve a correr configurar_app.ps1'
