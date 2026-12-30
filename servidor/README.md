# El servidor de Tablero

Guarda los viajes, los autos y las cargas de cada cuenta, y los pasa entre sus celus. Node 24 y SQLite, sin nada más que instalar aparte de la librería de Google.

    npm ci && cp .env.ejemplo .env && npm start      # escucha sólo en 127.0.0.1: adelante va un servidor web con HTTPS
    npm test

- `src/cuentas.js`: entrar con Google, juntar cuentas. `src/sincro.js`: los cambios, los conflictos y quién graba. `src/panel.js`: los datos del panel (`/admin`), que son las pantallas de la app y se arman con `npm run panel` en la raíz.
- Una cuenta puede tener varias de Google. De cada celu se guarda la llave resumida, no la llave.
- Si dos celus cambian lo mismo, gana el cambio más nuevo; lo borrado no vuelve. Dos viajes que se pisan más de un minuto son un conflicto: los dos quedan, sin contar, hasta que la persona elige.
- Los registros completos se reciben y se muestran en el panel sólo de las cuentas que aceptaron compartirlos. Al sacar el permiso, se borran.

## Entrar con Google

En [Google Cloud](https://console.cloud.google.com), un proyecto con dos clientes de OAuth:

1. **Aplicación web**, con el origen `https://<dirección del servidor>`. Su ID va en `GOOGLE_CLIENTE`, en el `.env`; la app se lo pide al servidor.
2. **Android**, con el paquete `com.tablero.app` y la huella SHA-1 de la clave con que se firma la app. Su ID no se escribe en ningún lado, pero sin él Google no deja entrar.
