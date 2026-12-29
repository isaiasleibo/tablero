#!/bin/bash
# Pone una base de datos-de-prueba.py en el celu conectado y saltea la configuración. Va a la copia de prueba (`.prueba`, la versión debug), que no toca la app de verdad.
set -e; A="adb -d"; P=com.tablero.app.prueba; B=${1:?falta la base}; X=$(mktemp)
echo "<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><boolean name=\"asistente\" value=\"true\" /><long name=\"autoActivo\" value=\"1\" /></map>" > "$X"
$A shell am force-stop $P; $A push "$B" /data/local/tmp/t.db; $A push "$X" /data/local/tmp/t.xml; $A shell chmod 644 /data/local/tmp/t.db /data/local/tmp/t.xml
$A shell "run-as $P sh -c 'mkdir -p databases shared_prefs; rm -f databases/tablero.db*; cp /data/local/tmp/t.db databases/tablero.db; cp /data/local/tmp/t.xml shared_prefs/ajustes.xml; ls -la databases shared_prefs'"
$A shell rm -f /data/local/tmp/t.db /data/local/tmp/t.xml; rm -f "$X"
