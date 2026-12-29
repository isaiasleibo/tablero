#!/bin/bash
# Compila Tablero y deja tablero.apk en la raíz. Requiere Node, JDK 21, el SDK de Android y Brave o Chrome (NAVEGADOR=…).
# Se firma con la clave de depuración de esta PC (~/.android/debug.keystore): con otra, no se actualiza encima.
set -e
cd "$(dirname "$0")"
: "${ANDROID_HOME:=$HOME/Android/Sdk}"; export ANDROID_HOME
printf 'sdk.dir=%s\n' "$ANDROID_HOME" > android/local.properties
[ -d node_modules ] || npm ci
[ -d servidor/node_modules ] || (cd servidor && npm ci)
npm test --silent > /dev/null; (cd servidor && npm test --silent > /dev/null); npm run build --silent > /dev/null; npx cap sync android > /dev/null
# Las pantallas y la app, a la vez.
node pruebas/pantallas.mjs & P=$!
(cd android && ./gradlew --console=plain -q testDebugUnitTest assembleRelease)
wait $P
cp android/app/build/outputs/apk/release/app-release.apk tablero.apk
"$(ls -d "$ANDROID_HOME"/build-tools/*/ | tail -1)apksigner" verify tablero.apk
echo "Listo: $PWD/tablero.apk ($(du -h tablero.apk | cut -f1))"
