import { createContext, useCallback, useContext, useEffect, useLayoutEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { ACTIVOS, LLENOS, TRAZOS } from './iconos.js';
import { alEscribir, num } from './lib/formato.js';
import { tablero } from './lib/puente.js';

/** Por dónde se anda en la app: abrir, volver, avisar, permisos. Lo arma App.jsx. */
export const Andar = createContext(null);
export const usarAndar = () => useContext(Andar);

/* ---------- el botón de volver de Android ---------- */
const vueltas = [];
/** Mientras `si`, volver hace `f`. El último que se anotó va primero. */
export function usarVolver(si, f) {
  const r = useRef(f); r.current = f;
  useEffect(() => { if (!si) return; const x = () => r.current(); vueltas.push(x); return () => { vueltas.splice(vueltas.indexOf(x), 1); }; }, [si]);
}
export const volverAtras = () => { const x = vueltas.at(-1); if (x) x(); return !!x; };

/* ---------- movimiento ---------- */
/** Entra subiendo un poco, una sola vez: lo de más abajo espera más, y lo que no se ve ya está puesto. */
export function usarAparece() {
  const r = useRef(null);
  useLayoutEffect(() => { const e = r.current, y = e.getBoundingClientRect().top; if (y <= innerHeight) { e.style.animationDelay = `${(Math.max(0, y) / innerHeight) * 200}ms`; e.classList.add('aparece'); e.addEventListener('animationend', (x) => { if (x.target === e) e.classList.remove('aparece'); }); } }, []);
  return r;
}
/** Le pone la clase `visto` la primera vez que se ve: para lo que se dibuja o se llena. */
export function usarVisto(clave) {
  const r = useRef(null);
  useEffect(() => { const e = r.current; if (!e) return; const o = new IntersectionObserver(([x]) => { if (x.isIntersecting) { e.classList.add('visto'); o.disconnect(); } }, { threshold: 0.25 }); o.observe(e); return () => o.disconnect(); }, [clave]);
  return r;
}
/** El tamaño de algo, en px. */
export function usarTam() {
  const r = useRef(null), [t, pon] = useState(null);
  useLayoutEffect(() => { const m = () => { const { clientWidth: w, clientHeight: h } = r.current; pon((a) => (a && a.w === w && a.h === h ? a : { w, h })); }; m(); const o = new ResizeObserver(m); o.observe(r.current); return () => o.disconnect(); }, []);
  return [r, t];
}
/** Un total que cuenta desde cero al aparecer. Después, si cambia, cambia derecho. */
export function Contando({ v, dec = 0 }) {
  const [x, pon] = useState(0);
  useEffect(() => { let vivo = true; const t0 = performance.now() + 60; const f = (t) => { if (!vivo) return; const k = Math.min(1, Math.max(0, (t - t0) / 900)); pon(1 - (1 - k) ** 4); if (k < 1) requestAnimationFrame(f); }; requestAnimationFrame(f); return () => { vivo = false; }; }, []);
  return num(v == null ? null : v * x, dec);
}
/** Un número que rueda como un odómetro: sólo se mueven las cifras que cambian. */
export const Cifras = ({ t }) => <span className="cifras" aria-label={t}>{[...t].map((c, i) => <Cifra key={t.length - i} c={c} />)}</span>;
function Cifra({ c }) {
  const [x, pon] = useState({ c, antes: null, n: 0 });
  if (x.c !== c) pon({ c, antes: /\d/.test(x.c) && /\d/.test(c) ? x.c : null, n: x.n + 1 });
  if (x.antes == null) return <span aria-hidden="true">{c}</span>;
  return <span aria-hidden="true" style={{ '--s': c > x.antes ? 1 : -1 }}><span key={x.n} className="entra">{c}</span><span key={-x.n} className="sale">{x.antes}</span></span>;
}

/* ---------- piezas ---------- */
export function Icono({ n, t = 24, lleno, clase = '', ...p }) {
  const a = lleno && ACTIVOS[n], trazo = { fill: 'none', stroke: 'currentColor', strokeLinecap: 'round', strokeLinejoin: 'round' };
  return <svg className={`ic ${clase}`} viewBox="0 0 24 24" width={t} height={t} aria-hidden="true" {...p}>
    {a ? <><path d={a[0]} fill="currentColor" fillRule="evenodd" />{a[1] && <path d={a[1]} {...trazo} strokeWidth={a[2]} />}</> : LLENOS[n] ? <path d={LLENOS[n]} fill="currentColor" /> : <path d={TRAZOS[n]} {...trazo} strokeWidth="2" />}
  </svg>;
}
export const Linea = () => <div className="linea" />;
/** Un bloque de la pantalla: sin caja, separado del de arriba por una línea. */
export function Bloque({ linea = true, onClick, children }) {
  const r = usarAparece(), T = onClick ? 'button' : 'section';
  return <T ref={r} className={`bloque ${linea ? 'con' : ''} ${onClick ? 'toca' : ''}`} onClick={onClick}>{children}</T>;
}
export function AvisoCaja({ tono = 'var(--naranja)', onClick, children }) { const r = usarAparece(), T = onClick ? 'button' : 'div'; return <T ref={r} className={`caja-aviso ${onClick ? 'toca' : ''}`} style={{ '--tono': tono }} onClick={onClick}>{children}</T>; }
export function Lista({ titulo, dato, pie, children }) {
  const r = usarAparece();
  return <section ref={r} className="lista">{titulo && <div className="cabeza"><h2 className="t-titulo">{titulo}</h2>{dato && <span className="t-chico gris">{dato}</span>}</div>}{children}{pie && <p className="pie">{pie}</p>}</section>;
}
export function Fila({ nombre, detalle, icono, valor, colorValor, tenue, peligro, tono, flecha = true, final, onClick, ...p }) {
  const T = onClick ? 'button' : 'div';
  return <T className={`fila ${onClick ? 'toca' : ''}`} onClick={onClick} {...p}>
    {icono && <Icono n={icono} t={25} style={{ color: tono }} />}
    <span className="crece"><span style={{ display: 'block', color: peligro ? 'var(--error)' : tenue ? 'var(--gris)' : undefined }}>{nombre}</span>{detalle && <span className="explica" style={{ display: 'block' }}>{detalle}</span>}</span>
    {valor && <span className="valor" style={{ color: colorValor ?? 'var(--gris)' }}>{valor}</span>}
    {final ?? (onClick && flecha && !peligro && <Icono n="despues" t={18} clase="va" />)}
  </T>;
}
export function FilaLlave({ si, nombre, detalle, icono, onCambio }) {
  return <button className={`fila toca ${si ? 'si' : ''}`} role="switch" aria-checked={si} onClick={() => onCambio(!si)}><Icono n={icono} t={25} /><span className="crece"><span style={{ display: 'block' }}>{nombre}</span><span className="explica" style={{ display: 'block' }}>{detalle}</span></span><span className="llave"><i /></span></button>;
}

/** El número con su unidad. Sin dato, «--» en gris. Si no entra, se achica. */
export function Numero({ v, u, tam = 26, color, children }) {
  const r = useRef(null);
  useLayoutEffect(() => { const e = r.current; e.style.fontSize = `${tam}px`; const hay = e.clientWidth, pide = e.scrollWidth; if (hay > 0 && pide > hay + 1) e.style.fontSize = `${Math.max(12, Math.floor((tam * hay) / pide))}px`; });
  return <span ref={r} className={`numero ${v === '--' ? 'sin' : ''}`} style={{ color }}>{children ?? v}{u && <small>{u}</small>}</span>;
}
export const Dato = ({ n, v, u, tam, children, ...p }) => <div className="dato" {...p}><div className="explica">{n}</div><Numero v={v} u={u} tam={tam}>{children}</Numero></div>;
/** Los datos en columnas parejas: [nombre, valor, unidad]. */
export const Datos = ({ l, columnas = 2, tam = 26 }) => <div className="datos" style={{ gridTemplateColumns: `repeat(${columnas}, minmax(0, 1fr))` }}>{l.map(([n, v, u]) => <Dato key={n} n={n} v={typeof v === 'object' ? undefined : v} u={u} tam={tam}>{typeof v === 'object' ? v : undefined}</Dato>)}</div>;
export const Chapa = ({ tono, children }) => <span className="chapa" style={{ '--tono': tono }}>{children}</span>;
export const Medido = ({ si }) => <Chapa tono={si ? 'var(--verde)' : 'var(--naranja)'}>{si ? 'Medido' : 'Estimado'}</Chapa>;
export const Encabezado = ({ t, children }) => <div className="encabezado"><h2 className="t-titulo">{t}</h2>{children}</div>;
export const Explica = ({ children, ...p }) => <p className="explica" {...p}>{children}</p>;
export function Nivel({ f }) { const r = useRef(null), [ve, pon] = useState(false); useEffect(() => { const o = new IntersectionObserver(([x]) => { if (x.isIntersecting) { pon(true); o.disconnect(); } }); o.observe(r.current); return () => o.disconnect(); }, []); return <div ref={r} className={`nivel ${(f ?? 100) < 12 ? 'poco' : ''}`}>{f > 0 && <i style={{ width: ve ? `${Math.max(4, Math.min(100, f))}%` : 0 }} />}</div>; }

/** Una curva con su escala. Donde faltó el dato queda el hueco: no se une con una línea inventada. */
export function Curva({ datos, color, unidad = '', minimo, maximo, rango = 0, dec = 0, izquierda, derecha = '', alto = 140 }) {
  const visto = usarVisto(), [caja, tam] = usarTam(), hay = datos.filter((x) => x != null), id = useRef(`r${Math.random().toString(36).slice(2)}`).current;
  let a = Math.min(...hay, minimo ?? Infinity), b = Math.max(...hay, maximo ?? -Infinity); if (b - a < 1e-6) { a -= 1; b += 1; }
  // Con un rango mínimo, un cambio chico no parece una montaña. Lo que no baja de cero no muestra negativos.
  if (hay.length && b - a < rango) { const m = (a + b) / 2, piso = a >= 0 ? Math.max(0, m - rango / 2) : m - rango / 2; a = piso; b = piso + rango; }
  const lineas = [], areas = [];
  if (tam && hay.length > 1) {
    const x = (i) => ((tam.w * i) / (datos.length - 1)).toFixed(1), y = (v) => (tam.h * (1 - (v - a) / (b - a))).toFixed(1);
    for (let i = 0; i < datos.length; i++) { if (datos[i] == null) continue; const d = i; let p = `M${x(i)} ${y(datos[i])}`; while (i + 1 < datos.length && datos[i + 1] != null) { i++; p += `L${x(i)} ${y(datos[i])}`; } lineas.push(p); areas.push(`${p}L${x(i)} ${tam.h}L${x(d)} ${tam.h}Z`); }
  }
  const poco = hay.length < 2;
  return <div className="curva" ref={visto}>
    <div className={`cuerpo ${poco ? 'sin-datos' : ''}`} style={{ height: poco ? alto + 24 : alto }}>
      {poco && <Explica>Sin datos todavía</Explica>}
      {!poco && <div className="escala etiqueta">{[b, (a + b) / 2, a].map((v, i) => <span key={i}>{num(v, b - a < 4 && dec === 0 ? 1 : dec)}</span>)}</div>}
      <div className="dibujo" ref={caja} style={poco ? { display: 'none' } : undefined}>{tam && !poco && <svg aria-hidden="true">
        <defs><linearGradient id={id} x1="0" x2="0" y1="0" y2="1"><stop offset="0" stopColor={color} stopOpacity=".3" /><stop offset="1" stopColor={color} stopOpacity=".04" /></linearGradient></defs>
        {[0, 1, 2].map((k) => <line key={k} x1="0" x2={tam.w} y1={(tam.h * k) / 2} y2={(tam.h * k) / 2} stroke="var(--linea)" />)}
        <g className="tapa">{areas.map((d, i) => <path key={i} d={d} fill={`url(#${id})`} />)}{lineas.map((d, i) => <path key={i} d={d} fill="none" stroke={color} strokeWidth="2.5" strokeLinecap="round" strokeLinejoin="round" />)}</g>
      </svg>}</div>
    </div>
    {!poco && <div className="bajo etiqueta"><span>{izquierda || unidad}</span><span>{derecha}</span></div>}
  </div>;
}

/* ---------- botones ---------- */
export const Boton = ({ tipo = '', icono, tintaIcono, t = 20, children, ...p }) => <button className={`boton cede ${tipo}`} {...p}>{icono && <Icono n={icono} t={t} style={{ color: tintaIcono }} />}{children}</button>;
export const Redonda = ({ icono, d, t = 44, llena, ...p }) => <button className={`redonda cede ${llena ? 'clara' : ''}`} aria-label={d} style={{ width: t, height: t }} {...p}><Icono key={icono} n={icono} t={t / 2} /></button>;
/** Elegir una entre pocas: la elegida se desliza. */
export const Opciones = ({ l, cual, onCambio }) => <div className="opciones" role="radiogroup" style={{ '--n': l.length, '--x': Math.max(0, cual) }}>{cual >= 0 && <i />}{l.map((t, i) => <button key={t} role="radio" aria-checked={i === cual} className={i === cual ? 'si' : ''} onClick={() => onCambio(i)}><Entra t={t} /></button>)}</div>;
/** Un texto de un renglón que se achica para entrar. */
export function Entra({ t, min = 9 }) { const r = useRef(null); useLayoutEffect(() => { const e = r.current, c = e.parentElement; e.style.fontSize = ''; const hay = c.clientWidth - 8, pide = e.offsetWidth; if (hay > 0 && pide > hay) e.style.fontSize = `${Math.max(min, parseFloat(getComputedStyle(e).fontSize) * hay / pide)}px`; }, [t]); return <span ref={r} style={{ display: 'inline-block' }}>{t}</span>; }

/* ---------- campos ---------- */
export function Campo({ n, v, onCambio, teclado = 'text', antes, despues, ayuda, clase = '', refe, ...p }) {
  return <label className={`campo ${clase}`}><span className="caja"><span className="etiqueta" style={{ display: 'block' }}>{n}</span><span className="renglon">{antes && <span className="antes">{antes}</span>}<input ref={refe} aria-label={n} value={v} inputMode={teclado} enterKeyHint="next" autoComplete="off" onChange={(e) => onCambio(e.target.value, e)} {...p} />{despues && <span className="despues">{despues}</span>}</span></span>{ayuda && <span className="pie">{ayuda}</span>}</label>;
}
/** Un campo de números a la argentina: puntos en los miles y coma decimal, mientras se escribe. */
export function CampoNumero({ v, onCambio, dec = 2, foco, ...p }) {
  const r = useRef(null), cursor = useRef(null);
  useLayoutEffect(() => { if (cursor.current != null) { r.current.setSelectionRange(cursor.current, cursor.current); cursor.current = null; } });
  useEffect(() => { if (foco) { const t = setTimeout(() => { r.current?.focus(); r.current?.setSelectionRange(99, 99); tablero.teclado(); }, 250); return () => clearTimeout(t); } }, []);
  return <Campo {...p} refe={r} clase="num" teclado={dec > 0 ? 'decimal' : 'numeric'} v={v} onCambio={(n, e) => { const x = alEscribir(v, n, e.target.selectionStart, dec); cursor.current = x.cursor; onCambio(x.t); if (x.t === v) r.current.value = v; }} />;
}

/* ---------- pantallas ---------- */
/** Lo que se desplaza, con su desvanecido arriba y abajo: abajo se va al llegar al final. */
export function Rollo({ barra, alto, tapa, desde = 0, alBajar, children, refe }) {
  const r = useRef(null), t = useRef(null), p = useRef(null);
  const mide = useCallback(() => { const e = r.current; if (!e) return; const o = (x) => Math.min(1, Math.max(0, x / 48)); t.current.style.opacity = o(e.scrollTop - desde); p.current.style.opacity = o(e.scrollHeight - e.clientHeight - e.scrollTop); alBajar?.(e.scrollTop); }, [desde, alBajar]);
  useEffect(() => { const e = r.current; if (refe) refe.current = e; mide(); const o = new ResizeObserver(mide); o.observe(e); for (const h of e.children) o.observe(h); return () => o.disconnect(); }, [mide]);
  return <><div className="rollo" ref={r} onScroll={mide}>{children}</div><div className="techo" ref={t} style={{ '--alto': alto, '--tapa': tapa }} /><div className={`piso ${barra ? 'con-barra' : ''}`} ref={p} /></>;
}
export const Titulo = ({ t, children }) => <header className="titulo"><h1 className="t-enorme">{t}</h1>{children}</header>;
/** Una pantalla que se abre encima de la sección, con su flecha para volver. */
export function Pagina({ titulo, acciones, children }) {
  const a = usarAndar();
  return <div className="llena pagina"><Rollo><div className="adentro"><div><div className="fila-h entre"><Redonda icono="antes" d="Volver" onClick={a.volver} /><div className="fila-h g10">{acciones}</div></div><Titulo t={titulo} /></div>{children}</div></Rollo></div>;
}

/** Una hoja que sube desde abajo, para elegir o confirmar algo. `children` recibe cómo cerrarla: `cerrar(después)`. */
export function Hoja({ titulo, texto, alCerrar, children }) {
  const [si, pon] = useState(false), [baja, ponBaja] = useState(0), dedo = useRef(null), r = useRef(null), yendo = useRef(false);
  useEffect(() => { const f = requestAnimationFrame(() => requestAnimationFrame(() => pon(true))); return () => cancelAnimationFrame(f); }, []);
  const cerrar = (f) => { if (yendo.current) return; yendo.current = true; pon(false); setTimeout(() => { alCerrar(); f?.(); }, 210); };
  usarVolver(true, () => cerrar());
  const mueve = {
    onPointerDown: (e) => { if (e.target.closest('.rueda, input') || r.current.scrollTop > 0) return; dedo.current = { y: e.clientY, t: e.timeStamp, d: 0 }; },
    onPointerMove: (e) => { const x = dedo.current; if (!x) return; const d = e.clientY - x.y; if (!x.va && Math.abs(d) < 8) return; if (!x.va) { x.va = true; r.current.setPointerCapture(e.pointerId); } x.d = d; ponBaja(d < 0 ? Math.max(-40, d * 0.2) : d); },
    onPointerUp: (e) => { const x = dedo.current; dedo.current = null; if (!x?.va) return; if (x.d > r.current.offsetHeight * 0.35 || (x.d > 30 && x.d / (e.timeStamp - x.t) > 1)) cerrar(); else ponBaja(0); },
    onPointerCancel: () => { dedo.current = null; ponBaja(0); },
  };
  return createPortal(<div className={si ? 'abierta' : ''}><div className="fondo-hoja" onClick={() => cerrar()} /><div ref={r} role="dialog" aria-modal="true" aria-label={titulo} className={`hoja ${baja && dedo.current ? 'dedo' : ''}`} style={{ '--baja': `${baja}px` }} {...mueve}><div className="manija" /><h2 className="t-grande">{titulo}</h2>{texto && <p>{texto}</p>}<div className="cuerpo">{children(cerrar)}</div></div></div>, document.body);
}
export const Pregunta = ({ titulo, texto, si, alSi, alNo }) => <Hoja titulo={titulo} texto={texto} alCerrar={alNo}>{(cerrar) => <><Boton tipo="rojo" onClick={() => cerrar(alSi)}>{si}</Boton><Boton tipo="texto" style={{ marginTop: 6 }} onClick={() => cerrar()}>Cancelar</Boton></>}</Hoja>;

/** Una rueda para elegir: queda lo que está en el medio. */
export function Rueda({ l, cual, onCambio, peso = 1 }) {
  const r = useRef(null);
  useLayoutEffect(() => { r.current.scrollTop = cual * 44; }, []);
  return <div className="rueda" ref={r} style={{ flex: peso }} onScroll={(e) => { const i = Math.min(l.length - 1, Math.max(0, Math.round(e.currentTarget.scrollTop / 44))); if (i !== cual) onCambio(i); }}>{l.map((t, i) => <div key={i} className={i === cual ? 'm0' : Math.abs(i - cual) === 1 ? 'm1' : ''}>{t}</div>)}</div>;
}
export const Buscando = () => <div className="buscando"><i /></div>;
export const Vacio = ({ icono, t, children }) => <div className="vacio"><Icono n={icono} t={44} /><h2 className="t-titulo">{t}</h2><p className="gris">{children}</p></div>;

/** Un dato que se pide a Android y se vuelve a pedir cuando cambia `deps`. Mientras, queda el anterior. */
export function usarPedido(f, deps, inicio = null) {
  const [v, pon] = useState(inicio);
  useEffect(() => { let vivo = true; Promise.resolve(f()).then((x) => vivo && pon(x), (e) => { console.warn(e); if (vivo) pon((a) => a ?? undefined); }); return () => { vivo = false; }; }, deps);
  return v;
}
/** Hace `f` cada `ms` mientras esto está en pantalla y la app a la vista. */
export function usarCada(ms, f, deps = []) {
  const r = useRef(f); r.current = f;
  useEffect(() => { let t, vivo = true; const v = async () => { if (!document.hidden) await Promise.resolve(r.current()).catch((e) => console.warn(e)); if (vivo) t = setTimeout(v, ms); }; v(); return () => { vivo = false; clearTimeout(t); }; }, [ms, ...deps]);
}
