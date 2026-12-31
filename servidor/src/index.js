import { createServer } from 'node:http';
import { gunzipSync } from 'node:zlib';
import { config } from './config.js';
import { Falla, borrarCuenta, compartir, deLlave, desvincular, entrar, olvidarRastro, ponerRastro, quien, sacarEquipo, verCuenta, vincular } from './cuentas.js';
import { bajarRastro, guardarArchivo, guardarRastro, guardarSuelto, leerArchivo, limpiarSueltos, sincronizar, soltar, vivo } from './sincro.js';
import { panel } from './panel.js';
import { PAGINAS } from './paginas.js';

const MAX = 12e6;
function cuerpo(q, max = MAX) { return new Promise((bien, mal) => { const l = []; let n = 0; q.on('data', (x) => { n += x.length; if (n > max) { l.length = 0; mal(new Falla(413, 'Es demasiado grande.')); } else l.push(x); }); q.on('end', () => bien(Buffer.concat(l))); q.on('error', mal); }); }
const json = async (q) => { const b = await cuerpo(q); try { return JSON.parse((q.headers['content-encoding'] === 'gzip' ? gunzipSync(b, { maxOutputLength: 30e6 }) : b).toString() || '{}'); } catch { throw new Falla(400, 'Pedido mal armado.'); } };

/** Cuántos pedidos por minuto acepta de cada dirección: entrar, pocos. */
const cuenta = new Map(); setInterval(() => cuenta.clear(), 60_000).unref();
function frenar(q, clave, max) { const k = `${clave} ${q.headers['x-forwarded-for']?.split(',').at(-1).trim() ?? q.socket.remoteAddress}`, n = (cuenta.get(k) ?? 0) + 1; cuenta.set(k, n); if (n > max && !config.prueba) throw new Falla(429, 'Demasiados pedidos. Esperá un minuto.'); }

const RUTAS = {
  'GET /api/hola': () => ({ google: config.google || null, version: 1 }),
  'POST /api/entrar': async (q) => { frenar(q, 'entrar', 10); const d = await json(q); return entrar(await quien(d.token), d.equipo); },
  'GET /api/cuenta': (q, e) => verCuenta(e),
  'POST /api/vincular': async (q, e) => { frenar(q, 'entrar', 10); const d = await json(q); vincular(e, await quien(d.token), !!d.juntar); return verCuenta(deLlave(q.headers.authorization)); },
  'POST /api/desvincular': async (q, e) => { desvincular(e, (await json(q)).sub); return verCuenta(e); },
  'POST /api/equipo/sacar': async (q, e) => { sacarEquipo(e, (await json(q)).id); return {}; },
  'POST /api/compartir': async (q, e) => { compartir(e, !!(await json(q)).si); return verCuenta(e); },
  'POST /api/rastro': async (q, e) => { ponerRastro(e, !!(await json(q)).si); return verCuenta(e); },
  'POST /api/rastro/olvidar': (q, e) => { olvidarRastro(e); return {}; },
  'POST /api/rastro/bajar': async (q, e) => bajarRastro(e, await json(q)),
  'POST /api/borrar': (q, e) => { borrarCuenta(e); return {}; },
  'POST /api/sincronizar': async (q, e) => sincronizar(e, await json(q)),
  'POST /api/soltar': async (q, e) => { soltar(e, (await json(q)).viaje); return {}; },
  'POST /api/vivo': async (q, e) => vivo(e, await json(q)),
};
const ABIERTAS = new Set(['GET /api/hola', 'POST /api/entrar']);

export const servidor = createServer(async (q, r) => {
  const u = new URL(q.url, 'http://x'), manda = (c, t, tipo = 'application/json; charset=utf-8', mas = {}) => { r.writeHead(c, { 'Content-Type': tipo, 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff', ...mas }); r.end(t); };
  try {
    frenar(q, 'todo', 600);
    // El panel, en su dirección o, sin una, en /admin/. Desde la suya no se llega a nada más.
    if (config.panel && q.headers.host?.toLowerCase() === config.panel) return await panel(q, r, u, u.pathname.slice(1), { json, manda, frenar });
    if (u.pathname === '/admin' || u.pathname.startsWith('/admin/')) return config.panel ? manda(301, '', 'text/plain', { Location: `https://${config.panel}/` }) : u.pathname === '/admin' ? manda(301, '', 'text/plain', { Location: '/admin/' }) : await panel(q, r, u, u.pathname.slice(7), { json, manda, frenar });
    if (q.method === 'GET' && Object.hasOwn(PAGINAS, u.pathname)) return manda(200, PAGINAS[u.pathname], 'text/html; charset=utf-8', { 'Content-Security-Policy': "default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'none'", 'Cache-Control': 'public, max-age=600' });
    const k = `${q.method} ${u.pathname}`, f = RUTAS[k];
    if (f) return manda(200, JSON.stringify(await f(q, ABIERTAS.has(k) ? null : deLlave(q.headers.authorization)) ?? {}));
    const a = /^\/api\/viaje\/([0-9a-f]{24})\/(puntos|registro|detalle)$/.exec(u.pathname);
    if (a) { const e = deLlave(q.headers.authorization); if (q.method === 'PUT') { guardarArchivo(e, a[1], a[2], await cuerpo(q)); return manda(200, '{}'); } if (q.method === 'GET') return manda(200, leerArchivo(e.cuenta, a[1], a[2]), 'application/octet-stream'); }
    const s = q.method === 'PUT' && /^\/api\/suelto\/(\d{12,14})\/([a-z-]{3,20})$/.exec(u.pathname);
    if (s) { guardarSuelto(deLlave(q.headers.authorization), Number(s[1]), s[2], await cuerpo(q)); return manda(200, '{}'); }
    const z = q.method === 'PUT' && /^\/api\/rastro\/(\d{5})$/.exec(u.pathname);
    if (z) { guardarRastro(deLlave(q.headers.authorization), Number(z[1]), await cuerpo(q)); return manda(200, '{}'); }
    throw new Falla(404, 'No existe.');
  } catch (e) {
    if (!(e instanceof Falla)) console.error(new Date().toISOString(), q.method, u.pathname, e);
    if (!r.headersSent) manda(e.codigo ?? 500, JSON.stringify({ error: e instanceof Falla ? e.message : 'El servidor tuvo un problema.', ...e.mas }), undefined, e.codigo === 413 ? { Connection: 'close' } : {});
  }
});
limpiarSueltos(); setInterval(limpiarSueltos, 864e5).unref();
servidor.listen(config.puerto, '127.0.0.1', () => console.log(`Tablero, en el ${servidor.address().port}${config.google ? '' : '. Falta GOOGLE_CLIENTE: nadie puede entrar'}`));
for (const s of ['SIGTERM', 'SIGINT']) process.on(s, () => servidor.close(() => process.exit(0)));
