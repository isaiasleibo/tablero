// Datos inventados para ver la interfaz en la compu. No va en la app: sólo se carga con `npm run dev`.
// Opciones en la dirección: ?parado, ?vacio, ?asistente, ?ventana, ?tema=claro, ?recarga, ?faltan, ?corte, ?huecos, ?quieto
import clavesKt from '../android/app/src/main/java/com/tablero/app/nucleo/Datos.kt?raw';
import ruta from '../emuladores/ruta.json?raw';

const q = new URLSearchParams(location.search), ahora = Date.now(), H = 3600_000, si = (k) => q.has(k);
const claves = [...clavesKt.matchAll(/^ {4}[A-Z_0-9]+\("(\w+)", "([^"]+)", "([^"]*)"(?:, (\d))?/gm)].map(([, id, nombre, unidad, d]) => ({ id, nombre, unidad, decimales: Number(d ?? 0) }));
const pts = [...ruta.matchAll(/\[(-?\d+\.\d+), ?(-?\d+\.\d+)\]/g)].slice(0, 258).map(([, lo, la]) => [Number(la), Number(lo)]);
// La ruta es una vuelta: los últimos puntos saltan 5 km en línea recta hasta el principio, y no van. El viaje en marcha llega hasta ACA.
const ACA = Number(q.get('aca')) || 102, hechos = pts.slice(0, ACA);
const auto = { id: 1, nombre: 'Rampage', marca: 'Ram', modelo: 'Rampage Rebel', anio: 2024, combustible: 'nafta', tanque: 55, cilindrada: 2, obd: 'OBDII' };
const varios = si('varios'), etios = { id: 2, nombre: 'Etios', marca: 'Toyota', modelo: 'Etios', anio: 2019, combustible: 'nafta', tanque: 45, cilindrada: 1.5 };
const viajes = [[3, 18.4], [5, 31.2], [27, 8.6], [75, 142.7]].map(([h, km], i) => ({ id: i + 1, inicio: ahora - h * H, fin: ahora - h * H + km * 90000, km, segMov: km * 72, velMax: 112, litros: km * 0.103, precio: 1890, medido: 0, fuente: 'OBD2, presión de admisión', auto: varios && i % 2 ? 2 : 1, autoNombre: varios && i % 2 ? 'Etios' : 'Rampage', paradas: i === 1 ? [{ desde: ahora - 5 * H + 160_000, hasta: ahora - 5 * H + 160_000 + 1_260_000, lat: pts[115][0], lon: pts[115][1] }] : [], altMin: 402, altMax: 518, subida: 186, bajada: 121, simulado: i === 2 ? 1 : 0 }));
// Con ?mezcla: el primero es una caminata; el segundo, un colectivo; y otro, en bici.
if (si('mezcla')) { const sin = { auto: null, autoNombre: null, litros: null, precio: null, fuente: null }; Object.assign(viajes[0], sin, { modo: 'PIE', km: 1.8, segMov: 1420, velMax: 7, simulado: 0 }); Object.assign(viajes[1], sin); Object.assign(viajes[3], sin, { modo: 'BICI', km: 12.4 }); }
const puntos = (id) => pts.slice(id === 4 ? 170 : (id - 1) * 75).slice(0, 80).map(([la, lo], k) => [viajes[id - 1].inicio + k * 4000 + (id === 2 && k > 40 ? 1_260_000 : 0), la, lo, 60 + 40 * Math.sin(k / 20), 450 + 50 * Math.sin(k / 50)]);
let grabando = !si('parado') && !si('vacio'), hayAuto = !si('vacio');
const aj = { siempre: !si('actividad'), iniciarAuto: true, iniciarObd: true, iniciarMov: true, iniciarPie: true, avisoEspera: true, espera: 5, avisoNafta: 'silencio', cartelesAuto: true, tema: q.get('tema') || 'oscuro', asistente: !si('asistente'), correccion: 0, rango: 600, tactil: true };
const recarga = { litros: 32, antes: 20, despues: 78, hora: ahora, lleno: false };
const cargas = [[2, 42.3, true], [12, 38, true], [20, 20, false]].map(([d, litros, lleno], i) => ({ id: i + 1, hora: ahora - d * 24 * H, litros, precio: litros * 1890, lleno, odometro: null }));
const D = { vel: [78, 'AUTO'], altura: [438, 'GPS'], pendiente: [2.4, 'CALCULO'], rumbo: [312, 'GPS'], nivel: [63, 'OBD'], autonomia: [337, 'CALCULO'], odometro: [18433, 'OBD'], rpm: [1840, 'OBD'], tempMotor: [91, 'OBD'], carga: [41, 'OBD'], acelerador: [24, 'OBD'], map: [122, 'OBD'], turbo: [0.32, 'OBD'], voltaje: [14.1, 'OBD'], tempAdmision: [34, 'OBD'], avance: [18.5, 'OBD'], tiempoMotor: [1420, 'OBD'], lh: [7.4, 'CALCULO'], l100: [9.5, 'CALCULO'], lat: [hechos.at(-1)[0], 'GPS'], lon: [hechos.at(-1)[1], 'GPS'] };
const datos = () => (si('vacio') ? {} : Object.fromEntries(Object.entries(D).filter(([k]) => grabando || ['altura', 'rumbo'].includes(k)).map(([k, [v, f]]) => [k, { v, f }])));
let permisos = ['avisos:Notificaciones', 'ubicacion:Ubicación', 'siempre:Ubicación siempre', 'actividad:Actividad física', 'bluetooth:Bluetooth', 'auto:Datos del auto', 'bateria:Batería libre'].map((x) => { const [id, nombre] = x.split(':'); return { id, nombre, si: !(si('sinavisos') && ['avisos', 'actividad'].includes(id)) && !si('asistente') && !(si('faltan') && id === 'bateria') }; });
const equipos = [['OBDII', 1, 1, 1], ['Mi parlante', 1], ['TV Samsung', 1], ['Auriculares', 0], ['JBL Go 3', 0]].map(([nombre, ce, parece, elegido], i) => ({ nombre, mac: `m${i}`, cerca: !!ce, parece: !!parece, autos: elegido ? [1] : [] }));
let buscaHasta = 0;

const m = {
  arranque: () => ({ claves, ventana: si('ventana'), marca: 'En «Inicio automático» activá Tablero. Después, en la información de la app: Batería, «Sin restricciones». Y en Recientes, mantené apretada Tablero y tocá el candado.', ajustes: { ...aj } }),
  estado: () => ({
    datos: datos(), hora: Date.now(), conectado: grabando, marca: 'Ram', modelo: 'Rampage', anio: 2024, combustible: 'nafta', auto: hayAuto ? auto : null, simulado: false, rango: aj.rango, tema: aj.tema, correccion: aj.correccion,
    obd: grabando ? { estado: 'CONECTADO', texto: 'Conectado', detalle: 'ELM327 v2.1', protocolo: 'ISO 15765-4 (CAN 29/500)', soportados: 38, equipo: 'OBDII' } : { estado: 'DESCONECTADO', texto: 'Desconectado', detalle: 'Apagado', soportados: 0, equipo: null },
    instantaneo: grabando ? { valor: 7.4, fuente: 'OBD2', medido: false } : null, promedio: grabando ? { valor: 10.3, fuente: 'Este viaje, con el OBD2', medido: false } : null, precioLitro: 1890,
    viaje: grabando ? { id: 1, inicio: ahora - 1394000, km: 18.4, segMov: 1200, velMax: 112, consumo: { valor: 1.89, fuente: 'OBD2', medido: false }, origen: 'AUTO', modo: si('camina') ? 'PIE' : null, auto: si('camina') || si('ajeno') ? null : 1, cierraEn: si('corte') ? 187000 : null, puntos: hechos.length, traza: hechos } : null,
    desnivel: grabando ? { min: 402, max: 451, subida: 86, bajada: 50 } : {}, recarga: si('recarga') ? recarga : null, aviso: null,
    nube: si('nube') ? { hay: true, mail: 'ana@ejemplo.com', ultima: ahora - 9e5, error: null, ocupada: false, conflictos: 1, cedido: si('cedido') } : { hay: false, conflictos: 0 },
    climaEs: { pidiendo: false, porque: si('sinclima') ? 'Sin internet. Se actualiza solo cuando vuelve' : null, hora: ahora },
    version: { actual: '3.5.0', callada: false, nueva: si('version') ? { numero: '3.6.0', url: 'https://github.com/', notas: '- Más datos en cada viaje\n- La repetición va más fluida' } : null },
    clima: si('vacio') || si('sinclima') ? null : { temp: 31.1, sensacion: 32.3, icono: 'solnube', cielo: 'Algo nublado', viento: 16, rafagas: 44, humedad: 50, fuente: 'Open-Meteo', lluvia: si('corte') ? { t: ahora + 3 * H, cielo: 'Tormenta' } : null, horas: Array.from({ length: 12 }, (_, i) => ({ t: Math.ceil(ahora / H) * H + i * H, temp: 31 - i, lluvia: i * 6, icono: ['solnube', 'nube', 'lluvia', 'tormenta', 'lunanube', 'luna'][i >> 1] })), dias: [[32, 22, 31, 'solnube'], [25, 17, 80, 'lluvia'], [25, 14, 5, 'sol'], [28, 15, 0, 'sol'], [30, 19, 45, 'tormenta'], [27, 18, 10, 'nube']].map(([max, min, lluvia, icono], i) => ({ t: ahora + i * 24 * H, max, min, lluvia, icono })) },
  }),
  serie: ({ clave }) => ({ serie: Array.from({ length: 240 }, (_, i) => (si('vacio') ? null : clave === 'vel' ? 62 + 34 * Math.sin(i / 12) + 12 * Math.sin(i / 5) : clave === 'altura' ? 425 + 22 * Math.sin(i / 40) : 2 * Math.sin(i / 20))) }),
  permisos: () => ({ permisos }), pedirPermiso: ({ id }) => { permisos = permisos.map((p) => (p.id === id ? { ...p, si: true } : p)); return { permisos }; },
  viajes: ({ auto: x }) => ({ viajes: si('vacio') ? [] : viajes.filter((v) => !x || v.auto === x) }), trazos: ({ ids }) => ({ trazos: ids.map((id) => puntos(id).map(([, la, lo]) => [la, lo])) }),
  dia: ({ ids }) => ({ viajes: ids.map((id) => ({ viaje: viajes[id - 1], puntos: puntos(id) })).sort((a, b) => a.viaje.inicio - b.viaje.inicio) }),
  huecos: ({ desde, hasta }) => ({ huecos: si('huecos') ? [{ desde: ahora - 4 * H, hasta: ahora - 4 * H + 660_000, por: 'cerrada', metros: 3480, de: pts[150], a: pts[80] }].filter((h) => h.desde < hasta && h.hasta > desde) : [] }),
  rato: ({ desde }) => (si('quieto') ? { marcas: 20, metros: 0, puntos: [] } : { marcas: 60, metros: 236, desde: desde + 6e5, hasta: desde + 78e4, puntos: pts.slice(10, 26) }), armar: () => ({ id: 1 }), rastro: () => ({ sincroniza: si('nube'), marcas: 1843, desde: ahora - 9 * 24 * H }),
  detalle: ({ id }) => {
    const v = viajes[id - 1], N = 160, s = (f) => { const l = Array.from({ length: N }, (_, i) => Math.round(f(i) * 100) / 100); return { min: Math.min(...l), max: Math.max(...l), prom: l.reduce((a, b) => a + b) / N, ini: l[0], fin: l[N - 1], tMin: v.inicio + 60000, tMax: v.inicio + 400000, s: l } }, o = (b, a, c = 9) => s((i) => b + a * Math.sin(i / c) + a * 0.3 * Math.sin(i / 2.3));
    return { completo: true, desde: v.inicio, hasta: v.fin, datos: { vel: o(62, 38), l100: o(11, 6), lh: o(7, 5), nivel: s((i) => 63 - i / 60), autonomia: s((i) => 340 - i / 5), caudal: o(7, 5), lambda: o(1, 0.05), ajusteCorto: o(0, 4), cv: o(60, 55), nm: o(150, 120), rpm: o(1900, 900), carga: o(40, 30), acelerador: o(24, 15), avance: o(18, 9), turbo: o(0.3, 0.5), map: o(120, 50), baro: s(() => 96.2), tempAdmision: o(34, 5), tempMotor: s((i) => Math.min(91, 28 + i)), tempCat: o(500, 160), pendiente: o(0, 4), altura: o(450, 6), precision: o(5, 2), voltaje: o(14.1, 0.3), odometro: s((i) => 18433 + i * v.km / N), tiempoMotor: s((i) => i * 10) },
      manejo: { bandas: [210000, 380000, 620000, 540000, 0], frenadas: 2, aceleradas: 1, frenada: 14, acelerada: 11, arrancadas: 9, rpm: [400000, 900000, 200000, 30000], ralenti: 190000, ralentiL: 0.06, corte: 160000, cuestas: [300000, 900000, 340000], a60: 5.2, a100: 11.4, calento: 312000 },
      tramos: Array.from({ length: Math.ceil(v.km / 5) }, (_, i) => ({ de: i * 5, a: Math.min(v.km, i * 5 + 5), ms: 300000 + i * 21000, l100: 9 + i, max: 80 + i * 7, sube: i % 2 ? -14 : 22 })) };
  },
  empezar: () => { grabando = true; }, detener: () => { grabando = false; return { guardado: true }; },
  autos: () => ({ autos: hayAuto ? [{ ...auto, preferido: true, reconoce: ['el OBD2', 'Android Auto'] }, ...(varios ? [etios] : [])] : [] }), cambiarViaje: ({ id, auto: x, modo }) => { Object.assign(viajes[id - 1], { auto: x, modo, autoNombre: x == null ? null : x === 2 ? 'Etios' : 'Rampage' }); }, guardarAuto: () => { hayAuto = true; return {}; },
  cargas: ({ auto: x }) => ({ auto: x === 2 ? etios : hayAuto ? auto : null, enUso: x !== 2, estimado: x === 2 ? { valor: 7.9, fuente: 'Lo medido con el OBD2', medido: false } : null, ultimo: si('vacio') ? null : { nivel: x === 2 ? 38 : 65, hora: viajes[x === 2 ? 1 : 0].fin }, cargas: si('vacio') ? [] : x === 2 ? cargas.slice(1, 2) : cargas, tramos: { 1: 10.1 }, promedio: si('vacio') ? null : { valor: 10.1, fuente: 'Cargas a tanque lleno', medido: false } }),
  ajustes: () => ({ ...aj }), ponerAjuste: ({ cual, valor }) => { aj[cual] = valor; return { ...aj }; },
  diagnostico: () => ({ datos: claves.map(({ id }) => ({ id, fuentes: D[id] ? [{ nombre: { AUTO: 'Auto', GPS: 'GPS del celu', OBD: 'OBD2', CALCULO: 'Calculado' }[D[id][1]], v: D[id][0] }] : [] })) }),
  equipos: ({ buscar }) => { if (buscar) buscaHasta = Date.now() + 4000; return { falta: null, buscando: Date.now() < buscaHasta, equipos }; },
  verCuenta: () => ({ comparte: true, rastro: true, googles: [{ sub: '1', email: 'ana@ejemplo.com', nombre: 'Ana' }, { sub: '2', email: 'trabajo@ejemplo.com', nombre: 'Ana G.' }], equipos: [{ id: 'a', nombre: 'Xiaomi 24116RACCG', este: true, visto: ahora }, { id: 'b', nombre: 'POCO X7 Pro', visto: ahora - 5 * H }] }),
  conflictos: () => ({ pares: [[{ ...viajes[0], uid: 'x', equipo: 'POCO X7 Pro', origen: 'AUTO' }, { ...viajes[0], uid: 'y', km: 17.2, litros: null, equipo: 'Xiaomi 24116RACCG', origen: 'MOVIMIENTO' }]] }),
  registroObd: () => ({ texto: 'Estado: Conectado\n\n010C → 410C1128 (38 ms)\n010D → 410D00 (43 ms)' }),
};
export const muestra = new Proxy({}, { get: (_, k) => (k === 'then' ? undefined : async (a = {}) => structuredClone(m[k]?.(a) ?? {})) });
