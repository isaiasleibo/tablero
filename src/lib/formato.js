const dos = (n) => String(n).padStart(2, '0');
const numeros = [0, 1, 2, 3, 4, 5].map((d) => new Intl.NumberFormat('es-AR', { minimumFractionDigits: d, maximumFractionDigits: d }));

/** El número, o «--» si no hay dato. Nunca un cero inventado. */
export const num = (v, d = 0) => (v == null || Number.isNaN(v) ? '--' : numeros[d].format(v).replace(/^-(0(,0+)?)$/, '$1'));
export const plata = (v) => (v == null ? '--' : `$ ${num(v)}`);

/** 1:02:03, o 2:03 si no llega a la hora. */
export function reloj(ms) {
  const s = Math.max(0, Math.floor(ms / 1000)), h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60);
  return h ? `${h}:${dos(m)}:${dos(s % 60)}` : `${m}:${dos(s % 60)}`;
}
export function duracion(ms) {
  const m = Math.round(ms / 60000), h = Math.floor(m / 60);
  return h ? (m % 60 ? `${h} h ${m % 60} min` : `${h} h`) : `${m} min`;
}

const f = (o) => new Intl.DateTimeFormat('es-AR', o);
const HORA = f({ hour: '2-digit', minute: '2-digit', hourCycle: 'h23' }), DIA = f({ weekday: 'long', day: 'numeric', month: 'long' }), ANIO = f({ day: 'numeric', month: 'long', year: 'numeric' }), CORTA = f({ day: 'numeric', month: 'short', year: 'numeric' });
export const hora = (t) => HORA.format(t);
export const fechaCorta = (t) => CORTA.format(t).replace(/ de /g, ' ').replace(/\./g, '');
export function dia(t) {
  const d = new Date(t), h = new Date(), clave = (x) => `${x.getFullYear()}-${x.getMonth()}-${x.getDate()}`;
  if (clave(d) === clave(h)) return 'Hoy';
  if (clave(d) === clave(new Date(h.getFullYear(), h.getMonth(), h.getDate() - 1))) return 'Ayer';
  const s = (d.getFullYear() === h.getFullYear() ? DIA : ANIO).format(d).replace(',', '');
  return s[0].toUpperCase() + s.slice(1);
}

/** «42,3» o «42.3» → 42.3. Con miles: «79.947,50». Vacío o mal escrito → null. */
export function leerNumero(t) {
  let s = String(t ?? '').trim().replace(/[$\s]/g, '');
  s = s.replace(/[.,]$/, ''); // a medio escribir: «42,»
  if (!s) return null;
  if (s.includes(',')) s = s.replace(/\./g, '').replace(',', '.');
  else if (/^\d{1,3}(\.\d{3})+$/.test(s)) s = s.replace(/\./g, '');
  return /^\d+(\.\d+)?$/.test(s) ? Number(s) : null;
}

/** «79947,5» → «79.947,5». `dec` es cuántos decimales se dejan escribir. */
function agrupar(s, dec) {
  const limpio = s.replace(/[^\d,]/g, ''), k = limpio.indexOf(',');
  const entero = (k < 0 ? limpio : limpio.slice(0, k)).replace(/^0+(?=\d)/, '').slice(0, 9);
  const conPuntos = entero.replace(/\B(?=(\d{3})+$)/g, '.');
  if (k < 0 || !dec) return conPuntos;
  return `${conPuntos || '0'},${limpio.slice(k + 1).replace(/,/g, '').slice(0, dec)}`;
}
export const paraEscribir = (v, dec = 2) => (v == null ? '' : agrupar(String(Number(v.toFixed(dec))).replace('.', ','), dec));

/**
 * Lo que queda en el campo después de cada tecla, y dónde va el cursor. Los puntos de los miles los pone la
 * app: si la persona escribe un punto, quiso poner la coma.
 */
export function alEscribir(antes, v, cursor, dec) {
  if (v.length - antes.length > 1) {
    const n = leerNumero(v); // pegado
    const t = n == null ? agrupar(v, dec) : paraEscribir(n, dec);
    return { t, cursor: t.length };
  }
  if (v.length > antes.length && v[cursor - 1] === '.') v = `${v.slice(0, cursor - 1)},${v.slice(cursor)}`;
  // Borró un punto de los miles: lo que quería borrar es el número de al lado.
  else if (v.length === antes.length - 1 && v.replace(/\./g, '') === antes.replace(/\./g, '')) { v = v.slice(0, cursor - 1) + v.slice(cursor); cursor -= 1; }
  const t = agrupar(v, dec);
  // El cursor se cuenta desde el final, sin los puntos, que son los que se mueven.
  let faltan = v.slice(cursor).replace(/[^\d,]/g, '').length, c = t.length;
  while (faltan > 0 && c > 0) { c -= 1; if (t[c] !== '.') faltan -= 1; }
  return { t, cursor: c };
}

const PUNTOS = ['N', 'NE', 'E', 'SE', 'S', 'SO', 'O', 'NO'];
export const cardinal = (g) => (g == null ? '' : PUNTOS[Math.floor((g + 22.5) / 45) % 8]);
export const COMBUSTIBLES = { nafta: 'Nafta', diesel: 'Diésel', gnc: 'GNC' };
