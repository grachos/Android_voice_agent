@echo off
setlocal enabledelayedexpansion
cd /d "%~dp0\.."
echo ============================================================
echo  INICIAR EL AYUDANTE DE AUDIO (normalmente la app lo hace sola)
echo ============================================================
set "SERIE="
for /f "tokens=1" %%a in ('adb devices ^| findstr /e "device"') do if not defined SERIE set "SERIE=%%a"
if defined SERIE (
  echo Celular ya conectado: !SERIE!
) else (
  set "IP="
  if exist "%TEMP%\voiceagent_ip.txt" set /p IP=<"%TEMP%\voiceagent_ip.txt"
  echo No veo ningun celular conectado. Si reiniciaste el celular, corre antes 1_conectar_celular.bat
  set /p IP=IP del celular [!IP!]: 
  >"%TEMP%\voiceagent_ip.txt" echo !IP!
  adb connect !IP!:5555
  set "SERIE=!IP!:5555"
)
set CEL=%SERIE%
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0iniciar_ayudante.ps1"
pause
