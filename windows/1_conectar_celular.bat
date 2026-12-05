@echo off
setlocal enabledelayedexpansion
cd /d "%~dp0\.."
echo ============================================================
echo  CONECTAR EL CELULAR POR WI-FI (despues de reiniciarlo)
echo ============================================================
adb devices | findstr ":5555" | findstr /e "device" >nul
if not errorlevel 1 (
  echo El celular YA esta conectado por el puerto 5555. No hace falta hacer nada mas.
  adb devices -l
  pause
  exit /b 0
)
echo.
echo En el celular: Ajustes ^> Opciones de desarrollador ^>
echo   * Depuracion USB: activada
echo   * Depuracion inalambrica: ACTIVADA (misma red Wi-Fi que esta PC)
echo.
set "IP="
if exist "%TEMP%\voiceagent_ip.txt" set /p IP=<"%TEMP%\voiceagent_ip.txt"
set /p IP=IP del celular (Ajustes ^> Wi-Fi) [%IP%]: 
>"%TEMP%\voiceagent_ip.txt" echo %IP%
echo.
echo Mira la pantalla principal de "Depuracion inalambrica": dice IP:PUERTO
echo (el puerto cambia cada vez, ej. 41234; NO es el 5555).
set /p PUERTO=Puerto de Depuracion inalambrica: 
adb connect %IP%:%PUERTO%
adb devices -l | findstr /c:"%IP%:%PUERTO%" | findstr /c:"device" | findstr /v /c:"offline" /c:"unauthorized" >nul
if errorlevel 1 (
  echo.
  echo No conecto. Hay que VINCULAR el celular (una vez, o si lo "olvidaste").
  echo En el celular toca "Vincular dispositivo con codigo de vinculacion":
  echo salen un CODIGO de 6 digitos y una IP:PUERTO distinto al anterior.
  set /p PPUERTO=Puerto de VINCULACION: 
  set /p CODIGO=Codigo de 6 digitos: 
  adb pair %IP%:!PPUERTO! !CODIGO!
  adb connect %IP%:%PUERTO%
)
echo.
echo Activando el puerto fijo 5555 (el que usa la app)...
adb -s %IP%:%PUERTO% tcpip 5555
timeout /t 3 /nobreak >nul
adb connect %IP%:5555
adb disconnect %IP%:%PUERTO% >nul 2>&1
echo.
echo ---- Resultado: debe aparecer %IP%:5555 con la palabra "device" ----
adb devices -l
echo.
echo Si todo salio bien, puedes apagar la Depuracion inalambrica del celular.
pause
