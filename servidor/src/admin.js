import { config } from './config.js';
import { azar, hace, todos, uno } from './base.js';
import { Falla, quien } from './cuentas.js';
import { MOTIVOS, leerArchivo, leerSuelto } from './sincro.js';

/*
 * Para mejorar la app: qué versión usa cada uno y los registros completos de sus viajes. Sólo se ven las cuentas que
 * aceptaron compartir; de las demás, nada más que cuántas hay. Entra sólo quien está en ADMINS, con Google.
 */
const galleta = (q) => /(?:^|; )tablero=([0-9a-f]{64})/.exec(q.headers.cookie ?? '')?.[1];
const sesion = (q) => { const k = galleta(q), s = k && uno('SELECT * FROM sesion WHERE id=? AND vence>?', k, Date.now()); return s && config.admins.includes(s.email) ? s : null; };
const h = (x) => String(x ?? '').replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`), f = (t) => (t ? new Date(t).toLocaleString('es-AR', { timeZone: 'America/Argentina/Buenos_Aires', dateStyle: 'short', timeStyle: 'short' }) : '--');
const pagina = (t, c, mas = '') => `<!doctype html><html lang="es"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>${t}</title><style>body{background:#0E0F11;color:#F2F4F5;font:16px/1.5 system-ui;margin:0 auto;max-width:900px;padding:32px 20px}h1{font-size:30px}h2{margin-top:36px;border-top:1px solid #24272B;padding-top:22px}table{width:100%;border-collapse:collapse}td,th{padding:9px 10px 9px 0;border-bottom:1px solid #24272B;text-align:left;font-variant-numeric:tabular-nums}th{color:#979EA6;font-weight:500}a{color:#2EC4D6}p{color:#979EA6}</style>${mas}<body>${c}</html>`;

const sueltos = (id) => { const l = todos('SELECT de, inicio, motivo, equipo FROM suelto WHERE cuenta=? ORDER BY inicio DESC LIMIT 100', id); return l.length ? `<h3>No quedaron guardados</h3><table><tr><th>Empezó<th>Por qué<th>Celu<th>Registro</tr>${l.map((s) => `<tr><td>${f(s.inicio)}<td>${h(MOTIVOS[s.motivo] ?? s.motivo)}<td>${h(s.equipo)}<td><a href="/admin/suelto/${id}/${s.de}/${s.inicio}">Bajar</a></tr>`).join('')}</table>` : ''; };

export async function admin(q, r, u, { json, manda }) {
  const html = (c, mas) => manda(200, pagina('Tablero', c, mas), 'text/html; charset=utf-8', { 'Content-Security-Policy': "default-src 'none'; style-src 'unsafe-inline' https://accounts.google.com; script-src 'self' https://accounts.google.com/gsi/client; frame-src https://accounts.google.com; connect-src 'self' https://accounts.google.com; img-src https:; frame-ancestors 'none'", 'Referrer-Policy': 'strict-origin-when-cross-origin' });
  if (u.pathname === '/admin/entrar.js') return manda(200, `window.entro = async (x) => { const r = await fetch('/admin/entrar', { method: 'POST', body: JSON.stringify({ token: x.credential }) }); r.ok ? location.replace('/admin') : (document.querySelector('#e').textContent = (await r.json()).error); };`, 'text/javascript');
  if (u.pathname === '/admin/entrar' && q.method === 'POST') {
    const g = await quien((await json(q)).token); if (!config.admins.includes(g.email)) throw new Falla(403, 'Esa cuenta no puede entrar acá.');
    const id = azar(32); hace('DELETE FROM sesion WHERE vence<?', Date.now()); hace('INSERT INTO sesion VALUES(?, ?, ?)', id, g.email, Date.now() + 30 * 864e5);
    return manda(200, '{}', undefined, { 'Set-Cookie': `tablero=${id}; Path=/admin; HttpOnly; Secure; SameSite=Strict; Max-Age=2592000` });
  }
  if (!sesion(q)) return html(config.google ? `<h1>Tablero</h1><div id="g_id_onload" data-client_id="${h(config.google)}" data-callback="entro"></div><div class="g_id_signin" data-theme="filled_black" data-locale="es"></div><p id="e"></p>` : '<h1>Tablero</h1><p>Falta configurar el ingreso con Google.</p>', '<script src="/admin/entrar.js"></script><script src="https://accounts.google.com/gsi/client" async></script>');
  const a = /^\/admin\/registro\/([0-9a-f]{32})\/([0-9a-f]{24})$/.exec(u.pathname), comparte = (c) => uno('SELECT 1 FROM cuenta WHERE id=? AND comparte=1', c);
  if (a) { if (!comparte(a[1])) throw new Falla(404, 'No existe.'); return manda(200, leerArchivo(a[1], a[2], 'registro'), 'application/zip', { 'Content-Disposition': `attachment; filename="tablero_${a[2]}.zip"` }); }
  const b = /^\/admin\/suelto\/([0-9a-f]{32})\/([0-9a-f]{24,64})\/(\d{1,14})$/.exec(u.pathname);
  if (b) { if (!comparte(b[1])) throw new Falla(404, 'No existe.'); return manda(200, leerSuelto(b[1], b[2], Number(b[3])), 'application/zip', { 'Content-Disposition': `attachment; filename="tablero_suelto_${b[3]}.zip"` }); }
  const n = uno('SELECT count(*) n, coalesce(sum(comparte), 0) s FROM cuenta');
  html(`<h1>Tablero</h1><p>${n.n} cuentas, ${n.s} comparten sus registros.</p>` + todos('SELECT id FROM cuenta WHERE comparte=1 ORDER BY creada').map(({ id }) => `<h2>${todos('SELECT email FROM google WHERE cuenta=?', id).map((x) => h(x.email)).join(', ')}</h2>
    <p>${todos('SELECT nombre, version, visto FROM equipo WHERE cuenta=? ORDER BY visto DESC', id).map((x) => `${h(x.nombre)}, versión ${h(x.version)}, visto ${f(x.visto)}`).join('<br>')}</p>
    <table><tr><th>Viaje<th>km<th>Empezó por<th>Celu<th>Registro</tr>${todos(`SELECT o.uid, o.datos, a.subido FROM objeto o LEFT JOIN archivo a ON a.cuenta=o.cuenta AND a.viaje=o.uid AND a.que='registro' WHERE o.cuenta=? AND o.tipo='viaje' AND o.borrado=0 ORDER BY o.desde DESC LIMIT 100`, id).map((o) => { const d = JSON.parse(o.datos); return `<tr><td>${f(d.inicio)}<td>${h(Number(d.km ?? 0).toFixed(1))}<td>${h(d.origen)}<td>${h(d.equipo)}<td>${o.subido ? `<a href="/admin/registro/${id}/${o.uid}">Bajar</a>` : '--'}</tr>`; }).join('')}</table>${sueltos(id)}`).join(''));
}
