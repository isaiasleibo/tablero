import { readFileSync, readdirSync, existsSync } from 'node:fs';
import { gunzipSync } from 'node:zlib';
import { scryptSync, timingSafeEqual } from 'node:crypto';
import { config } from './config.js';
import { azar, hace, todos, uno } from './base.js';
import { Falla, quien } from './cuentas.js';
import { MOTIVOS, leerArchivo, leerSuelto } from './sincro.js';

/*
 * El panel: ver cada cuenta como la ve su dueño, con las mismas pantallas de la app (src/panel, que se arma en
 * servidor/panel). Acá están los datos. Entra sólo quien está en ADMINS, con Google, y es todo de lectura.
 *
 * De una cuenta que no comparte sus registros se ve quién es y con qué celus entra, y nada de sus viajes: es lo que
 * promete la política de privacidad.
 */
const CARPETA = new URL('../panel/', import.meta.url), TIPOS = { html: 'text/html; charset=utf-8', js: 'text/javascript', css: 'text/css', ttf: 'font/ttf', json: 'application/json', svg: 'image/svg+xml' };
const galleta = (q) => /(?:^|; )tablero=([0-9a-f]{64})/.exec(q.headers.cookie ?? '')?.[1];
const sesion = (q) => { const k = galleta(q), s = k && uno('SELECT * FROM sesion WHERE id=? AND vence>?', k, Date.now()); return s && (config.admins.includes(s.email) || conClave() && s.email === conClave()) ? s : null; };
/** Cómo se anota la sesión de quien entró con contraseña: al cambiarla, las de antes dejan de valer. */
const conClave = () => (config.usuario && config.clave ? `usuario:${config.usuario}:${config.clave.slice(-12)}` : null);
function esLaClave(usuario, clave) {
  if (!conClave() || typeof usuario !== 'string' || typeof clave !== 'string' || clave.length > 200) return false;
  const [sal, huella] = config.clave.split('.').map((x) => Buffer.from(x ?? '', 'hex')), va = scryptSync(clave, sal, 32);
  return huella.length === 32 && timingSafeEqual(va, huella) && usuario.trim().toLowerCase() === config.usuario;
}
const SEGURA = { 'Content-Security-Policy': "default-src 'none'; script-src 'self' https://accounts.google.com/gsi/client; style-src 'self' 'unsafe-inline' https://accounts.google.com; font-src 'self'; img-src 'self' data: blob: https:; connect-src 'self' https://tiles.openfreemap.org https://accounts.google.com; worker-src blob:; child-src blob: https://accounts.google.com; frame-src https://accounts.google.com; base-uri 'none'; form-action 'none'; frame-ancestors 'none'", 'Referrer-Policy': 'strict-origin-when-cross-origin' };

const objetos = (c, tipo) => todos('SELECT uid, datos FROM objeto WHERE cuenta=? AND tipo=? AND borrado=0', c, tipo).map((o) => ({ ...JSON.parse(o.datos), uid: o.uid }));
const googles = (c) => todos('SELECT email, nombre FROM google WHERE cuenta=? ORDER BY agregado', c), celus = (c) => todos('SELECT nombre, version, creado, visto FROM equipo WHERE cuenta=? ORDER BY visto DESC', c);
const comparte = (c) => !!uno('SELECT comparte FROM cuenta WHERE id=?', c)?.comparte;
const paradas = (t) => (typeof t === 'string' && t ? t.split(';').map((x) => x.split(',').map(Number)).filter((x) => x.length >= 2 && x.every(Number.isFinite)).map(([desde, hasta, lat, lon]) => ({ desde, hasta, lat, lon })) : []);
/** Un viaje como lo espera la app: ver `CAMPOS` en Puente.kt. */
const viaje = (v, autos) => ({ autoNombre: autos?.get(v.auto) ?? null, id: v.uid, inicio: v.inicio, fin: v.fin, km: v.km ?? 0, segMov: v.segMov ?? 0, velMax: v.velMax ?? null, litros: v.litros ?? null, precio: v.precio ?? null, medido: v.medido ?? 0, fuente: v.fuente ?? null, altMin: v.altMin ?? null, altMax: v.altMax ?? null, subida: v.subida ?? null, bajada: v.bajada ?? null, simulado: 0, paradas: paradas(v.paradas), auto: v.auto ?? null, modo: v.modo ?? null, origen: v.origen ?? null, equipo: v.equipo ?? null });
const viajes = (c) => { const autos = new Map(objetos(c, 'auto').map((a) => [a.uid, a.nombre])); return objetos(c, 'viaje').filter((v) => v.inicio && v.fin).sort((x, y) => y.inicio - x.inicio).map((v) => viaje(v, autos)); };

/** El recorrido de un viaje, con no más de `tope` puntos: [hora, lat, lon, velocidad, altura]. */
function puntos(c, uid, tope) {
  const a = uno("SELECT datos FROM archivo WHERE cuenta=? AND viaje=? AND que='puntos'", c, uid); if (!a) return [];
  const l = gunzipSync(a.datos, { maxOutputLength: 60e6 }).toString().split('\n').filter(Boolean), cada = Math.ceil(l.length / tope) || 1, n = (x) => (x === '' || x === undefined ? null : Number(x));
  return l.filter((_, i) => i % cada === 0 || i === l.length - 1).map((x) => x.split(',').slice(0, 5).map(n));
}

function cuentas() {
  return todos('SELECT id, creada, comparte FROM cuenta').map((c) => {
    const g = googles(c.id), base = { id: c.id, creada: c.creada, comparte: !!c.comparte, nombre: g.find((x) => x.nombre)?.nombre || g[0]?.email || 'Sin nombre', mails: g.map((x) => x.email), celus: celus(c.id) };
    base.visto = Math.max(0, ...base.celus.map((x) => x.visto)); if (!c.comparte) return base;
    const v = viajes(c.id); return { ...base, viajes: v.length, km: v.reduce((s, x) => s + x.km, 0), ultimo: v[0] ?? null };
  }).sort((x, y) => (y.ultimo?.fin ?? y.visto) - (x.ultimo?.fin ?? x.visto));
}
function cuenta(c) {
  const con = new Map(todos("SELECT viaje, group_concat(que) q FROM archivo WHERE cuenta=? GROUP BY viaje", c).map((x) => [x.viaje, x.q.split(',')])), g = googles(c);
  return {
    id: c, googles: g, celus: celus(c), creada: uno('SELECT creada FROM cuenta WHERE id=?', c).creada, autos: objetos(c, 'auto').map(({ huellas, ...a }) => ({ ...a, id: a.uid, huellas: (huellas ?? []).map((h) => String(h).split(':')[0]) })),
    cargas: objetos(c, 'carga').map((x) => ({ id: x.uid, hora: x.t, litros: x.litros, precio: x.precio, lleno: !!x.lleno, odometro: x.odometro ?? null, auto: x.auto })).sort((x, y) => y.hora - x.hora),
    viajes: viajes(c).map((v) => ({ ...v, registro: con.get(v.id)?.includes('registro') ?? false })),
    sueltos: todos('SELECT de, inicio, motivo, equipo, length(datos) peso FROM suelto WHERE cuenta=? ORDER BY inicio DESC', c).map((s) => ({ ...s, porque: MOTIVOS[s.motivo] ?? s.motivo })),
    peso: uno('SELECT (SELECT coalesce(sum(length(datos)), 0) FROM archivo WHERE cuenta=?1) + (SELECT coalesce(sum(length(datos)), 0) FROM suelto WHERE cuenta=?1) n', c).n,
  };
}

/** `p` es lo pedido, sin la barra del principio: el panel puede estar en su propia dirección o adentro de otra. */
export async function panel(q, r, u, p, { json, manda, frenar }) {
  const da = (x, mas) => manda(200, JSON.stringify(x), undefined, mas);
  if (p === 'entrar' && q.method === 'POST') {
    // Pocos intentos por minuto: adivinar una contraseña así llevaría siglos.
    frenar(q, 'panel', 6); const d = await json(q); let email;
    if (d.token) { email = (await quien(d.token)).email; if (!config.admins.includes(email)) throw new Falla(403, 'Esa cuenta no puede entrar acá.'); }
    else { if (!esLaClave(d.usuario, d.clave)) throw new Falla(403, 'El usuario o la contraseña no son correctos.'); email = conClave(); }
    const id = azar(32); hace('DELETE FROM sesion WHERE vence<?', Date.now()); hace('INSERT INTO sesion VALUES(?, ?, ?)', id, email, Date.now() + 30 * 864e5);
    return da({}, { 'Set-Cookie': `tablero=${id}; Path=/; HttpOnly; Secure; SameSite=Strict; Max-Age=2592000` });
  }
  if (p === 'salir' && q.method === 'POST') { const k = galleta(q); if (k) hace('DELETE FROM sesion WHERE id=?', k); return da({}, { 'Set-Cookie': 'tablero=; Path=/; HttpOnly; Secure; SameSite=Strict; Max-Age=0' }); }
  if (q.method !== 'GET') throw new Falla(404, 'No existe.');
  if (p === 'api/sesion') return da({ google: config.google || null, clave: !!conClave(), yo: sesion(q)?.email.replace(/^usuario:([^:]+):.*/, '$1') ?? null });
  if (!p.startsWith('api/')) return archivo(p, manda);

  if (!sesion(q)) throw new Falla(401, 'Hay que entrar.');
  if (p === 'api/cuentas') return da({ cuentas: cuentas(), peso: uno('SELECT page_count * page_size n FROM pragma_page_count(), pragma_page_size()').n });
  const m = /^api\/([0-9a-f]{32})(?:\/(.+))?$/.exec(p); if (!m || !comparte(m[1])) throw new Falla(404, 'No existe, o no comparte sus registros.');
  const [, c, que] = m; if (!que) return da(cuenta(c));
  if (que === 'puntos') { const ids = (u.searchParams.get('v') ?? '').split(',').filter((x) => /^[0-9a-f]{24}$/.test(x)).slice(0, 60), tope = Math.min(3000, Math.max(20, Number(u.searchParams.get('tope')) || 160)); return da({ puntos: ids.map((x) => puntos(c, x, tope)) }); }
  let x = /^detalle\/([0-9a-f]{24})$/.exec(que); if (x) { const a = uno("SELECT datos FROM archivo WHERE cuenta=? AND viaje=? AND que='detalle'", c, x[1]); return a ? manda(200, a.datos, undefined, { 'Content-Encoding': 'gzip' }) : da({}); }
  const baja = (z, n) => manda(200, z, 'application/zip', { 'Content-Disposition': `attachment; filename="tablero_${n}.zip"` });
  x = /^registro\/([0-9a-f]{24})$/.exec(que); if (x) return baja(leerArchivo(c, x[1], 'registro'), x[1]);
  x = /^suelto\/([0-9a-f]{24,64})\/(\d{1,14})$/.exec(que); if (x) return baja(leerSuelto(c, x[1], Number(x[2])), `suelto_${x[2]}`);
  throw new Falla(404, 'No existe.');
}

/** La página y sus archivos. Los de assets/ llevan su resumen en el nombre: no cambian nunca. */
const listos = new Map();
function archivo(p, manda) {
  const n = /^(assets\/[\w.-]+)$/.exec(p)?.[1] ?? (p === '' ? 'panel.html' : null); if (!n) throw new Falla(404, 'No existe.');
  if (!listos.has(n)) { const f = new URL(n, CARPETA); if (n !== 'panel.html' && !(existsSync(new URL('assets/', CARPETA)) && readdirSync(new URL('assets/', CARPETA)).includes(n.slice(7)))) throw new Falla(404, 'No existe.'); if (!existsSync(f)) return manda(200, '<!doctype html><meta charset="utf-8"><title>Tablero</title>Falta armar el panel: npm run panel', TIPOS.html); listos.set(n, readFileSync(f)); }
  return manda(200, listos.get(n), TIPOS[n.split('.').at(-1)] ?? 'application/octet-stream', n === 'panel.html' ? SEGURA : { 'Cache-Control': 'public, max-age=31536000, immutable' });
}
