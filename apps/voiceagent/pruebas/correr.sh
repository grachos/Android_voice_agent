#!/bin/bash
# SPDX-FileCopyrightText: 2026 David Ruiz Duarte (viajatech) <https://viajatech.com>
# SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
# Agente Isabella · Autor: David Ruiz Duarte (viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
# Prueba en la Mac, sin cel ni cuota de Gemini: Tokens contra un Worker falso, SesionGemini + ClienteWebSocket
# contra puente/mock-live.mjs, TopeTimbre con un reloj real, las piezas en Java puro de la 2.4 (Ruta, Confirmacion,
# MarcasLatencia, HuecoServidor) y de la 2.5 (Wav, Grabacion), y candados sobre la fuente de LlamadaService, con las fuentes REALES de la app y
# sustitutos mínimos de android.util.Base64, android.content y org.json (src/ de esta carpeta). Escucha solo en
# 127.0.0.1. Uso: ./correr.sh [puerto_mock] [puerto_worker]
set -euo pipefail
AQUI="$(cd "$(dirname "$0")" && pwd)"
APP="$AQUI/../src/com/grachos/voiceagent"
T="$(mktemp -d "${TMPDIR:-/tmp}/voiceagent-pruebas.XXXXXX")"
javac -encoding UTF-8 -d "$T" $(find "$AQUI/src" -name '*.java') "$APP/SesionGemini.java" "$APP/ClienteWebSocket.java" "$APP/Tokens.java" "$APP/ArchivoSecreto.java" "$APP/Ajustes.java" "$APP/TopeTimbre.java" "$APP/Ruta.java" "$APP/Confirmacion.java" "$APP/MarcasLatencia.java" "$APP/HuecoServidor.java" "$APP/Wav.java" "$APP/Grabacion.java" "$APP/audio/PerfilAudio.java" "$APP/audio/ConexionAyudante.java" "$APP/audio/AdbLocal.java" "$APP/UiWhatsapp.java" "$APP/Campana.java" "$APP/Prompts.java" "$APP/Entrantes.java" "$APP/MensajeWa.java"
# El lector de generar_perfil_audio.py contra datos SINTÉTICOS (no vienen de un celular): debe dar las rutas del A72.
if python3 -I "$AQUI/../../../herramientas/llamadas/generar_perfil_audio.py" --dir "$AQUI/datos/sintetico_a72" | grep -q '"pcm_dn": 23'; then
    echo "PASA  generar_perfil_audio.py: los datos sintéticos dan el perfil del A72"
else
    echo "FALLA generar_perfil_audio.py: los datos sintéticos no dieron el perfil del A72"
fi
node "$AQUI/correr_arnes.mjs" "${1:-7399}" "${2:-8798}" "$T"
