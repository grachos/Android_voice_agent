@echo off
setlocal
cd /d "%~dp0\.."
echo ============================================================
echo  INICIAR EL AYUDANTE DE AUDIO (normalmente la app lo hace sola)
echo ============================================================
set "IP="
if exist "%TEMP%\voiceagent_ip.txt" set /p IP=<"%TEMP%\voiceagent_ip.txt"
set /p IP=IP del celular (Ajustes ^> Wi-Fi) [%IP%]: 
>"%TEMP%\voiceagent_ip.txt" echo %IP%
adb connect %IP%:5555
set CEL=%IP%:5555
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0iniciar_ayudante.ps1"
pause
