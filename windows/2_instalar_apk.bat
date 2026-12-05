@echo off
setlocal enabledelayedexpansion
cd /d "%~dp0\.."
echo ============================================================
echo  INSTALAR LA APP (APK) EN EL CELULAR POR WI-FI
echo ============================================================
echo Primero corre 1_conectar_celular.bat si reiniciaste el celular.
echo.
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
set "APK=%~1"
if "%APK%"=="" set "APK=voiceagent.apk"
set /p APK=Ruta del APK (puedes arrastrar el archivo aqui) [%APK%]: 
set APK=%APK:"=%
if not exist "%APK%" (
  echo No encuentro "%APK%".
  pause
  exit /b 1
)
adb -s %SERIE% install -r "%APK%"
echo.
echo Dando de nuevo el permiso especial de llamadas...
set CEL=%SERIE%
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0configurar_app.ps1"
pause
