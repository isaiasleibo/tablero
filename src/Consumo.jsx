import { useEffect, useMemo, useState } from 'react';
import { AvisoCaja, Bloque, Boton, CampoNumero, Cifras, Curva, Dato, Datos, Encabezado, Explica, Fila, Hoja, Linea, Lista, Medido, Nivel, Opciones, Pagina, Pregunta, Redonda, Rueda, usarAndar, usarPedido, usarVolver } from './piezas.jsx';
import { unidad, val } from './Inicio.jsx';
import { costo, l100 } from './Viajes.jsx';
import { CualAuto, usarAutos } from './autos.jsx';
import { dia, fechaCorta, hora, leerNumero, num, paraEscribir, plata } from './lib/formato.js';
import { tablero } from './lib/puente.js';

/** El auto que se está mirando, y al que se le anota una carga si no se elige otro. */
let mirado = null;
export function Consumos({ f: ahora }) {
  const a = usarAndar(), autos = usarAutos(), [m, ponM] = useState(mirado), cual = autos.some((x) => x.id === m) ? m : ahora.auto?.id ?? autos[0]?.id ?? null, [aguja, pon] = useState(false);
  const cs = usarPedido(() => tablero.cargas({ auto: cual }), [a.cambios, cual]), viajes = usarPedido(async () => (await tablero.viajes({ auto: cual })).viajes, [a.cambios, !ahora.viaje, cual], []) ?? [];
  // Lo que llega en vivo es del auto en uso. De otro se sabe lo guardado, y nunca se muestra como si fuera de ahora.
  const vivo = cual === ahora.auto?.id, f = vivo ? ahora : { ...ahora, datos: {}, auto: cs?.auto ?? autos.find((x) => x.id === cual) ?? null }, pr = vivo ? ahora.promedio ?? cs?.estimado : cs?.estimado, u = unidad(f), nivel = val(f, 'nivel'), nombre = f.auto?.nombre, antes = nivel == null ? cs?.ultimo : null;
  const { mes, ult } = useMemo(() => { const i = new Date(); i.setDate(1); i.setHours(0, 0, 0, 0); return { mes: viajes.filter((v) => v.inicio >= i && !v.simulado && v.litros != null), ult: viajes.filter((v) => !v.simulado && v.km >= 1 && l100(v) != null).slice(0, 30).reverse() }; }, [viajes]);
  const s = (l, g) => l.reduce((x, v) => x + (g(v) ?? 0), 0);
  return <>
    <CualAuto l={autos} cual={cual} onCambio={(x) => { mirado = x; ponM(x); }} />
    <Bloque linea={false}>
      <div className="fila-h entre"><Explica>{nombre ? `Promedio de ${nombre}` : 'Promedio'}</Explica>{pr && <Medido si={pr.medido} />}</div>
      <div className={`numero ${pr ? '' : 'sin'}`} style={{ fontSize: 76 }}><Cifras t={num(pr?.valor, 1)} /><small style={{ marginLeft: 6 }}>{u}/100 km</small></div>
      <Explica style={{ margin: '2px 0 26px' }}>{pr?.fuente ?? (f.auto?.tanque != null ? 'Hacen falta unos 10 km y que baje el nivel, o dos cargas a tanque lleno.' : 'Todavía no hay con qué calcularlo')}</Explica>
      <div className="fila-h entre" style={{ paddingBottom: 10 }}><Dato n="Combustible" v={num(nivel)} u="%" /><Dato n="Alcanza para" v={num(val(f, 'autonomia'))} u="km" /></div><Nivel f={nivel ?? (antes ? 0 : null)} />
      {nombre && nivel != null && <Explica style={{ marginTop: 12 }}>Es el tanque de {nombre}, ahora.</Explica>}{antes && <Explica style={{ marginTop: 12 }}>{nombre} no está conectado. La última vez, {dia(antes.hora).toLowerCase()} a las {hora(antes.hora)}, tenía {num(antes.nivel)} %.</Explica>}
      {!a.panel && (nivel != null || val(f, 'nivelCrudo') != null) && <Boton tipo="suave" style={{ marginTop: 18 }} onClick={() => pon(true)}>Anotar qué marca la aguja</Boton>}
    </Bloque>
    {!pr && f.auto?.tanque == null && <AvisoCaja onClick={() => a.abrir('auto', { auto: f.auto })}><div><div className="t-medio">Falta la capacidad del tanque</div><Explica>Tocá para cargarla</Explica></div></AvisoCaja>}
    <Bloque><Encabezado t="Este mes" /><Datos columnas={3} tam={22} l={[['Recorrido', num(s(mes, (v) => v.km), 1), 'km'], ['Consumo', mes.length ? num(s(mes, (v) => v.litros), 1) : '--', u], ['Costo', plata(mes.some((v) => v.precio != null) ? s(mes, costo) : null)]]} />{!mes.length && <Explica style={{ marginTop: 14 }}>Los viajes de prueba no se cuentan.</Explica>}</Bloque>
    {/* Cómo viene: el promedio de cada viaje, del más viejo al último. */}
    {ult.length >= 3 && <Bloque><Encabezado t="Últimos viajes"><Explica>{u}/100 km</Explica></Encabezado><Curva datos={ult.map(l100)} color="var(--tinta)" dec={1} izquierda={fechaCorta(ult[0].inicio)} derecha={fechaCorta(ult.at(-1).inicio)} alto={110} /></Bloque>}
    {cs?.cargas && <><Linea /><Lista titulo="Cargas" dato={cs.promedio && `${num(cs.promedio.valor, 1)} ${u}/100`} pie="Con dos cargas a tanque lleno se calcula el consumo real.">
      {!cs.cargas.length && <Fila nombre="Todavía no anotaste ninguna" tenue />}
      {cs.cargas.map((c) => <Fila key={c.id} nombre={`${num(c.litros, 1)} ${u}${c.lleno ? ', lleno' : ''}`} detalle={fechaCorta(c.hora) + (c.precio ? `, ${plata(c.precio)}` : '')} icono="consumo" valor={cs.tramos[c.id] != null ? `${num(cs.tramos[c.id], 1)} /100` : undefined} onClick={() => a.abrir('carga', { carga: c })} />)}
    </Lista></>}
    {aguja && <LaAguja alCerrar={() => pon(false)} />}
  </>;
}
const AGUJA = ['Vacío', '1/8', '1/4', '3/8', '1/2', '5/8', '3/4', '7/8', 'Lleno'];
/** La persona dice qué marca la aguja del auto, y queda al lado de lo que dice el OBD2. */
const LaAguja = ({ alCerrar }) => { const a = usarAndar(); return <Hoja titulo="¿Qué marca la aguja?" texto="Mirá la del auto. Si está entre dos, la más cercana. Que lo toque quien no maneja." alCerrar={alCerrar}>{(cerrar) => <div className="datos g10" style={{ gridTemplateColumns: 'repeat(3, 1fr)' }}>{AGUJA.map((t, i) => <Boton key={t} tipo="suave" onClick={() => cerrar(() => a.hacer(async () => { await tablero.aguja({ octavos: i }); a.avisar(`Anotado: ${t.toLowerCase()}`); }))}>{t}</Boton>)}</div>}</Hoja>; };

export function UnaCarga({ carga, recarga, f }) {
  const a = usarAndar(), [borrar, pon] = useState(false);
  return <><Pagina titulo={carga ? 'Editar carga' : 'Anotar carga'} acciones={carga && <Redonda icono="borrar" d="Borrar carga" onClick={() => pon(true)} />}><FormCarga {...{ carga, recarga, f }} alTerminar={(t) => { a.volver(); if (t) a.avisar(t); }} /></Pagina>
    {borrar && <Pregunta titulo="¿Borrar esta carga?" texto="Cambia el promedio de consumo." si="Borrar" alNo={() => pon(false)} alSi={() => a.hacer(async () => { await tablero.borrarCarga({ id: carga.id }); a.cambio(); a.volver(); a.avisar('Carga borrada'); })} />}</>;
}
/**
 * Una carga son dos datos obligatorios, litros y cuánto se pagó, y si se llenó el tanque. La fecha y el odómetro se
 * completan solos. Lo usan la app y la ventana del widget: `alTerminar` recibe qué avisar.
 */
function FormCarga({ carga, recarga, f, foco, alTerminar }) {
  const autos = usarAutos(), [de, ponDe] = useState(carga?.auto ?? recarga?.auto ?? mirado), cual = autos.some((x) => x.id === de) ? de : f.auto?.id ?? null, enUso = cual === f.auto?.id;
  const a = usarAndar(), gnc = (autos.find((x) => x.id === cual) ?? f.auto)?.combustible === 'gnc', [tl, ponL] = useState(paraEscribir(carga?.litros ?? recarga?.litros, carga ? 3 : 1)), [tp, ponP] = useState(paraEscribir(carga?.precio));
  const [to, ponO] = useState(paraEscribir(carga ? carga.odometro : f.simulado ? null : val(f, 'odometro'), 0)), [cuando, ponC] = useState(carga?.hora ?? recarga?.hora ?? Date.now()), [lleno, ponLl] = useState(carga?.lleno ?? recarga?.lleno ?? true), [tocado, ponT] = useState(false), [mas, ponMas] = useState(false), [elige, ponE] = useState(false), [va, ponVa] = useState(false);
  const litros = leerNumero(tl), pague = leerNumero(tp), bien = litros > 0 && litros < 500 && pague > 0 && (!to || leerNumero(to) != null);
  const guardar = async () => { ponVa(true); try { await tablero.guardarCarga({ id: carga?.id ?? null, hora: cuando, litros, precio: pague, lleno, odometro: enUso || carga || tocado ? leerNumero(to) : null, auto: cual }); a.cambio(); alTerminar('Carga guardada'); } finally { ponVa(false); } };
  return <div className="col g16">
    {recarga && <AvisoCaja><Explica>El tanque pasó de {num(recarga.antes)} % a {num(recarga.despues)} %. La cantidad es aproximada: corregila con la del ticket.</Explica></AvisoCaja>}
    <CualAuto l={autos} cual={cual} onCambio={ponDe} />
    <CampoNumero n={gnc ? 'm³' : 'Litros'} v={tl} onCambio={ponL} dec={3} foco={foco && !recarga} />
    <CampoNumero n="Cuánto pagaste" v={tp} onCambio={ponP} antes="$" foco={foco && !!recarga} ayuda={litros > 0 && pague != null ? `${plata(pague / litros)} por ${gnc ? 'm³' : 'litro'}` : 'Completá los dos'} />
    <Opciones l={['Llené el tanque', 'No lo llené']} cual={lleno ? 0 : 1} onCambio={(i) => ponLl(i === 0)} />
    {mas ? <><Fila nombre="Fecha y hora" valor={`${dia(cuando)}, ${hora(cuando)}`} onClick={() => ponE(true)} /><CampoNumero n="Odómetro (opcional)" v={enUso || carga || tocado ? to : ''} onCambio={(x) => { ponT(true); ponO(x); }} dec={0} despues="km" /></> : <Boton tipo="texto" onClick={() => ponMas(true)}>Cambiar la fecha o el odómetro</Boton>}
    <Boton disabled={!bien || va} onClick={() => a.hacer(guardar)}>Guardar</Boton>
    {recarga && <Boton tipo="peligro" onClick={() => a.hacer(async () => { await tablero.noCargue(); alTerminar(null); })}>No cargué</Boton>}
    {elige && <Cuando t={cuando} alCerrar={() => ponE(false)} alElegir={ponC} />}
  </div>;
}
const medianoche = (t, atras = 0) => { const d = new Date(t); d.setHours(0, 0, 0, 0); d.setDate(d.getDate() - atras); return d; }, dos = (n) => String(n).padStart(2, '0'), HORAS = Array.from({ length: 24 }, (_, i) => dos(i)), MINUTOS = Array.from({ length: 60 }, (_, i) => dos(i));
/** El día y la hora, con ruedas. Los días van de hoy para atrás: una carga no se anota por adelantado. */
function Cuando({ t, alCerrar, alElegir }) {
  const [hoy] = useState(Date.now()), ini = new Date(t), atras = Math.max(0, Math.round((medianoche(hoy) - medianoche(t)) / 86400000)), [d, ponD] = useState(atras), [h, ponH] = useState(ini.getHours()), [m, ponM] = useState(ini.getMinutes());
  const dias = useMemo(() => Array.from({ length: Math.max(400, atras + 30) }, (_, i) => (i === 0 ? 'Hoy' : i === 1 ? 'Ayer' : fechaCorta(medianoche(hoy, i)))), []);
  return <Hoja titulo="Cuándo cargaste" alCerrar={alCerrar}>{(cerrar) => <><div className="ruedas"><Rueda l={dias} cual={d} onCambio={ponD} peso={2} /><Rueda l={HORAS} cual={h} onCambio={ponH} /><Rueda l={MINUTOS} cual={m} onCambio={ponM} /></div><Boton style={{ marginTop: 20 }} onClick={() => { const x = medianoche(hoy, d); x.setHours(h, m); cerrar(() => alElegir(Math.min(+x, Date.now()))); }}>Listo</Boton></>}</Hoja>;
}

/** La ventana para anotar una carga: la abren el widget, el aviso y el atajo, encima de lo que haya. */
export function VentanaCarga({ f }) {
  const [si, pon] = useState(false), [g] = useState(f); useEffect(() => { requestAnimationFrame(() => requestAnimationFrame(() => pon(true))); }, []);
  const cerrar = (t) => { pon(false); setTimeout(() => tablero.cerrarVentana({ texto: t ?? null }), 190); }; usarVolver(true, () => cerrar());
  return <div className={`ventana-carga ${si ? 'si' : ''}`} onClick={(e) => e.target === e.currentTarget && cerrar()}><div><div className="fila-h entre" style={{ paddingBottom: 8 }}><h1 className="t-grande">Anotar carga</h1><Redonda icono="cerrar" d="Cerrar" t={38} onClick={() => cerrar()} /></div><FormCarga recarga={g.recarga} f={g} foco alTerminar={cerrar} /></div></div>;
}
