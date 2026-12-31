import test, { after, before } from 'node:test';
import a from 'node:assert/strict';
import { mkdtempSync, rmSync } from 'node:fs';
import { gzipSync } from 'node:zlib';
const D = mkdtempSync('/tmp/tablero-'); Object.assign(process.env, { NODE_ENV: 'test', PUERTO: '0', DATOS: D, ADMINS: 'jefe@x.com', MAX_CUENTAS: '7' });
const { servidor } = await import('../src/index.js'); let B;
before(async () => { if (!servidor.listening) await new Promise((r) => servidor.once('listening', r)); B = `http://127.0.0.1:${servidor.address().port}`; }); after(() => { servidor.close(); servidor.closeAllConnections(); rmSync(D, { recursive: true }); });
const pide = async (m, p, k, d, crudo) => { const r = await fetch(B + p, { method: m, headers: { ...(k && { Authorization: `Bearer ${k}` }) }, body: crudo ?? (d && JSON.stringify(d)) }); return { c: r.status, d: r.headers.get('content-type').includes('json') ? await r.json() : Buffer.from(await r.arrayBuffer()), h: r.headers }; };
const entra = async (sub, nombre = 'Celu') => (await pide('POST', '/api/entrar', null, { token: `prueba:${sub}:${sub}@x.com`, equipo: { nombre, version: '3.3' } })).d.llave;
const uid = (n) => String(n).padStart(24, '0'), v = (n, inicio, fin, mas = {}) => ({ tipo: 'viaje', uid: uid(n), cambiado: Date.now() - 1000 + n, datos: { inicio, fin, km: 10, ...mas } }), H = 3600_000, sinc = async (k, d) => (await pide('POST', '/api/sincronizar', k, d)).d;
/** El panel, con la sesión de quien administra. */
async function elPanel() {
  const g = (await pide('POST', '/admin/entrar', null, { token: 'prueba:jefe:jefe@x.com' })).h.get('set-cookie').split(';')[0], ver = async (p) => { const r = await fetch(`${B}/admin/api/${p}`, { headers: { cookie: g } }), t = await r.text(); let d; try { d = JSON.parse(t); } catch { d = null; } return { c: r.status, t, d }; };
  return { ver, id: (await ver('cuentas')).d.cuentas.find((x) => x.mails.includes('jefe@x.com')).id };
}

test('sin llave no se ve nada', async () => { for (const [m, p] of [['GET', '/api/cuenta'], ['POST', '/api/sincronizar'], ['GET', `/api/viaje/${uid(1)}/puntos`], ['POST', '/api/borrar']]) a.equal((await pide(m, p)).c, 401, p); a.equal((await pide('GET', '/api/cuenta', 'f'.repeat(64))).c, 401); a.equal((await pide('GET', '/api/nada')).c, 404); });
test('las páginas públicas', async () => { for (const [p, t] of [['/', /optativo/], ['/privacidad', /Borrar la cuenta/], ['/condiciones', /como está/]]) { const r = await fetch(B + p); a.equal(r.status, 200); a.match(await r.text(), t); } });
test('lo de un celu llega al otro, y no a otra cuenta', async () => {
  const A = await entra('ana', 'POCO'), A2 = await entra('ana', 'Redmi'), O = await entra('otro'); const r = await sinc(A, { cambios: [{ tipo: 'auto', uid: uid(9), cambiado: 5, datos: { nombre: 'Rampage' } }, v(1, H, 2 * H)] }); a.equal(r.tomados.length, 2); a.equal(r.equipos, 2);
  const s = await sinc(A2, {}); a.deepEqual(s.cambios.map((x) => x.tipo), ['auto', 'viaje']); a.equal(s.cambios[1].datos.km, 10); a.equal((await sinc(A2, { desde: s.rev, cuenta: s.cuenta })).cambios.length, 0); a.equal((await sinc(O, {})).cambios.length, 0);
  const z = gzipSync('hola'); a.equal((await pide('PUT', `/api/viaje/${uid(1)}/puntos`, A, null, z)).c, 200); a.deepEqual((await pide('GET', `/api/viaje/${uid(1)}/puntos`, A2)).d, z); a.equal((await pide('GET', `/api/viaje/${uid(1)}/puntos`, O)).c, 404); a.equal((await pide('PUT', `/api/viaje/${uid(1)}/puntos`, O, null, z)).c, 404);
  // Gana el cambio más nuevo; lo borrado no vuelve.
  const t = Date.now(); await sinc(A, { cambios: [{ tipo: 'auto', uid: uid(9), cambiado: t, datos: { nombre: 'Nueva' } }] }); await sinc(A2, { cambios: [{ tipo: 'auto', uid: uid(9), cambiado: t - 500, datos: { nombre: 'Vieja' } }] }); a.equal((await sinc(A2, {})).cambios.find((x) => x.tipo === 'auto').datos.nombre, 'Nueva');
  await sinc(A, { cambios: [{ tipo: 'viaje', uid: uid(1), cambiado: t, borrado: true }] }); await sinc(A2, { cambios: [{ ...v(1, H, 2 * H), cambiado: t + 5000 }] }); a.equal((await sinc(A2, {})).cambios.find((x) => x.uid === uid(1)).borrado, true); a.equal((await pide('GET', `/api/viaje/${uid(1)}/puntos`, A)).c, 404);
  // Un celu con la hora adelantada un año no gana para siempre.
  await sinc(A, { cambios: [{ tipo: 'auto', uid: uid(8), cambiado: t + 365 * 24 * H, datos: { nombre: 'x' } }] }); a.ok((await sinc(A, {})).cambios.find((x) => x.uid === uid(8)).cambiado < t + 2 * H);
});
test('dos viajes a la vez son un conflicto hasta que se borra uno', async () => {
  const k = await entra('bea'), k2 = await entra('bea'); await sinc(k, { cambios: [v(1, 10 * H, 11 * H), v(2, 11 * H, 12 * H)] }); a.deepEqual((await sinc(k2, { cambios: [v(3, 10.5 * H, 10.9 * H)] })).conflictos, [[uid(1), uid(3)]]);
  a.deepEqual((await sinc(k, { cambios: [{ tipo: 'viaje', uid: uid(3), cambiado: Date.now(), borrado: true }] })).conflictos, []);
});
test('graba uno solo: el que tiene Android Auto', async () => {
  const [x, y] = [await entra('caro', 'POCO'), await entra('caro', 'Redmi')], en = (k, d) => pide('POST', '/api/vivo', k, d).then((r) => r.d), L = { lat: -31.4, lon: -64.2 };
  a.ok((await en(y, { viaje: uid(1), desde: 1000, origen: 'OBD', ...L })).manda); a.ok((await en(x, { viaje: uid(2), desde: 5000, origen: 'AUTO', ...L })).manda); await en(y, { viaje: uid(1), desde: 1000, origen: 'OBD', ...L }); await en(x, { viaje: uid(2), desde: 5000, origen: 'AUTO', ...L });
  const r = await en(y, { viaje: uid(1), desde: 1000, origen: 'OBD', ...L }); a.deepEqual(r, { manda: false, otro: 'POCO', desde: 5000 }); a.ok((await en(x, { viaje: uid(2), desde: 5000, origen: 'AUTO', ...L })).manda);
  // El que cedió pregunta si el otro sigue; cuando el otro termina, vuelve a poder.
  a.equal((await en(y, L)).manda, false); await en(x, { fin: true }); a.ok((await en(y, L)).manda);
});
test('en dos autos distintos siguen los dos', async () => { const [x, y] = [await entra('dani'), await entra('dani')], en = (k, d) => pide('POST', '/api/vivo', k, d).then((r) => r.d); for (let i = 0; i < 4; i++) { a.ok((await en(x, { viaje: uid(1), desde: 1, origen: 'AUTO', lat: -31.4, lon: -64.2 })).manda); a.ok((await en(y, { viaje: uid(2), desde: 2, origen: 'OBD', lat: -31.5, lon: -64.2 })).manda); } });
test('dos cuentas de Google en una', async () => {
  const k = await entra('eva'), f = await entra('fede'); await sinc(f, { cambios: [v(7, H, 2 * H)] }); a.equal((await pide('POST', '/api/vincular', k, { token: 'prueba:trabajo:t@x.com' })).d.googles.length, 2); const t = await entra('trabajo'); a.equal((await pide('GET', '/api/cuenta', t)).d.equipos.length, 2);
  const c = await pide('POST', '/api/vincular', k, { token: 'prueba:fede:fede@x.com' }); a.equal(c.c, 409); a.ok(c.d.juntar); a.equal((await pide('POST', '/api/vincular', k, { token: 'prueba:fede:fede@x.com', juntar: true })).d.googles.length, 3); a.equal((await sinc(k, {})).cambios.length, 1); a.equal((await sinc(f, { desde: 1, cuenta: 'vieja' })).cambios.length, 1);
  for (const s of ['eva', 'fede']) await pide('POST', '/api/desvincular', k, { sub: s }); a.equal((await pide('POST', '/api/desvincular', k, { sub: 'trabajo' })).c, 409);
});
test('los registros, sólo con permiso', async () => {
  { const k = await entra('jefe'); await sinc(k, { cambios: [v(2, 5 * H, 6 * H)] }); a.equal((await pide('PUT', `/api/viaje/${uid(2)}/detalle`, k, null, Buffer.from('gz'))).c, 200); a.equal((await pide('GET', `/api/viaje/${uid(2)}/detalle`, k)).d.toString(), 'gz'); a.equal((await pide('GET', `/api/viaje/${uid(3)}/detalle`, k)).c, 404); }
  const k = await entra('jefe'), z = Buffer.from('PK'); await sinc(k, { cambios: [v(1, H, 2 * H)] }); a.equal((await pide('PUT', `/api/viaje/${uid(1)}/registro`, k, null, z)).c, 403); await pide('POST', '/api/compartir', k, { si: true }); a.equal((await pide('PUT', `/api/viaje/${uid(1)}/registro`, k, null, z)).c, 200);
  a.equal((await pide('GET', '/admin/')).c, 200); { const { config } = await import('../src/config.js'), http = await import('node:http'), con = (host, path) => new Promise((si) => http.get({ host: '127.0.0.1', port: servidor.address().port, path, headers: { host } }, (r) => { r.resume(); si([r.statusCode, r.headers.location]); })); config.panel = 'admin.x.com'; a.deepEqual(await con('admin.x.com', '/api/sesion'), [200, undefined]); a.equal((await con('admin.x.com', '/api/cuentas'))[0], 401); a.equal((await con('admin.x.com', '/api/hola'))[0], 401); a.equal((await con('admin.x.com', '/privacidad'))[0], 404); a.deepEqual(await con('x.com', '/admin'), [301, 'https://admin.x.com/']); a.deepEqual(await con('x.com', '/admin/api/cuentas'), [301, 'https://admin.x.com/']); config.panel = ''; }
  a.equal((await pide('GET', '/admin/api/sesion')).d.yo, null); a.equal((await pide('GET', '/admin/api/cuentas')).c, 401); a.equal((await pide('GET', '/admin/assets/..%2f..%2fpackage.json')).c, 404); a.equal((await pide('POST', '/admin/entrar', null, { token: 'prueba:ana:ana@x.com' })).c, 403);
  // Con usuario y contraseña: la huella, y no la contraseña, es lo que está guardado.
  { const { config } = await import('../src/config.js'), { scryptSync } = await import('node:crypto'), prueba = 'una-de-prueba', entrar = (usuario, clave) => pide('POST', '/admin/entrar', null, { usuario, clave }); a.equal((await entrar('', '')).c, 403, 'sin configurar no se entra con nada'); config.usuario = 'quien'; config.clave = `aabb.${scryptSync(prueba, Buffer.from('aabb', 'hex'), 32).toString('hex')}`;
    for (const [u, c] of [['quien', 'otra'], ['otro', prueba], ['quien', ''], ['quien', null], ['quien', { a: 1 }]]) a.equal((await entrar(u, c)).c, 403); const r = await entrar(' Quien ', prueba); a.equal(r.c, 200); const g = r.h.get('set-cookie').split(';')[0], yo = async () => (await (await fetch(`${B}/admin/api/sesion`, { headers: { cookie: g } })).json()).yo; a.equal(await yo(), 'quien'); config.clave = config.clave.replace(/..$/, '00'); a.equal(await yo(), null, 'al cambiar la contraseña, la sesión de antes no vale'); config.usuario = config.clave = ''; }
  const { ver, id } = await elPanel(), otra = (await ver('cuentas')).d.cuentas.find((x) => x.mails[0] === 'ana@x.com'); a.equal(otra.viajes, undefined, 'de quien no comparte, nada de sus viajes'); a.equal((await ver(otra.id)).c, 404); a.equal((await ver(`${otra.id}/puntos?v=${uid(1)}`)).c, 404);
  await sinc(k, { version: '9.9' }); const d = (await ver(id)).d; a.ok(d.celus.some((x) => x.version === '9.9'), 'la versión se pone al día'); a.equal(d.viajes.find((x) => x.id === uid(1)).registro, true); a.equal((await ver(`${id}/registro/${uid(1)}`)).t, 'PK'); a.deepEqual((await ver(`${id}/detalle/${uid(3)}`)).d, {});
  await pide('PUT', `/api/viaje/${uid(1)}/puntos`, k, null, gzipSync(Array.from({ length: 500 }, (_, i) => `${i},-31.${i},-64.2,50,,60,,`).join('\n'))); const p = (await ver(`${id}/puntos?v=${uid(1)},${uid(2)}&tope=100`)).d.puntos; a.equal(p.length, 2); a.ok(p[0].length <= 102 && p[0].length > 90); a.deepEqual(p[0][0], [0, -31, -64.2, 50, null]); a.equal(p[1].length, 0);
  await pide('POST', '/api/compartir', k, { si: false }); a.equal((await ver(`${id}/registro/${uid(1)}`)).c, 404);
});
test('los registros de viajes que no quedaron', async () => {
  const k = await entra('jefe'), z = Buffer.from('PKs'), sube = (m, t = 1_798_000_000_000) => pide('PUT', `/api/suelto/${t}/${m}`, k, null, z); a.equal((await sube('corto')).c, 403); await pide('POST', '/api/compartir', k, { si: true }); a.equal((await sube('corto')).c, 200); a.equal((await sube('corto')).c, 200); a.equal((await sube('cualquiera')).c, 400); a.equal((await pide('PUT', '/api/suelto/1798000000000/corto', null, null, z)).c, 401);
  await sinc(k, { cambios: [v(31, 50 * H, 51 * H)] }); await pide('PUT', `/api/viaje/${uid(31)}/registro`, k, null, Buffer.from('PKr')); a.equal((await pide('POST', '/api/soltar', k, { viaje: uid(31) })).c, 200); await sinc(k, { cambios: [{ tipo: 'viaje', uid: uid(31), cambiado: Date.now() + 1000, borrado: true }] });
  const { ver, id } = await elPanel(), l = (await ver(id)).d.sueltos; a.deepEqual(l.map((x) => x.porque).sort(), ['Menos de 500 m', 'Se eligió el de otro celu']); const url = (x) => `${id}/suelto/${x.de}/${x.inicio}`; a.deepEqual((await Promise.all(l.map((x) => ver(url(x))))).map((x) => x.t).sort(), ['PKr', 'PKs']); a.equal((await pide('GET', `/admin/api/${url(l[0])}`)).c, 401);
  await pide('POST', '/api/compartir', k, { si: false }); a.equal((await ver(url(l[0]))).c, 404); await pide('POST', '/api/compartir', k, { si: true }); a.equal((await ver(url(l[0]))).c, 404); await pide('POST', '/api/compartir', k, { si: false });
});
test('tope de cuentas, pedidos raros y borrar todo', async () => {
  a.equal((await pide('POST', '/api/entrar', null, { token: 'prueba:septima:s@x.com' })).c, 403); const k = await entra('ana'); a.equal((await pide('POST', '/api/sincronizar', k, { cambios: [{ tipo: 'otro', uid: uid(1) }] })).c, 400); a.equal((await pide('POST', '/api/sincronizar', k, null, '{mal')).c, 400); a.equal((await pide('POST', '/api/sincronizar', k, null, Buffer.alloc(13e6))).c, 413);
  a.equal((await pide('POST', '/api/borrar', k)).c, 200); a.equal((await pide('GET', '/api/cuenta', k)).c, 401); const n = await entra('ana'); a.equal((await sinc(n, {})).cambios.length, 0);
});
test('el rastro, sólo si se acepta aparte, y el panel no lo muestra', async () => {
  const A = await entra('jefe', 'X7'), A2 = await entra('jefe', 'S24'), O = await entra('ana'), z = gzipSync('p,1,2,3,,'), sube = (k, dia = 20800) => pide('PUT', `/api/rastro/${dia}`, k, null, z), baja = async (k, desde = 0) => (await pide('POST', '/api/rastro/bajar', k, { desde })).d.dias;
  a.equal((await pide('PUT', '/api/rastro/20800', null, null, z)).c, 401); a.equal((await sube(A)).c, 403, 'con cuenta no alcanza'); a.equal((await pide('POST', '/api/rastro', A, { si: true })).d.rastro, true); a.equal((await sube(A)).c, 200); a.equal((await sube(A, 20801)).c, 200); a.equal((await sinc(A2, {})).rastro, 1);
  const l = await baja(A2); a.deepEqual(l.map((x) => [x.nombre, x.dia]), [['X7', 20800], ['X7', 20801]]); a.deepEqual(Buffer.from(l[0].datos, 'base64'), z); a.equal((await baja(A)).length, 0, 'el suyo no vuelve'); a.equal((await baja(O)).length, 0); a.equal((await sube(O)).c, 403); a.equal((await baja(A2, l[1].subido)).length, 0); await sube(A); a.deepEqual((await baja(A2, l[1].subido)).map((x) => x.dia), [20800]);
  await pide('POST', '/api/compartir', A, { si: true }); const { ver, id } = await elPanel(), t = (await ver(id)).t; a.ok(!t.includes('rastro')); a.equal((await ver(`${id}/rastro`)).c, 404); await pide('POST', '/api/compartir', A, { si: false });
  const n = Date.now(); await pide('POST', '/api/rastro/olvidar', A2); a.equal((await baja(A2)).length, 0); a.ok((await sinc(A, {})).rastroDesde >= n); await sube(A); await pide('POST', '/api/rastro', A2, { si: false }); a.equal((await baja(A2)).length, 0); a.equal((await sube(A)).c, 403);
});
