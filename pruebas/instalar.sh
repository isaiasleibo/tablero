#!/bin/bash
# Compila la versión de depuración con sus tests y la instala encima. Los errores se ven; lo demás no.
cd "$(dirname "$0")/.."
cd android && ./gradlew --console=plain -q --parallel testDebugUnitTest assembleDebug 2>&1 | grep -v "^Note" | head -40; [ "${PIPESTATUS[0]}" = 0 ] || exit 1
adb start-server 2>/dev/null; timeout 20 adb -d wait-for-device
timeout 80 adb -d install --user 0 -r app/build/outputs/apk/debug/app-debug.apk 2>&1 | tail -2
