@echo off
setlocal enabledelayedexpansion
cd /d "%~dp0\.."
echo ============================================================
echo  INSTALAR LA APP (APK) EN EL CELULAR POR WI-FI
echo ============================================================
echo Primero corre 1_conectar_celular.bat si reiniciaste el celular.
echo.
set "IP="
if exist "%TEMP%\voiceagent_ip.txt" set /p IP=<"%TEMP%\voiceagent_ip.txt"
set /p IP=IP del celular (Ajustes ^> Wi-Fi) [%IP%]: 
>"%TEMP%\voiceagent_ip.txt" echo %IP%
set "APK=%~1"
if "%APK%"=="" set "APK=voiceagent.apk"
set /p APK=Ruta del APK (puedes arrastrar el archivo aqui) [%APK%]: 
set APK=%APK:"=%
if not exist "%APK%" (
  echo No encuentro "%APK%".
  pause
  exit /b 1
)
adb connect %IP%:5555
adb -s %IP%:5555 install -r "%APK%"
echo.
echo Dando de nuevo el permiso especial de llamadas...
set CEL=%IP%:5555
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0configurar_app.ps1"
pause
