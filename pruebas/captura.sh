#!/bin/bash
# captura.sh nombre ["tap x y" | w2 ...]: manda comandos al emulador y guarda la imagen en ~/.cache/tablero-pruebas
C=~/.cache/tablero-pruebas; n=$1; shift
mandar() { timeout 2 bash -c "echo \"$1\" > $C/in" || { echo "el emulador no escucha"; exit 1; }; }
for c in "$@"; do if [[ $c == w* ]]; then sleep "${c#w}"; else mandar "$c"; sleep 1.2; fi; done
rm -f $C/$n.png; mandar "screenshot $C/$n.png"; for i in $(seq 10); do sleep 0.4; [ -s $C/$n.png ] && break; done; sleep 0.4
ffmpeg -v error -y -i $C/$n.png -vf scale=1200:-1 $C/$n.jpg
