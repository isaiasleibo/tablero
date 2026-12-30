# Autos y cuentas

## Qué auto es

- **Huellas** (`Huellas`): el chasis por OBD2, el identificador y el modelo que da Android Auto, y el Bluetooth de la radio del auto. Se guardan resumidas: el chasis no queda escrito en ningún lado.
- **Con un solo auto nunca se pregunta.** Con varios, si las huellas no alcanzan, el viaje queda con `duda = 2` y a los 45 segundos se pregunta en el auto, en el celu y con un aviso. La respuesta enseña: la próxima vez se reconoce solo.
- Sin respuesta queda pendiente: no figura en Viajes, no suma km y su nivel de nafta va aparte. **La app nunca supone** (así lo pidió Isaías). El preferido sólo va primero en la lista.
- El chasis manda: si un viaje estaba anotado en otro auto, se corrige. Dos autos del mismo modelo no se distinguen por el modelo.

## Varios autos en la pantalla

- Pedido de Isaías (30/12/2026): los viajes, separados por auto, y que cada uno diga con cuál se hizo. **Con un solo auto no se ve ningún selector** (`CualAuto`, `src/autos.jsx`); en el viaje el nombre va siempre.
- **Mirar un auto no es usarlo**: elegir uno en Viajes o Consumo no cambia el «en uso», que es donde se graba. En Consumo, lo que llega en vivo es sólo del que está en uso; de otro se muestran guiones y, en una frase con su hora, lo último que marcó.
- **Pasar un viaje a otro auto** (`Nucleo.cambiarAuto`): sus km y litros cambian de auto con `Base.pasarAndado`. En los otros celus de la cuenta pasa lo mismo al sincronizar.
- Una carga detectada recuerda de qué auto era (`recargaAuto`).

## La cuenta

- **Es optativa y viene apagada.** La llave está en las preferencias `cuenta`, aparte de los ajustes, porque esos van enteros en el registro que se comparte.
- **Qué cambió lo anota la base sola**, con disparadores (`Base.cuatro`): `uid`, `cambiado` y `sucio` en autos, viajes y cargas, y lo borrado en `tacho`. Lo que llega se escribe con `sinc.aplica = 1`, que los calla.
- No salen los viajes en marcha, los que tienen una pregunta pendiente ni los de los emuladores. El recorrido va aparte, comprimido.
- El mismo auto cargado en dos celus se junta si comparte una huella, o si tiene el mismo nombre, combustible y tanque. Queda el de menor `uid`, para que los dos celus elijan el mismo.
- **Graba uno solo** (`Nube.vivo`, `Nucleo.ceder`): con más de un celu, cada uno avisa cada 25 segundos. Si dos avisos seguidos están a menos de 400 metros, es el mismo viaje y se queda el que tiene Android Auto; si no, el del OBD2; si empatan, el primero. El otro guarda lo que grabó antes, suelta el adaptador y pregunta cada minuto si el que grababa sigue. En dos autos distintos siguen los dos.
- **Si en el viaje no se pudieron avisar** (sin señal, o el segundo celu sin ubicación), el segundo queda con la pregunta «¿era tu auto?». Al sincronizar se compara con los de los otros celus (`Repetidos`): si a la misma hora estaban en el mismo lugar, se descarta solo (3.8.2; el 30/12 le quedaron dos así al S24).
- **Conflictos**: dos viajes que se pisan más de un minuto (sin internet, por ejemplo). No cuentan hasta que la persona elige.
- **Los registros completos** suben sólo con «Compartir mis registros», solos al terminar cada viaje. Es una llave de la cuenta, no del celu. Se ven en el panel.
- **También los de viajes que no quedan** (pedido de Isaías, 29/12/2026): `Registro.descartar` los aparta en `sueltos/` con el motivo (corto, no era mío, otro celu, repetido) y suben a la tabla `suelto`, que dura seis meses. Lo que se borra a propósito desde la lista de viajes se borra de todos lados, con su registro.
- **Sin internet**, `NubeTrabajo` lo reintenta apenas vuelve, aunque la app esté cerrada.

## El servidor

- **Está abierto a cualquiera** con cuenta de Google (pedido de Isaías, 29/12/2026), hasta 1.000 cuentas de 500 MB. Las páginas públicas están en `servidor/src/paginas.js`: **si cambia qué se guarda, a quién se le pide algo o cuánto duran las copias, hay que cambiar la política de privacidad**.
- `servidor/`, en Node y SQLite. En `tablero.isaiasleibo.site`, puerto 4300, proceso `tablero-server`, datos en `/datos/tablero`.
- Publicar: `git pull --ff-only` en `/projects/tablero` y `pm2 restart tablero-server`. Si cambió `servidor/package-lock.json`, antes `npm ci` en `servidor/`.

## El panel (admin.tablero.isaiasleibo.site)

- **Se entra con usuario y contraseña, o con Google** (pedido de Isaías, 30/12/2026). En el `.env` del servidor están `PANEL_USUARIO` y `PANEL_CLAVE`, que es una huella y no la contraseña. Para cambiarla: `node clave.mjs usuario` en `servidor/`, y reiniciar; las sesiones de antes dejan de valer. Seis intentos por minuto.
- Su dirección va en `PANEL`, en el `.env` del servidor; sin ella queda en `/admin/`. Para entrar con Google, la dirección tiene que estar en los orígenes del cliente web «Tablero servidor».
- **Son las mismas pantallas de la app** (3.6.0): `src/panel/` arma tres columnas (cuentas, la persona, el día) con `Viajes`, `ElDia`, `UnViaje`, `Repetir`, `MasDatos` y `Consumos`. Lo que en la app contesta Android, acá lo contesta `src/panel/puente.js` con el servidor. Isaías lo pidió así: ver todo como lo ve el usuario. Un cambio en la app cambia el panel.
- Lo que en el panel no va (borrar, compartir, anotar la aguja) se saca con `a.panel`.
- Los datos, en `servidor/src/panel.js`: todo de lectura. De quien no comparte sus registros se ven el nombre, el mail y los celus, y nada de sus viajes: lo dice la política de privacidad.
- `npm run panel` lo arma en `servidor/panel` (no va a git). **Publicar: `./publicar-servidor.sh`**. Probar: `node pruebas/panel.mjs`, con el servidor de verdad y cuentas inventadas.
