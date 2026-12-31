import { createHash } from 'node:crypto';
import { OAuth2Client } from 'google-auth-library';
import { config } from './config.js';
import { azar, hace, junto, todos, uno } from './base.js';

/** Un error para la app: el texto se muestra tal cual. */
export class Falla extends Error { constructor(codigo, texto, mas = {}) { super(texto); this.codigo = codigo; this.mas = mas; } }
const resumen = (x) => createHash('sha256').update(x).digest('hex'), google = new OAuth2Client();

/** De lo que firmó Google a quién es. Se comprueba la firma, que esté en fecha y que sea para esta app: si no, cualquiera entraría como otro. */
export async function quien(token) {
  if (config.prueba && token?.startsWith('prueba:')) { const [, sub, email] = token.split(':'); return { sub, email, nombre: sub }; }
  if (!config.google) throw new Falla(503, 'Las cuentas todavía no están habilitadas en el servidor.');
  let p; try { p = (await google.verifyIdToken({ idToken: String(token), audience: config.google })).getPayload(); } catch { throw new Falla(401, 'Google no confirmó esa cuenta. Probá de nuevo.'); }
  if (!p?.sub || !p.email || p.email_verified !== true) throw new Falla(401, 'Esa cuenta de Google no tiene el mail confirmado.');
  return { sub: p.sub, email: p.email.toLowerCase(), nombre: String(p.name ?? '').slice(0, 60) };
}

/** Entrar: si esa cuenta de Google ya es de alguien, es la misma; si no, empieza una nueva. Da la llave del celu, que se ve esta única vez. */
export function entrar(g, equipo) {
  return junto(() => {
    const t = Date.now(); let c = uno('SELECT cuenta FROM google WHERE sub=?', g.sub)?.cuenta;
    if (!c) {
      if (uno('SELECT count(*) n FROM cuenta').n >= config.maxCuentas) throw new Falla(403, 'Por ahora no se aceptan cuentas nuevas.');
      c = azar(); hace('INSERT INTO cuenta(id, creada) VALUES(?, ?)', c, t); hace('INSERT INTO google VALUES(?, ?, ?, ?, ?)', g.sub, c, g.email, g.nombre, t);
    } else hace('UPDATE google SET email=?, nombre=? WHERE sub=?', g.email, g.nombre, g.sub);
    const llave = azar(32), id = azar(); hace('INSERT INTO equipo VALUES(?, ?, ?, ?, ?, ?, ?)', id, c, resumen(llave), String(equipo?.nombre ?? 'Celu').slice(0, 60), String(equipo?.version ?? '').slice(0, 20), t, t);
    return { llave, equipo: id, cuenta: c };
  });
}
export function deLlave(cabecera) {
  const k = /^Bearer ([0-9a-f]{64})$/.exec(cabecera ?? '')?.[1], e = k && uno('SELECT * FROM equipo WHERE llave=?', resumen(k));
  if (!e) throw new Falla(401, 'Hay que volver a entrar con Google.');
  if (Date.now() - e.visto > 60_000) hace('UPDATE equipo SET visto=? WHERE id=?', Date.now(), e.id); return e;
}
export const verCuenta = (e) => ({
  rastro: !!uno('SELECT rastro FROM cuenta WHERE id=?', e.cuenta).rastro,
  comparte: !!uno('SELECT comparte FROM cuenta WHERE id=?', e.cuenta).comparte, googles: todos('SELECT sub, email, nombre FROM google WHERE cuenta=? ORDER BY agregado', e.cuenta),
  equipos: todos('SELECT id, nombre, version, visto FROM equipo WHERE cuenta=? ORDER BY visto DESC', e.cuenta).map((x) => ({ ...x, este: x.id === e.id })),
});

/** Suma otra cuenta de Google. Si esa ya tenía viajes propios, se juntan acá: quedan las dos adentro de la misma. */
export function vincular(e, g, juntar) {
  return junto(() => {
    const otra = uno('SELECT cuenta FROM google WHERE sub=?', g.sub)?.cuenta; if (otra === e.cuenta) return;
    if (!otra) return void hace('INSERT INTO google VALUES(?, ?, ?, ?, ?)', g.sub, e.cuenta, g.email, g.nombre, Date.now());
    const n = uno("SELECT count(*) n FROM objeto WHERE cuenta=? AND tipo='viaje' AND borrado=0", otra).n;
    if (!juntar) throw new Falla(409, `${g.email} ya tiene su propia cuenta de Tablero, con ${n} ${n === 1 ? 'viaje' : 'viajes'}.`, { juntar: true });
    for (const o of todos('SELECT * FROM objeto WHERE cuenta=? ORDER BY rev', otra)) {
      if (uno('SELECT 1 FROM objeto WHERE cuenta=? AND tipo=? AND uid=?', e.cuenta, o.tipo, o.uid)) continue;
      const r = uno('UPDATE cuenta SET rev=rev+1 WHERE id=? RETURNING rev', e.cuenta).rev; hace('UPDATE objeto SET cuenta=?, rev=? WHERE cuenta=? AND tipo=? AND uid=?', e.cuenta, r, otra, o.tipo, o.uid);
    }
    hace('UPDATE OR IGNORE archivo SET cuenta=? WHERE cuenta=?', e.cuenta, otra); hace('UPDATE OR IGNORE suelto SET cuenta=? WHERE cuenta=?', e.cuenta, otra); hace('UPDATE google SET cuenta=? WHERE cuenta=?', e.cuenta, otra);
    // El rastro, sólo si en ésta también se aceptó: si no, se borra con la otra cuenta.
    if (uno('SELECT rastro FROM cuenta WHERE id=?', e.cuenta).rastro) hace('UPDATE OR IGNORE rastro SET cuenta=? WHERE cuenta=?', e.cuenta, otra);
    // Los celus de la otra bajan todo de nuevo: sus números de cambio eran de la cuenta vieja.
    hace('UPDATE equipo SET cuenta=? WHERE cuenta=?', e.cuenta, otra); hace('DELETE FROM cuenta WHERE id=?', otra);
  });
}
export function desvincular(e, sub) {
  if (uno('SELECT count(*) n FROM google WHERE cuenta=?', e.cuenta).n <= 1) throw new Falla(409, 'Es la única cuenta de Google: sin ella no podrías volver a entrar.');
  hace('DELETE FROM google WHERE sub=? AND cuenta=?', sub, e.cuenta);
}
export const sacarEquipo = (e, id) => hace('DELETE FROM equipo WHERE id=? AND cuenta=?', id, e.cuenta);
export const compartir = (e, si) => junto(() => { hace('UPDATE cuenta SET comparte=? WHERE id=?', si ? 1 : 0, e.cuenta); if (!si) { hace("DELETE FROM archivo WHERE cuenta=? AND que='registro'", e.cuenta); hace('DELETE FROM suelto WHERE cuenta=?', e.cuenta); } });
/** Sincronizar el rastro es aparte de sincronizar los viajes y de compartir los registros. Al apagarlo se borra de acá; en cada celu queda el suyo. */
export const ponerRastro = (e, si) => junto(() => { hace('UPDATE cuenta SET rastro=? WHERE id=?', si ? 1 : 0, e.cuenta); if (!si) hace('DELETE FROM rastro WHERE cuenta=?', e.cuenta); });
/** Lo borra de acá y, cuando se enteren, de todos los celus. */
export const olvidarRastro = (e) => junto(() => { hace('UPDATE cuenta SET rastroDesde=? WHERE id=?', Date.now(), e.cuenta); hace('DELETE FROM rastro WHERE cuenta=?', e.cuenta); });
export const borrarCuenta = (e) => hace('DELETE FROM cuenta WHERE id=?', e.cuenta);
