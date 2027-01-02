# Anduve

App Android de uso propio: por dónde se anduvo cada día (como la cronología de Google Maps), y los datos del auto en Android Auto y en el celu. Hasta la 4.6.1 se llamó Tablero: por dentro sigue (paquete, carpetas, servidor y dominio). Todo en español rioplatense: código, comentarios, commits y respuestas.

La memoria del proyecto es la carpeta `cerebro-tablero/`. Esto se carga siempre:

@cerebro-tablero/Inicio.md
@cerebro-tablero/Estado.md

## Usar y guardar en el cerebro

- Antes de explorar el código, leé la nota que corresponda. Si contradice al código, vale el código: corregí la nota.
- Al terminar cada tarea: la nota del tema, `Estado.md` y una entrada en `bitacora/AAAA-MM.md`. Nunca en `~/.claude`.

## Reglas que no se rompen

- **Sin dato, `--`.** Nunca un valor viejo ni inventado: todo pasa por `Datos`, que vence solo.
- **El OBD2 es de sólo lectura**: el candado está en `Obd.pedir`. Nada de modos 04, 08 ni 2E. En diésel, el consumo nunca sale del MAF.
- Sin cuenta, todo queda en el celu. Sólo salen la zona para el clima y los pedidos de mapas. La sincronización que pidió Isaías el 29/12/2026 tiene que ser optativa y venir apagada.
- Mismo paquete (`com.tablero.app`) y misma firma siempre. No desinstalar sin preguntar: borra los viajes.
- Los emuladores viejos (`~/.local/bin/android-auto`, los dos DHU) no se modifican.
- El repo es público. Cada versión nueva se sube a GitHub (lo pidió Isaías el 29/12/2026), revisando antes que no vaya nada personal: mail, ubicaciones, fotos ni claves. Las ramas `historia-privada*` no se suben nunca.
