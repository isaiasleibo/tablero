# Autos y cuentas

## Qué auto es

- **Huellas** (`Huellas`): el chasis por OBD2, el identificador y el modelo que da Android Auto, y el Bluetooth de la radio del auto. Se guardan resumidas: el chasis no queda escrito en ningún lado.
- **Nunca se pregunta** (pedido de Isaías, 31/12/2026): se graba igual y, si no se sabe qué auto es, queda como **vehículo no identificado** (`viaje.auto` vacío). No suma km ni consumo a ningún auto, no se le estima el gasto y su nivel de nafta va aparte. La app tampoco supone.
- Con un solo auto cargado, es ése si lo dice Android Auto, el OBD2 o la persona al grabar a mano, y nada lo contradice (`Nucleo.esAjeno`: otro chasis, u otro modelo por Android Auto). Por movimiento solo no alcanza: hace falta una huella, como su Bluetooth.
- En el viaje se puede corregir cómo fue (`Nucleo.cambiar`): en qué auto, no identificado, a pie o en bici. Al elegir un auto, aprende sus huellas.
- El chasis manda: si un viaje estaba anotado en otro auto, se corrige. Dos autos del mismo modelo no se distinguen por el modelo.

## Todos los trayectos (4.0.0)

- `viaje.modo`: vacío es en un vehículo; `PIE` y `BICI`. Se prenden y apagan en Ajustes, «Grabar solo» (`iniciarMov` e `iniciarPie`, las dos prendidas de fábrica).
- **A pie**: Android avisa que camina (`Actividad`); al minuto se prende el GPS hasta 3 minutos, y se graba si se alejó 150 m, contando desde donde salió. Si no, se apaga y cada vez descansa más (de 3 a 12 minutos): por la casa no tiene que gastar. Necesita el permiso «Actividad física».
- Termina a los 5 minutos sin moverse de un radio de 50 m. Se guarda desde 300 m (menos, si va pegada a un viaje: abajo). La distancia va de lugar en lugar y no por la velocidad, que tan despacio no sirve.
- Cada parada larga corta el trayecto: en el día se ven uno atrás del otro, con la parada en el medio.
- **De a pie al auto y al revés**: subirse cierra la caminata (Android Auto, motor, aviso de Android o 25 km/h); al cerrarse un viaje, lo que caminó después de bajarse es el comienzo de la caminata.
- **Caminatas pegadas a un viaje** (4.3.0, `Caminata`): del auto a una playa a 80 m y la vuelta. Alcanza con alejarse 60 m a velocidad de caminar, porque ya se sabe que está afuera. No depende de que Android avise: el 31/12 el Redmi tardó 7 minutos en decirlo. Al bajarse, sale de los puntos de después del viaje; al subirse, de `camino` (la última media hora sin trayectos), y el viaje empieza donde estuvo quieto por última vez. Los saltos del wifi no cuentan: no traen velocidad.
- **El final de un viaje sin Android Auto ni OBD2** es cuando frena, y no la última vez que pasó los 12 km/h: se perdían los metros de estacionar.
- A pie no se busca el OBD2 ni se cuentan km del auto.

## La ubicación todo el tiempo (4.1.0)

- Pedido de Isaías (31/12/2026), prendida de fábrica: Ajustes, «Cómo darse cuenta de que salís» (`siempre`). La otra opción es esperar los avisos de `Actividad`.
- **`Rastreo`**: la ubicación de Google (GPS, wifi y antenas) cada 5 segundos al llegar o si algo avisa que se mueve, y cada 2 en un viaje. **Quieto no usa GPS** (4.6.1): wifi y antenas, cada minuto. Lo despiertan el sensor de movimiento (`Meneo`), un aviso de Android o una ubicación a más de 60 m: GPS dos minutos (`Nucleo.atender`), y si no era nada descansa de 1 a 4. Al llegar lo deja 6 minutos, para que el rastro tenga una marca buena. Sin sensor ni avisos, GPS cada 15 segundos. En un viaje va como respaldo si el GPS se calla (`Sensores.respaldo`).
- `Nucleo.rastro` recuerda dónde está parado. Con dos ubicaciones afuera de 60 m (o una con velocidad) prende el GPS y confirma con 150 m. Los últimos 3 minutos quedan guardados: **el trayecto empieza en la hora y el lugar en que salió**.
- Sin aviso de Android, a más de 9 km/h es un vehículo y a menos, a pie. Si Android dice otra cosa después, se corrige el mismo trayecto (`convertir`).
- Android obliga a mostrar la notificación «Esperando que salgas».
- **El punto azul** es de Android 17 y ninguna app lo puede apagar. El Redmi de Isaías no tiene la llave en las Opciones de desarrollador: la pantalla que la explicaba duró una versión (sacada en la 4.2.0, pedido suyo).

## El rastro y los ratos sin datos (4.5.0)

- Pedido de Isaías (31/12/2026): la app es un reemplazo de las rutas de Google Maps y **tiene que estar grabando siempre**. Lo que falta tiene que notarse.
- **`rastro`** (tabla, `Rastro.kt`): cada ubicación de `Rastreo` fuera de un trayecto, si se movió 15 m o pasaron 5 minutos. También van ahí los puntos de un viaje descartado por corto y lo que se recorta del final. No va en el registro; se borra en Ajustes.
- **`Nucleo.repasar`**, con cada alarma y al abrir: busca en el rastro lo que hubo entre una parada y otra (unos 130 m, con velocidad) y arma el trayecto que no se notó. Cada rato se mira una sola vez (`Ajustes.repasado`): si la persona borra uno o lo frena a mano, no vuelve.
- **Tocar una parada del día** muestra si el rastro dice que se movió, y deja armar el trayecto a mano (`Nucleo.armar`). Con un agujero en el medio no se arma solo: no se inventa por dónde fue.
- **`vigilia`**: de qué hora a qué hora la app estuvo despierta y qué había pasado antes (`cerrada`, `dormida`, `celu`, `pausada`, `actualizada`). Con eso, `Rastro.huecos` dice los ratos sin datos: si se movió 150 m, o si fueron más de 20 minutos. Lo que grabó otro celu no falta. En el día se ven grises, y en el mapa, con una línea de puntos. El panel no los tiene.
- **Sincronizar el rastro es una llave aparte** (4.6.0, `cuenta.rastro`), apagada de fábrica y distinta de tener cuenta y de compartir los registros. Isaías la pidió prendida para su cuenta y la de su papá. Va un día por vez y por celu (tabla `rastro` del servidor, `PUT /api/rastro/<día>`), y en los otros queda en `ajeno`. **El panel no lo muestra nunca**, aunque la cuenta comparta.
- Con varios celus, falta un rato sólo si ninguno estaba despierto, y una parada se arma con el que mejor vio el movimiento (`Rastro.mejor`). Borrarlo lo borra del servidor y de todos (`rastroDesde`). Apagarlo lo borra del servidor y queda en cada celu.
- **`pila`**: la batería cada 10 minutos y en qué andaba la app. Va en el registro, `[batería]`, con `[despierta]`: sólo horas, ningún lugar.

## Un OBD2 por auto (4.2.0)

- Tabla `adaptador`: uno por auto, de este celu, sin sincronizar. El que había pasó al auto en uso (`Nucleo.mudarAdaptador`). Se elige en OBD2 o en cada auto.
- **Al notar que va en un vehículo se busca solo** (`hueleObd`). Si se sabe qué auto es, el suyo; si no, todos por turno (`candidatos`), y el que contesta es una huella más (`Huellas.ADAPTADOR`): dice qué auto es. El chasis manda, por si se pasó de un auto a otro. Uno compartido por dos autos, o por Wi-Fi, no decide.
- En un vehículo no identificado se busca seguido 5 minutos, y después cada 3: en un colectivo sería gastar batería.
- **Android Auto no se puede conectar desde la app**: no hay forma pública. Lo inicia el auto con el celu, por cable o Bluetooth.

## Varios autos en la pantalla

- Pedido de Isaías (30/12/2026): los viajes, separados por auto, y que cada uno diga con cuál se hizo. **Con un solo auto no se ve ningún selector** (`CualAuto`, `src/autos.jsx`); en el viaje el nombre va siempre.
- **Mirar un auto no es usarlo**: elegir uno en Viajes o Consumo no cambia el «en uso», que es donde se graba. En Consumo, lo que llega en vivo es sólo del que está en uso; de otro se muestran guiones y, en una frase con su hora, lo último que marcó.
- **Pasar un viaje a otro auto** (`Nucleo.cambiarAuto`): sus km y litros cambian de auto con `Base.pasarAndado`. En los otros celus de la cuenta pasa lo mismo al sincronizar.
- Una carga detectada recuerda de qué auto era (`recargaAuto`).

## La cuenta

- **Es optativa y viene apagada.** La llave está en las preferencias `cuenta`, aparte de los ajustes, porque esos van enteros en el registro que se comparte.
- **Qué cambió lo anota la base sola**, con disparadores (`Base.cuatro`): `uid`, `cambiado` y `sucio` en autos, viajes y cargas, y lo borrado en `tacho`. Lo que llega se escribe con `sinc.aplica = 1`, que los calla.
- No salen los viajes en marcha ni los de los emuladores. El recorrido va aparte, comprimido.
- El mismo auto cargado en dos celus se junta si comparte una huella, o si tiene el mismo nombre, combustible y tanque. Queda el de menor `uid`, para que los dos celus elijan el mismo.
- **Graba uno solo** (`Nube.vivo`, `Nucleo.ceder`): con más de un celu, cada uno avisa cada 25 segundos. Si dos avisos seguidos están a menos de 400 metros, es el mismo viaje y se queda el que tiene Android Auto; si no, el del OBD2; si empatan, el primero. El otro guarda lo que grabó antes, suelta el adaptador y pregunta cada minuto si el que grababa sigue. En dos autos distintos siguen los dos.
- **Si en el viaje no se pudieron avisar** (sin señal, o el segundo celu sin ubicación), los dos suben el viaje. Al sincronizar se comparan (`Nube.repetidos`): si a la misma hora estaban en el mismo lugar y uno no sabe qué auto era, ése se descarta solo.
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
