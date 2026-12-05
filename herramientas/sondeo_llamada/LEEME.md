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

## Resultado medido (Samsung Galaxy A07, SM-A075M, MediaTek MT6789, Android 16 / One UI 8, bootloader bloqueado, sin root)

- `isPstnCallAudioInterceptable = true`; con la llamada activa el modo de audio es 2.
- **Subida (inyección):** `getCallUplinkInjectionAudioTrack` en 48 kHz estéreo → la persona del otro teléfono **oyó el tono**.
- **Bajada (captura):** `getCallDownlinkExtractionAudioRecord` en 16 kHz mono → RMS ≈ 2975, pico ≈ 13203 con voz real.
- **Lección clave:** desde `app_process` hay que sustituir `ActivityThread.mInitialApplication` por una `Application` con identidad
  `com.android.shell`. Si no, `AudioTrack`/`AudioRecord` se identifican como paquete `android` (uid 1000) y AudioFlinger rechaza con
  `createFromTrustedUidNoPackage … invalid attr … uid: 2000 … packageName: android` (en Java: «Cannot create AudioTrack»).
- Limitación: solo corre con permisos de `adb shell` (uid 2000), no desde una app normal. Hay que relanzarlo tras reiniciar el teléfono.

## El ayudante (`sondeo.Ayudante`)

Misma identidad y mismas llamadas que la sonda, pero de forma permanente: escucha en `127.0.0.1:47653` y le pasa a la app la
bajada (16 kHz mono) y recibe la subida (24 kHz mono, la convierte a 48 kHz estéreo). Arranque: `./iniciar_ayudante.sh`
(Windows: `.\windows\iniciar_ayudante.ps1`; `parar` / `-Parar` lo apaga). Bitácora: `adb shell cat /data/local/tmp/ayudante.log`.
Seguridad: solo escucha en loopback y exige el token que la app guarda en `/sdcard/Android/data/com.grachos.voiceagent/files/ayudante_token.txt`.
La app lo usa con `--es ayudante 1` (ver `docs/CAMBIOS.md`). Solo funciona con una llamada activa.

### Modo WhatsApp en el ayudante
Con `HOLA <token> voip [paquete]` (la app lo manda con `--es ayudante voip`) el ayudante no usa la API de llamadas por chip:
registra dos políticas de audio dinámicas (captura de lo que suena de WhatsApp por uid; inyección como micrófono de WhatsApp)
y las desregistra al terminar. Requisitos: la llamada de WhatsApp ya está en curso y el **micrófono de WhatsApp NO está en silencio**
en ese celular (si lo está, la voz de Aria no sale). Las llamadas de WhatsApp las inicia la persona; automatizar WhatsApp puede
ir contra sus términos de uso: úsalo solo con tus propios números.

## Sonda de llamadas VoIP (WhatsApp) — `voip-info`, `voip-captura`, `voip-tono`

Prueba si el usuario shell (permisos MODIFY_AUDIO_ROUTING y CAPTURE_VOICE_COMMUNICATION_OUTPUT, comprobados `granted=true` en el A07)
puede, con una política de audio dinámica, capturar lo que reproduce una app VoIP (la voz de la otra persona) e inyectar audio como
micrófono de esa app. **Experimental y sin resultado todavía.** Se usa con una llamada de WhatsApp a TU otro teléfono:
`... sondeo.Sondeo voip-info` (sin llamada) · `voip-captura 5 [paquete]` · `voip-tono 5 [paquete]` (paquete por defecto `com.whatsapp`).
Las llamadas de WhatsApp no pasan por la API de llamadas por chip. Automatizar la app normal de WhatsApp va contra sus términos:
usar solo con un número de pruebas.
