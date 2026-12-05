#!/bin/bash
# SPDX-FileCopyrightText: 2026 grachos (obra derivada de Agente Isabella, de David Ruiz Duarte (viajatech))
# SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
# Android Voice Agent · obra derivada de Agente Isabella (David Ruiz Duarte, viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
#
# Arranca en el cel el AYUDANTE SIN ROOT del audio de llamadas (herramientas/sondeo_llamada, clase sondeo.Ayudante).
# Corre con los permisos de `adb shell` y le pasa a la app el audio de la llamada por 127.0.0.1. Sin root hay que repetirlo
# cada vez que se reinicia el cel. Va con setsid: sin eso muere al desconectar el cable USB (medido en el A07). Solo sube el .jar y lo arranca: no marca nada ni toca otra cosa.
# Uso: ./iniciar_ayudante.sh           (CEL=<serie> si hay dos cels; ./iniciar_ayudante.sh parar  para apagarlo)
set -euo pipefail

RAIZ="$(cd "$(dirname "$0")" && pwd)"
source "$RAIZ/comun.sh"
DISPOSITIVO="$(elegir_celular)"
A="adb -s $DISPOSITIVO"
JAR="$RAIZ/herramientas/sondeo_llamada/sondeo.jar"
[ -f "$JAR" ] || { echo "Falta $JAR: corre herramientas/sondeo_llamada/construir.sh" >&2; exit 1; }

# [s] evita que pkill se mate a sí mismo al leer su propia línea de comandos
$A shell "pkill -f '[s]ondeo.Ayudante'" >/dev/null 2>&1 || true
if [ "${1:-}" = "parar" ]; then echo "✓ Ayudante apagado."; exit 0; fi

$A push "$JAR" /data/local/tmp/sondeo.jar >/dev/null
$A shell "CLASSPATH=/data/local/tmp/sondeo.jar setsid nohup app_process /system/bin sondeo.Ayudante </dev/null >/data/local/tmp/ayudante.log 2>&1 &"
sleep 2
if $A shell cat /data/local/tmp/ayudante.log 2>/dev/null | grep -q "escuchando"; then
    echo "✓ Ayudante sin root listo (127.0.0.1:47653). Ahora: llamar con --es ayudante 1 (ver README)."
    echo "  Ojo: si conectas o desconectas el cable USB después de esto, el ayudante muere. Mejor: por Wi-Fi (adb tcpip 5555 + adb connect IP:5555), cable fuera, y recién entonces este script."
else
    echo "✗ El ayudante no confirmó que esté escuchando. Su bitácora:" >&2
    $A shell cat /data/local/tmp/ayudante.log >&2 || true
    exit 1
fi
