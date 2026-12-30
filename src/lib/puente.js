import { Capacitor, registerPlugin } from '@capacitor/core';

/** Lo que se le pide a la parte Android (TableroPlugin.kt). En el navegador, con `npm run dev`, contesta la muestra. */
export const esNativo = Capacitor.isNativePlatform();
export let tablero = registerPlugin('Tablero');
if (import.meta.env.MODE === 'panel') tablero = (await import('../panel/puente.js')).puente;
else if (import.meta.env.DEV && !esNativo) tablero = (await import('../muestra.js')).muestra;

/** Lo que no cambia mientras la app está abierta: los datos que existen, el celu, y cómo se abrió. */
export const inicial = await tablero.arranque();
export const CLAVES = Object.fromEntries(inicial.claves.map((c) => [c.id, c]));
