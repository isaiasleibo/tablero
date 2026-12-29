#!/usr/bin/env bash
# Copia de seguridad del servidor de Tablero: el código, el .env y la base con los viajes. Corre todas las noches y desde
# el panel. La base es un archivo de SQLite en uso: se copia una foto entera, no el archivo suelto.
cd "$(dirname "$(readlink -f "$0")")" || exit 1
BASES=()
SIN=(/android /src /recursos /emuladores)
EXTRA=(/datos/tablero/copia.db)
. /projects/panel-servidor/respaldos/comun.sh || exit 1
rm -f /datos/tablero/copia.db && /opt/node/bin/node -e "new (require('node:sqlite').DatabaseSync)('/datos/tablero/tablero.db').exec(\"VACUUM INTO '/datos/tablero/copia.db'\")" || _fallar "No se pudo copiar la base"
chmod 600 /datos/tablero/copia.db
respaldar
