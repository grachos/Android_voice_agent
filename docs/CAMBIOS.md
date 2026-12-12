# Cambios respecto al original

> Agente Isabella — creado por David Ruiz Duarte (viajatech) · https://viajatech.com

Android Voice Agent es una **obra derivada y modificada** de «Agente Isabella» (<https://github.com/viajatech/agente-isabella>),
licencia LicenseRef-Agente-Isabella-1.0 (atribución obligatoria, uso no comercial, uso responsable).

**Autor de las modificaciones:** grachos · **Fecha:** 2026-12-05

Este documento lista lo que cambió. No es un registro completo de cada línea modificada.

## Nombres y renombres

| Original | Android Voice Agent |
|---|---|
| Paquete Java `com.viajatech.*` / carpeta de la app | `com.grachos.voiceagent`, carpeta `apps/voiceagent` |
| Worker de Cloudflare `agente-isabella-token` | `android-voice-agent-token` (`token-worker/wrangler.jsonc`) |
| Llave de firma (keystore) | `llaves/android-voice-agent.jks`; contraseña en el Llavero de macOS con el servicio `android-voice-agent-keystore` |
| Nombre visible de la app «Isabella Llamadas» | «Android Voice Agent» (`apps/voiceagent/res/values/strings.xml`) |

## Persona

- La voz se llama **Aria** (`puente/lib/persona.mjs`). El nombre «Isabella» no se usa como nombre de la asistente
  porque el original tiene derechos de marca y este proyecto no está respaldado por su autor.
- El modo de la persona pasó de `isabella` a **`persona`**. Los modos ahora son `servicios` (por omisión), `persona` y
  `flexible` (el Worker y la app lo usan igual).
- La sección `CONOCIMIENTO` de `persona.mjs` se reescribió: describe Android Voice Agent como obra derivada y deja
  claro que no está respaldado por viajatech.

## Contenido

- Se reescribieron `README.md`, `docs/ARQUITECTURA.md` y `AGENTS.md` con los nombres nuevos.
- Se quitaron las imágenes de `docs/img/` y sus referencias en la documentación. Los enlaces a imágenes externas del original
  ya no están en `README.md`.
- Se añadió este archivo y una sección de obra derivada al final de `NOTICE`.

## Avisos de autoría conservados

Estos avisos se mantienen tal cual, como exige la licencia:

- Cabeceras SPDX y avisos «Autor: David Ruiz Duarte (viajatech)» en los archivos de código y scripts.
- `apps/voiceagent/src/com/grachos/voiceagent/Huella.java` y los `meta-data` `com.viajatech.autor` y
  `com.viajatech.huella` de `AndroidManifest.xml`.
- `LICENSE` y el texto original de `NOTICE`.
- `USO_RESPONSABLE.md` y `SECURITY.md` (sin cambios).

## Perfil de audio del modo raíz (2026-12-05)

- Las rutas de audio con root ya no están fijas en el código. Viven en un **perfil de audio** JSON
  (`apps/voiceagent/src/com/grachos/voiceagent/audio/PerfilAudio.java`): `nombre`, `tarjeta`, `pcm_up`, `pcm_dn`,
  `mixer_up`, `mixer_dn`, `abrir`, `cerrar`, `verificado`, `fuente`. El de fábrica es el del Galaxy A72, así que el
  comportamiento por omisión no cambia.
- La validación es estricta porque los comandos corren como root: un campo con caracteres fuera de la lista rechaza el
  perfil entero.
- Se importa con `PERFIL_AUDIO` en `mi_config.env` y `./configurar_app.sh`, o con
  `--es cmd importar_perfil_audio`. `--es perfil_audio defecto` vuelve al A72. El perfil se guarda en Ajustes.
- Nuevas herramientas, solo lectura: `herramientas/llamadas/descubrir_perfil_audio.sh` y su generador
  `generar_perfil_audio.py`. Solo entienden la familia Qualcomm; si la información es ambigua, no inventan y salen con
  error. Todo perfil generado sale con `verificado: false`.
- `prueba_0r.sh` acepta `--perfil <archivo.json>`.
- **No se incluyen perfiles de otros modelos**: no se pueden verificar sin el aparato.

## Linux (2026-12-05)

- `comun.sh` localiza el SDK de Android, el JDK y la fecha de modificación de archivos en macOS y Linux.
- `compilar.sh` ya no depende del Llavero de macOS. La contraseña de la llave sale de `KS_PASS` o de
  `llaves/.contrasena_keystore` (texto plano, permiso 600).
- `preparar_linux.sh` (`--verificar` o `--acepto-licencia`) descarga las herramientas de línea de comandos del SDK de
  `dl.google.com`.
- El APK se compiló y firmó en Linux. Con JDK 21 hace falta build-tools 35; con build-tools 34 el `d8` falla. Instalar en
  un celular real desde Linux no se ha probado.

## Windows (2026-12-05)

- Carpeta `windows/` con scripts de PowerShell equivalentes a los de macOS: `preparar_windows.ps1`, `compilar.ps1`,
  `instalar.ps1`, `vincular_cel.ps1`, `configurar_app.ps1` y `descubrir_perfil_audio.ps1`. Guía en `windows/LEEME.md`.
- La contraseña de la llave se cifra con DPAPI en `llaves\keystore.pass.dpapi`.
- **Los scripts de Windows no se han ejecutado en Windows.** Están revisados estáticamente. `prueba_0r.sh` y
  `herramientas/llamadas/*.sh` siguen siendo bash: requieren Git Bash o WSL.
- `.gitattributes` fuerza LF en `.sh`, `.py` y `.mjs`, y CRLF en `.ps1`.

## Ruta sin root (ayudante de shell)

- Para celulares sin root ni bootloader desbloqueable (probado a mano en un Galaxy A07, Android 16): `sondeo.Ayudante`
  (`herramientas/sondeo_llamada/`) corre con los permisos de `adb shell` (uid 2000, que tiene `CALL_AUDIO_INTERCEPTION`) y
  pasa el audio de la llamada a la app por un socket en `127.0.0.1:47653`, protegido con un token que crea la app.
  Se arranca con `./iniciar_ayudante.sh` (o `.\windows\iniciar_ayudante.ps1`) y hay que repetirlo tras reiniciar el cel.
- App: `ConexionAyudante`, `FuenteAyudante` y `SumideroAyudante` (paquete `audio`), activadas con `--es ayudante 1`.
  La subida es de 24 kHz mono y la bajada de 16 kHz mono, igual que las otras rutas.
- Medido en el A07 con la sonda: se inyectó un tono y se oyó en el otro teléfono, y la bajada capturó voz real.
  **Probado de punta a punta en el A07** (llamada real a otro teléfono, sin root, con `--es ayudante 1 --es saludar 1`):
  Aria saludó y se identificó como IA, la persona del otro lado le respondió, Gemini transcribió lo que dijo
  («Sí, te escucho bien») y Aria colgó tras despedirse. La latencia de respuesta fue de ~1.3–1.7 s en esa llamada. Falta medir la
  calidad del audio con oído crítico. Además hay 8 pruebas contra un ayudante falso en `PruebaMac`.
- **El ayudante muere si cambia la conexión USB después de arrancarlo** (medido en el A07: con `nohup` y con `setsid` desapareció al
  desconectar el cable, probablemente porque `adbd` se reinicia y su grupo de procesos se mata). Sí sobrevivió y atendió una llamada
  real sin cable cuando se arrancó **ya por Wi-Fi** (`adb tcpip 5555` una vez con cable → `adb connect IP:5555` → desconectar el
  cable → `iniciar_ayudante`) y no se tocó el USB después. Tras reiniciar el cel hay que repetirlo todo. Sin esto no hay ruta sin root estable.

## Pruebas

- Worker y persona: `npm run prueba` en `token-worker/` pasa 72 de 72.
- App: `apps/voiceagent/pruebas/correr.sh` pasa Java 178 de 178 y Node 45 de 50. Los 5 fallos de Node ya existían en el
  original; no se corrigieron en esta versión. Las pruebas del perfil de audio usan datos sintéticos
  (`apps/voiceagent/pruebas/datos/sintetico_a72`), no un celular.

### Modo WhatsApp (VoIP) del ayudante
- `--es ayudante voip` (además de `--es ayudante 1` para llamadas por chip): el ayudante captura/inyecta el audio de `com.whatsapp` con políticas de audio dinámicas (probado con la sonda: captura RMS ~2500 y tono inyectado oído). Sin root. El micrófono de WhatsApp debe estar activo.
- Pendiente: marcar la llamada de WhatsApp sin tocar el celular, y arrancar el ayudante sin PC.

### Ayudante sin PC (ADB local)
- `sondeo.jar` viaja dentro del APK (assets). `--es cmd iniciar_ayudante` lo saca, lo copia a `/data/local/tmp` y lo lanza **por el ADB local** de la app (`AdbLocal`, cliente mínimo del protocolo ADB en `127.0.0.1:5555`, llave RSA propia en el almacenamiento privado de la app). `--es cmd parar_ayudante` lo apaga. Si una llamada pide el ayudante y no está corriendo, la app lo arranca sola una vez.
- Requisito: adbd escuchando en TCP. `adb tcpip 5555` desde una computadora **una vez tras cada reinicio** del celular (sin PC después de eso, mientras no reinicies). La primera vez el celular pregunta «¿Permitir depuración USB?» con la huella de la llave de la app: aceptar («siempre»).
- Probado en la computadora contra un adbd falso (firma del token, formato de la llave pública de adb, servicio shell, llave guardada). **Probado en el A07**: la app arrancó el ayudante sola (aceptando la llave una vez) y, con el ayudante apagado, una llamada de WhatsApp lo levantó sola y Aria contestó. Con adbd en TCP, el ayudante arrancado así sobrevivió sin cable USB.

## Pendientes pedidos por el dueño (no implementados)
1. Marcar la llamada de WhatsApp sin tocar el celular.
2. Opción «WhatsApp» (modo `--es ayudante voip`) en la pantalla de la app.
3. (Hecho, ver «Campañas») Excel/CSV + prompt por llamada.
4. Guardar prompts en una base de datos, y marcar cuál usa el agente.
5. Arrancar el ayudante tras un reinicio sin PC (Termux + depuración inalámbrica; no probado).
6. Seis candados de `apps/voiceagent/pruebas` (lado Node) fallan desde antes de este trabajo (sistemaAviso, activaReal, Ruta.decidir, «Sistema:», «Grabar», EXTRA_START_CALL_WITH_SPEAKERPHONE): revisar si son candados desactualizados.

### Marcar WhatsApp sin tocar el celular (sin root)
- `--es cmd llamar_whatsapp --es numero <con código de país>` (o la casilla «Llamada de WhatsApp» + «Llamar con Aria»): por el ADB local abre `https://wa.me/<número>` en WhatsApp, toca «Llamar» → «Llamada» (leyendo la pantalla con `uiautomator dump` y tocando con `input tap`; `UiWhatsapp` lo parsea, con volcados del A07), espera a que Telecom (`dumpsys telecom`) vea la llamada de WhatsApp en ACTIVE (= contestaron; la pantalla de llamada no se puede leer: «could not get idle state») y entonces abre la sesión de Aria. Si no contestan en el tope de timbre, cuelga y no abre Gemini. Al terminar, la app cuelga la llamada que marcó (tecla ENDCALL → HEADSETHOOK → `am force-stop com.whatsapp`, comprobando con Telecom en cada paso; la pantalla de llamada no se puede leer, así que no hay toque en «Finalizar»). En el A07 ENDCALL no termina las llamadas de WhatsApp (autogestionadas).
- Requiere: adbd en TCP, pantalla encendida y desbloqueada, micrófono de WhatsApp sin silenciar. El A07 es un dispositivo vinculado (no sincroniza contactos), por eso no se usa el intent de contactos.
- No usa el servicio de accesibilidad de la app (sigue vacío a propósito). Las etiquetas están en español e inglés en `UiWhatsapp`.

### Estado de «marcar WhatsApp» (A07, probado)
- Funciona de punta a punta: marca solo, detecta que contestaron (Telecom ACTIVE), Aria conversa y se despide, y la llamada se corta en el A07.
- Límite conocido: la pantalla de llamada de WhatsApp no se puede leer (`uiautomator dump` → «could not get idle state», ni con las animaciones en 0), y ENDCALL/HEADSETHOOK no terminan sus llamadas. El colgado es `am force-stop com.whatsapp`: en el A07 corta la llamada, pero el otro teléfono tarda unos segundos en notarlo. Mejora pendiente: colgado limpio (p. ej. con la notificación de llamada en curso).

### Campañas: Excel/CSV + prompt por llamada
- Tarjeta «Campaña» en la app: cargas un `.xlsx` o `.csv` (primera hoja; fila 1 = títulos; máx. 200 filas y 8 MB), escribes el prompt de lo que hará Aria con `{{columna}}` para meter datos de cada fila (ej. «Habla con {{nombre}} sobre {{tema}}»), código de país (para números de 10 dígitos) y pausa entre llamadas (10–600 s).
- La app detecta la columna de teléfonos (título «Teléfono/Celular/Número/WhatsApp…» o la que parezca), quita filas sin número válido y repetidos, y muestra el conteo y la primera llamada. «Empezar campaña» pide confirmar («Sí, todos aceptaron»): solo números que aceptaron la llamada (regla 4 de AGENTS.md).
- Llama una por una (WhatsApp si la casilla está marcada; si no, por teléfono), con el techo de minutos de cada llamada. Se detiene sola si no hay ADB local o tras 3 fallos técnicos seguidos (los que no contestan no cuentan). «Colgar» o «Detener campaña» la paran. Resultados en `Android/data/com.grachos.voiceagent/files/campana_<fecha>.csv` (numero, etiqueta, resultado, hora, segundos).
- El prompt viaja en el cuerpo del pedido de token al Worker (`tarea`, máx. 1500 caracteres) y se añade al final de las instrucciones de Aria bajo «TAREA DE ESTA LLAMADA», con la advertencia de que las reglas fijas (presentarse como IA, topes, etc.) mandan. Hay que **redesplegar el Worker** (`cd token-worker; npx wrangler deploy`). Una llamada suelta también acepta `--es tarea "..."`.
- Probado: lector de `.xlsx`/CSV, plantillas y cola (`apps/voiceagent/pruebas`), y el Worker (74 pruebas). **Probado en el A07** (2026-12-05): campaña de 2 llamadas por WhatsApp y llamadas por SIM, con Aria saludando primero.
- Pantalla «Campaña» reordenada en 4 pasos (canal WhatsApp/teléfono, prompt, elegir archivo, empezar) y un panel de avance (barra, contestadas / sin respuesta / fallos, llamada en curso, nombre del CSV de resultados) que se actualiza cada segundo.
- Atajos `windows\1_conectar_celular.bat`, `2_instalar_apk.bat` y `3_iniciar_ayudante.bat` para reconectar por Wi-Fi tras reiniciar el celular (ver `windows/LEEME.md`).
- WhatsApp: hay chats con un botón «Llamar» que abre menú y chats con botones sueltos «Videollamada» y «Llamada» (se toca «Llamada» directo). En campaña se cierra WhatsApp antes de cada llamada y, si el enlace del chat se pierde, se pide hasta 3 veces. No usar la tecla de auricular (HEADSETHOOK) para colgar: arranca Spotify u otro reproductor.
- Por teléfono normal en Colombia no se debe anteponer el 57 (la llamada falla); solo WhatsApp lo necesita. El campo «Código de país» de la pestaña Campaña lo decide la persona: vacío = el número tal como viene en el Excel.
- Aria se presenta primero («Hola, soy Aria, el agente artificial de Graziany. ¿Me escuchas?»), sin esperar un «hola».
- Límite conocido: el puerto 5555 de adb se pierde al reiniciar el celular (o tras una actualización) y hay que prenderlo de nuevo con `windows\1_conectar_celular.bat`.


## ADB local sin computadora tras reiniciar (A07, probado)

- **Termux** (de F-Droid) con `android-tools nmap python`, emparejado una vez con Depuración inalámbrica. Scripts en `herramientas/termux/`:
  `reactivar_5555.sh` (detecta la IP, busca el puerto inalámbrico, hace `adb tcpip 5555`) y `vigilante_5555.sh` (cada 30 s). Arranque con Termux:Boot.
- La app enciende sola la **Depuración inalámbrica** al arrancar el celular (`ArranqueReceiver` → `Depuracion`) y antes de cada llamada de campaña.
  Necesita `WRITE_SECURE_SETTINGS`: `configurar_app` lo concede con `pm grant`. Prueba manual: `--es cmd depuracion`.
- Antes de cada llamada de campaña se verifica el ayudante; si no hay ADB local la campaña se detiene sin gastar tokens.
- Límites: hace falta una red Wi‑Fi (cualquiera); el Bloqueador automático de Samsung hay que dejarlo desactivado; tras reiniciar tarda unos minutos.

## Prompts guardados en el Worker

- El Worker guarda los prompts en su KV (`GET /prompts`, `PUT/DELETE /prompts/<id>`, `PUT /prompts-activo`; mismo `X-Device-Secret` que `/token`; hasta 30 prompts de 1500 caracteres). Código: `token-worker/src/prompts.mjs`.
- El prompt marcado con ★ se usa como **tarea** en toda llamada que no traiga una propia; si la llamada trae tarea (campañas), manda la de la llamada. Las reglas fijas de Aria mandan siempre. Se necesita **volver a desplegar el Worker** (`npx wrangler deploy` en `token-worker/`).
- En la app, pestaña Campaña: «Elegir…», «★ Agente», «Guardar este» y «Borrar». «Elegir…» carga el texto en el cuadro del prompt de la campaña.

## Llamadas entrantes que contesta Aria (sin probar en el A07 todavía)

- Interruptor en **Ajustes › Llamadas entrantes**, apagado por defecto. Se contesta solo a los números de la lista (últimos 10 dígitos), o a cualquiera si se marca la casilla (incluye números ocultos). Se elige tras cuántos timbres contesta (≈ 4 s cada uno) y un máximo por día (5 por omisión), aparte del tope del Worker.
- Flujo: el `InCallService` (necesita el appop `MANAGE_ONGOING_CALLS`, igual que las salientes) avisa de la entrante → `LlamadaService` abre la sesión de Aria mientras suena → contesta con `Call.answer()` al cumplirse los timbres → empieza la conversación en `STATE_ACTIVE`, con el ayudante sin root. Aria se presenta como agente artificial y usa el prompt marcado ★.
- Si la persona contesta antes, Aria se hace a un lado sin colgar; si algo falla antes de contestar, nunca se cuelga la entrante.
- «Guardia»: al encender el interruptor el servicio queda residente (notificación «Esperando llamadas entrantes») para poder atender sin que Android bloquee el arranque en segundo plano. Se vuelve a encender al abrir la app. Tras reiniciar el celular hay que abrir la app una vez.
- Dudas por confirmar en el celular: que el sistema avise de las entrantes al InCallService, que `answer()` esté permitido y que el servicio pueda arrancar en segundo plano.

## Llamadas de WhatsApp entrantes (experimental, sin root)
- Ajustes › Llamadas entrantes › «También llamadas de WhatsApp». Comparte lista, «cualquiera», timbres y máximo por día con las de chip.
- Cómo: `NotificacionesWa` (acceso a notificaciones; la app se lo concede sola al guardar, con WRITE_SECURE_SETTINGS) ve la notificación de llamada de WhatsApp (solo esas; no lee mensajes), espera N timbres, toca su botón «Contestar» y, cuando Telecom ve la llamada ACTIVE, abre la sesión de Aria con el ayudante en modo `voip`. Si la persona o quien llama se adelanta (la notificación desaparece), Aria se hace a un lado sin colgar; si no logra tocar «Contestar», deja sonar.
- Elección **WhatsApp / WhatsApp Business** (el celular puede tener los dos): vale para entrantes, salientes y campañas (`am start -p`, `force-stop`, Telecom y audio del ayudante usan el paquete elegido).
- Sin probar en celular: la bitácora registra cada notificación de llamada (categoría, título, botones) para ajustar si el botón no se llama «Contestar».
- Corrección (probado en el A07): escribir `enabled_notification_listeners` a mano no hacía que el sistema ligara el servicio (nunca salió «Acceso a notificaciones conectado»). Ahora `permitido()` pregunta al sistema (`isNotificationListenerAccessGranted`) y, si no lo tiene, la app lo pide por el ADB local (`cmd notification allow_listener`, orden `acceso_notificaciones`); `configurar_app` también lo concede.
- Diagnóstico del prompt: el Worker responde `tarea_origen` («activa» = el ★, «llamada», «ninguna») y `tarea_caracteres`; la línea «Token: obtenido…» de la Bitácora termina con «prompt: …». Sirve para ver qué prompt recibió cada llamada (WhatsApp, chip o salientes).

## Dos prompts, colgado limpio, mensaje escrito y pantalla ordenada
- **Dos favoritos ★**: «★ Salientes» (llamadas que Aria hace) y «★ Entrantes» (las que contesta; sin él, cae en el de salientes). El Worker guarda `prompt-entrante` en KV, `PUT /prompts-activo {id, tipo:"entrante"}` y `GET /prompts` devuelve `entrante`; `/token` recibe `direccion: "entrante"`. Hay que **volver a desplegar el Worker**.
- **Colgado limpio de WhatsApp**: la app toca el botón «Colgar» de la notificación de la llamada (si WhatsApp lo trae) antes de recurrir a ENDCALL y, al final, a cerrar WhatsApp a la fuerza (solo si la llamada sigue viva). Mientras Aria habla en una llamada de WhatsApp que ella marcó o contestó, un vigilante (Telecom cada 3 s) cierra la sesión apenas la otra persona cuelga.
- **Mensaje escrito por WhatsApp** (apagado por defecto; Ajustes › WhatsApp): si no contestan una llamada de Aria por WhatsApp (sola o en campaña), o si te llaman por WhatsApp y cuelgan antes de que Aria conteste, Aria abre el chat con el texto ya puesto (`wa.me/<número>?text=…`, ADB local) y toca «Enviar». Siempre dice que es una IA (si la plantilla no lo dice, se antepone «Soy Aria, agente artificial.»); `{nombre}` toma la etiqueta de la fila de la campaña; máximo 500 caracteres, uno por número cada 12 h y 20 al día. Límite: si en la entrante rechazas tú la llamada desde la notificación, no se distingue de que cuelgue quien llamaba. Sin probar en celular: si no encuentra «Enviar», la bitácora dice qué había en pantalla.
- **Pantalla**: «Llamar» queda con número, techo, canal y los botones; todo lo de laboratorio (fuentes de audio, RAÍZ, ayudante, volumen, «Solo marcar», «Aria sin llamada») va en un panel plegado. Los prompts salen de «Campaña» a una tarjeta en Ajustes (Prompts de Aria); en «Campaña» solo se carga uno guardado. Ajustes se ordena: Prompts de Aria · Llamadas entrantes · WhatsApp · Conexión · Diagnóstico.
- Corrección (A07, WhatsApp Business): una llamada de Business sí y la siguiente no. Causa: el filtro anti-repetidas ignoraba 90 s las notificaciones con la misma clave, y Business no siempre borra su notificación al terminar; ahora son 15 s y la bitácora dice cuando una notificación se ignora o se actualiza. Nuevo: «Contestar entrantes de los dos (WhatsApp y Business)» (cada llamada usa el paquete del que llegó) y el mensaje «si cuelgan en medio de la llamada» (la sesión sigue abierta unos segundos mientras Aria escribe).
- Corrección (A07, WhatsApp Business, con el log real): (1) Business deja «llamadas fantasma» en Telecom (una quedó en CONNECTING para siempre), así que «Telecom ya no la ve» nunca se cumplía y no se detectaba el colgado; ahora se sigue la llamada **por su id** (`UiWhatsapp.seguir`), ignorando las que ya existían al empezar. (2) Business tardó 13 s en pasar de RINGING a CONNECTING tras tocar «Contestar» y la espera de 20 s se rendía: ahora espera hasta 45 s mientras Telecom la vea y retoca «Contestar» una vez a los 10 s. (3) Colgado detectado también por la notificación de la llamada en curso (se quita y no vuelve en 2,5 s, confirmado con Telecom). (4) El aviso de la llamada trae el **nombre** del contacto, no su número: el número se toma del aviso (`tel:`) o de Contactos (permiso READ_CONTACTS, que da `configurar_app`) si el nombre es único; si no se sabe, no se escribe. La lista de números permitidos también usa ese número.
- Corrección (log del A07, 12-12 14:08–14:13): (1) una notificación de **mensaje** de WhatsApp («Responder», «Marcar como leído», «Silenciar»; categoría vacía) se tomaba por llamada y Aria «contestaba» el mensaje y gastaba el cupo diario; ahora solo cuentan las de categoría llamada. (2) Business llegó a tener **10 llamadas fantasma** en Telecom (justo el máximo de llamadas autogestionadas) y la entrante nueva quedó sonando 34 s sin conectar aunque se tocó «Contestar» dos veces; la segunda llamada, tras cerrar WhatsApp a la fuerza, sí conectó. Hipótesis sin confirmar; la Bitácora ahora anota cuántas fantasma hay y en qué estado, si la pantalla estaba encendida, qué ventana tenía el foco y de qué tipo es el botón de contestar.
- Topes subidos por la persona (12-12): el máximo de entrantes por día en la app pasó de 30 a 100 (`Entrantes.MAX_DIA_TOPE`; el valor por defecto sigue en 5) y el tope diario del Worker (`TOPE_DIA`) de 30 a 100 (`wrangler.jsonc`). Los topes siguen existiendo; solo se movió el techo.
- Corrección (A07, 12-12 14:31): WhatsApp Business contestó al tocar «Contestar» (su aviso pasó a «Colgar» en 1 s) pero Telecom se quedó 18 s en RINGING (había 3 fantasma también en RINGING) y Aria, que esperaba ACTIVE, se rindió sin abrir Gemini. Ahora la notificación de llamada en curso también cuenta como «contestada».
- Corrección (A07, 12-12 14:40): el nombre del aviso de WhatsApp («Graziany Gómez») no coincidía letra por letra con el del contacto, así que no se hallaba su número y no se mandaba el mensaje de «colgaron». Ahora se comparan sin tildes, mayúsculas ni espacios raros, y si no hay uno igual se acepta un contacto cuyo nombre contenga al otro, solo si sale un único número (`MensajeWa.coincideNombre`). Si no se halla, la Bitácora dice cuántos números revisó.
- WhatsApp no entrega el número de quien llama (Telecom lo oculta con «***» y el aviso trae solo el nombre). Para escribirle a quien colgó: 1) el título si ya es un número, 2) cualquier campo del aviso que parezca un número (la Bitácora anota solo los NOMBRES de los campos), 3) la «agenda» de Ajustes › WhatsApp (líneas «nombre = número», `MensajeWa.buscarEnAgenda`), 4) Contactos por nombre. Sin número no se escribe.
- Mensaje por **nombre** cuando no hay número (idea de la persona): `enviarPorNombreWa` abre `https://wa.me/?text=…` (selector de chats de WhatsApp con el texto ya escrito), busca la fila con el nombre EXACTO que WhatsApp mostró en la llamada (`UiWhatsapp.buscarNombre`, sin tildes ni mayúsculas; si no está a la vista usa la lupa y teclea el nombre en ASCII), la toca y pulsa «Enviar». Si no hay un chat con ese nombre, no manda nada. También se corrigió que la espera del botón «Enviar» se rendía de inmediato cuando colgaban antes de contestar (`esperarWaLibre`). Sin probar en un celular real: los textos de la lupa y del selector pueden necesitar ajuste con la Bitácora.
- Corrección (A07, 12-12 14:56): el mensaje por nombre llegó a escribirse como borrador en el chat, pero no se envió: el botón de enviar de WhatsApp es una flecha sin etiqueta. Ahora se busca por etiqueta («Enviar»/«Send») o por su id interno `…:id/send` (`UiWhatsapp.buscarPorId`), en los dos caminos (con número y por nombre); si falla, la Bitácora lista lo tocable en el cuarto inferior de la pantalla (ids y clases, sin textos de chats).
- Topes de mensajes de WhatsApp separados (a pedido de la persona): si **te llamaron a ti** y Aria contestó, escribir de vuelta es responder, no spam → sin el límite de 12 h por persona; solo 1 min de respiro por persona y 200 al día (`MensajeWa.pasa`, contadores aparte). Si **Aria llamó primero**, se mantiene 1 por número cada 12 h y 20 al día (es contactar a alguien que no escribió).
- Corrección (A07, 12-12 15:05): con el selector de chats de WhatsApp hay **dos** «Enviar» (elegir el chat y luego enviar dentro del chat, que se abre con el texto como borrador); se pulsaba uno y se anotaba como enviado, así que quedaba en borrador y el tope de 12 h bloqueaba el siguiente. Ahora `pulsarEnviarWa` pulsa, mira si el texto sigue en un cuadro de escritura (`UiWhatsapp.hayBorrador`: EditText, no burbuja) y vuelve a pulsar hasta 3 veces; solo anota el envío si el borrador desapareció.
- Diagnóstico (A07, 12-12 15:16 y 15:33): el mensaje por nombre no salió porque el celular estaba **bloqueado**: la «pantalla» que vio Aria era la de bloqueo (`03:16PM | 0 | 1 | 3 | 6`: el reloj, con los dígitos sueltos; no es un teclado de PIN). Aria no puede quitar un PIN/huella. Ahora `UiWhatsapp.pantallaBloqueada` (ventanas del sistema y ninguna de WhatsApp) lo detecta al instante y la Bitácora lo dice claro (`AVISO_BLOQUEADA`) en vez de «no encontré el chat».
- Corrección: el mensaje solo despertaba la pantalla; ahora `abrirWa` también corre `wm dismiss-keyguard` (quita el bloqueo de «deslizar») y, si sigue bloqueado, reintenta una vez antes de avisar.
- Diagnóstico del bloqueo: la persona (con PIN) afirma que una vez el mensaje se escribió con el celular bloqueado; en dos intentos posteriores Aria vio la pantalla de bloqueo. La Bitácora ahora anota el estado de pantalla y de bloqueo (`mWakefulness`, banderas del keyguard) antes de abrir WhatsApp y al fallar por bloqueo, para comparar un intento que funciona con uno que no.
- Mensaje en espera por bloqueo (A07, 12-12 17:07): el log mostró `isKeyguardShowing=true` y que `wm dismiss-keyguard` no quita un PIN. Si el celular está bloqueado cuando Aria quiere escribir, el mensaje queda **en espera** y se envía al desbloquear (`ACTION_USER_PRESENT`, receptor dinámico del servicio residente; 3 s de gracia; caduca a los 60 min; una sola vez, sin re-encolar). Opción «Si el celular está bloqueado, enviar el mensaje cuando lo desbloquee» en Ajustes › WhatsApp (por defecto encendida). Ninguna app puede operar la pantalla de WhatsApp con el PIN puesto; otras vías (respuesta rápida desde una notificación de WhatsApp, API oficial de WhatsApp Business) quedan para evaluar.
- Diagnóstico para escribir sin desbloquear: tras cualquier aviso de llamada de WhatsApp, durante 5 min la Bitácora anota los demás avisos de WhatsApp (categoría y NOMBRES de botones, y si el botón es «respuesta rápida»; nunca el texto ni quién es). Sirve para saber si el aviso de «llamada perdida» trae respuesta rápida; si la trae, Aria podría contestar por ahí con el celular bloqueado (como las apps de respuesta automática).
- **Escribir con el celular bloqueado por la respuesta rápida del aviso** (el log del A07 mostró `categoría=missed_call, botones: «Llamar» «Enviar mensaje»(respuesta rápida)` y avisos de mensaje con «Responder»(respuesta rápida)): `NotificacionesWa` guarda en memoria el último aviso de cada contacto con `RemoteInput` (sin registrar su texto) y `responderRapido` manda el mensaje por ahí (`RemoteInput.addResultsToIntent` + `PendingIntent.send`), sin abrir WhatsApp. `intentarRespuestaRapidaWa` lo prueba primero cuando la llamada fue entrante (espera hasta 6 s el aviso de «llamada perdida»); si no hay aviso, sigue el camino de abrir WhatsApp y, si está bloqueado, el de «en espera hasta desbloquear». Mismos topes de respuestas a entrantes. Sin probar en el celular.
- Corrección (A07, 12-12 17:26): (1) tras una llamada contestada WhatsApp publicó su aviso con respuesta rápida ~9 s después de colgar y Aria solo miraba en ese instante: ahora espera hasta 15 s (6 s si fue llamada perdida). (2) El mensaje en espera no salió al desbloquear porque no llegó el aviso `ACTION_USER_PRESENT`: se añadió un sondeo cada 2 s (`KeyguardManager.isKeyguardLocked` + pantalla interactiva) que lo respalda, con toma exclusiva para que no se envíe dos veces. (3) Con bloqueo seguro (`isDeviceSecure`) ya no se despierta ni se toca la pantalla: el mensaje espera directamente.
- Pantalla encendida (pedido de la persona): `PantallaActiva` mantiene la pantalla despierta con un botón en la pestaña Llamar, con tope de horas (8 por defecto, máx. 24). Usa un `SCREEN_BRIGHT_WAKE_LOCK` con tiempo límite (permiso WAKE_LOCK, normal) y, si hay WRITE_SECURE_SETTINGS (lo concede configurar_app), `stay_on_while_plugged_in=7` que se devuelve al valor anterior al apagar o vencer. Se retoma tras reinicio del proceso (NotificacionesWa, MainActivity) y del celular (ArranqueReceiver). No quita el PIN: si se bloquea con el botón de encendido o se reinicia, el bloqueo sigue. Sin probar en el celular.
