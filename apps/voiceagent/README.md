# Android Voice Agent (app Android)

> Agente Isabella — creado por David Ruiz Duarte (viajatech) · https://viajatech.com

App en Java, sin Gradle (minSdk 34 / Android 14+). Compila con `../../compilar.sh voiceagent` e instala con
`../../instalar.sh voiceagent`. Configúrala con `../../configurar_app.sh`.

| Archivo | Qué hace |
|---|---|
| `LlamadaService.java` | Servicio principal: órdenes por adb/UI, marcado, fusibles, bitácora |
| `SesionGemini.java` · `ClienteWebSocket.java` | Sesión de Gemini Live por WebSocket |
| `Tokens.java` · `Ajustes.java` · `ArchivoSecreto.java` | Token del Worker, configuración guardada, secreto del aparato |
| `audio/SumideroRaiz.java` · `audio/FuenteRaiz.java` · `audio/RaizUtil.java` | Ruta raíz: tinyplay/tinycap vía `su` |
| `audio/PerfilAudio.java` | Perfil de audio del modo raíz (mezcladores y PCM); el de fábrica es el del Galaxy A72 |
| `MainActivity.java` · `Confirmacion.java` | Pantalla, confirmación de 3 s contra toques accidentales |
| `ServicioEnLlamada.java` | InCallService (permiso `MANAGE_ONGOING_CALLS`) |
| `magisk_modulo/` | Opcional: instalar la app como privilegiada con Magisk |
| `pruebas/` | Pruebas en la Mac sin celular ni cuota |

Órdenes útiles (`adb shell am start-foreground-service -n com.grachos.voiceagent/.LlamadaService …`):
`--es cmd persona` (platicar sin llamada) · `--es cmd llamar --es numero <TU_NUMERO> --es raiz 1 --es saludar 1` ·
`--es cmd colgar` · `--es cmd config --es tokenurl <URL> --es maxmin 3 --es modo servicios` ·
`--es cmd importar_perfil_audio` (lee `files/perfil_audio.json`; con `--es perfil_audio defecto` vuelve al A72) · extras `--es grabar 1`,
`--es bocina 0`, `--es ganancia_tts 45`, `--es preenfasis 12`, `--es hpf_hz 100`.
