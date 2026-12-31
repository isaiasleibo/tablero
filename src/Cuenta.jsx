import { useEffect, useState } from 'react';
import { Boton, Explica, Fila, FilaLlave, Lista, Pagina, Pregunta, usarAndar } from './piezas.jsx';
import { dia, duracion, hora, num } from './lib/formato.js';
import { tablero } from './lib/puente.js';

const cuando = (t) => (!t ? 'Todavía no' : Date.now() - t < 60_000 ? 'Recién' : `${dia(t)}, ${hora(t)}`);
/** La cuenta es optativa: sin ella la app anda igual y todo queda en el celu. */
export function Cuenta({ f }) {
  const a = usarAndar(), n = f.nube, [c, pon] = useState(null), [va, ponVa] = useState(''), [pide, preguntar] = useState(null);
  const leer = async () => { try { pon(await tablero.verCuenta()); } catch (e) { a.avisar(e.message); } };
  useEffect(() => { if (n.hay) leer(); else pon(null); }, [n.hay]);
  /** Hace algo con la cuenta, y mientras tanto no deja tocar otra vez. */
  const hace = (cual, g, dice) => a.hacer(async () => { ponVa(cual); try { const r = await g(); if (r?.juntar) preguntar(r.juntar); else if (!r?.cancelo) { if (r?.googles) pon(r); a.cambio(); if (dice) a.avisar(dice); } } finally { ponVa(''); } });
  if (!n.hay) return <Pagina titulo="Cuenta">
    <Explica style={{ fontSize: 16, lineHeight: '23px' }}>Con una cuenta tenés los mismos viajes, autos y cargas en todos tus celus. Si van dos en el auto, graba uno solo.</Explica>
    <Lista><Fila nombre="Qué se guarda en el servidor" detalle="Tus viajes con su recorrido, tus autos y tus cargas. No se comparten con nadie, y los podés borrar cuando quieras." icono="info" onClick={() => window.open('https://tablero.isaiasleibo.site/privacidad', '_blank')} /><Fila nombre="Sin cuenta, todo sigue igual" detalle="La app funciona completa y tus viajes no salen del celu." icono="escudo" /></Lista>
    <Boton disabled={!!va} onClick={() => hace('entrar', () => tablero.entrar(), 'Listo: tus viajes se están sincronizando')}>{va ? 'Entrando…' : 'Entrar con Google'}</Boton>
  </Pagina>;
  return <><Pagina titulo="Cuenta">
    <Lista titulo="Cuentas de Google" pie="Entrando con cualquiera de ellas se llega a los mismos viajes.">
      {(c?.googles ?? [{ sub: '', email: n.mail ?? '' }]).map((g) => <Fila key={g.sub} nombre={g.email} detalle={g.nombre} icono="persona" valor={c?.googles.length > 1 ? 'Quitar' : null} flecha={false} onClick={c?.googles.length > 1 ? () => hace('quitar', () => tablero.desvincular({ sub: g.sub }), 'Cuenta quitada') : undefined} />)}
      <Fila nombre="Agregar otra cuenta de Google" icono="mas" onClick={() => hace('sumar', () => tablero.vincular(), 'Cuenta agregada')} />
    </Lista>
    <Lista titulo="Sincronización"><Fila nombre={n.ocupada || va === 'sinc' ? 'Sincronizando…' : 'Sincronizar ahora'} detalle={n.error ?? `Última vez: ${cuando(n.ultima).toLowerCase()}`} icono="nube" tono={n.error ? 'var(--naranja)' : undefined} flecha={false} onClick={() => hace('sinc', () => tablero.sincronizar())} /></Lista>
    {c && <Lista titulo="Tus celus" pie="Si van dos en el mismo auto, graba el que tiene Android Auto o el OBD2, y el otro se detiene.">{c.equipos.map((e) => <Fila key={e.id} nombre={e.nombre} detalle={e.este ? 'Este celu' : `Visto: ${cuando(e.visto).toLowerCase()}`} icono="celu" valor={e.este ? null : 'Sacar'} flecha={false} onClick={e.este ? undefined : () => hace('sacar', () => tablero.sacarEquipo({ id: e.id }), 'Ese celu ya no sincroniza')} />)}</Lista>}
    {c && <Lista titulo="Aparte, si querés" pie="Dónde estuvo cada celu entre un trayecto y otro. Sirve para no perderlo si cambiás de celu, y para armar un trayecto que faltó desde cualquiera. Es sólo para tus celus: no se ve en ningún otro lado, aunque compartas tus registros. Al apagarlo se borra del servidor y queda en cada celu."><FilaLlave nombre="Sincronizar el rastro" detalle="Vale para todos tus celus" icono="viaje" si={!!c.rastro} onCambio={(si) => hace('rastro', () => tablero.sincronizarRastro({ si }))} /></Lista>}
    {c && <Lista pie="Los datos de cada segundo, lo que se habló con el OBD2 y el recorrido, para encontrar errores. Van también los viajes que no quedan guardados: los muy cortos, los que descartás y los que grabó otro celu. Vale para todos tus celus. Los ve quien hace Tablero, y al apagarlo se borran del servidor."><FilaLlave nombre="Compartir mis registros" detalle="Se suben solos al terminar cada viaje" icono="estado" si={c.comparte} onCambio={(si) => hace('comparte', () => tablero.compartirDatos({ si }))} /></Lista>}
    <Lista><Fila nombre="Salir" detalle="Tus viajes quedan en este celu" icono="atras" flecha={false} onClick={() => hace('salir', () => tablero.salir(), 'Saliste de la cuenta')} /><Fila nombre="Borrar la cuenta" peligro onClick={() => preguntar('borrar')} /></Lista>
  </Pagina>
  {pide === 'borrar' && <Pregunta titulo="¿Borrar la cuenta?" texto="Se borra todo lo que hay en el servidor. Lo que está en tus celus queda." si="Borrar" alNo={() => preguntar(null)} alSi={() => hace('borrar', () => tablero.borrarCuenta(), 'Cuenta borrada')} />}
  {pide && pide !== 'borrar' && <Pregunta titulo="¿Juntar las dos cuentas?" texto={`${pide} Si las juntás, quedan los viajes de las dos en una sola, y no se pueden volver a separar.`} si="Juntar" alNo={() => preguntar(null)} alSi={() => hace('juntar', () => tablero.juntar(), 'Ahora son una sola')} />}</>;
}

const POR = { AUTO: 'con Android Auto', OBD: 'con el OBD2', MANO: 'a mano', MOVIMIENTO: 'por movimiento' };
/** Dos viajes a la misma hora: no se puede estar en dos lados a la vez, y elige la persona. */
export function Conflictos() {
  const a = usarAndar(), [l, pon] = useState(null);
  useEffect(() => { tablero.conflictos().then((r) => pon(r.pares)); }, [a.cambios]);
  useEffect(() => { if (l?.length === 0) a.volver(); }, [l]);
  return <Pagina titulo="Dos viajes a la vez"><Explica>Se grabaron en distintos celus a la misma hora. Tocá el que querés guardar: el otro se borra de todos.</Explica>
    {l?.map((par) => <Lista key={par[0].uid + par[1].uid} titulo={dia(par[0].inicio)}>{par.map((v) => <Fila key={v.uid} nombre={v.equipo} detalle={`${num(v.km, 1)} km, de ${hora(v.inicio)} a ${hora(v.fin)} (${duracion(v.fin - v.inicio)}). Grabado ${POR[v.origen] ?? 'solo'}${v.litros != null ? `, ${num(v.litros, 1)} litros` : ''}`} icono="celu" valor="Guardar" colorValor="var(--turquesa)" flecha={false} onClick={() => a.hacer(async () => { await tablero.resolverConflicto({ uid: v.uid }); a.cambio(); a.avisar('Listo: quedó uno solo'); })} />)}</Lista>)}
  </Pagina>;
}
