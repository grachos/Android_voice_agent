#!/bin/bash
# SPDX-FileCopyrightText: 2026 David Ruiz Duarte (viajatech) <https://viajatech.com>
# SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
# Agente Isabella · Autor: David Ruiz Duarte (viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
# Modificado para Android Voice Agent (grachos, 2026): descubrimiento de perfil de audio (ver docs/CAMBIOS.md).
#
# Descubre las rutas de audio del modo raíz de TU celular y arma un perfil (JSON) para la app.
# SOLO LEE: getprop, `su -c tinymix`, /proc/asound. No marca, no cambia mezcladores, no necesita llamada activa.
# Deja los textos crudos y el perfil en herramientas/llamadas/registros/perfil_<hora>/.
# Uso: herramientas/llamadas/descubrir_perfil_audio.sh        (CEL=<serie> si hay varios celulares)
# Después: prueba_0r.sh --perfil <ese perfil>  y, si pasa, ponlo en mi_config.env (PERFIL_AUDIO=) y ./configurar_app.sh
set -u
source "$(dirname "$0")/comun_llamadas.sh"
[ -n "$SERIE_A72" ] || SERIE_A72="$(elegir_celular)" || exit 1
A="adb -s $SERIE_A72"
D="$REGISTROS/perfil_$(marca_tiempo)"; mkdir -p "$D"

uid="$($A shell 'su -c id 2>/dev/null' | tr -d '\r' | grep -oE 'uid=[0-9]+' | head -1)"
[ "$uid" = "uid=0" ] || { echo "⛔ No hay root (su -c id → '${uid:-nada}'). Primero el root (AGENTS.md, fase 5)." >&2; exit 1; }

{ $A shell getprop ro.product.model; $A shell getprop ro.board.platform; $A shell getprop ro.hardware; } | tr -d '\r' > "$D/modelo.txt"
$A shell "su -c tinymix" 2>&1 | tr -d '\r' > "$D/mixers.txt"
[ -s "$D/mixers.txt" ] || $A shell "su -c 'tinymix contents'" 2>&1 | tr -d '\r' > "$D/mixers.txt"
$A shell "su -c 'cat /proc/asound/pcm; echo ---; cat /proc/asound/cards'" 2>&1 | tr -d '\r' > "$D/asound.txt"
echo "Lecturas guardadas en $D (modelo: $(head -1 "$D/modelo.txt"), plataforma: $(sed -n 2p "$D/modelo.txt"))"

PY="$(command -v python3 || command -v python)" || { echo "Falta Python 3 para generar el perfil." >&2; exit 1; }
if "$PY" -I "$LLAMADAS/generar_perfil_audio.py" --dir "$D" --salida "$D/perfil_audio.json"; then
    echo "Siguiente paso: $LLAMADAS/prueba_0r.sh --perfil $D/perfil_audio.json   (con una llamada a TU otro teléfono)"
else
    echo "Sin perfil automático. Revisa $D/mixers.txt y $D/asound.txt, o pide ayuda a tu agente con esos dos archivos." >&2
    exit 1
fi
