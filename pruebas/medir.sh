#!/bin/bash
# Mide cuadros perdidos en el celu, por situación. Uso: medir.sh [apk…]  (alterna los APK, para que el calor no engañe). Necesita los datos de prueba.
P=com.tablero.app; A="adb -d"
uno(){ # nombre, segundos de cola, órdenes
  $A shell "dumpsys gfxinfo $P reset >/dev/null; $3; sleep $2; dumpsys gfxinfo $P" | awk -v n="$1" '/Total frames rendered/{t=$4} /^Janky frames:/{j=$3; p=$4} /^50th/{a=$NF} /^90th/{b=$NF} /^95th/{c=$NF} /^99th/{d=$NF} /Number Frame deadline missed:/{m=$5} END{printf "  %-10s cuadros %4d  tarde %4d %-9s  50/90/95/99: %s %s %s %s\n",n,t,j,p,a,b,c,d}'; }
for apk in "${@:-actual}"; do
  [ "$apk" != actual ] && $A install -r --user 0 "$apk" >/dev/null
  $A shell am force-stop $P; echo "== $(basename $apk)  arranque: $($A shell am start -W -S -n $P/.MainActivity | grep TotalTime)"; sleep 5
  uno quieta 3 "true"
  $A shell "input tap 540 2265; sleep 2.5"; uno "quieta-con" 3 "true"; $A shell "input tap 158 2265; sleep 2"
  uno secciones 1 "for i in 1 2; do input tap 349 2265; sleep 1; input tap 540 2265; sleep 1; input tap 732 2265; sleep 1; input tap 922 2265; sleep 1; input tap 158 2265; sleep 1; done"
  $A shell "input tap 349 2265; sleep 2"
  uno lista 1 "for i in 1 2 3; do input swipe 540 1700 540 700 180; sleep 0.5; done; for i in 1 2 3; do input swipe 540 700 540 1700 180; sleep 0.5; done"
  $A shell "input swipe 540 700 540 2000 100; sleep 1.5"
  uno abrir 1 "for i in 1 2; do input tap 540 1316; sleep 2.6; input keyevent 4; sleep 1; done"
  $A shell "input tap 540 1316; sleep 3"
  uno repetir 0 "input tap 540 1410; sleep 9"
  $A shell "input keyevent 4; sleep 0.6; input keyevent 4"
done
