#!/bin/bash
# SPDX-FileCopyrightText: 2026 David Ruiz Duarte (viajatech) <https://viajatech.com>
# SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
# Agente Isabella · Autor: David Ruiz Duarte (viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
# Modificado para Android Voice Agent (grachos, 2026): versión Linux de preparar_mac.sh (ver docs/CAMBIOS.md).
# Prepara una máquina Linux para compilar Android Voice Agent (sin administrador: todo en el HOME o en ANDROID_HOME).
#   ./preparar_linux.sh --verificar          solo revisa
#   ./preparar_linux.sh --acepto-licencia    descarga las herramientas del SDK de Android (de dl.google.com) y acepta su
#                                            licencia (decisión del usuario, por eso es una bandera explícita)
# Necesitas: un JDK 17 o más nuevo (javac), curl y unzip. En Ubuntu/Debian: sudo apt install openjdk-17-jdk-headless curl unzip
set -uo pipefail
MODO="${1:-}"
source "$(dirname "$0")/comun.sh"
SDK="$(ruta_sdk)"
CMDTOOLS_URL="https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip"
PAQUETES=("platform-tools" "platforms;android-34" "build-tools;35.0.0" "build-tools;34.0.0")
falla=0

if [ "$MODO" = "--acepto-licencia" ]; then
    for c in javac curl unzip; do command -v "$c" >/dev/null || { echo "⛔ Falta $c (instálalo con el gestor de paquetes de tu distro)"; exit 1; }; done
    if [ ! -x "$SDK/cmdline-tools/latest/bin/sdkmanager" ]; then
        t="$(mktemp -d)"; mkdir -p "$SDK/cmdline-tools"
        curl -fL --retry 3 -o "$t/ct.zip" "$CMDTOOLS_URL" || { echo "⛔ no pude bajar las herramientas (¿dl.google.com permitido en tu red?)"; exit 1; }
        unzip -q "$t/ct.zip" -d "$t/x" && mv "$t/x/cmdline-tools" "$SDK/cmdline-tools/latest"
    fi
    # `yes | sdkmanager` con pipefail mata el script (SIGPIPE), por eso no hay set -e y la licencia se comprueba por su archivo.
    yes | "$SDK/cmdline-tools/latest/bin/sdkmanager" --sdk_root="$SDK" --licenses >/dev/null 2>&1
    "$SDK/cmdline-tools/latest/bin/sdkmanager" --sdk_root="$SDK" "${PAQUETES[@]}" >/dev/null
elif [ "$MODO" != "--verificar" ]; then
    echo "Uso: ./preparar_linux.sh --verificar | --acepto-licencia"; exit 2
fi

echo "== Verificación (SDK en $SDK)"
revisa() { if eval "$2" >/dev/null 2>&1; then echo "✓ $1"; else echo "✗ $1"; falla=1; fi; }
revisa "JDK (javac, jar, keytool)"       "command -v javac && command -v jar && command -v keytool"
revisa "adb"                             "[ -x '$SDK/platform-tools/adb' ] || command -v adb"
revisa "Herramientas de línea de comandos" "[ -x '$SDK/cmdline-tools/latest/bin/sdkmanager' ]"
revisa "Licencia del SDK aceptada"       "[ -f '$SDK/licenses/android-sdk-license' ]"
revisa "Plataforma Android 14"           "[ -f '$SDK/platforms/android-34/android.jar' ]"
revisa "build-tools (aapt2, d8…)"        "[ -x '$SDK/build-tools/35.0.0/aapt2' ] || [ -x '$SDK/build-tools/34.0.0/aapt2' ]"
revisa "Node.js (para el Worker)"        "command -v npx"
revisa "Python 3 (perfil de audio)"      "command -v python3"
[ -f "$(dirname "$0")/llaves/android-voice-agent.jks" ] && echo "✓ Llave de firma (tuya)" || \
    echo "• Sin llave de firma: compilar.sh crea una nueva, TUYA, la primera vez; en Linux su contraseña queda en llaves/.contrasena_keystore (texto plano, permiso 600): respáldala"
echo "• Con JDK 21 hace falta build-tools 35 (su d8 acepta lo que javac 21 genera); con JDK 17 sirve la 34."
exit $falla
