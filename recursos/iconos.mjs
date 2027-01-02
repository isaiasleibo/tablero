// Los íconos de las secciones, una sola vez: de acá salen los de Android Auto y los del celu (res/drawable).
// Correr: node recursos/iconos.mjs
import { writeFileSync } from 'node:fs';
const L = {
  casa: 'M3.5 11.5L12 4l8.5 7.5M5.5 9.8V20h13V9.8M10 20v-5.5h4V20',
  tablero: 'M5.6 18.4a9 9 0 1 1 12.8 0M12 13l3.5-4',
  anduve: 'M16.7 5v10q0 3.5 3.6 3.5M16.7 12a6.1 6.1 0 1 0-12.2 0a6.1 6.1 0 0 0 12.2 0',
  graficos: 'M4 20h16M4 15l5-5 4 3 6-8',
  brujula: 'M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM15.5 8.5l-2 5-5 2 2-5z',
  altimetro: 'M2.5 19h19L15 8l-3.5 5L9 10z',
  viaje: 'M6 17a2 2 0 1 0 0 4 2 2 0 0 0 0-4zM18 3a2 2 0 1 0 0 4 2 2 0 0 0 0-4zM16 5H9a3.5 3.5 0 0 0 0 7h6a3.5 3.5 0 0 1 0 7H8',
  pie: 'M13 2.8a1.7 1.7 0 1 0 0 3.4 1.7 1.7 0 0 0 0-3.4zM12.5 9L11 14.5l3.5 3L15.5 21.2M11 14.5L9.8 18 7 21.2M12.5 9L9 10.5 8 14M12.5 9l2 3 3 1',
  bici: 'M5.8 13a4 4 0 1 0 0 8 4 4 0 0 0 0-8zM18.2 13a4 4 0 1 0 0 8 4 4 0 0 0 0-8zM5.8 17l3.4-7h6.4M12 17l-2.8-7M12 17H5.8M12 17l3.6-7 2.6 7M7.6 7.5h3M13.6 6.5h1.2l.8 3.5',
  consumo: 'M5 20V6a2 2 0 0 1 2-2h5a2 2 0 0 1 2 2v14M3.5 20h12M8 8h3M14 12h1.5a2 2 0 0 1 2 2v2a1.5 1.5 0 0 0 3 0V9l-3-3',
  motor: 'M7 9h3l1.5-2H15l1.5 2H18v3h3v5h-3v2h-7l-3-3H7zM4 10v5M4 12.5h3M10 4h5M12.5 4v3',
  estado: 'M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM8 12.4l2.8 2.8 5.4-5.8',
  celu: 'M8.5 2.5h7a2 2 0 0 1 2 2v15a2 2 0 0 1-2 2h-7a2 2 0 0 1-2-2v-15a2 2 0 0 1 2-2zM11 18.2h2',
  atras: 'M20 12H4.5M11 5.5L4.5 12l6.5 6.5',
  cerrar: 'M6.5 6.5l11 11M17.5 6.5l-11 11',
  tilde: 'M5 12.5l4.6 4.6L19 7.4',
  mas: 'M12 5v14M5 12h14',
  acercar: 'M10.5 4a6.5 6.5 0 1 0 0 13 6.5 6.5 0 0 0 0-13zM15.3 15.3L20.5 20.5M10.5 7.7v5.6M7.7 10.5h5.6',
  alejar: 'M10.5 4a6.5 6.5 0 1 0 0 13 6.5 6.5 0 0 0 0-13zM15.3 15.3L20.5 20.5M7.7 10.5h5.6',
  mira: 'M12 6a6 6 0 1 0 0 12 6 6 0 0 0 0-12zM12 2.5V6M12 18v3.5M2.5 12H6M18 12h3.5M12 11.2a.8.8 0 1 0 0 1.6.8.8 0 0 0 0-1.6z',
  compartir: 'M12 15V3M7.5 7L12 2.6 16.5 7M8 10.5H6.5a2 2 0 0 0-2 2V19a2 2 0 0 0 2 2h11a2 2 0 0 0 2-2v-6.5a2 2 0 0 0-2-2H16',
  borrar: 'M4 6.5h16M9 6.2V4.6a1.6 1.6 0 0 1 1.6-1.6h2.8A1.6 1.6 0 0 1 15 4.6v1.6M6 6.5l.9 12.7A2 2 0 0 0 8.9 21h6.2a2 2 0 0 0 2-1.8L18 6.5M10 10.5v6M14 10.5v6',
  bluetooth: 'M6.5 7.5l11 9L12 21.5v-19l5.5 5-11 9',
  pila: 'M4.5 7.5h13a2 2 0 0 1 2 2v5a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2v-5a2 2 0 0 1 2-2zM22 10.8v2.4M6 11v2M9.5 11v2M13 11v2',
  auto: 'M3.5 16.5v-4l2-5.2A2 2 0 0 1 7.4 6h9.2a2 2 0 0 1 1.9 1.3l2 5.2v4zM3.5 12.5h17M5 16.5v2M19 16.5v2M7 14.5h.01M17 14.5h.01',
  ajustes: 'M4 7h9M17 7h3M15 5a2 2 0 1 0 0 4 2 2 0 0 0 0-4zM4 17h3M11 17h9M9 15a2 2 0 1 0 0 4 2 2 0 0 0 0-4z',
  campana: 'M12 3a6 6 0 0 0-6 6v4l-1.8 3.2a.6.6 0 0 0 .5.9h14.6a.6.6 0 0 0 .5-.9L18 13V9a6 6 0 0 0-6-6zM10 20.5h4',
  lugar: 'M12 2.8a7 7 0 0 0-7 7c0 5 7 11.4 7 11.4s7-6.4 7-11.4a7 7 0 0 0-7-7zM12 7.3a2.5 2.5 0 1 0 0 5 2.5 2.5 0 0 0 0-5z',
  escudo: 'M12 2.8l7.5 2.9v5.5c0 4.5-3.1 8.3-7.5 10-4.4-1.7-7.5-5.5-7.5-10V5.7zM8.8 12l2.3 2.3 4.3-4.5',
  info: 'M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM12 11v5.5M12 7.5h.01',
  aviso: 'M10.3 4.2a2 2 0 0 1 3.4 0l7.6 13.3a2 2 0 0 1-1.7 3H4.4a2 2 0 0 1-1.7-3zM12 9.5v4M12 17h.01',
  tema: 'M12 3a9 9 0 1 0 9 9 7 7 0 0 1-9-9z',
  gota: 'M12 3.5c3.5 4 6 6.8 6 10a6 6 0 0 1-12 0c0-3.2 2.5-6 6-10z',
  widget: 'M4 4h7v7H4zM13.5 4H20v7h-6.5zM4 13.5h7V20H4zM16.8 13.5V20M13.5 16.8H20',
  pendiente: 'M3 19.5h18V6zM3 19.5L21 6',
  antes: 'M15 5.5L8.5 12l6.5 6.5', despues: 'M9 5.5l6.5 6.5L9 18.5',
  secciones: 'M5.5 4h3a1.5 1.5 0 0 1 1.5 1.5v3a1.5 1.5 0 0 1-1.5 1.5h-3a1.5 1.5 0 0 1-1.5-1.5v-3a1.5 1.5 0 0 1 1.5-1.5zM15.5 4h3a1.5 1.5 0 0 1 1.5 1.5v3a1.5 1.5 0 0 1-1.5 1.5h-3a1.5 1.5 0 0 1-1.5-1.5v-3a1.5 1.5 0 0 1 1.5-1.5zM5.5 14h3a1.5 1.5 0 0 1 1.5 1.5v3a1.5 1.5 0 0 1-1.5 1.5h-3a1.5 1.5 0 0 1-1.5-1.5v-3a1.5 1.5 0 0 1 1.5-1.5zM15.5 14h3a1.5 1.5 0 0 1 1.5 1.5v3a1.5 1.5 0 0 1-1.5 1.5h-3a1.5 1.5 0 0 1-1.5-1.5v-3a1.5 1.5 0 0 1 1.5-1.5z',
  persona: 'M12 3.5a4.2 4.2 0 1 0 0 8.4 4.2 4.2 0 0 0 0-8.4zM4 20.5c.6-3.8 3.9-5.8 8-5.8s7.4 2 8 5.8',
  actualizar: 'M20 5v5h-5M4 19v-5h5M19.4 10A8 8 0 0 0 5.6 7.4L4.6 8.6M4.6 14A8 8 0 0 0 18.4 16.6L19.4 15.4',
  // El clima.
  sol: 'M12 7.6a4.4 4.4 0 1 0 0 8.8 4.4 4.4 0 0 0 0-8.8zM12 2.4v1.8M12 19.8v1.8M2.4 12h1.8M19.8 12h1.8M5.2 5.2l1.3 1.3M17.5 17.5l1.3 1.3M5.2 18.8l1.3-1.3M17.5 6.5l1.3-1.3',
  luna: 'M12 3a9 9 0 1 0 9 9 7 7 0 0 1-9-9z',
  nube: 'M7 19h10a4.2 4.2 0 0 0 .6-8.35A6 6 0 0 0 6.1 11.1 4 4 0 0 0 7 19z',
  solnube: 'M8.7 20.5h8.4a3.6 3.6 0 0 0 .5-7.15 5.2 5.2 0 0 0-9.9.45 3.4 3.4 0 0 0 1 6.7zM5.2 11.2a4.3 4.3 0 0 1 7.6-3.4M8.7 2.4v1.4M2.4 8.7h1.4M4.2 4.2l1 1M13.2 4.2l-1 1',
  lunanube: 'M8.7 20.5h8.4a3.6 3.6 0 0 0 .5-7.15 5.2 5.2 0 0 0-9.9.45 3.4 3.4 0 0 0 1 6.7zM4.4 11.6A5.4 5.4 0 0 1 8.8 2.9a4.4 4.4 0 0 0 4.9 4.6',
  lluvia: 'M7 15h10a4 4 0 0 0 .6-7.95A5.8 5.8 0 0 0 6.4 7.4 3.8 3.8 0 0 0 7 15zM8.4 18.2l-1 2.8M12.5 18.2l-1 2.8M16.6 18.2l-1 2.8',
  tormenta: 'M7 14.5a3.8 3.8 0 0 1-.6-7.4 5.8 5.8 0 0 1 11.2-.35 4 4 0 0 1-.1 7.75M12.8 10.5L9.6 15.6h4.6l-3 5.4',
  nieve: 'M7 15h10a4 4 0 0 0 .6-7.95A5.8 5.8 0 0 0 6.4 7.4 3.8 3.8 0 0 0 7 15zM8 18.6h.01M12 18.6h.01M16 18.6h.01M10 21.4h.01M14 21.4h.01',
  niebla: 'M7 14h10a4 4 0 0 0 .6-7.95A5.8 5.8 0 0 0 6.4 6.4 3.8 3.8 0 0 0 7 14zM5 17.8h14M7.5 21.2h9',
};
const F = { play: 'M8 5.2a1.2 1.2 0 0 1 1.8-1l10 6.8a1.2 1.2 0 0 1 0 2l-10 6.8a1.2 1.2 0 0 1-1.8-1z', pausa: 'M7.5 5h2.5a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1H7.5a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1zM14 5h2.5a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1H14a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1z', flecha: 'M12 2L19 21L12 17L5 21Z', grabar: 'M12 4.5a7.5 7.5 0 1 0 0 15 7.5 7.5 0 0 0 0-15z', detener: 'M8 6h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2z' };
const v = (cuerpo) => `<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">\n${cuerpo}\n</vector>\n`;
const R = 'android/app/src/main/res/drawable/';
for (const [k, d] of Object.entries(L)) writeFileSync(`${R}ic_${k}.xml`, v(`    <path android:pathData="${d}" android:strokeColor="#FFFFFFFF" android:strokeWidth="2" android:strokeLineCap="round" android:strokeLineJoin="round" />`));
for (const [k, d] of Object.entries(F)) writeFileSync(`${R}ic_${k}.xml`, v(`    <path android:pathData="${d}" android:fillColor="#FFFFFFFF" />`));
// La sección en la que se está, rellena: hay diseños de Android Auto que pintan todos los íconos del mismo color.
// Cada una: lo relleno (lo de adentro queda calado) y el trazo, con su grosor.
const A = {
  casa: ['M12 4L5.5 9.8V20h13V9.8zM10 20v-5.5h4V20z', 'M3.5 11.5L12 4l8.5 7.5M5.5 10v10H9M15 20h3.5V10', 2],
  altimetro: [L.altimetro, L.altimetro, 2],
  brujula: ['M12 2a10 10 0 1 0 0 20 10 10 0 0 0 0-20zM16.6 7.4l-2.7 6.5-6.5 2.7 2.7-6.5z', null, 0],
  viaje: ['M6 16a3 3 0 1 0 0 6 3 3 0 0 0 0-6zM18 2a3 3 0 1 0 0 6 3 3 0 0 0 0-6z', 'M16 5H9a3.5 3.5 0 0 0 0 7h6a3.5 3.5 0 0 1 0 7H8', 3],
  secciones: [L.secciones, L.secciones, 2],
  consumo: ['M5 20V6a2 2 0 0 1 2-2h5a2 2 0 0 1 2 2v14zM8 7.2h3v2.6H8z', 'M5 20V6a2 2 0 0 1 2-2h5a2 2 0 0 1 2 2v14M3.5 20h12M14 12h1.5a2 2 0 0 1 2 2v2a1.5 1.5 0 0 0 3 0V9l-3-3', 2],
  motor: ['M7 9h3l1.5-2H15l1.5 2H18v3h3v5h-3v2h-7l-3-3H7z', L.motor, 2],
  ajustes: ['M15 5a2 2 0 1 0 0 4 2 2 0 0 0 0-4zM9 15a2 2 0 1 0 0 4 2 2 0 0 0 0-4z', L.ajustes, 2.4],
};
for (const [k, [f, t, g]] of Object.entries(A)) writeFileSync(`${R}ic_${k}_lleno.xml`, v(`    <path android:pathData="${f}" android:fillColor="#FFFFFFFF" android:fillType="evenOdd" />`
  + (t ? `\n    <path android:pathData="${t}" android:strokeColor="#FFFFFFFF" android:strokeWidth="${g}" android:strokeLineCap="round" android:strokeLineJoin="round" />` : '')));
// Los mismos, para la interfaz del celu.
writeFileSync('src/iconos.js', `// Generado por recursos/iconos.mjs\nexport const TRAZOS = ${JSON.stringify(L, null, 1)};\nexport const LLENOS = ${JSON.stringify(F, null, 1)};\nexport const ACTIVOS = ${JSON.stringify(A, null, 1)};\n`);
