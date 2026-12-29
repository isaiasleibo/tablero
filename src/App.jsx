import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { App as Capa } from '@capacitor/app';
import { SystemBars, SystemBarsStyle } from '@capacitor/core';
import { Haptics } from '@capacitor/haptics';
import { Andar, Icono, Pregunta, Redonda, Rollo, Titulo, usarCada, usarVolver, volverAtras } from './piezas.jsx';
import { esNativo, inicial, tablero } from './lib/puente.js';
import { num, reloj } from './lib/formato.js';
import { Inicio } from './Inicio.jsx';
import { ElDia, Repetir, UnViaje, Viajes } from './Viajes.jsx';
import { Consumos, UnaCarga, VentanaCarga } from './Consumo.jsx';
import { Adaptador, Obds, Registro } from './Obd.jsx';
import { CorregirAltura, Diagnostico, LosAjustes, LosAutos, LosPermisos, UnAuto } from './Ajustes.jsx';
import { Conflictos, Cuenta } from './Cuenta.jsx';
import { Clima } from './Clima.jsx';
import { Actualizar } from './Version.jsx';
import { Asistente } from './Asistente.jsx';

const PARTES = [['inicio', 'Inicio', 'casa'], ['viajes', 'Viajes', 'viaje'], ['consumo', 'Consumo', 'consumo'], ['obd', 'OBD2', 'motor'], ['ajustes', 'Ajustes', 'ajustes']];
/** Lo que se abre encima de una sección: `a.abrir('dia', { ids })`. */
const ENCIMA = { viaje: UnViaje, dia: ElDia, repetir: Repetir, carga: UnaCarga, auto: UnAuto, autos: LosAutos, adaptador: Adaptador, registro: Registro, permisos: LosPermisos, altura: CorregirAltura, clima: Clima, cuenta: Cuenta, conflictos: Conflictos, diagnostico: Diagnostico, version: Actualizar };
/** Las que no muestran nada en vivo: no se vuelven a armar cuando llegan datos. */
const QUIETAS = new Set(['viaje', 'dia', 'repetir']);

/** Lo que se ve en un instante: dos veces por segundo, y sólo si cambió. El recorrido viaja aparte, porque es largo. */
function usarFoto(calma) {
  const [f, pon] = useState(null), antes = useRef(''), traza = useRef({ id: 0, n: -1, l: [] });
  // Durante la repetición, de fondo, alcanza con menos.
  usarCada(calma ? 2500 : 500, async () => {
    const t = traza.current, e = await tablero.estado({ viaje: t.id, puntos: t.n });
    if (e.viaje) { if (e.viaje.traza) traza.current = { id: e.viaje.id, n: e.viaje.puntos, l: e.viaje.traza }; e.viaje.traza = traza.current.l; } else traza.current = { id: 0, n: -1, l: [] };
    // Sin un viaje, la hora sola no cambia nada de lo que se ve.
    const s = JSON.stringify({ ...e, hora: e.viaje ? Math.floor(e.hora / 1000) : 0, viaje: e.viaje && { ...e.viaje, traza: 0 } }); if (s !== antes.current) { antes.current = s; pon(e); }
  });
  return f;
}
const verTema = (t) => { const o = t === 'oscuro' || (t !== 'claro' && matchMedia('(prefers-color-scheme: dark)').matches); document.documentElement.dataset.tema = o ? 'oscuro' : 'claro'; if (esNativo) SystemBars.setStyle({ style: o ? SystemBarsStyle.Dark : SystemBarsStyle.Light }).catch(() => {}); };

export function App() {
  const [pila, ponPila] = useState([]), f = usarFoto(pila.some((x) => x.que === 'repetir' && !x.va)), [aj, ponAj] = useState(inicial.ajustes), [parte, ponParte] = useState(0), [viene, ponViene] = useState(null), [permisos, ponPermisos] = useState([]), [cambios, sumar] = useState(0), [terminar, ponTerminar] = useState(false), [aviso, ponAviso] = useState(null);
  const n = useRef(0), visto = useRef(Date.now() - 6000), tAviso = useRef(0);
  useEffect(() => { verTema(aj.tema); const m = matchMedia('(prefers-color-scheme: dark)'), g = () => verTema(aj.tema); m.addEventListener('change', g); return () => m.removeEventListener('change', g); }, [aj.tema]);
  usarCada(3000, async () => { const p = (await tablero.permisos()).permisos; ponPermisos((a) => (JSON.stringify(a) === JSON.stringify(p) ? a : p)); });
  useEffect(() => { if (!esNativo) return; const l = [Capa.addListener('backButton', () => { if (!volverAtras()) Capa.minimizeApp(); }), tablero.addListener('cambio', () => sumar((x) => x + 1))]; return () => l.forEach((x) => x.then((y) => y.remove())); }, []);

  const avisar = useCallback((t) => { clearTimeout(tAviso.current); const id = ++n.current; ponAviso({ id, t }); tAviso.current = setTimeout(() => ponAviso((a) => (a?.id === id ? { ...a, va: true } : a)), 4000); }, []);
  const a = useMemo(() => {
    const sacar = (id) => setTimeout(() => ponPila((l) => l.filter((x) => x.id !== id)), 360);
    const volver = () => ponPila((l) => { const u = l.findLast((x) => !x.va); if (!u) return l; sacar(u.id); return l.map((x) => (x === u ? { ...x, va: true } : x)); });
    return {
      avisar, volver, cambio: () => sumar((x) => x + 1), terminar: () => ponTerminar(true),
      abrir: (que, p = {}) => ponPila((l) => [...l, { id: ++n.current, que, p }]),
      ir: (i) => { ponPila([]); ponParte((x) => { if (x !== i) ponViene(x); return i; }); },
      /** Hace algo que tarda y, si falla, dice por qué. */
      hacer: async (g) => { try { return await g(); } catch (e) { avisar(e?.message || 'Algo salió mal'); } },
      pedir: async (id) => { const r = await tablero.pedirPermiso({ id }).catch(() => null); if (r) ponPermisos(r.permisos); },
      ajustar: async (cual, valor) => ponAj(await tablero.ponerAjuste({ cual, valor })), releerAjustes: async () => ponAj(await tablero.ajustes()),
    };
  }, []);
  // Siempre el mismo mientras no cambie: si no, con cada dato se rearmaba toda la app, también lo tapado.
  const todo = useMemo(() => ({ ...a, aj, permisos, faltan: permisos.filter((p) => !p.si), cambios, parte }), [a, aj, permisos, cambios, parte]);
  useEffect(() => { const x = f?.aviso; if (x && x.hora > visto.current) { visto.current = x.hora; avisar(x.texto); } }, [f?.aviso?.hora]);
  const hay = pila.filter((x) => !x.va).length;
  usarVolver(parte !== 0, () => a.ir(0)); usarVolver(hay > 0, a.volver);
  if (!f) return null;
  if (inicial.ventana) return <Andar.Provider value={todo}><VentanaCarga f={f} /></Andar.Provider>;
  if (!aj.asistente) return <Andar.Provider value={todo}><Asistente f={f} alTerminar={() => a.ajustar('asistente', true)} /><Aviso x={aviso} /></Andar.Provider>;
  const v = f.viaje;
  return <Andar.Provider value={todo}>
    <Secciones f={f} parte={parte} viene={viene} atras={hay > 0} graba={!!v} alIr={(i) => { if (esNativo) Haptics.selectionChanged().catch(() => {}); a.ir(i); }} />
    {pila.map((x, i) => <Encima key={x.id} x={x} tapada={pila.slice(i + 1).filter((y) => !y.va)} f={f} />)}
    {terminar && v && <Pregunta titulo="¿Terminar el viaje?" texto={v.km < 0.5 ? 'Todavía no llega a 500 m: si lo terminás ahora, no se guarda.' : `${num(v.km, 1)} km en ${reloj(f.hora - v.inicio)}.`} si="Terminar" alNo={() => ponTerminar(false)} alSi={() => a.hacer(async () => { if ((await tablero.detener()).guardado) { a.cambio(); avisar('Viaje guardado'); } })} />}
    <Aviso x={aviso} />
  </Andar.Provider>;
}

/** Lo de encima entra desde la derecha, entero; la repetición se abre desde adentro. */
function Encima({ x, tapada, f }) {
  const [e, pon] = useState('antes'), [oculta, ponOculta] = useState(false), C = ENCIMA[x.que], T = tapada.length > 0;
  useEffect(() => { const r = requestAnimationFrame(() => requestAnimationFrame(() => pon(''))); return () => cancelAnimationFrame(r); }, []);
  useEffect(() => { ponOculta(false); if (T) { const t = setTimeout(() => ponOculta(true), 480); return () => clearTimeout(t); } }, [T]);
  const cual = x.va ? 'ido' : e || (T ? `tapada ${tapada[0].que === 'repetir' ? 'bajo-peli' : ''}` : '');
  const g = useRef(f), activa = !T && !x.va; if (activa && !QUIETAS.has(x.que)) g.current = f; const ve = g.current;
  const cuerpo = useMemo(() => <C {...x.p} f={ve} activa={activa} />, [C, x.p, ve, activa]);
  return <div className={`encima ${x.que === 'repetir' ? 'adentro-de' : ''} ${cual} ${oculta ? 'oculta' : ''}`}>{cuerpo}</div>;
}

function Secciones({ f: ahora, parte, viene, atras, graba, alIr }) {
  const quieta = useRef(ahora), vistas = useRef(new Set([0])), [oculta, pon] = useState(false); vistas.current.add(parte);
  // Tapado por otra pantalla no hace falta seguir los datos.
  if (!atras) quieta.current = ahora; const f = quieta.current;
  useEffect(() => { pon(false); if (atras) { const t = setTimeout(() => pon(true), 450); return () => clearTimeout(t); } }, [atras]);
  return <div className={`secciones ${atras ? 'atras' : ''} ${oculta ? 'oculta' : ''}`}>
    {PARTES.map(([k, t], i) => vistas.current.has(i) && <div key={k} className={`seccion ${i === parte ? `activa ${viene == null ? 'quieta' : ''}` : i === viene ? 'sale' : ''}`} style={{ '--s': (i === parte ? i > viene : parte > i) ? 1 : -1 }}><Parte i={i} titulo={t} f={f} activa={i === parte && !atras} /></div>)}
    <Barra parte={parte} graba={graba} alIr={alIr} />
  </div>;
}
function Parte({ i, titulo, f, activa }) {
  // Una sección escondida no se vuelve a dibujar.
  const guardada = useRef(f); if (activa) guardada.current = f; const g = guardada.current;
  return useMemo(() => (i === 0 ? <Inicio f={g} activa={activa} /> : i === 1 ? <Viajes f={g} /> : <Rollo barra><div className="adentro"><Titulo t={titulo}>{i === 2 && <MasCarga f={g} />}</Titulo>{i === 2 ? <Consumos f={g} /> : i === 3 ? <Obds f={g} /> : <LosAjustes f={g} />}</div></Rollo>), [g, activa]);
}
function MasCarga({ f }) { return <Andar.Consumer>{(a) => <Redonda icono="mas" d="Anotar carga" llena onClick={() => a.abrir('carga', { recarga: f.recarga })} />}</Andar.Consumer>; }

/** La barra flota sobre lo que haya. La línea del recorrido marca la sección: una punta sale antes y la otra la alcanza. */
function Barra({ parte, graba, alIr }) {
  const antes = useRef(parte), va = useRef(true); if (antes.current !== parte) { va.current = parte > antes.current; antes.current = parte; }
  return <nav className="barra"><div className="marca" style={{ '--a': parte, '--ti': va.current ? '.5s' : '.26s', '--td': va.current ? '.26s' : '.5s' }}><i /></div>
    {PARTES.map(([k, t, ic], i) => <button key={k} className={i === parte ? 'si' : ''} aria-current={i === parte ? 'page' : undefined} onClick={() => i !== parte && alIr(i)}><span className="ico"><Icono key={String(i === parte)} n={ic} t={25} lleno={i === parte} clase="salta" />{i === 0 && graba && <i className="vivo" />}</span>{t}</button>)}</nav>;
}

/** Lo que avisa la app: baja desde arriba, encima de todo, y se va solo o empujándolo hacia arriba. */
function Aviso({ x }) {
  const [d, pon] = useState(0), y = useRef(null), [fuera, ponFuera] = useState(0);
  if (!x || fuera === x.id) return null;
  return <div className="avisos" role="status"><div key={x.id} className={`aviso ${x.va ? 'va' : ''}`} style={d ? { transform: `translateY(${d}px)`, transition: 'none' } : undefined} onPointerDown={(e) => { y.current = e.clientY; e.currentTarget.setPointerCapture(e.pointerId); }} onPointerMove={(e) => y.current != null && pon(Math.min(0, e.clientY - y.current))} onPointerUp={() => { y.current = null; if (d < -30) ponFuera(x.id); pon(0); }}>{x.t}</div></div>;
}
