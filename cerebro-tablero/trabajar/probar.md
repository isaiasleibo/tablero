# Probar

- **Android Auto sin celu**: `emuladores/virtual` («Tablero sin celu» en el menú). Abre el Android virtual `tablero` (Android 16) y le conecta el emulador del auto, andando y con OBD2 simulado. `virtual chica` lo muestra a pantalla completa; `virtual instalar` pone la versión nueva. Usa unos 3 GB de memoria: cerrar el Android virtual al terminar.
- El Android Auto de ahí es el de Google (18.2, bajado de APKPure, con la misma firma que el de fábrica), sin cuenta. Al dar por adb el acceso a notificaciones, el nombre lleva `$`: va entre comillas simples.
- En el emulador del auto, `night` y `day` cambian el modo, y `screenshot archivo.png` saca la foto.
- `./gradlew testDebugUnitTest`: cálculos, y dibujos del auto en `android/app/build/muestras`.
- Emuladores: `emuladores/emulador 1..5`, o por su nombre en el menú de la PC. El OBD2 corre **adentro de la app** (`obd/Simulador.kt`) con la velocidad que manda el emulador; el emulador avisa que lo trae con la tarjeta de peaje (por eso se ve «ETC» en la barra).
- **No usan adb a propósito**: en modo auto este celu pide autorizar la depuración aunque la clave esté guardada, y aceptarlo reinicia el USB y cierra el emulador. Por eso apagan `adb` al abrir, y `destrabar.py` reinicia el USB desde la PC.
- En la ventana del emulador: `obd no` y `obd si` lo desenchufan y enchufan; `pausa`, `seguir`, `vel 60`, `cargar 30` (litros, para probar el aviso). Con `emulador 4 --nivel 100` arranca con el tanque lleno: el aviso llega a los 10 segundos, si antes el nivel era bastante menor. Hay que abrir Tablero en la pantalla del auto: sin eso, Android Auto no pasa el nivel.
- `~/.cache/tablero-emulador.json` tiene los valores verdaderos de cada segundo, para comparar.
- `tap x y` del DHU cuenta desde el borde de la imagen: con `marginheight = 85`, restar 42 a la `y` de la captura.
- Después de instalar una versión con el emulador abierto, reiniciarlo si es la primera vez que se instala.
- OBD2 sin emulador, por ejemplo con el celu bloqueado: `python3 emuladores/simulador.py --obd --marcha --puente -- sh -c 'echo "Verify returned: ok"; exec cat >/dev/null' < /dev/null`
- Capturas del auto sin celu: `./gradlew testDebugUnitTest --tests '*CapturasTest*'` las deja en `android/app/build/capturas`, con datos de ejemplo y los botones de Android Auto imitados.
- Pantallas del celu sin celu: `node pruebas/pantallas.mjs` (usa Brave) las deja en `capturas/`. `npm run dev` las abre para tocarlas.
- `pruebas/emu.sh` y `captura.sh` manejan el emulador del auto sin tocar nada.

## Datos de prueba y rendimiento en el celu

- `pruebas/datos-de-prueba.py salida.db` inventa tres meses de viajes por rutas de verdad, y `pruebas/cargar-datos.sh salida.db` los pone. **Pisa lo que haya** y sólo anda con la versión debug; después se instala la release encima y los datos quedan.
- `pruebas/medir.sh a.apk b.apk` cuenta los cuadros perdidos en cada situación. **Medir siempre la release**: la debug se traba sola (el 28/12, repitiendo: 936 cuadros contra 2.116). Quieta tiene que dar 0.

## Tocar la pantalla del auto en el emulador

- Con la táctil se puede tocar directo desde el celu: `adb -d shell input -d N tap x y` (y `swipe`), con N el `displayId` de `PantallaTactil` en `dumpsys display` (1155 × 650). Para abrir Tablero desde la lista, la pantalla que se llama `…gearhead/…` de 1155 × 650. El `tap` del DHU no abre apps, y no sabe deslizar.
- Con `marginheight = 400`, el `tap` del DHU cuenta 97 menos que la `y` de la captura (de 1920 de ancho).
- Al cerrar el emulador, el celu puede volver a pedir permiso de depuración: lo tiene que aceptar Isaías.
- **La fluidez de la repetición se mide con `pruebas/saltos.sh`**  (para el mapa en vivo de Inicio: grabar la pantalla andando y `node pruebas/saltos.mjs video.mp4 vivo`): graba la pantalla del celu y sigue el círculo cuadro por cuadro. `medir.sh` ahí no sirve: `gfxinfo` cuenta lo que dibuja Android, no los pasos del mapa, y daba 0 tarde con el círculo a los saltos. En la compu tampoco: dibuja sin placa de video.
- **Las pruebas pesadas, con límite**: el 29/12/2026 la compu se colgó mientras corría `pantallas.mjs --mapas` (dibuja los mapas con el procesador). No quedó registro de la causa. Desde entonces: `systemd-run --user --scope -p CPUQuota=500% -p MemoryMax=5G nice -n 19 …`, `A_LA_VEZ=2` para las pantallas y Gradle con `--no-daemon --max-workers=2`.
