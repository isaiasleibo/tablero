// Lo que en la app contesta Android, acá lo contesta el servidor: las pantallas son las mismas y no se enteran.
import clavesKt from '../../android/app/src/main/java/com/tablero/app/nucleo/Datos.kt?raw';

const claves = [...clavesKt.matchAll(/^ {4}[A-Z_0-9]+\("(\w+)", "([^"]+)", "([^"]*)"(?:, (\d))?/gm)].map(([, id, nombre, unidad, d]) => ({ id, nombre, unidad, decimales: Number(d ?? 0) }));
export async function pedir(ruta, o) {
  const r = await fetch(`/admin/${ruta}`, o), d = await r.json().catch(() => ({}));
  if (r.status === 401 && ruta !== 'entrar') location.reload();
  if (!r.ok) throw new Error(d.error ?? 'El servidor no contestó.'); return d;
}
let c = null, auto = null;
/** De qué cuenta se está hablando, y si se mira un auto solo. */
export const usar = (cuenta, unAuto = null) => { c = cuenta; auto = unAuto; };
const mios = () => (c?.viajes ?? []).filter((v) => !auto || v.auto === auto), recorridos = async (ids, tope) => (await pedir(`api/${c.id}/puntos?v=${ids.join()}&tope=${tope}`)).puntos;
export const urlRegistro = (id) => `/admin/api/${c.id}/registro/${id}`, urlSuelto = (s) => `/admin/api/${c.id}/suelto/${s.de}/${s.inicio}`;
/** El promedio de lo recorrido, con lo que gastó cada viaje. */
export function promedio() { const l = mios().filter((v) => v.litros > 0 && v.km > 0), km = l.reduce((s, v) => s + v.km, 0); return km > 10 ? { valor: (l.reduce((s, v) => s + v.litros, 0) / km) * 100, medido: l.every((v) => v.medido), fuente: `De ${l.length} viajes` } : null; }

const m = {
  arranque: () => ({ claves, ventana: false, marca: null, ajustes: { tema: localStorage.tema ?? 'oscuro', asistente: true } }),
  viajes: () => ({ viajes: mios() }),
  trazos: async ({ ids }) => ({ trazos: (await recorridos(ids, 160)).map((l) => l.filter((p) => p[1] != null && p[2] != null).map((p) => [p[1], p[2]])) }),
  dia: async ({ ids, tope = 1000 }) => { const l = await recorridos(ids, Math.ceil(tope / ids.length)); return { viajes: ids.map((id, i) => ({ viaje: c.viajes.find((v) => v.id === id), puntos: l[i] })).filter((x) => x.viaje).sort((a, b) => a.viaje.inicio - b.viaje.inicio) }; },
  detalle: ({ id }) => pedir(`api/${c.id}/detalle/${id}`),
  cargas: () => ({ cargas: (c?.cargas ?? []).filter((x) => !auto || x.auto === auto), tramos: {}, promedio: null }),
};
export const puente = new Proxy({}, { get: (_, k) => (k === 'then' ? undefined : async (a = {}) => (await m[k]?.(a)) ?? {}) });
