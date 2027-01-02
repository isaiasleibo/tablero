# Anduve

Por dónde anduviste, cada día: graba sola los trayectos en auto, a pie o en bici y los repite sobre el mapa. En el auto muestra además los datos del motor y del GPS, en Android Auto y en el celu. Antes se llamaba Tablero, y por dentro conserva ese nombre (`com.tablero.app`). Uso personal: no es una app terminada ni tiene soporte.

- `android/app/src/main/java/com/tablero/app/`: la app, en Kotlin.
  - `celu/`: el puente con la interfaz del celu. `VentanaCarga.kt` es la misma interfaz, para el widget.
  - `nucleo/`: datos en vivo, consumo, altímetro, viajes y el servicio en segundo plano.
  - `auto/`: Android Auto. `datos/`: SQLite y exportar a GPX y CSV.
- `servidor/`: las cuentas y la sincronización entre celus. Es optativo: sin cuenta, la app anda completa.
- `emuladores/`: los emuladores de Android Auto. `./emuladores/emulador 1..5`
- `src/`: las pantallas del celu, en HTML y CSS (React, Capacitor). `npm run dev` las abre en la compu con datos de muestra.

Compilar: `./build-apk.sh`. Instalar: `adb install -r anduve.apk`; para un auto real, abrir el APK con KingInstaller.

Para compilarla hace falta algo que no está en el repo: `android/app/libs/aauto.aar`, la librería de Google para dibujar en la pantalla del auto. No es pública; [Fermata Auto](https://github.com/AndreyPavlenko/Fermata) usa la misma. Se firma con `~/.android/debug.keystore`, que crea Android Studio.

`cerebro-tablero/` son las notas del proyecto: qué se probó, qué falta y por qué cada cosa es como es. Mapas de [OpenFreeMap](https://openfreemap.org) con datos de OpenStreetMap; clima de [Open-Meteo](https://open-meteo.com).
