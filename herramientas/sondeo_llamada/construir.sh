#!/bin/bash
# Compila la sonda a sondeo.jar (clases en formato dex) para correrla con app_process. Uso: ./construir.sh
set -euo pipefail
AQUI="$(cd "$(dirname "$0")" && pwd)"; RAIZ="$AQUI/../.."
source "$RAIZ/comun.sh"
export JAVA_HOME="$(ruta_java)"; export PATH="$JAVA_HOME/bin:$PATH"
SDK="$(ruta_sdk)"; BT="$SDK/build-tools/35.0.0"; [ -d "$BT" ] || BT="$SDK/build-tools/34.0.0"
AJ="$SDK/platforms/android-34/android.jar"
T="$(mktemp -d)"; mkdir -p "$T/c"
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -bootclasspath "$AJ:$BT/core-lambda-stubs.jar" -d "$T/c" "$AQUI"/src/sondeo/*.java
(cd "$T/c" && jar cf "$T/c.jar" .)
"$BT/d8" --release --min-api 34 --lib "$AJ" --output "$AQUI/sondeo.jar" "$T/c.jar"
echo "Listo: $AQUI/sondeo.jar"
