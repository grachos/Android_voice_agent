# Android Voice Agent

> **Agente Isabella — creado por David Ruiz Duarte (viajatech)** · <https://viajatech.com> · <https://github.com/viajatech/agente-isabella>

> **Aviso:** Android Voice Agent es una **obra derivada y modificada** de «Agente Isabella». Es de **uso no comercial**
> y se distribuye con atribución obligatoria (ver [LICENSE](LICENSE) y [NOTICE](NOTICE)). Es un **proyecto independiente**:
> no está respaldado ni patrocinado por viajatech. Las modificaciones están descritas en [docs/CAMBIOS.md](docs/CAMBIOS.md).

## Qué es

Android Voice Agent es una app Android que marca una llamada desde **tu propia línea** y conversa en tiempo real con
quien contesta, usando la voz en vivo de **Google Gemini** (voz «Zephyr»). La voz de la asistente, **Aria**, entra
digitalmente al canal de la llamada, así que no hay eco ni bocina de por medio.

Para meter audio a una llamada el celular necesita **root con Magisk**. Sin root, la app también sirve para platicar
con Aria por el micrófono y la bocina del celular («Aria sin llamada»).

## Qué hace

| Función | Cómo |
|---|---|
| Conversa en vivo por teléfono | Gemini Live por WebSocket, audio PCM 16 kHz (subida) y 24 kHz (bajada) |
| Tus llaves no viven en el celular | Un Worker de Cloudflare guarda la llave de Gemini y entrega tokens efímeros de un solo uso |
| Se presenta como IA | La primera frase de Aria dice que es una inteligencia artificial |
| Límites de gasto | Techo por llamada (1 a 5 min), vigilante de silencio, topes del Worker de 3 por minuto y 30 por día |
| Contra toques accidentales | Confirmación de 3 s antes de marcar |
| Audio ajustable | Ganancia, pre-énfasis, filtro de graves y soft-clip |
| Modo sin llamada | Platica con Aria por el micrófono y la bocina (no requiere root) |
| Pruebas sin celular ni cuota | Gemini falso y Worker local para probar en la Mac |

## Arquitectura

```
Mac (compila, instala, configura)     Cloudflare Worker (tuyo)          Google Gemini Live
            │ USB                       guarda GEMINI_API_KEY_AQ          voz «Zephyr»
            ▼                           acuña tokens de 1 uso  ──HTTPS──▶
Celular Android 14+ con root ──POST /token──┘                             ▲
  app (apps/voiceagent)  ──────── WebSocket (TLS) ─────────────────────────┘
  └─ Modo RAÍZ: tinyplay/tinycap vía su ──▶ llamada por tu SIM ──▶ tu otro teléfono
```

- **`apps/voiceagent/`**: app Android en Java, sin Gradle (aapt2 → javac → d8 → apksigner).
- **`token-worker/`**: Worker de Cloudflare que guarda tu llave y entrega los tokens.
- **`puente/`**: persona de Aria (`lib/persona.mjs`), generador de `setup.json` y Gemini falso para pruebas.
- **`herramientas/`**: diagnóstico de la ruta de audio raíz y escáner de secretos.

El detalle técnico está en [docs/ARQUITECTURA.md](docs/ARQUITECTURA.md).

## Requisitos

- Celular Android **14 o más nuevo** que puedas rootear. Probado en **Samsung Galaxy A72** (Qualcomm). Úsalo de pruebas:
  el root borra los datos.
- Mac (Apple Silicon o Intel) con Homebrew. Los scripts están hechos para macOS.
- Cable USB **de datos**.
- Llave de **Google AI Studio** (<https://aistudio.google.com/apikey>). Gemini tiene nivel gratuito con límites;
  revisa <https://ai.google.dev/pricing>.
- Cuenta gratuita de **Cloudflare**.
- Un segundo teléfono tuyo, para las pruebas.

## Dónde van tus llaves

| Qué | Dónde va |
|---|---|
| Llave de Gemini | **Solo** en el Worker: `npx wrangler secret put GEMINI_API_KEY_AQ` (la pegas tú en tu Terminal) |
| Secreto del aparato | Lo genera `./configurar_app.sh` y lo sube por tubería, sin mostrarlo |
| URL del Worker y números | `mi_config.env` (local, fuera de git; plantilla en `mi_config.env.example`) |
| Llave de firma del APK | `llaves/` (local, fuera de git); su contraseña va al Llavero de macOS |

Nunca pegues una llave en un chat, en un archivo versionado ni en la línea de `adb shell`. Antes de publicar tu copia:
`python3 herramientas/escanear_secretos.py .`

## Instalación

La guía paso a paso está pensada para un agente de IA (Claude Code, Codex, Gemini CLI, Cursor…) que te acompañe:

```bash
git clone <URL_DE_TU_COPIA> android-voice-agent
cd android-voice-agent
# Abre tu agente aquí y escribe:
#   «Lee AGENTS.md y guíame paso a paso para instalar Android Voice Agent en mi celular.»
```

En resumen, lo que hace cada paso (detalle completo en [AGENTS.md](AGENTS.md)):

1. Diagnóstico de la Mac y del celular; `./preparar_mac.sh` instala lo que falte.
2. Activar depuración USB en el celular y verificar con `adb devices -l`.
3. Crear la llave de Gemini, `cd token-worker && npm install`, `npx wrangler login`, crear el KV `TOPES` y desplegar con `npx wrangler deploy`.
4. Configurar `mi_config.env` y compilar e instalar con `./compilar.sh voiceagent` e `./instalar.sh voiceagent`.
5. Root con Magisk (lo hace la persona, con la guía oficial de Magisk).
6. `./configurar_app.sh`: secreto del aparato, Worker y permisos.
7. Primera llamada de prueba, con tu consentimiento.

Los pasos que tocan el celular, borran datos o piden contraseñas los hace la persona; el agente se detiene y espera.

## Pruebas sin celular

```bash
# Worker y persona (72 verificaciones)
cd puente && npm install && cd ../token-worker && npm install && npm run prueba

# App en la Mac (Java 162 pasan, 0 fallan; Node 45 pasan, 5 fallan)
apps/voiceagent/pruebas/correr.sh
```

Los 5 fallos de Node son verificaciones de la versión original que no se actualizaron tras el modo raíz; fallan igual
en el código original. No están corregidos en esta copia.

## Notas honestas

- Las rutas de audio con root (nombres de mezcladores y números de PCM) son las del **Galaxy A72 (Qualcomm)**. Otro
  celular puede requerir ajustar `RaizUtil.java`, `SumideroRaiz.java` y `FuenteRaiz.java`.
- Los scripts están pensados para **macOS** con Homebrew.
- En este entorno **no se compiló el APK**: no hay Android SDK. Las pruebas son las de Java y Node descritas arriba.

## Uso responsable y documentación

- [USO_RESPONSABLE.md](USO_RESPONSABLE.md): reglas de uso. Son condiciones de la licencia.
- [docs/ARQUITECTURA.md](docs/ARQUITECTURA.md): cómo funciona la app, el Worker y el audio.
- [docs/PROBLEMAS_Y_SOLUCIONES.md](docs/PROBLEMAS_Y_SOLUCIONES.md): problemas reales y su arreglo.
- [docs/BOOT_RECOVERY.md](docs/BOOT_RECOVERY.md): si el celular no arranca después del root.
- [docs/CAMBIOS.md](docs/CAMBIOS.md): qué cambió respecto al original.

## Personaliza a Aria

Edita la sección **«TU CONFIGURACIÓN»** de [`puente/lib/persona.mjs`](puente/lib/persona.mjs) y luego, en `token-worker/`:
`npm run genera-setup && npx wrangler deploy`. El celular no se toca: la persona viaja dentro de cada token.

## Licencia y créditos

**Licencia LicenseRef-Agente-Isabella-1.0**: atribución obligatoria, uso no comercial y uso responsable. Ver [LICENSE](LICENSE).

Si usas, compartes o publicas este proyecto, da crédito:

> **Agente Isabella — creado por David Ruiz Duarte (viajatech)** · <https://viajatech.com> · <https://github.com/viajatech/agente-isabella>

Sin garantía: rootear y flashear puede borrar tus datos o dañar tu equipo. Los nombres de terceros (Magisk, Gemini,
Cloudflare, Android) pertenecen a sus dueños y se mencionan solo como referencia.

<details>
<summary><b>English summary</b></summary>

Android Voice Agent is a derivative, modified work of «Agente Isabella» by David Ruiz Duarte (viajatech). It turns a
rooted Android 14+ phone into an AI voice assistant that places calls over your own SIM, using Google Gemini Live.
Gemini keys stay on a Cloudflare Worker, which issues single-use ephemeral tokens. Non-commercial use only, with
mandatory attribution to David Ruiz Duarte (viajatech). This is an independent project, not endorsed by viajatech.
Tested on a Samsung Galaxy A72 (Qualcomm). See [LICENSE](LICENSE), [NOTICE](NOTICE) and [docs/CAMBIOS.md](docs/CAMBIOS.md).

</details>
