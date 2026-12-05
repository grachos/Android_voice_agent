# Arquitectura de Android Voice Agent

> Agente Isabella — creado por David Ruiz Duarte (viajatech) · https://viajatech.com

## Vista general

```
 PC: macOS, Linux o Windows (compila,    Cloudflare Worker (tuyo)          Google Gemini Live
 instala, configura; adb)                 guarda GEMINI_API_KEY_AQ          gemini-3.8-live
            │ USB                         acuña tokens de 1 uso   ──HTTPS──▶ voz «Zephyr» 24 kHz
            ▼                                    ▲                                ▲
 ┌─────────────────────────────┐   POST /token   │                                │ WebSocket (TLS)
 │ Celular Android 14+ con root│─────────────────┘                                │
 │ app Android Voice Agent       │──────────────────────────────────────────────────┘
 │ (Modo RAÍZ: tinyplay/tinycap│
 │  vía su, Magisk)            │──── llamada VoLTE por tu SIM ───▶ tu otro teléfono
 └─────────────────────────────┘
```

## Perfil de audio del modo raíz
Los mezcladores de `tinymix` y los números de PCM (tarjeta, `pcm_up`, `pcm_dn`) ya no están fijos en el código: viven en un
**perfil de audio** (`audio/PerfilAudio.java`), un JSON con estos campos:

| Campo | Qué es |
|---|---|
| `nombre`, `fuente` | Texto para la bitácora y para saber de dónde salió |
| `tarjeta` | Número de tarjeta de sonido (`-D`) |
| `pcm_up`, `pcm_dn` | Dispositivo PCM de subida (`tinyplay -d`) y de bajada (`tinycap -d`) |
| `mixer_up`, `mixer_dn` | Control de `tinymix` que activa cada ruta |
| `abrir`, `cerrar` | Controles extra «control=valor» que se aplican al abrir y al cerrar la ruta (máximo 8) |
| `verificado` | `false` salvo que alguien lo haya probado con una llamada real |

El de fábrica (`PerfilAudio.DEFECTO_A72`) son los valores del **Galaxy A72 (Qualcomm)**: tarjeta 0, `pcm_up` 1,
`pcm_dn` 23, mezcladores `Incall_Music Audio Mixer MultiMedia2` y `MultiMedia9 Mixer VOC_REC_DL`.

Con el perfil activo, la subida y la bajada quedan así (los valores entre `<>` vienen del perfil):

```
Subida: voz de Aria → llamada
Gemini Live (PCM16 24 kHz) → SesionGemini (WebSocket) → LlamadaService (cola de voz)
 → ganancia + soft-clip tanh [+ pre-énfasis + filtro de graves opcionales]
 → SumideroRaiz → marcapasos de 20 ms → stdin de:
   su -c "<extras abrir> && tinymix '<mixer_up>' 1 && exec timeout 600 tinyplay /dev/stdin -D <tarjeta> -d <pcm_up>"
 → caso de uso INCALL_MUSIC_UPLINK → la red → tu otro teléfono

Bajada: voz de quien contesta → Gemini
la red → módem → VOC_REC_DL → PCM hw:<tarjeta>,<pcm_dn>
 → su -c "<extras abrir> && tinymix '<mixer_dn>' 1 && exec timeout 180 tinycap <FIFO> -D <tarjeta> -d <pcm_dn> -c 1 -r 16000 -b 16 -T 7200"
 → FuenteRaiz (tramas de 20 ms, 16 kHz) → medio dúplex (no envía mientras Aria habla + 500 ms) → Gemini Live
```

Cada llamada en modo raíz toma el perfil guardado en Ajustes (`LlamadaService` lo activa antes de sondear la ruta).
Los extras `cerrar` se aplican al terminar.

**Seguridad:** todo lo que sale del perfil se ejecuta como root con `su -c`. Por eso `PerfilAudio.parse` valida cada
campo con listas de caracteres permitidos y rechaza el perfil **entero** ante comillas, `;`, `$`, comillas inversas o
saltos de línea.

### Cómo se obtiene un perfil
1. **Descubrir** (solo lectura, requiere root): `herramientas/llamadas/descubrir_perfil_audio.sh` (Windows:
   `windows\descubrir_perfil_audio.ps1`). Lee `getprop`, `tinymix` y `/proc/asound`, y llama a
   `herramientas/llamadas/generar_perfil_audio.py`. Ese generador solo entiende la familia Qualcomm
   (`Incall_Music … MultiMediaN` y `MultiMediaM Mixer VOC_REC_DL`). Si algo falta o es ambiguo, no inventa: lista los
   candidatos y sale con código 1. Deja el perfil con `verificado: false`.
2. **Probar** con una llamada a tu otro teléfono: `herramientas/llamadas/prueba_0r.sh --perfil <perfil.json>`. Usa los
   mezcladores, la tarjeta y los PCM del perfil en vez de la autodetección.
3. **Importar:** pon `PERFIL_AUDIO=<ruta>` en `mi_config.env` y corre `./configurar_app.sh`. Sube el JSON a
   `files/perfil_audio.json` de la app y envía `--es cmd importar_perfil_audio`. La app lo valida, lo guarda en Ajustes y
   lo usa desde la siguiente llamada.
4. **Volver al A72:** `--es cmd importar_perfil_audio --es perfil_audio defecto`.

Mientras no haya un perfil verificado para tu modelo, el de fábrica sigue siendo el del A72. Otros modelos (MediaTek,
Exynos) no tienen perfil incluido: su descubrimiento queda fuera del generador y hay que investigar los mezcladores a
mano y ajustar `audio/RaizUtil.java`, `audio/SumideroRaiz.java` y `audio/FuenteRaiz.java`
(en `apps/voiceagent/src/com/grachos/voiceagent/`).

## Flujo del token
1. La app manda `POST <worker>/token` con la cabecera `X-Device-Secret` y `{"idioma","max_min","modo"}`.
2. El Worker compara el secreto en tiempo constante, revisa los topes en KV (3/min, 30/día) y elige la variante de
   `setup.json` (modo × idioma × minutos). Modos: `servicios` (por omisión; Aria cuenta lo de «CONOCIMIENTO» de
   `puente/lib/persona.mjs`), `persona` (platica con su personalidad, apta para cualquiera) y `flexible` (asistente
   general). La app manda el modo en `POST /token`; el de la URL tiene prioridad sobre el del cuerpo.
3. Pide a Google un token efímero **de un solo uso** con esa configuración amarrada (voz, prompt, función `colgar`, VAD).
4. La app abre `BidiGenerateContentConstrained` con ese token. La persona y la voz no se pueden cambiar desde el cel.

## Los 8 fusibles de gasto
| | Fusible | Qué hace |
|---|---|---|
| a | Estado de la llamada | Si pasa a inactiva antes de contestar, cuelga |
| b | Techo por llamada | 1 a 5 min (por omisión 3) |
| c | Vigilante de 30 s | Sin audio en 30 s, cuelga |
| d | Función `colgar` | Gemini cuelga sola después de despedirse |
| e | Token efímero | Vive unos minutos y sirve una vez |
| f | Topes del Worker | 3 por minuto y 30 por día |
| g | Límite de Google | Las sesiones Live tienen un máximo propio |
| h | Sin reconexión | Si la red cae, la app cuelga; nunca reconecta |

## Palancas de audio (todas opcionales; por omisión = comportamiento probado)
| Palanca | Valores | Efecto |
|---|---|---|
| `ganancia_tts` | décimas, 10–50 (30) | Volumen digital antes del soft-clip |
| `preenfasis` | α×100, 0–… (0) | Realza agudos que el códec telefónico atenúa |
| `hpf_hz` | 0–200 (0) | Filtro de graves: quita retumbe y libera margen |
| `softclip_knee` | (10) | Más alto = más margen antes del recorte suave |
| `mute_mic_fix` | 0 | **No usar en A72**: silencia la voz de Aria hacia la llamada |

Recomendado para máxima claridad: `ganancia_tts 45 · preenfasis 12 · hpf_hz 100`.

## Cambiar de llave, modelo o proveedor
- **Llave:** `npx wrangler secret put GEMINI_API_KEY_AQ`. El cel no se toca.
- **Modelo o persona:** edita `puente/lib/persona.mjs` → `npm run genera-setup` → `npx wrangler deploy`.
- **Otro proveedor de voz en vivo:** cambia solo el Worker y conserva el contrato con la app (`POST /token`, respuesta
  `{ok, token, modelo, …}`, audio PCM16 mono 16 kHz de subida / 24 kHz de bajada, función `colgar`, textos «Sistema:»).

## Pruebas sin celular ni cuota
- Worker: `cd puente && npm install && cd ../token-worker && npm install && npm run prueba` (72 verificaciones, todas pasan).
- App: `apps/voiceagent/pruebas/correr.sh` (Java 170 pasan, 0 fallan; Node 45 pasan, 5 fallan). Incluye
  `generar_perfil_audio.py` contra un fixture sintético (`pruebas/datos/sintetico_a72`), no contra un celular real. Nota honesta: esas 5
  verificaciones estáticas de Node (aviso «Sistema:» en la transcripción, pantalla «Grabar», bocina en `marcar()`,
  etc.) no se actualizaron tras el modo raíz; fallan igual en el código original.
