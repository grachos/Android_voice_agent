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
| Pruebas sin celular ni cuota | Gemini falso y Worker local para probar en tu computadora |

## Arquitectura

```
PC (macOS, Linux o Windows: compila,  Cloudflare Worker (tuyo)          Google Gemini Live
            instala, configura)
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
  el root borra los datos. Otro modelo necesita su propio perfil de audio (ver [Perfil de audio](#perfil-de-audio-del-modo-raíz)).
- Computadora con **macOS, Linux o Windows** para compilar e instalar (ver [Plataformas](#plataformas)).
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
| Llave de firma del APK | `llaves/` (local, fuera de git); su contraseña va al Llavero de macOS, o a `llaves/.contrasena_keystore` en Linux, o cifrada con DPAPI en Windows (ver [AGENTS.md](AGENTS.md)) |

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

1. Diagnóstico de la computadora y del celular; `./preparar_mac.sh` (macOS), `./preparar_linux.sh` (Linux) o
   `windows\preparar_windows.ps1` (Windows) revisa e instala lo que falte.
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

# App (Java 170 pasan, 0 fallan; Node 45 pasan, 5 fallan)
apps/voiceagent/pruebas/correr.sh
```

Los 5 fallos de Node son verificaciones de la versión original que no se actualizaron tras el modo raíz; fallan igual
en el código original. No están corregidos en esta copia.

## Plataformas

| Sistema | Scripts | Estado real |
|---|---|---|
| **macOS** (Apple Silicon o Intel) | `preparar_mac.sh`, `compilar.sh`, `instalar.sh`, `configurar_app.sh`, `vincular_cel.sh` | Plataforma original del proyecto. Homebrew. |
| **Linux** | `preparar_linux.sh` y los mismos scripts `.sh` | El APK **se compila y firma** (build-tools 35 con JDK 21; con build-tools 34 y JDK 21 el `d8` falla; con JDK 17 sirve la 34). Las pruebas Java y Node también pasan. **Instalar y probar en un celular real desde Linux no se ha hecho.** |
| **Windows** | `windows\*.ps1`, guía en [windows/LEEME.md](windows/LEEME.md) | Escrito y revisado **estáticamente, sin ejecutarlo en Windows**. `prueba_0r.sh` y `herramientas/llamadas/*.sh` requieren Git Bash o WSL. |

El APK compilado queda en `apps/voiceagent/build/` y no se sube a git.

## Perfil de audio del modo raíz

Las rutas de audio con root (mezcladores de `tinymix` y números de PCM) dependen del celular. Un **perfil de audio**
(JSON) las describe. El de fábrica es el del Galaxy A72 y se usa si no importas otro.

- **No hay perfiles de otros modelos incluidos**: no se pueden verificar sin el aparato. MediaTek y Exynos pueden
  requerir investigar sus mezcladores a mano.
- El descubridor `herramientas/llamadas/descubrir_perfil_audio.sh` (Windows: `windows\descubrir_perfil_audio.ps1`) solo
  **lee** el celular (requiere root). Solo entiende la familia Qualcomm. Si los mezcladores faltan o son ambiguos, no
  inventa nada y sale con error. El perfil siempre sale con `"verificado": false`.
- Flujo para otro celular:
  1. `descubrir_perfil_audio.sh` → revisa el perfil generado.
  2. `herramientas/llamadas/prueba_0r.sh --perfil <perfil.json>` con una llamada a **tu otro teléfono**.
  3. Si la prueba pasa, marca `verificado` a mano y pon `PERFIL_AUDIO=<ruta>` en `mi_config.env`; luego `./configurar_app.sh`
     lo importa a la app (se guarda en Ajustes).
  4. Para volver al del A72: `adb shell am start-foreground-service -n com.grachos.voiceagent/.LlamadaService --es cmd importar_perfil_audio --es perfil_audio defecto`.

La app valida el perfil de forma estricta porque sus comandos corren como root: si un campo tiene caracteres no
permitidos, rechaza el perfil entero.

## Notas honestas

- Los nombres de mezcladores y números de PCM de fábrica son los del **Galaxy A72 (Qualcomm)**. Si tu celular no es
  Qualcomm, el descubridor no sirve: hay que investigar sus mezcladores a mano y, probablemente, ajustar
  `audio/RaizUtil.java`, `audio/SumideroRaiz.java` y `audio/FuenteRaiz.java`.
- Las pruebas de Java y Node no sustituyen una llamada real. Ningún perfil nuevo se ha probado en un celular.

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
