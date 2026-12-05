#!/bin/bash
# SPDX-FileCopyrightText: 2026 David Ruiz Duarte (viajatech) <https://viajatech.com>
# SPDX-License-Identifier: LicenseRef-Agente-Isabella-1.0
# Agente Isabella · Autor: David Ruiz Duarte (viajatech). Uso no comercial y con atribución: ver LICENSE y NOTICE.
# Compila una app SIN Gradle ni Android Studio: aapt2 → javac → d8 → zipalign → apksigner.
# Uso: ./compilar.sh <app>        (p. ej. ./compilar.sh voiceagent)
set -euo pipefail

RAIZ="$(cd "$(dirname "$0")" && pwd)"
source "$RAIZ/comun.sh"
APP="${1:?Uso: ./compilar.sh <app>}"
DIR="$RAIZ/apps/$APP"
[ -f "$DIR/app.conf" ] || { echo "No existe $DIR/app.conf" >&2; exit 1; }
source "$DIR/app.conf"   # NOMBRE, PAQUETE, VERSION_NOMBRE

JAVA_HOME="$(ruta_java)"; export JAVA_HOME
export PATH="$JAVA_HOME/bin:$PATH"
SDK="$(ruta_sdk)"
# build-tools 35 si está (su d8 acepta lo que javac 21 genera; el d8 de la 34 falla con «NullPointerException» con JDK 21);
# si no, la 34 (con JDK 17 funciona).
BT="$SDK/build-tools/35.0.0"; [ -d "$BT" ] || BT="$SDK/build-tools/34.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
LLAVE="$RAIZ/llaves/android-voice-agent.jks"
ALIAS=android-voice-agent

# Llave de firma: es TUYA. Se crea una sola vez en llaves/ (fuera de git). Respáldala: sin ella no podrás ACTUALIZAR la
# app ya instalada (habría que desinstalarla y volver a instalar). La contraseña nunca se imprime:
#  - macOS: Llavero (servicio «android-voice-agent-keystore»).
#  - Linux u otro: la variable KS_PASS, o si no, el archivo llaves/.contrasena_keystore (permiso 600, TEXTO PLANO:
#    protegido solo por los permisos del sistema; en Windows usa compilar.ps1, que usa DPAPI).
contrasena_llave() {
    if command -v security >/dev/null 2>&1; then
        security find-generic-password -a "$USER" -s android-voice-agent-keystore -w 2>/dev/null
    elif [ -n "${KS_PASS:-}" ]; then
        printf '%s' "$KS_PASS"
    else
        cat "$RAIZ/llaves/.contrasena_keystore" 2>/dev/null
    fi
}
guardar_contrasena_nueva() {
    local nueva; nueva="$(openssl rand -base64 24)"
    if command -v security >/dev/null 2>&1; then
        security add-generic-password -a "$USER" -s android-voice-agent-keystore -U -w "$nueva"
    elif [ -z "${KS_PASS:-}" ]; then
        ( umask 077; printf '%s' "$nueva" > "$RAIZ/llaves/.contrasena_keystore" )
    fi
}
if [ ! -f "$LLAVE" ]; then
    mkdir -p "$RAIZ/llaves"; chmod 700 "$RAIZ/llaves"
    if [ -z "$(contrasena_llave)" ]; then guardar_contrasena_nueva; fi
    KS_PASS="$(contrasena_llave)" keytool -genkeypair -keystore "$LLAVE" \
        -alias "$ALIAS" -keyalg RSA -keysize 4096 -validity 36500 \
        -dname "CN=Android Voice Agent, OU=Basado en Android Voice Agent de David Ruiz Duarte - viajatech, C=MX" \
        -storepass:env KS_PASS -keypass:env KS_PASS
    echo "Llave nueva (tuya): $LLAVE  — respáldala junto con su contraseña."
fi

# Todo lo intermedio va a una carpeta temporal nueva; solo el APK final queda en apps/<app>/build/.
T="$(mktemp -d "${TMPDIR:-/tmp}/android-voice-agent-$APP.XXXXXX")"
mkdir -p "$T/gen" "$T/clases" "$T/dex" "$DIR/build"
VERSION_CODIGO=$(( $(date +%s) / 60 ))   # crece solo: cada compilación puede actualizar a la anterior

"$BT/aapt2" compile --dir "$DIR/res" -o "$T/res.zip"
# El ayudante sin root (sondeo.jar) viaja dentro de la app: así la app puede arrancarlo sola (ADB local) sin computadora.
mkdir -p "$T/assets"
JAR_AYUDANTE="$RAIZ/herramientas/sondeo_llamada/sondeo.jar"
if [ "$APP" = "voiceagent" ]; then
    [ -f "$JAR_AYUDANTE" ] || { echo "Falta $JAR_AYUDANTE: corre herramientas/sondeo_llamada/construir.sh" >&2; exit 1; }
    cp "$JAR_AYUDANTE" "$T/assets/sondeo.jar"
fi
"$BT/aapt2" link -o "$T/base.apk" -I "$ANDROID_JAR" -A "$T/assets" --manifest "$DIR/AndroidManifest.xml" -R "$T/res.zip" \
    --java "$T/gen" --auto-add-overlay --min-sdk-version 34 --target-sdk-version 34 \
    --version-code "$VERSION_CODIGO" --version-name "$VERSION_NOMBRE"

find "$DIR/src" "$T/gen" -name '*.java' > "$T/fuentes.txt"
# core-lambda-stubs: sin él javac no puede compilar lambdas contra android.jar (d8 las convierte después).
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -bootclasspath "$ANDROID_JAR:$BT/core-lambda-stubs.jar" \
    -d "$T/clases" @"$T/fuentes.txt"
(cd "$T/clases" && jar cf "$T/clases.jar" .)
"$BT/d8" --release --min-api 34 --lib "$ANDROID_JAR" --output "$T/dex" "$T/clases.jar"
(cd "$T/dex" && zip -q -j "$T/base.apk" classes.dex)

"$BT/zipalign" -f -p 4 "$T/base.apk" "$T/alineado.apk"
KS_PASS="$(contrasena_llave)" "$BT/apksigner" sign --ks "$LLAVE" \
    --ks-key-alias "$ALIAS" --ks-pass env:KS_PASS --out "$DIR/build/$APP.apk" "$T/alineado.apk"

echo "Listo: $DIR/build/$APP.apk ($NOMBRE $VERSION_NOMBRE, código $VERSION_CODIGO)"
