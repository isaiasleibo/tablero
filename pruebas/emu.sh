#!/bin/bash
# emu.sh 1..5 [opciones] | emu.sh viejo | emu.sh cerrar: maneja el emulador sin ventana de terminal. Comandos: echo "obd no" > ~/.cache/tablero-pruebas/in
C=~/.cache/tablero-pruebas; mkdir -p $C; cd $C; [ -p in ] || mkfifo in
if [ -f pid ] && kill -0 "$(cat pid)" 2>/dev/null; then timeout 2 bash -c "echo quit > in"; for i in $(seq 30); do kill -0 "$(cat pid)" 2>/dev/null || break; sleep 0.5; done; sleep 2; fi
[ "$1" = cerrar ] && { rm -f pid; exit; }
rm -f ~/.cache/tablero-emulador.json
if [ "$1" = viejo ]; then P=("$HOME/.local/bin/android-auto"); else P=("$(dirname "$(readlink -f "$OLDPWD/$0" 2>/dev/null || readlink -f "$0")")/../emuladores/emulador" "$@"); fi
nohup "${P[@]}" 0<> in > emu.log 2>&1 & echo $! > pid
for i in $(seq 40); do sleep 0.7; if [ "$1" = viejo ]; then grep -q "Verify returned: ok" emu.log && break; else [ -s ~/.cache/tablero-emulador.json ] && break; fi; done; echo "emulador $1, intento $i"
