// Lo que en la app contesta Android, acá lo contesta el servidor: las pantallas son las mismas y no se enteran.
import clavesKt from '../../android/app/src/main/java/com/tablero/app/nucleo/Datos.kt?raw';

const claves = [...clavesKt.matchAll(/^ {4}[A-Z_0-9]+\("(\w+)", "([^"]+)", "([^"]*)"(?:, (\d))?/gm)].map(([, id, nombre, unidad, d]) => ({ id, nombre, unidad, decimales: Number(d ?? 0) }));
export async function pedir(ruta, o) {
  const r = await fetch(ruta, o), d = await r.json().catch(() => ({}));
  if (r.status === 401 && ruta !== 'entrar') location.reload();
  if (!r.ok) throw new Error(d.error ?? 'El servidor no contestó.'); return d;
}
let c = null;
/** De qué cuenta se está hablando. */
export const usar = (cuenta) => { c = cuenta; };
const mios = (auto) => (c?.viajes ?? []).filter((v) => !auto || v.auto === auto), recorridos = async (ids, tope) => (await pedir(`api/${c.id}/puntos?v=${ids.join()}&tope=${tope}`)).puntos;
export const urlRegistro = (id) => `api/${c.id}/registro/${id}`, urlSuelto = (s) => `api/${c.id}/suelto/${s.de}/${s.inicio}`;
/** El promedio de lo recorrido, con lo que gastó cada viaje. */
function promedio(auto) { const l = mios(auto).filter((v) => v.litros > 0 && v.km > 0), km = l.reduce((s, v) => s + v.km, 0); return km > 10 ? { valor: (l.reduce((s, v) => s + v.litros, 0) / km) * 100, medido: l.every((v) => v.medido), fuente: `De ${l.length} viajes` } : null; }

const m = {
  arranque: () => ({ claves, ventana: false, marca: null, ajustes: { tema: localStorage.tema ?? 'oscuro', asistente: true } }),
  viajes: ({ auto }) => ({ viajes: mios(auto) }), autos: () => ({ autos: c?.autos ?? [] }),
  trazos: async ({ ids }) => ({ trazos: (await recorridos(ids, 160)).map((l) => l.filter((p) => p[1] != null && p[2] != null).map((p) => [p[1], p[2]])) }),
  dia: async ({ ids, tope = 1000 }) => { const l = await recorridos(ids, Math.ceil(tope / ids.length)); return { viajes: ids.map((id, i) => ({ viaje: c.viajes.find((v) => v.id === id), puntos: l[i] })).filter((x) => x.viaje).sort((a, b) => a.viaje.inicio - b.viaje.inicio) }; },
  detalle: ({ id }) => pedir(`api/${c.id}/detalle/${id}`),
  // Lo último que se supo del tanque: con lo que terminó su último viaje.
  cargas: async ({ auto }) => {
    const u = mios(auto)[0], n = u && (await pedir(`api/${c.id}/detalle/${u.id}`).catch(() => null))?.datos?.nivel?.fin;
    return { auto: c.autos.find((x) => x.id === auto) ?? c.autos[0] ?? null, enUso: false, estimado: promedio(auto), ultimo: n == null ? null : { nivel: n, hora: u.fin }, cargas: c.cargas.filter((x) => !auto || x.auto === auto), tramos: {}, promedio: null };
  },
};
export const puente = new Proxy({}, { get: (_, k) => (k === 'then' ? undefined : async (a = {}) => (await m[k]?.(a)) ?? {}) });
