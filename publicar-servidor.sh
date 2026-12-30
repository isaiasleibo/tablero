#!/bin/bash
# Publica el servidor y el panel en somatrack. Antes hay que tener todo subido a GitHub.
set -e; cd "$(dirname "$0")"
[ -z "$(git status --porcelain)" ] && [ "$(git rev-parse HEAD)" = "$(git rev-parse origin/main)" ] || { echo "Falta subir cambios a GitHub"; exit 1; }
npm run panel --silent > /dev/null
antes=$(git rev-parse HEAD)
tar -C servidor -czf - panel | somatrack "set -e; cd /projects/tablero; git pull -q --ff-only; [ \$(git rev-parse HEAD) = $antes ]; rm -rf servidor/panel.nuevo; mkdir servidor/panel.nuevo; tar -C servidor/panel.nuevo -xzf - --strip-components=1; rm -rf servidor/panel.viejo; [ -d servidor/panel ] && mv servidor/panel servidor/panel.viejo; mv servidor/panel.nuevo servidor/panel; rm -rf servidor/panel.viejo; chmod -R a+rX servidor/panel; pm2 restart tablero-server > /dev/null"
sleep 2; for p in / /privacidad /api/hola /admin; do curl -s -m 8 -o /dev/null -w "$p %{http_code}\n" https://tablero.isaiasleibo.site$p; done
curl -s -m 8 -o /dev/null -w "panel %{http_code}\n" https://admin.tablero.isaiasleibo.site/
