import { useState } from 'react';
import { Curva, Datos, Explica, Fila, Icono, Lista, usarPedido } from './piezas.jsx';
import { duracion, hora, num } from './lib/formato.js';
import { CLAVES, tablero } from './lib/puente.js';

/** Se abre en su lugar, y lo de adentro se dibuja recién la primera vez. */
function Pliego({ chica, children, ...p }) {
  const [si, pon] = useState(false), [ya, ponYa] = useState(false);
  return <div className="grupo"><Fila {...p} className={`fila toca ${chica ? 'chica' : ''}`} aria-expanded={si} onClick={() => { ponYa(true); requestAnimationFrame(() => pon(!si)); }} final={<Icono n="despues" t={18} clase={`va gira ${si ? 'si' : ''}`} />} />
    <div className={`pliego ${si ? 'abierto' : ''}`} inert={!si}><div>{ya && <div className="contenido">{children()}</div>}</div></div></div>;
}

// Las que no son del OBD2: se calculan con lo que informa el motor.
const PROPIAS = { nm: { nombre: 'Par', unidad: 'Nm', decimales: 0 }, cv: { nombre: 'Potencia', unidad: 'CV', decimales: 0 } }, clave = (k) => CLAVES[k] ?? PROPIAS[k];
/** Lo mínimo que abarca cada curva, para que un cambio chico no parezca enorme. */
const RANGO = { '°C': 20, '%': 20, V: 2, rpm: 1000, kPa: 20, bar: 0.5, 'L/h': 2, 'L/100 km': 5, 'km/h': 20, m: 50, 'g/s': 5, CV: 20, Nm: 40, '°': 10, hPa: 5, km: 5 };
const GRUPOS = [
  ['Consumo', 'consumo', 'var(--violeta)', ['l100', 'lh', 'nivel', 'nivelCrudo', 'autonomia', 'caudal', 'caudalMasa', 'lambda', 'ajusteCorto', 'ajusteLargo', 'etanol', 'riel']],
  ['Motor', 'motor', 'var(--turquesa)', ['cv', 'nm', 'rpm', 'carga', 'cargaAbs', 'acelerador', 'pedal', 'avance', 'par']],
  ['Turbo y aire', 'graficos', 'var(--azul)', ['turbo', 'map', 'maf', 'baro', 'tempAdmision']],
  ['Temperaturas', 'gota', 'var(--naranja)', ['tempMotor', 'tempAceite', 'tempCat', 'tempAfuera']],
  ['Recorrido y GPS', 'lugar', 'var(--verde)', ['pendiente', 'altura', 'precision', 'presionCelu']],
  ['El auto', 'auto', 'var(--azul)', ['voltaje', 'odometro', 'tiempoMotor', 'kmBorrado', 'kmFalla']],
];
const segundos = (ms) => (ms < 60_000 ? `${Math.round(ms / 1000)} s` : duracion(ms));

/** Todo lo que se sabe del viaje, plegado: se abre lo que interesa. */
export function MasDatos({ v }) {
  const d = usarPedido(() => tablero.detalle({ id: v.id }), [v.id], null);
  if (d === null) return <Lista titulo="Todos los datos"><Fila nombre="Buscando…" tenue /></Lista>;
  const x = d?.datos, m = d?.manejo; if (!x || !Object.keys(x).length) return null;
  const cuantos = GRUPOS.flatMap((g) => g[3]).filter((k) => x[k]).length + (x.vel ? 1 : 0);
  return <Lista titulo="Todos los datos" dato={`${cuantos} datos`} pie={d.completo ? 'Tocá cada uno para ver su curva. La potencia sale del par que informa el motor y sus vueltas.' : 'De este viaje quedó sólo el recorrido: los del motor se guardan en los que graba esta versión, o si todavía está su registro.'}>
    {m && <Pliego nombre="Manejo" detalle={resumenManejo(m)} icono="tablero">{() => <Manejo m={m} x={x} />}</Pliego>}
    {d.tramos?.length > 1 && <Pliego nombre="Por tramos" detalle={`De a ${num(d.tramos[0].a - d.tramos[0].de)} km`} icono="viaje">{() => <Tramos l={d.tramos} />}</Pliego>}
    {GRUPOS.map(([t, icono, color, ks]) => { const van = ks.filter((k) => x[k]); return van.length > 0 && <Pliego key={t} nombre={t} detalle={van.slice(0, 3).map((k) => clave(k).nombre).join(', ') + (van.length > 3 ? ` y ${van.length - 3} más` : '')} icono={icono}>{() => <>
      {t === 'Consumo' && <Consumo m={m} x={x} v={v} />}{t === 'Motor' && <Motor m={m} x={x} />}{t === 'Temperaturas' && m?.calento != null && <div style={{ paddingBottom: 14 }}><Datos tam={22} l={[['Tardó en calentar', segundos(m.calento)], ['Al salir', num(x.tempMotor?.ini), '°C']]} /></div>}{t === 'Recorrido y GPS' && m?.cuestas && <div style={{ paddingBottom: 14 }}><Reparto l={[['Subiendo', m.cuestas[0], 'var(--naranja)'], ['Llano', m.cuestas[1], 'var(--verde)'], ['Bajando', m.cuestas[2], 'var(--azul)']]} /></div>}
      {van.map((k) => <Una key={k} k={k} s={x[k]} d={d} color={color} />)}</>}</Pliego>; })}
  </Lista>;
}

const FINAL = new Set(['odometro', 'tiempoMotor', 'kmBorrado', 'kmFalla', 'autonomia', 'nivel', 'nivelCrudo']);
/** Un dato: entre cuánto anduvo y, al tocarlo, su curva. */
function Una({ k, s, d, color }) {
  const { nombre, unidad, decimales: dec } = clave(k), n = (z) => (k === 'tiempoMotor' ? segundos(z * 1000) : num(z, dec)), un = k === 'tiempoMotor' ? '' : ` ${unidad === 'L/100 km' ? 'L/100' : unidad}`;
  if (n(s.min) === n(s.max)) return <Fila className="fila chica" nombre={nombre} detalle="Igual todo el viaje" valor={`${n(s.fin)}${un}`} colorValor="var(--tinta)" />;
  // Un promedio de lo que se acumula, o del consumo a cada instante, no dice nada.
  const final = FINAL.has(k);
  return <Pliego chica nombre={nombre} detalle={final ? `De ${n(s.ini)} a ${n(s.fin)}${un}` : `Entre ${n(s.min)} y ${n(s.max)}${un}`} valor={final || k === 'l100' ? null : `${n(s.prom)}${un}`} colorValor="var(--tinta)">{() => <>
    <Curva datos={s.s} color={color} unidad={unidad} dec={dec} rango={RANGO[unidad] ?? 0} minimo={k === 'nivel' || k === 'nivelCrudo' ? 0 : undefined} maximo={k === 'nivel' || k === 'nivelCrudo' ? 100 : undefined} alto={120} izquierda={hora(d.desde)} derecha={hora(d.hasta)} />
    {!final && <Explica style={{ marginTop: 8 }}>Lo más alto, a las {hora(s.tMax)}. Lo más bajo, a las {hora(s.tMin)}.</Explica>}</>}</Pliego>;
}

/** Cuánto del total fue cada parte. */
function Reparto({ l }) {
  const van = l.filter((x) => x[1] > 0), total = van.reduce((s, x) => s + x[1], 0); if (!total) return null;
  return <><div className="reparto">{van.map(([n, ms, c]) => <i key={n} style={{ flex: ms, background: c }} />)}</div><div className="reparto-dice">{van.flatMap(([n, ms, c]) => [<span key={n} style={{ '--c': c }}>{n}</span>, <span key={`${n} t`} className="gris">{segundos(ms)}, {num((ms / total) * 100)} %</span>])}</div></>;
}
const veces = (n, una, varias) => (n === 0 ? `Sin ${varias}` : n === 1 ? `1 ${una}` : `${n} ${varias}`);
const resumenManejo = (m) => `${veces(m.frenadas, 'frenada fuerte', 'frenadas fuertes')}, ${veces(m.aceleradas, 'acelerada fuerte', 'aceleradas fuertes').toLowerCase()}`;
function Manejo({ m, x }) {
  return <><Reparto l={[['Parado', m.bandas[0], 'var(--borde)'], ['Hasta 40 km/h', m.bandas[1], 'var(--verde)'], ['40 a 80', m.bandas[2], 'var(--turquesa)'], ['80 a 120', m.bandas[3], 'var(--violeta)'], ['Más de 120', m.bandas[4], 'var(--naranja)']]} />
    <div style={{ marginTop: 24 }}><Datos tam={22} l={[['Frenadas fuertes', String(m.frenadas)], ['Aceleradas fuertes', String(m.aceleradas)], ['La mayor frenada', num(m.frenada), 'km/h por s'], ['La mayor acelerada', num(m.acelerada), 'km/h por s'], ['Arrancadas', String(m.arrancadas)],
      ...(m.a60 != null ? [['De 0 a 60', num(m.a60, 1), 's']] : []), ...(m.a100 != null ? [['De 0 a 100', num(m.a100, 1), 's']] : []), ...(x.vel ? [['Máxima, a las', hora(x.vel.tMax)]] : [])]} /></div></>;
}
function Consumo({ m, x, v }) {
  const l = [...(v.litros != null ? [['Usó', num(v.litros, 2), 'L'], ['Rindió', num(v.litros > 0 ? v.km / v.litros : null, 1), 'km/L']] : []), ...(m?.ralenti > 0 ? [['Parado, en marcha', segundos(m.ralenti)], ...(m.ralentiL != null ? [['Gastó parado', num(m.ralentiL, 2), 'L']] : [])] : []), ...(m?.corte != null ? [['Sin gastar, andando', segundos(m.corte)]] : []), ...(x.nivel ? [['Tanque', `${num(x.nivel.ini)} a ${num(x.nivel.fin)}`, '%']] : [])];
  return l.length > 0 && <div style={{ paddingBottom: 14 }}><Datos tam={22} l={l} />{m?.corte != null && <Explica style={{ marginTop: 14 }}>Al soltar el acelerador andando, el motor puede cortar la nafta.</Explica>}</div>;
}
const Motor = ({ m, x }) => <div style={{ paddingBottom: 14 }}>{(x.cv || x.nm) && <div style={{ marginBottom: 22 }}><Datos tam={22} l={[...(x.cv ? [['Potencia máxima', num(x.cv.max), 'CV']] : []), ...(x.nm ? [['Par máximo', num(x.nm.max), 'Nm']] : [])]} /></div>}
  {m?.rpm && <Reparto l={[['Hasta 1.500 rpm', m.rpm[0], 'var(--verde)'], ['1.500 a 2.500', m.rpm[1], 'var(--turquesa)'], ['2.500 a 3.500', m.rpm[2], 'var(--naranja)'], ['Más de 3.500', m.rpm[3], 'var(--rojo)']]} />}</div>;
function Tramos({ l }) {
  const con = l.some((t) => t.l100 != null), alt = l.some((t) => t.sube != null);
  return <table className="tabla"><thead><tr><th>Km</th><th>Tiempo</th><th>Prom.</th><th>Máx.</th>{alt && <th>Desnivel</th>}{con && <th>L/100</th>}</tr></thead><tbody>{l.map((t) => <tr key={t.de}><td>{num(t.de)} a {num(t.a, Math.abs(t.a - Math.round(t.a)) > 0.15 ? 1 : 0)}</td><td>{Math.floor(t.ms / 60000)}:{String(Math.floor((t.ms % 60000) / 1000)).padStart(2, '0')}</td><td>{num(((t.a - t.de) / t.ms) * 3_600_000)}</td><td>{num(t.max)}</td>{alt && <td>{t.sube > 0 ? '+' : ''}{num(t.sube)}</td>}{con && <td>{num(t.l100, 1)}</td>}</tr>)}</tbody></table>;
}
