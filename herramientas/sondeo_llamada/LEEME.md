# Sonda de audio de llamadas SIN ROOT

> Agente Isabella — creado por David Ruiz Duarte (viajatech) · https://viajatech.com · https://github.com/viajatech/agente-isabella
> Herramienta nueva de Android Voice Agent (grachos, 2026). Uso no comercial; solo con números tuyos o que aceptaron.

Android 14 o más nuevo trae funciones del sistema para inyectar y capturar el audio de una llamada celular
(`AudioManager.getCallUplinkInjectionAudioTrack` / `getCallDownlinkExtractionAudioRecord`). Las usa el usuario `shell`
de `adb`, que tiene el permiso `CALL_AUDIO_INTERCEPTION`; una app normal no. Esta sonda corre con esos permisos y dice
si tu teléfono **de verdad** deja pasar el audio. No necesita root. No marca ni cambia nada. Se puede correr con USB.

**Estado honesto:** escrita sin poder probarla en un teléfono; puede fallar por detalles de Samsung. Cada mensaje de
error es información útil: pégalo. Un resultado «éxito» de la API no basta: tienes que **oír** el tono en el otro teléfono.

## Pasos (PowerShell, con el teléfono conectado y la depuración USB autorizada)
1. Copia `sondeo.jar` y súbelo:
   ```powershell
   adb push sondeo.jar /data/local/tmp/sondeo.jar
   ```
2. Sin llamada (solo pregunta):
   ```powershell
   adb shell "CLASSPATH=/data/local/tmp/sondeo.jar app_process /system/bin sondeo.Sondeo info"
   ```
3. **Llama con el teléfono a TU otro teléfono**, contesta, y mientras la llamada está activa:
   ```powershell
   adb shell "CLASSPATH=/data/local/tmp/sondeo.jar app_process /system/bin sondeo.Sondeo tono 5"
   ```
   ¿Se oye un pitido de 5 segundos en tu otro teléfono?
4. Con la llamada aún activa, pídele a alguien que hable por el otro teléfono (o habla tú) y:
   ```powershell
   adb shell "CLASSPATH=/data/local/tmp/sondeo.jar app_process /system/bin sondeo.Sondeo captura 5"
   ```
   Debe imprimir un RMS mayor que cero. El archivo queda en `/data/local/tmp/bajada.wav` (`adb pull` para oírlo).

Reconstruir desde el código: `./construir.sh` (necesita el SDK de Android; ver `preparar_linux.sh`).
