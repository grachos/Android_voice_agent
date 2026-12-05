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

## Pruebas

- Worker y persona: `npm run prueba` en `token-worker/` pasa 72 de 72.
- App: `apps/voiceagent/pruebas/correr.sh` pasa Java 162 de 162 y Node 45 de 50. Los 5 fallos de Node ya existían en el
  original; no se corrigieron en esta versión.
