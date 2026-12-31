import { memo, useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { Bloque, Boton, Chapa, Contando, Curva, Datos, Encabezado, Explica, Fila, Hoja, Icono, Linea, Lista, Numero, Pregunta, Redonda, Rollo, Titulo, Vacio, usarAndar, usarPedido, usarVisto } from './piezas.jsx';
import { Dibujado, FotoRecorrido, MapaPelicula, MapaRecorrido, MapaVivo } from './mapas.jsx';
import { Velo, val } from './Inicio.jsx';
import { CualAuto, SIN_AUTO, aPie, conQue, contar, grupoDe, gruposDe, iconoDe, nombresDe, usarAutos } from './autos.jsx';
import { MasDatos } from './Detalle.jsx';
import { dia, duracion, hora, num, plata, reloj } from './lib/formato.js';
import { partes } from './lib/dia.js';
import { MINIMO, PAUSA, Pelicula, acercar, ventana } from './lib/pelicula.js';
import { tablero } from './lib/puente.js';

const suma = (l, f) => l.reduce((s, x) => s + (f(x) ?? 0), 0);
export const costo = (v) => (v.litros != null && v.precio != null ? v.litros * v.precio : null);
export const l100 = (v) => (v.litros != null && v.km > 0 ? (v.litros / v.km) * 100 : null);
const paradas = (n) => (n === 0 ? 'Sin paradas' : n === 1 ? '1 parada' : `${n} paradas`);
/** «Viernes 25 de diciembre» no entra en un renglón al lado de los km. */
const corto = (d) => (d.includes(' ') ? d.slice(0, 3) + d.slice(d.indexOf(' ')) : d);
const clave = (vs) => vs.map((v) => `${v.id}-${v.fin}`).join();
/** Las paradas del día: entre un viaje y otro, y las de más de diez minutos adentro de uno. */
const dentro = (vs) => vs.flatMap((v) => v.paradas ?? []), cuantasParadas = (vs) => vs.length - 1 + dentro(vs).length, lugares = (vs) => dentro(vs).map((p) => [p.lat, p.lon]);
const quieto = (v) => suma(v.paradas ?? [], (p) => p.hasta - p.desde);
const cuantos = (vs) => { const n = cuantasParadas(vs), p = n > 0 ? `, ${paradas(n).toLowerCase()}` : ''; return `${contar(vs)}${p}${vs.length === 1 && vs[0].simulado ? ', de prueba' : ''}`; };
/** Lo que salió, si de todos se sabe: con el precio de algunos, la suma parecía la del día entero. */
const conPrecio = (vs) => { const l = vs.filter((v) => v.litros != null); return l.length > 0 && l.every((v) => costo(v) != null); };
const gastado = (vs) => (conPrecio(vs) ? plata(suma(vs, costo)) : duracion(suma(vs, (v) => v.fin - v.inicio)));

/** El dibujo de cada viaje. Uno terminado no cambia: se lee una vez. */
const leidos = new Map();
function usarTrazos(vs, si = true) {
  const k = clave(vs);
  const l = usarPedido(async () => { if (!si) return null; if (!leidos.has(k)) leidos.set(k, (await tablero.trazos({ ids: vs.map((v) => v.id).reverse() })).trazos.filter((t) => t.length >= 2)); return leidos.get(k); }, [k, si], leidos.get(k) ?? null);
  return l ?? [];
}

/** Los días. El último, a lo grande y sobre el mapa; los demás, con el dibujo de su recorrido. */
// Qué se está mirando (un auto, los no identificados, a pie…): queda al ir y volver. Null, todos.
let mirado = null;
/** El viaje que se está haciendo, como uno más del día. */
const enCurso = (f) => (f?.viaje ? { ...f.viaje, id: 'ahora', fin: Math.max(f.hora, f.viaje.inicio), litros: null, precio: null, paradas: [], autoNombre: f.viaje.auto != null ? f.auto?.nombre : null, vivo: true } : null);
const donde = (f) => { const la = f && val(f, 'lat'), lo = f && val(f, 'lon'); return la != null && lo != null ? [la, lo] : null; };
export function Viajes({ f, activa }) {
  const autos = usarAutos(), [m, ponM] = useState(mirado), elige = (x) => { mirado = x; ponM(x); };
  const a = usarAndar(), todos = usarPedido(async () => (await tablero.viajes({})).viajes, [a.cambios, !f.viaje]), [hasta, pon] = useState(12);
  const grupos = useMemo(() => gruposDe(todos ?? [], autos), [todos, autos]), cual = grupos.some((x) => x.id === m) ? m : null, varios = grupos.length > 1 && cual == null, l = useMemo(() => (cual == null ? todos : todos?.filter((v) => grupoDe(v) === cual)), [todos, cual]);
  const dias = useMemo(() => { if (!l) return null; const m = new Map(); for (const v of l) { const d = dia(v.inicio); m.has(d) ? m.get(d).push(v) : m.set(d, [v]); } return [...m]; }, [l]);
  // Con un viaje en marcha, el día de hoy va primero aunque todavía no tenga ninguno terminado.
  const va = cual == null ? enCurso(f) : null, ver = va && dias && dias[0]?.[0] !== 'Hoy' ? [['Hoy', []], ...dias] : dias;
  const alBajar = useMemo(() => (y) => pon((n) => Math.max(n, 12 + Math.ceil(y / 98))), []);
  return <Rollo barra alBajar={alBajar}>
    {ver?.length === 0 && <div className="adentro"><Titulo t="Viajes" /><Vacio icono="viaje" t="Todavía no hay viajes">Se graban solos: en vehículo desde 500 m, y a pie o en bici desde 300. Lo que caminás hasta el auto o al bajarte, desde 60.</Vacio></div>}
    {ver?.length > 0 && <div style={{ position: 'relative', paddingBottom: 'calc(var(--abajo) + var(--bajo-barra))' }}><CualAuto l={grupos} cual={cual} onCambio={elige} todos data-sobre="" /><Primero d={ver[0][0]} vs={ver[0][1]} va={va} f={f} activa={activa} hoy={!a.panel && cual == null && ver[0][0] === 'Hoy'} varios={varios} conAutos={grupos.length > 1} />{ver.slice(1, hasta).map(([d, vs]) => <UnDia key={d} d={d} vs={vs} varios={varios} />)}<div style={{ height: Math.max(0, ver.length - Math.max(1, hasta)) * 98 }} /></div>}
  </Rollo>;
}
const AIRE1 = { lados: 44, arriba: 128, abajo: 116 }, AIRE_AUTOS = { ...AIRE1, arriba: 164 };
/** Cuántos viajes y, si no son todos con el mismo auto, con cuál. Que fue a pie ya lo dice la cuenta. */
const dice = (vs, varios) => { const l = vs.filter((v) => !aPie(v)); return cuantos(vs) + (varios && l.length ? `. ${nombresDe(l)}` : ''); };
function Primero({ d, vs: hechos, va, f, activa, hoy, varios, conAutos }) {
  const a = usarAndar(), t = usarTrazos(hechos, hechos.length > 0), vs = va ? [va, ...hechos] : hechos, aca = va && donde(f);
  return <button className={`primero ${a.abierto === vs[0].id ? 'abierto-dia' : ''}`} onClick={() => a.abrir('dia', { ids: hechos.map((v) => v.id), hoy })}>{aca ? <MapaVivo key={a.aj.tema} aca={aca} traza={f.viaje.traza ?? []} activa={activa} /> : <FotoRecorrido clave={clave(vs) + (conAutos ? '|autos' : '')} tramos={t} aire={conAutos ? AIRE_AUTOS : AIRE1} tema={a.aj.tema} paradas={lugares(vs)} />}<Velo /><Titulo t="Viajes" />
    <span className="bajo"><span className="crece"><span className="t-grande" style={{ display: 'block' }}>{d}</span><span className="explica">{dice(vs, varios)}</span>{va && <span className="en-curso"><i className="vivo-punto" />En curso, {num(va.km, 1)} km</span>}</span><span className="fin"><Numero u="km" tam={23}><Contando v={suma(vs, (v) => v.km)} dec={1} /></Numero><span className="explica">{gastado(vs)}</span></span></span></button>;
}
const AIRE2 = { lados: 14 };
function UnDia({ d, vs, varios }) {
  const a = usarAndar(), t = usarTrazos(vs);
  return <button className={`un-dia toca ${a.abierto === vs[0].id ? 'abierto-dia' : ''}`} onClick={() => a.abrir('dia', { ids: vs.map((v) => v.id) })}><span className="mini"><Dibujado tramos={t} aire={AIRE2} grosor={2.5} espera={60} /></span><span className="crece"><span className="t-medio" style={{ display: 'block' }}>{corto(d)}</span><span className="explica">{dice(vs, varios)}</span></span><span className="fin"><Numero v={num(suma(vs, (v) => v.km), 1)} u="km" tam={19} /><span className="explica">{gastado(vs)}</span></span></button>;
}

const AIRE3 = { lados: 44, arriba: 112, abajo: 118 };
/** El mapa arriba, que se funde con el fondo, y todo lo demás abajo. Lo usan el día y el viaje suelto. */
function ConMapa({ k, viajes, titulo, detalle, alRepetir, acciones, ahora, huecos, children }) {
  const a = usarAndar(), m = useRef(null), tramos = useMemo(() => viajes?.map((x) => x.puntos.filter((p) => p[1] != null && p[2] != null).map((p) => [p[1], p[2]])).filter((t) => t.length >= 2), [viajes]);
  const bajar = useMemo(() => (y) => { if (m.current) m.current.style.transform = `translateY(${y * 0.35}px)`; }, []);
  return <div className="llena con-mapa"><Rollo alto="124px" tapa="56px" desde={200} alBajar={bajar}>
    <div className="mapa-arriba"><div className="llena" ref={m}>{tramos && <MapaRecorrido key={ahora ? k : 'mapa'} ahora={ahora} clave={k} tramos={tramos} aire={AIRE3} paradas={lugares(viajes.map((x) => x.viaje))} huecos={huecos} />}</div><Velo /><div className="txt"><h1>{titulo}</h1>{detalle && <Explica>{detalle}</Explica>}</div></div>
    <div className="adentro">{alRepetir && <Boton icono="play" onClick={alRepetir}>Ver recorrido</Boton>}{children}</div>
  </Rollo><div className="flotan"><Redonda icono="antes" d="Volver" onClick={a.volver} />{acciones}</div></div>;
}
function Gasto({ litros, km, costo: c, medido, detalle }) {
  return <Bloque><Encabezado t="Consumo">{litros != null && <Chapa tono={medido ? 'var(--verde)' : 'var(--naranja)'}>{medido ? 'Medido' : 'Estimado'}</Chapa>}</Encabezado><Datos columnas={3} tam={22} l={[['Promedio', num(litros != null && km > 0 ? (litros / km) * 100 : null, 1), 'L/100'], ['Litros', num(litros, 2), 'L'], ['Costo', plata(c)]]} />{detalle && <Explica style={{ marginTop: 14 }}>{detalle}</Explica>}</Bloque>;
}

/** El día entero: los viajes uno atrás del otro y, entre uno y otro, la parada, con lo que duró. */
export function ElDia({ ids: pedidos, hoy, f }) {
  // El de hoy sigue: si termina el viaje en marcha, o empieza otro, se suma.
  const a = usarAndar(), [rato, ponRato] = useState(null), pedido = usarPedido(async () => { const ids = hoy ? (await tablero.viajes({})).viajes.filter((v) => dia(v.inicio) === 'Hoy').map((v) => v.id) : pedidos; if (!ids.length) return { viajes: [] }; const { viajes } = await tablero.dia({ ids, tope: 1000 }), [i, z] = extremos(viajes);
    return { viajes, huecos: (await tablero.huecos({ desde: i, hasta: z })).huecos ?? [] }; }, [pedidos, hoy, a.cambios, !f?.viaje]), van = pedido?.viajes, huecos = pedido?.huecos ?? [];
  // Se borró el último viaje del día: no queda nada que mostrar.
  useEffect(() => { if (van?.length === 0 && !(hoy && f?.viaje)) a.volver(); }, [van]);
  const va = hoy && van ? enCurso(f) : null, hechos = van?.map((x) => x.viaje) ?? [], ids = hechos.map((v) => v.id), vs = va ? [...hechos, va] : hechos, sirve = useMemo(() => van && new Pelicula(van).sirve, [van]), r = usarVisto(!van);
  // El promedio y la máxima son de los vehículos: con una caminata en el medio no dirían nada.
  const rodando = vs.filter((v) => !aPie(v)), pie = vs.filter(aPie), de = rodando.length ? rodando : vs, propios = rodando.filter((v) => !v.vivo && (v.auto != null || v.litros != null)), con = propios.filter((v) => v.litros != null), mov = suma(de, (v) => v.segMov), km = suma(vs, (v) => v.km), entre = vs.slice(1).map((v, i) => Math.max(0, v.inicio - vs[i].fin - suma(huecos.filter((h) => h.desde < v.inicio && h.hasta > vs[i].fin), (h) => Math.min(h.hasta, v.inicio) - Math.max(h.desde, vs[i].fin)))), lineas = useMemo(() => (pedido?.huecos ?? []).filter((h) => h.metros >= 150).map((h) => [h.de, h.a]), [pedido]), max = Math.max(...de.map((v) => v.velMax ?? -1));
  return <><ConMapa k={clave(hechos)} viajes={van} huecos={lineas} ahora={hoy ? { aca: donde(f), traza: va?.traza ?? [] } : undefined} titulo={vs[0] ? dia(vs[0].inicio) : ''} detalle={vs[0] ? va ? `Desde las ${hora(vs[0].inicio)}, y seguís en viaje` : `${hora(vs[0].inicio)} a ${hora(vs.at(-1).fin)}` : ''} alRepetir={sirve ? () => a.abrir('repetir', { ids }) : null}>
    {vs.length > 0 && <>
      <Bloque linea={false}><Datos tam={24} l={[['Distancia', <Contando v={km} dec={1} />, 'km'], [pie.length ? 'En marcha' : 'Manejando', duracion(suma(vs, (v) => v.fin - v.inicio - quieto(v)))], ['Paradas', String(cuantasParadas(vs))], ['Parado', cuantasParadas(vs) === 0 ? '--' : duracion(suma(entre, (x) => x) + suma(vs, quieto))], ...(pie.length && rodando.length ? [['En vehículo', num(suma(rodando, (v) => v.km), 1), 'km'], ['A pie o en bici', num(suma(pie, (v) => v.km), 1), 'km']] : []), ['Promedio', num(mov > 0 ? (suma(de, (v) => v.km) / mov) * 3600 : null, rodando.length ? 0 : 1), 'km/h'], ['Máxima', num(max < 0 ? null : max), 'km/h']]} /></Bloque>
      {propios.length > 0 && <Gasto litros={con.length ? suma(con, (v) => v.litros) : null} km={suma(con, (v) => v.km)} costo={conPrecio(con) ? suma(con, costo) : null} medido={con.length > 0 && con.every((v) => v.medido)} detalle={con.length && con.length < propios.length ? `Falta el consumo de ${propios.length - con.length} de los ${propios.length} viajes.` : ''} />}
      <div ref={r}><h2 className="t-titulo" style={{ paddingBottom: 8 }}>{vs.length === 1 ? 'El trayecto' : 'Los trayectos'}</h2>{vs[0] && huecos.filter((h) => h.hasta <= vs[0].inicio).map((h) => <SinDatos key={h.desde} h={h} i={0} />)}{vs.map((v, i) => [
        <Etapa key={v.id} i={i * 2} h={hora(v.inicio)} icono={iconoDe(v)} t={`${num(v.km, 1)} km${v.vivo ? ', en curso' : ''}`} d={`${duracion(v.fin - v.inicio)}${l100(v) != null ? `, ${num(l100(v), 1)} L/100` : ''}${v.simulado ? ', de prueba' : ''}. ${v.auto == null && !aPie(v) ? 'No identificado' : conQue(v)}`} primera={i === 0} ultima={i === vs.length - 1 && !v.paradas?.length && !huecos.some((h) => h.desde >= v.fin)} vivo={v.vivo} onClick={() => (v.vivo ? a.ir(0) : a.abrir('viaje', { id: v.id }))} />,
        // Las de adentro del viaje van con él.
        ...(v.paradas ?? []).map((p) => <Etapa key={p.desde} i={i * 2 + 0.5} h={hora(p.desde)} t="Parada" d={duracion(p.hasta - p.desde)} adentro ultima={i === vs.length - 1 && p === v.paradas.at(-1)} />),
        ...(vs[i + 1] || huecos.some((h) => h.desde >= v.fin) ? partes(v.fin, vs[i + 1]?.inicio, huecos) : []).map((x) => (x.por ? <SinDatos key={x.desde} h={x} i={i * 2 + 1} /> : <Etapa key={`p${x.desde}`} i={i * 2 + 1} h={hora(x.desde)} t="Parada" d={duracion(x.hasta - x.desde)} toca={a.panel ? undefined : () => ponRato(x)} />))])}</div>
    </>}
  </ConMapa>{rato && <Rato r={rato} alCerrar={() => ponRato(null)} />}</>;
}
const DIA = 86_400_000;
/** Desde la medianoche en que empezó el primero hasta la que sigue. */
const extremos = (l) => { const d = new Date(Math.min(...l.map((x) => x.viaje.inicio))); d.setHours(0, 0, 0, 0); return [+d, Math.max(+d + DIA, ...l.map((x) => x.viaje.fin))]; };
const POR = { cerrada: 'Android cerró la app', dormida: 'Android durmió la app', celu: 'El celu estuvo apagado', pausada: 'La grabación estaba apagada', actualizada: 'La app se estaba actualizando', ubicacion: 'No había ubicación' };
/** Un rato que no se grabó: se dice, en vez de hacer de cuenta que estuvo parado. */
function SinDatos({ h, i }) {
  const a = usarAndar(), m = h.metros >= 150 ? `. Apareciste a ${h.metros >= 1000 ? `${num(h.metros / 1000, 1)} km` : `${num(Math.round(h.metros / 10) * 10)} m`}` : '';
  return <Etapa i={i} h={hora(h.desde)} falta t={`Sin datos, ${duracion(h.hasta - h.desde)}`} d={`${POR[h.por] ?? 'No se grabó'}${m}`} toca={!a.panel && ['cerrada', 'dormida', 'ubicacion'].includes(h.por) ? () => a.abrir('permisos') : undefined} />;
}
/** Tocando una parada: si el rastro dice que en realidad se movió, se puede armar el trayecto que faltó. */
function Rato({ r, alCerrar }) {
  const a = usarAndar(), autos = usarAutos(), x = usarPedido(() => tablero.rato(r), [r]), t = useMemo(() => (x?.puntos?.length > 1 ? [x.puntos] : []), [x]); if (!x) return null; const hay = t.length > 0;
  const armar = (auto, modo) => a.hacer(async () => { await tablero.armar({ ...r, auto, modo }); a.cambio(); a.avisar('Listo: quedó como un trayecto'); });
  return <Hoja titulo={hay ? '¿Faltó un trayecto?' : 'Parada'} texto={hay ? `De ${hora(x.desde)} a ${hora(x.hasta)} te moviste unos ${x.metros >= 1000 ? `${num(x.metros / 1000, 1)} km` : `${num(Math.round(x.metros / 10) * 10)} m`}. Si fue un trayecto, elegí cómo.` : x.marcas ? `De ${hora(r.desde)} a ${hora(r.hasta)} no te moviste de ahí.` : 'De ese rato no hay un rastro guardado: se guarda desde la versión 4.5.0, y sólo en el celu que estaba con vos.'} alCerrar={alCerrar}>{(cerrar) => (hay ? <><div className="rato-mapa"><Dibujado tramos={t} aire={{ lados: 26 }} grosor={3.5} /></div>{[...autos.map((y) => [y.nombre, y.id, null, 'auto']), [SIN_AUTO, null, null, 'auto'], ['A pie', null, 'PIE', 'pie'], ['En bici', null, 'BICI', 'bici']].map(([n, auto, modo, ic]) => <Fila key={n + auto} nombre={n} icono={ic} onClick={() => cerrar(() => armar(auto, modo))} />)}</> : <Boton tipo="suave" onClick={() => cerrar()}>Cerrar</Boton>)}</Hoja>;
}
/** Un renglón del día: la misma línea turquesa del mapa, con las paradas en naranja. */
function Etapa({ i, h, t, d, icono, vivo, primera, ultima, adentro, falta, toca, onClick }) {
  const T = onClick || toca ? 'button' : 'div';
  return <T className={`etapa ${onClick ? 'viaje toca' : `parada ${adentro ? 'en-viaje' : ''} ${falta ? 'sin-datos' : ''} ${toca ? 'toca' : ''}`} ${primera ? 'primera' : ''} ${ultima ? 'ultima' : ''} ${vivo ? 'ahora' : ''}`} style={{ '--i': i }} onClick={onClick ?? toca}><span className="h">{h}</span><span className="via"><i />{!onClick && <b />}</span><span className="que">{onClick ? <><Icono n={icono} t={24} style={{ color: 'var(--gris)', flex: 'none' }} /><span className="crece"><span className="t-medio" style={{ display: 'block' }}>{t}</span><span className="explica">{d}</span></span><Icono n="despues" t={18} style={{ color: 'var(--borde)' }} /></> : falta ? <span className="crece"><span className="gris" style={{ display: 'block' }}>{t}</span><span className="explica">{d}</span></span> : <><span className="gris">{t}</span><span className="explica">{d}</span></>}</span></T>;
}

export function UnViaje({ id }) {
  const autos = usarAutos(), [cambia, ponC] = useState(false), a = usarAndar(), [borrar, pon] = useState(false), d = usarPedido(async () => (await tablero.dia({ ids: [id], tope: 1000 })).viajes, [id, a.cambios]);
  useEffect(() => { if (d?.length === 0) { a.volver(); a.avisar('Ese viaje ya no está'); } }, [d]);
  const v = d?.[0]?.viaje, ps = d?.[0]?.puntos ?? [], sirve = useMemo(() => d?.length && new Pelicula(d).sirve, [d]);
  return <><ConMapa k={v ? clave([v]) : ''} viajes={d} titulo={v ? `${num(v.km, 1)} km` : ''} detalle={v ? `${dia(v.inicio)}, ${hora(v.inicio)} a ${hora(v.fin)}` : ''} alRepetir={sirve ? () => a.abrir('repetir', { ids: [id] }) : null} acciones={!a.panel && <Redonda icono="borrar" d="Borrar viaje" onClick={() => pon(true)} />}>
    {v && <>
      <Bloque linea={false}><Datos tam={24} l={[['Tiempo', duracion(v.fin - v.inicio)], ['En marcha', duracion(v.segMov * 1000)], ['Promedio', num(v.segMov > 0 ? (v.km / v.segMov) * 3600 : null, aPie(v) ? 1 : 0), 'km/h'], v.modo === 'PIE' ? ['Ritmo', v.km > 0 && v.segMov > 0 ? reloj((v.segMov / v.km) * 1000) : '--', 'min/km'] : ['Máxima', num(v.velMax), 'km/h'], ...(v.paradas?.length ? [['Paradas', String(v.paradas.length)], ['Parado', duracion(quieto(v))]] : [])]} /></Bloque>
      <Lista><Fila nombre={conQue(v)} detalle={a.panel ? 'Cómo fue este viaje' : v.auto == null && !aPie(v) ? 'Tocá si fue en tu auto: la próxima puede reconocerlo' : 'Tocá si fue de otra forma'} icono={iconoDe(v)} onClick={a.panel ? undefined : () => ponC(true)} /></Lista>
      {(v.auto != null && !aPie(v) || v.litros != null) && <Gasto litros={v.litros} km={v.km} costo={costo(v)} medido={!!v.medido} detalle={v.fuente ?? 'No hubo con qué calcularlo.'} />}
      <Bloque><Encabezado t="Velocidad"><Explica>km/h</Explica></Encabezado><Curva datos={ps.map((p) => p[3])} color="var(--turquesa)" unidad="km/h" minimo={0} izquierda={hora(v.inicio)} derecha={hora(v.fin)} /></Bloque>
      <Bloque><Encabezado t="Altura">{v.altMin != null && <Explica>sube {num(v.subida)} m, baja {num(v.bajada)} m</Explica>}</Encabezado><Curva datos={ps.map((p) => p[4])} color="var(--verde)" unidad="m" rango={50} izquierda={hora(v.inicio)} derecha={hora(v.fin)} /></Bloque>
      {!aPie(v) && <MasDatos v={v} />}
      <Linea />
      {a.panel ? <Lista titulo="El registro"><Fila nombre={v.equipo ?? 'Un celu'} detalle={`Empezó ${{ AUTO: 'con Android Auto', OBD: 'con el OBD2', MANO: 'a mano', MOVIMIENTO: 'por movimiento' }[v.origen] ?? 'solo'}`} icono="celu" />{v.registro && <a className="fila toca" href={a.panel.urlRegistro(id)} download><Icono n="estado" t={25} /><span className="crece"><span style={{ display: 'block' }}>Bajar el registro completo</span><span className="explica">Cada segundo, y lo hablado con el OBD2</span></span></a>}</Lista> : <Lista titulo="Compartir" pie="Los tres traen el recorrido. Compartilos sólo con quien quieras que lo vea.">
        <Fila nombre="Registro completo" detalle="Todos los datos y lo hablado con el OBD2, para revisar un problema" icono="estado" onClick={() => a.hacer(() => tablero.compartirRegistroViaje({ id }))} />
        <Fila nombre="GPX" detalle="Para otras apps de mapas" icono="compartir" onClick={() => a.hacer(() => tablero.exportar({ id, formato: 'gpx' }))} />
        <Fila nombre="CSV" detalle="Para una planilla" icono="compartir" onClick={() => a.hacer(() => tablero.exportar({ id, formato: 'csv' }))} />
      </Lista>}
    </>}
  </ConMapa>
  {cambia && <Hoja titulo="¿Cómo fue?" texto="Si fue en uno de tus autos, sus km y su consumo cuentan para ése." alCerrar={() => ponC(false)}>{(cerrar) => [...autos.map((x) => [x.nombre, x.id, null, 'auto']), [SIN_AUTO, null, null, 'auto'], ['A pie', null, 'PIE', 'pie'], ['En bici', null, 'BICI', 'bici']].map(([nombre, auto, modo, ic]) => { const es = grupoDe(v) === (modo ?? auto ?? 'SIN'); return <Fila key={nombre + auto} nombre={nombre} icono={ic} final={es ? <Icono n="tilde" t={24} style={{ color: 'var(--turquesa)' }} /> : <span />} onClick={() => cerrar(() => !es && a.hacer(async () => { await tablero.cambiarViaje({ id, auto, modo }); a.cambio(); a.avisar(`Listo: ${nombre}`); }))} />; })}</Hoja>}
  {borrar && <Pregunta titulo="¿Borrar este viaje?" texto="No se puede deshacer." si="Borrar" alNo={() => pon(false)} alSi={() => a.hacer(async () => { await tablero.borrarViaje({ id }); a.cambio(); a.volver(); a.avisar('Viaje borrado'); })} />}</>;
}

/* ---------- la repetición ---------- */
const PANEL = { lados: 48, arriba: 120, abajo: 372 }, RITMOS = [4, 2, 1, 0.5, 0.25], ritmo = (x) => `${String(x).replace('.', ',')}×`;
/** Cómo quedó la cámara la última vez que se tocaron los botones. */
const camaraGuardada = () => { try { return { sigue: true, zoom: true, ...JSON.parse(localStorage.camara) }; } catch { return { sigue: true, zoom: true }; } };
/** El día, o un viaje, recorrido otra vez: el auto avanza por el mapa y en cada parada se queda un momento. */
export function Repetir({ ids, activa }) {
  const a = usarAndar(), [peli, ponPeli] = useState(null), [ms, ponMs] = useState(0), [anda, ponAnda] = useState(false), [rapido, ponRapido] = useState(1), [elige, ponElige] = useState(false), T = useRef(0), empezo = useRef(false);
  const [cam, ponCam] = useState(camaraGuardada), [ven, ponVen] = useState([0, 1]), V = useRef(ven); V.current = ven;
  useEffect(() => { tablero.dia({ ids, tope: 2000 }).then(({ viajes }) => { const p = new Pelicula(viajes); if (p.sirve) { ponVen([0, p.dura]); ponPeli(p); } else throw new Error(); }).catch(() => { a.volver(); a.avisar('No hay recorrido para mostrar'); }); }, []);
  // El mapa y la barra siguen cada cuadro por su cuenta; los números, diez veces por segundo: armar toda la pantalla en cada cuadro la trababa.
  const barra = useRef(null), tUi = useRef(0), mover = (x, ya = true) => { T.current = x; barra.current?.(x); const t = performance.now(); if (ya || t - tUi.current > 95) { tUi.current = t; ponMs(x); } };
  useEffect(() => {
    // Terminó, o el punto quedó afuera de la parte que se está mirando: arranca donde empieza esa parte.
    if (!anda || !activa) return; { const [x, y] = V.current; if (T.current >= peli.dura || T.current < x || T.current > y) mover(x); } let vivo = true, antes = performance.now();
    tablero.despierta({ si: true });   // Mientras pasa, la pantalla no se apaga.
    const f = (t) => {
      if (!vivo) return; const x = Math.min(peli.dura, T.current + Math.min(100, Math.max(0, t - antes)) * rapido); antes = t;
      // Con la barra acercada, al llegar al borde pasa a la parte que sigue.
      const [y, z] = V.current; if (x > z && z < peli.dura) ponVen(V.current = ventana(x - (z - y) * 0.1, z - y, peli.dura));
      mover(x, x >= peli.dura); if (x >= peli.dura) ponAnda(false); else requestAnimationFrame(f);
    };
    requestAnimationFrame(f); return () => { vivo = false; tablero.despierta({ si: false }); };
  }, [anda, rapido, activa]);
  const alMover = useCallback((x, sigue = false) => { ponAnda(sigue); mover(x); }, []);
  const alListo = useCallback(() => { if (!empezo.current) { empezo.current = true; ponAnda(true); } }, []);
  const alGesto = useCallback((k) => ponCam((c) => (c[k] ? { ...c, [k]: false } : c)), []);
  // El zoom automático sólo tiene sentido siguiendo al punto: prenderlo prende los dos.
  const tocar = (k) => { const c = k === 'sigue' ? { ...cam, sigue: !cam.sigue } : cam.sigue ? { ...cam, zoom: !cam.zoom } : { sigue: true, zoom: true }; ponCam(c); try { localStorage.camara = JSON.stringify(c); } catch { /* sin lugar: vale por esta vez */ } };
  const q = useMemo(() => peli?.en(ms), [peli, ms]), ultimo = useRef(null);
  if (!peli) return null;
  // El cartel: en cada parada, lo que duró; al final, el resumen. No se vacía mientras se va.
  const dice = q.parada ? { t: `Parada ${q.parada.numero}, ${duracion(q.parada.duro)}`, d: `${hora(q.parada.desde)} a ${hora(q.parada.hasta)}`, c: 'var(--naranja)' } : q.fin ? { t: `${num(q.km, 1)} km, ${paradas(peli.paradas.length).toLowerCase()}`, d: `${hora(peli.nodos[0].hora)} a ${hora(peli.nodos.at(-1).hora)}`, c: 'var(--turquesa)' } : null;
  if (dice) ultimo.current = dice; const u = ultimo.current;
  return <div className="llena repite">
    <MapaPelicula peli={peli} T={T} anda={anda} ritmo={rapido} camara={cam} alGesto={alGesto} aire={PANEL} alListo={alListo} />
    <div className="arriba" /><div className="flotan"><Redonda icono="cerrar" d="Cerrar" onClick={a.volver} /></div>
    <div className={`cartel ${dice ? 'si' : ''}`} style={{ '--tono': u?.c }}>{u && <><i /><div><div className="t-medio">{u.t}</div><Explica>{u.d}</Explica></div></>}</div>
    <div className="panel">
      <div className="camaras"><button className="camara cede" aria-pressed={cam.sigue} onClick={() => tocar('sigue')}><Icono n="mira" t={18} />Seguir el punto</button><button className="camara cede" aria-pressed={cam.sigue && cam.zoom} onClick={() => tocar('zoom')}><Icono n="acercar" t={18} />Zoom automático</button></div>
      <div className="fila-h entre" style={{ alignItems: 'baseline' }}><Numero v={num(q.km, 1)} u="km" tam={46} /><Numero v={num(q.vel)} u="km/h" tam={25} /><Numero v={hora(q.hora)} tam={25} /></div>
      <Perfil p={peli} T={T} ven={ven} ponVen={ponVen} anda={anda} alCuadro={barra} alMover={alMover} />
      <Tramo p={peli} T={T} ven={ven} ponVen={ponVen} />
      <div className="fila-h entre" style={{ marginTop: 6 }}><Boton tipo="texto" aria-label={`Velocidad: ${ritmo(rapido)}`} aria-expanded={elige} style={{ width: 84, color: 'var(--tinta)' }} onClick={() => ponElige(!elige)}>{ritmo(rapido)}</Boton><Redonda icono={anda ? 'pausa' : 'play'} d={anda ? 'Pausar' : q.fin ? 'Ver de nuevo' : 'Reproducir'} t={62} llena onClick={() => ponAnda(!anda)} /><span className="t-chico gris fila-h" style={{ width: 84, justifyContent: 'center', gap: 4, whiteSpace: 'nowrap' }}><Icono n="altimetro" t={18} />{num(q.alt)} m</span></div>
      {elige && <><button className="ritmos-fuera" aria-label="Cerrar" onClick={() => ponElige(false)} /><div className="ritmos">{RITMOS.map((x) => <button key={x} aria-pressed={x === rapido} onClick={() => { ponRapido(x); ponElige(false); }}>{ritmo(x)}</button>)}</div></>}
    </div>
  </div>;
}
/** Qué parte del recorrido muestra la barra de arriba: se acerca y se aleja con las lupas (o pellizcándola), y se corre arrastrando. */
function Tramo({ p, T, ven, ponVen }) {
  const [x, y] = ven, caja = useRef(null), de = useRef(null), todo = y - x > p.dura - 1, pc = (t) => `${(t / p.dura) * 100}%`, lupa = (veces) => ponVen(acercar(ven, p.dura, veces, T.current));
  const lleva = (e) => { const r = caja.current.getBoundingClientRect(), t = ((e.clientX - r.left) / r.width) * p.dura; de.current ??= t >= x && t <= y ? t - x : (y - x) / 2; ponVen(ventana(t - de.current, y - x, p.dura)); }, suelta = () => { de.current = null; };
  return <div className="tramo">
    <span>{hora(p.en(x).hora)}</span><button aria-label="Alejar el tiempo" disabled={todo} onClick={() => lupa(1 / 2)}><Icono n="alejar" t={20} /></button>
    <div ref={caja} className="tramo-barra" onPointerDown={(e) => { if (todo) return; e.currentTarget.setPointerCapture(e.pointerId); lleva(e); }} onPointerMove={(e) => de.current != null && lleva(e)} onPointerUp={suelta} onPointerCancel={suelta}><i style={{ left: pc(x), right: `${100 - (y / p.dura) * 100}%` }} /></div>
    <button aria-label="Acercar el tiempo" disabled={y - x <= MINIMO + 1} onClick={() => lupa(2)}><Icono n="acercar" t={20} /></button><span>{hora(p.en(y).hora)}</span>
  </div>;
}
/** La barra de la repetición es el perfil de altura de lo que se mira (`ven`): se llena al avanzar, lleva las paradas marcadas, se arrastra y se pellizca. */
const Perfil = memo(function Perfil({ p, T, ven, ponVen, anda, alCuadro, alMover }) {
  const W = 1000, base = 56, caja = useRef(null), dedos = useRef(new Map()), g = useRef(null), [w, ponW] = useState(350), [v0, v1] = ven; useEffect(() => ponW(caja.current.clientWidth), []);
  const todo = useMemo(() => {
    const hay = p.nodos.map((x) => x.alt).filter((x) => x != null), a = hay.length ? Math.min(...hay) : 0;
    // Una zona llana no se dibuja como una montaña: la escala cubre al menos 40 metros.
    const rango = Math.max((hay.length ? Math.max(...hay) : 0) - a, 40); let sumadas = 0;
    return { y: (h) => base - 6 - (((h ?? a) - a) / rango) * (base - 18), cuando: p.paradas.map((x) => p.nodos[x.nodo].km * p.msPorKm + PAUSA * sumadas++ + PAUSA / 2) };
  }, [p]);
  const d = useMemo(() => {
    const borde = `M${Array.from({ length: 160 }, (_, i) => `${((W * i) / 159).toFixed(1)} ${todo.y(p.en(v0 + ((v1 - v0) * i) / 159).alt).toFixed(1)}`).join('L')}`;
    return { borde, area: `${borde}L${W} ${base}L0 ${base}Z`, cuando: todo.cuando.map((t) => (t - v0) / (v1 - v0)) };
  }, [todo, v0, v1]);
  // Al avanzar no se vuelve a armar: se mueve lo que hay.
  const hecho = useRef(null), palo = useRef(null), bolas = useRef([]), poner = (t) => { const f0 = (t - v0) / (v1 - v0), f = Math.min(1, Math.max(0, f0)), x = f * w, y = todo.y(p.en(t).alt); hecho.current.style.clipPath = `inset(0 ${((1 - f) * 100).toFixed(3)}% 0 0)`; caja.current.setAttribute('aria-valuenow', Math.round(t)); palo.current.style.display = f0 < -0.001 || f0 > 1.001 ? 'none' : ''; palo.current.setAttribute('transform', `translate(${x.toFixed(2)} 0)`); const [l, a, b] = palo.current.children; l.setAttribute('y1', y); a.setAttribute('cy', y); b.setAttribute('cy', y); d.cuando.forEach((c, i) => bolas.current[i]?.setAttribute('r', (3.5 + 2.5 * (1 - Math.min(1, Math.abs(f0 - c) / 0.03))).toFixed(2))); };
  useLayoutEffect(() => { alCuadro.current = poner; poner(T.current); });
  const en = (e) => e.clientX - caja.current.getBoundingClientRect().left, ir = (x) => { const t = Math.round(v0 + (v1 - v0) * Math.min(1, Math.max(0, x / w))); alMover(t >= p.dura - 1 ? p.dura : t); };
  const baja = (e) => {
    e.currentTarget.setPointerCapture(e.pointerId); const D = dedos.current, x = en(e);
    if (!D.size) g.current = { t: T.current, anda, uno: true };
    D.set(e.pointerId, x);
    // Con el segundo dedo es un pellizco: lo que movió el primero se deshace.
    if (D.size === 2) { const [a, b] = [...D.values()], t = (q) => v0 + ((v1 - v0) * q) / w; Object.assign(g.current, { uno: false, a: t(a), b: t(b) }); alMover(g.current.t, g.current.anda); } else if (g.current.uno) ir(x);
  };
  const mueve = (e) => {
    const D = dedos.current; if (!D.has(e.pointerId)) return; D.set(e.pointerId, en(e)); if (g.current.uno) return ir(en(e)); if (D.size !== 2) return;
    // Cada dedo se queda con el momento que agarró.
    const [a, b] = [...D.values()], junto = Math.abs(b - a) < 24 || (b - a) * (g.current.b - g.current.a) <= 0; if (junto) return; const largo = ((g.current.b - g.current.a) / (b - a)) * w, l = Math.min(p.dura, Math.max(MINIMO, largo)), medio = (g.current.a + g.current.b) / 2; ponVen(ventana(medio - ((a + b) / 2 / w) * l, l, p.dura));
  };
  const sube = (e) => dedos.current.delete(e.pointerId);
  const capa = (color, a1, a2) => <><path d={d.area} fill={color} opacity={a1} /><path d={d.borde} fill="none" stroke={color} strokeWidth="2" strokeLinejoin="round" vectorEffect="non-scaling-stroke" opacity={a2} /></>;
  return <svg ref={caja} className="perfil" role="slider" aria-label="Avance" aria-valuemin={0} aria-valuemax={p.dura} onPointerDown={baja} onPointerMove={mueve} onPointerUp={sube} onPointerCancel={sube}>
    <svg width="100%" height="64" viewBox={`0 0 ${W} 64`} preserveAspectRatio="none">{capa('var(--borde)', 0.16, 0.7)}</svg>
    <svg ref={hecho} width="100%" height="64" viewBox={`0 0 ${W} 64`} preserveAspectRatio="none">{capa('var(--turquesa)', 0.28, 1)}</svg>
    {d.cuando.map((c, i) => <circle key={i} ref={(e) => { bolas.current[i] = e; }} cx={c * w} cy={base} fill="var(--naranja)" display={c < 0 || c > 1 ? 'none' : undefined} />)}
    <g ref={palo}><line y2={base} stroke="#fff" strokeOpacity=".5" strokeWidth="1.5" /><circle r="8" fill="#fff" /><circle r="5" fill="var(--turquesa)" /></g>
  </svg>;
});
