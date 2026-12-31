import { hace, junto, todos, uno } from './base.js';
import { Falla } from './cuentas.js';

const TIPOS = new Set(['auto', 'viaje', 'carga']), UID = /^[0-9a-f]{24}$/;
/** Dos viajes de la misma cuenta que se pisan más de esto son un conflicto: no se puede estar en dos lados a la vez. */
const PISA = 60_000;
/** Los pares de viajes que se pisan. Los decide la persona; hasta entonces, los celus no los cuentan. */
export const conflictos = (cuenta) => todos(`SELECT a.uid a, b.uid b FROM objeto a JOIN objeto b ON b.cuenta=a.cuenta AND b.tipo='viaje' AND b.borrado=0 AND a.uid<b.uid AND min(a.hasta, b.hasta)-max(a.desde, b.desde)>${PISA}
  WHERE a.cuenta=? AND a.tipo='viaje' AND a.borrado=0 AND a.hasta IS NOT NULL AND b.hasta IS NOT NULL`, cuenta).map((x) => [x.a, x.b]);

/** Recibe lo que cambió en un celu y le da lo que cambió en los demás desde `desde`. Si dos tocaron lo mismo, gana el cambio más nuevo. */
export function sincronizar(e, { desde = 0, cuenta, version, cambios = [] }) {
  if (!Array.isArray(cambios) || cambios.length > 500) throw new Falla(400, 'Pedido mal armado.');
  // Se juntaron dos cuentas, o es la primera vez: hay que bajar todo.
  if (cuenta !== e.cuenta) desde = 0;
  if (typeof version === 'string' && version && version !== e.version) hace('UPDATE equipo SET version=? WHERE id=?', version.slice(0, 20), e.id);
  return junto(() => {
    const tope = Date.now() + 60_000, tomados = [];
    for (const c of cambios) {
      if (!TIPOS.has(c.tipo) || !UID.test(c.uid ?? '')) throw new Falla(400, 'Pedido mal armado.');
      const datos = c.borrado ? null : JSON.stringify(c.datos ?? {}); if (datos?.length > 40_000) throw new Falla(413, 'Un dato es demasiado grande.');
      // Un celu con la hora adelantada ganaría siempre.
      const cambiado = Math.min(Number(c.cambiado) || 0, tope), hay = uno('SELECT cambiado, borrado FROM objeto WHERE cuenta=? AND tipo=? AND uid=?', e.cuenta, c.tipo, c.uid);
      tomados.push([c.tipo, c.uid]);
      // Lo borrado no resucita: si no, volvería desde un celu que estuvo apagado.
      if (hay && (hay.cambiado >= cambiado || hay.borrado)) continue;
      const rev = uno('UPDATE cuenta SET rev=rev+1 WHERE id=? RETURNING rev', e.cuenta).rev, d = c.datos ?? {}, viaje = c.tipo === 'viaje' && !c.borrado;
      hace('INSERT OR REPLACE INTO objeto VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?)', e.cuenta, c.tipo, c.uid, datos, c.borrado ? 1 : 0, cambiado, rev, e.id, viaje ? Number(d.inicio) || null : null, viaje ? Number(d.fin) || null : null);
      if (c.borrado && c.tipo === 'viaje') hace('DELETE FROM archivo WHERE cuenta=? AND viaje=?', e.cuenta, c.uid);
    }
    const L = 400, l = todos('SELECT tipo, uid, datos, borrado, cambiado, rev FROM objeto WHERE cuenta=? AND rev>? ORDER BY rev LIMIT ?', e.cuenta, desde, L), rev = l.length ? l.at(-1).rev : uno('SELECT rev FROM cuenta WHERE id=?', e.cuenta).rev;
    return { cuenta: e.cuenta, rev, sigue: l.length === L, tomados, cambios: l.map((o) => ({ ...o, datos: o.datos && JSON.parse(o.datos), borrado: !!o.borrado })), conflictos: conflictos(e.cuenta), equipos: uno('SELECT count(*) n FROM equipo WHERE cuenta=?', e.cuenta).n, comparte: !!uno('SELECT comparte FROM cuenta WHERE id=?', e.cuenta).comparte, ...uno('SELECT rastro, rastroDesde FROM cuenta WHERE id=?', e.cuenta) };
  });
}

/* ---------- los recorridos y los registros, comprimidos ---------- */
export function guardarArchivo(e, viaje, que, datos) {
  if (!UID.test(viaje) || !['puntos', 'registro', 'detalle'].includes(que)) throw new Falla(400, 'Pedido mal armado.');
  if (!uno("SELECT 1 FROM objeto WHERE cuenta=? AND tipo='viaje' AND uid=? AND borrado=0", e.cuenta, viaje)) throw new Falla(404, 'Ese viaje no está.');
  // El registro completo es para mejorar la app: sólo con permiso.
  if (que === 'registro') conPermiso(e);
  hayLugar(e);
  hace('INSERT OR REPLACE INTO archivo VALUES(?, ?, ?, ?, ?)', e.cuenta, viaje, que, datos, Date.now());
}
const comparte = (e) => !!uno('SELECT comparte FROM cuenta WHERE id=?', e.cuenta).comparte;
function conPermiso(e) { if (!comparte(e)) throw new Falla(403, 'La cuenta no comparte los registros.'); }
function hayLugar(e) { if (uno('SELECT (SELECT coalesce(sum(length(datos)), 0) FROM archivo WHERE cuenta=?1) + (SELECT coalesce(sum(length(datos)), 0) FROM suelto WHERE cuenta=?1) + (SELECT coalesce(sum(length(datos)), 0) FROM rastro WHERE cuenta=?1) n', e.cuenta).n > 5e8) throw new Falla(507, 'La cuenta no tiene más lugar.'); }

/** Los registros de viajes que no quedaron guardados. Duran seis meses. */
export const MOTIVOS = { corto: 'Menos de 500 m', 'no-era-mio': 'Descartado', 'otro-celu': 'Lo grabó otro celu', repetido: 'Se eligió el de otro celu' };
const MEDIO_ANIO = 182 * 864e5;
export const limpiarSueltos = () => hace('DELETE FROM suelto WHERE subido<?', Date.now() - MEDIO_ANIO);
export function guardarSuelto(e, inicio, motivo, datos) {
  if (!Object.hasOwn(MOTIVOS, motivo)) throw new Falla(400, 'Pedido mal armado.');
  conPermiso(e); hayLugar(e); limpiarSueltos();
  hace('INSERT OR REPLACE INTO suelto VALUES(?, ?, ?, ?, ?, ?, ?)', e.cuenta, e.id, inicio, motivo, e.nombre, datos, Date.now());
}
/** De dos viajes a la vez se eligió el otro: el viaje se va a borrar, y su registro queda. */
export function soltar(e, viaje) {
  if (!UID.test(viaje ?? '')) throw new Falla(400, 'Pedido mal armado.');
  if (!comparte(e)) return;
  const o = uno("SELECT o.datos, a.datos z FROM objeto o JOIN archivo a ON a.cuenta=o.cuenta AND a.viaje=o.uid AND a.que='registro' WHERE o.cuenta=? AND o.tipo='viaje' AND o.uid=? AND o.borrado=0", e.cuenta, viaje); if (!o) return;
  const d = JSON.parse(o.datos); hace('INSERT OR REPLACE INTO suelto VALUES(?, ?, ?, ?, ?, ?, ?)', e.cuenta, viaje, Number(d.inicio) || 0, 'repetido', d.equipo ?? null, o.z, Date.now());
}
export function leerSuelto(cuenta, de, inicio) { const a = uno('SELECT datos FROM suelto WHERE cuenta=? AND de=? AND inicio=?', cuenta, de, inicio); if (!a) throw new Falla(404, 'No existe.'); return a.datos; }
export function leerArchivo(cuenta, viaje, que) { const a = uno('SELECT datos FROM archivo WHERE cuenta=? AND viaje=? AND que=?', cuenta, viaje, que); if (!a) throw new Falla(404, 'Todavía no se subió.'); return a.datos; }

/* ---------- el rastro ---------- */
/** Un día del rastro de un celu, comprimido como lo mandó: reemplaza al que había. Nadie más que los celus de la cuenta lo lee: el panel no lo muestra. */
export function guardarRastro(e, dia, datos) {
  if (!uno('SELECT rastro FROM cuenta WHERE id=?', e.cuenta).rastro) throw new Falla(403, 'La cuenta no sincroniza el rastro.');
  if (datos.length > 2e6) throw new Falla(413, 'Un dato es demasiado grande.'); hayLugar(e);
  // Siempre creciente: los otros celus piden lo posterior a lo último que bajaron.
  junto(() => hace('INSERT OR REPLACE INTO rastro VALUES(?, ?, ?, ?, ?, ?)', e.cuenta, e.id, dia, e.nombre, datos, Math.max(Date.now(), (uno('SELECT max(subido) n FROM rastro WHERE cuenta=?', e.cuenta).n ?? 0) + 1)));
}
/** Lo que subieron los demás celus de la cuenta después de `desde`. */
export function bajarRastro(e, { desde = 0 }) {
  const L = 60, l = todos('SELECT equipo de, dia, nombre, datos, subido FROM rastro WHERE cuenta=? AND equipo<>? AND subido>? ORDER BY subido LIMIT ?', e.cuenta, e.id, Number(desde) || 0, L);
  return { dias: l.map((x) => ({ ...x, datos: Buffer.from(x.datos).toString('base64') })), sigue: l.length === L };
}

/* ---------- quién está grabando ---------- */

/** Los celus que están grabando ahora. En memoria: vale por segundos. */
const vivos = new Map(), CADUCA = 100_000;
/** Por qué grabó: el que tiene el auto conectado de verdad gana. */
const FUERZA = { AUTO: 3, OBD: 2, MANO: 1, MOVIMIENTO: 0 };
const cerca = (a, b) => a.lat != null && b.lat != null && Math.hypot(a.lat - b.lat, (a.lon - b.lon) * Math.cos((a.lat * Math.PI) / 180)) * 111_195 < 400;
/**
 * El celu avisa que está grabando y se entera de si otro de la cuenta graba el mismo viaje. Es el mismo si están juntos
 * dos avisos seguidos: en dos autos distintos siguen los dos, y después lo resuelve la persona. Graba uno solo: el que
 * tiene Android Auto; si no, el del OBD2; si empatan, el que empezó antes.
 */
export function vivo(e, d) {
  const t = Date.now(); for (const [k, v] of vivos) if (t - v.visto > CADUCA) vivos.delete(k);
  if (d.fin) { vivos.delete(e.id); return { manda: true }; }
  const yo = { id: e.id, cuenta: e.cuenta, nombre: e.nombre, visto: t, viaje: d.viaje ?? null, desde: Number(d.desde) || t, fuerza: FUERZA[d.origen] ?? 0, lat: d.lat ?? null, lon: d.lon ?? null, juntos: vivos.get(e.id)?.juntos ?? new Map() };
  // Sin viaje, sólo pregunta: está esperando a ver si el que grababa sigue.
  if (d.viaje) vivos.set(e.id, yo);
  let gana = null;
  for (const o of vivos.values()) {
    if (o.id === e.id || o.cuenta !== e.cuenta) continue;
    const n = cerca(yo, o) ? (yo.juntos.get(o.id) ?? 0) + 1 : 0; yo.juntos.set(o.id, n); if (d.viaje && n < 2) continue; if (!d.viaje && yo.lat != null && !cerca(yo, o)) continue;
    if (!d.viaje || o.fuerza > yo.fuerza || (o.fuerza === yo.fuerza && (o.desde < yo.desde || (o.desde === yo.desde && o.id < yo.id)))) gana = !gana || o.fuerza > gana.fuerza ? o : gana;
  }
  return gana ? { manda: false, otro: gana.nombre, desde: gana.desde } : { manda: true };
}
