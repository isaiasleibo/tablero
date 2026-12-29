# Datos de Tablero en Android Auto

Versión 2.4.0. Todo lo que se ve en la pantalla del auto, sección por sección.

En la pantalla baja de la Rampage se muestra menos y más grande: los datos con ícono no llevan nombre, y el detalle se ve tocando la tarjeta.

**Regla general:** si un dato falta, se muestra `--`. Nunca un valor viejo ni inventado.

**De dónde sale cada uno, en orden:** el auto (Android Auto), el OBD2, el GPS del celu, los sensores del celu y, por último, lo que calcula la app.

## En todas las secciones

| Dato | Detalle |
|---|---|
| Nombre de la sección | Arriba a la izquierda |
| Tiempo y km del viaje | Al lado del título, sólo mientras graba |
| Botones | Arriba: grabar o detener, y Más (Gráficos, Consumo, Motor y Estado). Al costado: Inicio, Altura, Brújula y Viaje |

## 1. Inicio

| Dato | Unidad | De dónde sale |
|---|---|---|
| Velocidad | km/h | Auto; si no, OBD2 o GPS |
| Altura y pendiente | m y % | «Sube», «Baja» o «Llano» |
| Rumbo | punto cardinal y grados | Auto; si no, GPS |
| Autonomía | km | Auto; si no, nivel × tanque ÷ promedio |
| Combustible | % | Auto u OBD2. En naranja si queda menos del 12 % |
| Aviso del OBD2 | – | Sólo si no está conectado: «Sin OBD2» o «Buscando OBD2» |

## 2. Gráficos

Son dos partes: velocidad y altura, y pendiente y combustible. Los cuatro muestran el mismo tiempo: 1, 5, 10 o 30 minutos, o 1 hora. Cada uno trae el valor actual y la escala.

| Gráfico | Unidad |
|---|---|
| Velocidad | km/h |
| Altura | m |
| Pendiente | % |
| Combustible | % |

## 3. Brújula

| Dato | Unidad | De dónde sale |
|---|---|---|
| Rosa de los vientos | – | Gira con el rumbo |
| Rumbo | grados | Auto; si no, GPS al andar. Parado, el último del GPS |
| Punto cardinal | Norte, Noreste… | Del rumbo |
| Velocidad, máxima, altura y pendiente | – | Sólo en pantalla completa |

## 4. Altura

| Dato | Unidad | De dónde sale |
|---|---|---|
| Altura sobre el nivel del mar | m | GPS, más el barómetro si el celu tiene |
| Pendiente | % | Calculada. Naranja subiendo, azul bajando |
| Mínima y máxima | m | Del viaje, o desde que se abrió la app |
| Subida y bajada acumuladas | m | Igual |
| Gráfico de altura | m | El mismo tiempo que en Gráficos |

## 5. Viaje

| Dato | Unidad | De dónde sale |
|---|---|---|
| Distancia | km | Calculada con la velocidad |
| Tiempo | h:min:s | Desde que empezó a grabar |
| Velocidad promedio | km/h | Sólo cuenta el tiempo en movimiento |
| Velocidad máxima | km/h | La mayor del viaje |
| Mapa | – | OpenStreetMap, con el recorrido, el inicio (verde) y dónde estás |

## 6. Consumo

| Dato | Unidad | De dónde sale |
|---|---|---|
| Promedio | L/100 km | Este viaje con el OBD2, desde 1 km. Si no: lo medido antes, el nivel del tanque o las cargas a tanque lleno |
| Medido o Estimado | – | Medido sólo si el auto informa la nafta que inyecta |
| Fuente del promedio | – | Dice con qué se calculó |
| Ahora | L/100 km, o L/h parado | OBD2 |
| Combustible | % | Auto u OBD2 |
| Autonomía | km | Igual que en Inicio |
| Gasto del viaje | $ | Litros por el precio de la última carga anotada |
| Litros del viaje | L | Suma del consumo; sin OBD2, km por promedio |

## 7. Motor (con OBD2)

Son varias pestañas. La primera trae refrigerante, RPM, voltaje y carga del motor, con una barra y la zona roja. Las otras, una lista de a doce, con tantas pestañas como hagan falta; se pasan a mano. **En la lista sólo aparecen los que el auto contesta.**

Si no conecta, muestra el estado del OBD2 y el motivo.

| Dato | Unidad | ¿Lo da la Rampage? |
|---|---|---|
| RPM | rpm | Sí |
| Refrigerante | °C | Sí |
| Carga del motor | % | Sí |
| Mariposa | % | Sí |
| Presión de admisión | kPa | Sí |
| Aire de admisión | °C | Sí |
| Avance de encendido | ° | Sí |
| Ajuste corto y largo de mezcla | % | Sí |
| Tiempo con el motor en marcha | s | Sí |
| Voltaje | V | Sí, lo mide el adaptador |
| Caudal de aire (MAF) | g/s | No |
| Consumo por hora | L/h | Calculado. Puede necesitar el tamaño del motor (2,0) en Ajustes |
| Presión de turbo | bar | Por ver: hace falta la presión atmosférica, del auto o del celu |
| Combustible | % | Por ver |
| Odómetro | km | Por ver |
| Aceite, catalizador y temperatura exterior | °C | Por ver |
| Presión atmosférica | kPa | Por ver |
| Caudal de combustible | L/h | Por ver |
| Combustible inyectado | g/s | Por ver |
| Mezcla (lambda) | – | Por ver |
| Carga absoluta y pedal del acelerador | % | Por ver |
| Presión de inyección | bar | Por ver |
| Par del motor y par de referencia | % y Nm | Por ver |
| Etanol en la nafta | % | Por ver |
| Km desde que se borraron fallas y km con luz de falla | km | Por ver |

«Sí» y «No» salen de la primera respuesta de la camioneta, el 27/12/2026. «Por ver» está en los grupos de datos que todavía no tenemos registrados.

Refrigerante en rojo desde 110 °C y RPM desde 5.800. Son límites generales, no los del manual de la Rampage.

## 8. Estado

Arriba dice «Todo en orden» o lo primero que falla. Abajo:

- **Conexiones:** OBD2 (o «Sin elegir»), GPS, permisos y barómetro.
- **De dónde sale cada dato:** velocidad, ubicación, combustible, autonomía, rumbo y odómetro. Cada uno dice Auto, OBD2, GPS, Celu, Calculada o «No hay».

La Rampage comparte por Android Auto sólo velocidad y ubicación.

## Avisos en la pantalla del auto

- Confirmación al detener el viaje, con los km y los minutos. Avisa si es muy corto para guardarse.
- Se cortó el OBD2.
- El viaje no se guardó por durar menos de 5 minutos o recorrer menos de 500 m.
