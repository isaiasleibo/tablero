#!/bin/bash
# Graba la repetición del último día en el celu (1x y después 4x) y mide cuánto tiembla el círculo, que tendría que estar casi quieto.
# Uso: saltos.sh. Las coordenadas son las del Redmi (1080 × 2400). El video se borra al terminar.
set -e; P=com.tablero.app; F=/sdcard/tablero-medir.mp4; V=$(mktemp --suffix=.mp4); trap 'rm -f "$V"' EXIT; cd "$(dirname "$0")"
adelante(){ adb -d shell dumpsys window | grep -m1 mCurrentFocus | grep -q "$P/" || { echo "Tablero no está adelante"; exit 1; }; }
adb -d shell am force-stop $P; adb -d shell am start -n $P/.MainActivity > /dev/null; sleep 4; adelante; adb -d shell "input tap 349 2232; sleep 2; input tap 540 1000; sleep 3"; adelante
adb -d shell "screenrecord --time-limit 11 --bit-rate 16M $F & sleep 0.7; input tap 540 1449; sleep 6.5; input tap 171 2228; sleep 0.2; input tap 171 2228; wait"
adb -d pull $F "$V" > /dev/null 2>&1; adb -d shell "rm $F; input keyevent 4; sleep 0.6; input keyevent 4"; node saltos.mjs "$V"
