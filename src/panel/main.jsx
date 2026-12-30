import { createRoot } from 'react-dom/client';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import '../estilos.css';
import './panel.css';
import { inicial } from '../lib/puente.js';
import { duracion, fechaCorta, hora, num, dia, COMBUSTIBLES } from '../lib/formato.js';
import { Andar, Bloque, Boton, Datos, Encabezado, Explica, Fila, Icono, Linea, Lista, Numero, Opciones, Redonda, Rollo, Titulo, Vacio } from '../piezas.jsx';
import { Encima } from '../encima.jsx';
import { ElDia, Repetir, UnViaje, Viajes } from '../Viajes.jsx';
import { Consumos } from '../Consumo.jsx';
import { pedir, promedio, urlRegistro, urlSuelto, usar } from './puente.js';

const ENCIMA = { dia: ElDia, viaje: UnViaje, repetir: Repetir }, ancha = () => matchMedia('(min-width: 1000px)').matches;
const peso = (n) => (n > 1e9 ? `${num(n / 1e9, 1)} GB` : n > 1e6 ? `${num(n / 1e6, 1)} MB` : `${num(n / 1e3)} KB`);
const hace = (t) => { const m = (Date.now() - t) / 60000; return !t ? 'Nunca' : m < 2 ? 'Recién' : m < 60 ? `Hace ${Math.round(m)} min` : m < 1440 ? `Hace ${Math.round(m / 60)} h` : m < 2880 ? 'Ayer' : fechaCorta(t); };
const TONOS = ['#2EC4D6', '#B3A3FF', '#4FD07A', '#FFB84D', '#6DB4FF', '#FF7A70'], tono = (id) => TONOS[parseInt(id.slice(0, 6), 16) % TONOS.length];
const Cara = ({ c, t = 44 }) => <span className="cara" style={{ '--c': tono(c.id), width: t, height: t, fontSize: t * 0.42 }}>{c.nombre[0]?.toUpperCase()}</span>;

function Entrar({ google, clave }) {
  const r = useRef(null), [e, pon] = useState(''), [va, ponVa] = useState(false), [ve, ver] = useState(false);
  const entrar = async (x) => { ponVa(true); pon(''); try { await pedir('entrar', { method: 'POST', body: JSON.stringify(x) }); location.reload(); } catch (z) { pon(z.message); ponVa(false); } };
  useEffect(() => {
    if (!google) return; const s = document.createElement('script'); s.src = 'https://accounts.google.com/gsi/client';
    s.onload = () => { window.google.accounts.id.initialize({ client_id: google, callback: (x) => entrar({ token: x.credential }) }); window.google.accounts.id.renderButton(r.current, { theme: document.documentElement.dataset.tema === 'claro' ? 'outline' : 'filled_black', size: 'large', shape: 'rectangular', logo_alignment: 'center', width: Math.min(340, innerWidth - 48), locale: 'es' }); };
    document.head.append(s);
  }, []);
  return <main className="entrar"><div className="entrar-caja"><Icono n="tablero" t={60} style={{ color: 'var(--turquesa)', margin: '0 auto' }} /><h1 className="t-enorme">Tablero</h1>
    {clave && <form onSubmit={(x) => { x.preventDefault(); const d = new FormData(x.currentTarget); entrar({ usuario: d.get('usuario'), clave: d.get('clave') }); }}>
      <label className="campo"><span className="caja"><span className="etiqueta">Usuario</span><span className="renglon"><input name="usuario" autoComplete="username" autoCapitalize="none" autoCorrect="off" spellCheck="false" required autoFocus /></span></span></label>
      <label className="campo"><span className="caja"><span className="etiqueta">Contraseña</span><span className="renglon"><input name="clave" type={ve ? 'text' : 'password'} autoComplete="current-password" autoCapitalize="none" required /><button type="button" className="t-chico gris" onClick={() => ver(!ve)}>{ve ? 'Ocultar' : 'Ver'}</button></span></span></label>
      {e && <p className="mal" role="alert">{e}</p>}<Boton disabled={va}>{va ? 'Entrando…' : 'Entrar'}</Boton></form>}
    {clave && google && <div className="o"><span>o</span></div>}{google && <div className="con-google" ref={r} />}{!clave && e && <p className="mal" role="alert">{e}</p>}{!clave && !google && <Explica>Falta configurar cómo se entra.</Explica>}</div></main>;
}

/** Quiénes hay. El que anduvo último, primero. */
function Costado({ cs, cual, alElegir, tema, alTema, yo }) {
  const [b, pon] = useState(''), l = cs.filter((c) => `${c.nombre} ${c.mails.join(' ')}`.toLowerCase().includes(b.toLowerCase().trim()));
  return <aside className="costado"><header><button className="marca-panel" onClick={() => alElegir(null)}><Icono n="tablero" t={30} style={{ color: 'var(--turquesa)' }} /><span className="t-titulo">Tablero</span></button><Redonda icono="tema" d="Cambiar el tema" onClick={alTema} /></header>
    {cs.length > 5 && <input className="buscar" placeholder="Buscar" aria-label="Buscar" value={b} onChange={(e) => pon(e.target.value)} />}
    <nav><button className={`quien toca ${cual ? '' : 'si'}`} onClick={() => alElegir(null)}><span className="cara resumen"><Icono n="graficos" t={22} /></span><span className="crece"><b>Resumen</b><span className="explica">{cs.length} {cs.length === 1 ? 'cuenta' : 'cuentas'}</span></span></button>
      {l.map((c) => <button key={c.id} className={`quien toca ${c.id === cual ? 'si' : ''}`} onClick={() => alElegir(c.id)}><Cara c={c} /><span className="crece"><b>{c.nombre}</b><span className="explica">{!c.comparte ? 'No comparte sus registros' : c.ultimo ? `${num(c.viajes)} viajes, ${num(c.km)} km` : 'Sin viajes'}</span></span>{Date.now() - c.visto < 15 * 60_000 && <i className="aca" title="Conectado hace poco" />}</button>)}
      {!l.length && <Explica style={{ padding: '14px 20px' }}>Nadie con ese nombre.</Explica>}</nav>
    <footer><span className="explica">{yo}</span><button className="t-chico gris" onClick={async () => { await pedir('salir', { method: 'POST' }); location.reload(); }}>Salir</button></footer></aside>;
}

function Resumen({ cs, total, alElegir }) {
  const s = (f) => cs.reduce((x, c) => x + (f(c) ?? 0), 0), versiones = useMemo(() => { const m = new Map(); for (const c of cs) for (const x of c.celus) (m.get(x.version || 'Sin versión') ?? m.set(x.version || 'Sin versión', []).get(x.version || 'Sin versión')).push(x.nombre); return [...m].sort((a, b) => b[0].localeCompare(a[0], undefined, { numeric: true })); }, [cs]);
  return <section className="resumen-pagina"><Rollo><div className="adentro"><Titulo t="Resumen" />
    <Bloque linea={false}><Datos columnas={ancha() ? 4 : 2} tam={40} l={[['Cuentas', num(cs.length)], ['Viajes', num(s((c) => c.viajes))], ['Recorrido', num(s((c) => c.km)), 'km'], ['Espacio', peso(total).split(' ')[0], peso(total).split(' ')[1]]]} /></Bloque>
    <div className="dos"><Lista titulo="Últimos viajes">{cs.filter((c) => c.ultimo).map((c) => <Fila key={c.id} nombre={c.nombre} detalle={`${dia(c.ultimo.inicio)}, ${hora(c.ultimo.inicio)}. ${duracion(c.ultimo.fin - c.ultimo.inicio)}`} valor={`${num(c.ultimo.km, 1)} km`} colorValor="var(--tinta)" icono="viaje" onClick={() => alElegir(c.id)} />)}{!cs.some((c) => c.ultimo) && <Fila nombre="Todavía no hay viajes" tenue />}</Lista>
      <Lista titulo="Qué versión usa cada celu">{versiones.map(([v, l]) => <Fila key={v} nombre={v} detalle={l.join(', ')} icono="celu" valor={String(l.length)} />)}</Lista></div>
  </div></Rollo></section>;
}

const PARTES = ['Viajes', 'Consumo', 'Autos', 'Registros'];
function Persona({ c, d, aBase, alVolver }) {
  const [parte, pon] = useState(0), [auto, ponAuto] = useState(null), [nivel, ponNivel] = useState(null); usar(d, auto);
  const ult = d.viajes.find((v) => !auto || v.auto === auto);
  // Lo último que se supo del tanque: con lo que terminó el último viaje.
  useEffect(() => { ponNivel(null); if (!ult) return; let vivo = true; pedir(`api/${d.id}/detalle/${ult.id}`).then((x) => vivo && ponNivel(x.datos?.nivel ? { nivel: { v: x.datos.nivel.fin, f: 'OBD' }, ...(x.datos.autonomia && { autonomia: { v: x.datos.autonomia.fin, f: 'CALCULO' } }) } : null)).catch(() => {}); return () => { vivo = false; }; }, [ult?.id]);
  const a = useMemo(() => ({ ...aBase, cambios: auto ?? '' }), [aBase, auto]), elAuto = d.autos.find((x) => x.id === (auto ?? ult?.auto)) ?? d.autos[0] ?? null, f = { datos: nivel ?? {}, viaje: null, auto: elAuto, promedio: promedio(), instantaneo: null, hora: Date.now(), simulado: false, nube: {} };
  return <section className="persona"><header className="de-quien"><span className="solo-angosta"><Redonda icono="antes" d="Volver" onClick={alVolver} /></span><Cara c={c} t={52} /><span className="crece"><h1 className="t-grande">{c.nombre}</h1><span className="explica">{c.mails.join(', ')}</span></span></header>
    <div className="elige"><Opciones l={PARTES} cual={parte} onCambio={pon} />{d.autos.length > 1 && parte < 2 && <Opciones l={['Todos', ...d.autos.map((x) => x.nombre)]} cual={auto ? d.autos.findIndex((x) => x.id === auto) + 1 : 0} onCambio={(i) => ponAuto(i ? d.autos[i - 1].id : null)} />}</div>
    <Andar.Provider value={a}><div className="parte-panel" key={parte}>
      {parte === 0 && <Viajes f={f} />}
      {parte === 1 && <Rollo><div className="adentro"><Consumos f={f} /></div></Rollo>}
      {parte === 2 && <Rollo><div className="adentro"><Lista titulo="Autos">{d.autos.map((x) => <Fila key={x.id} nombre={x.nombre} icono="auto" detalle={[[x.marca, x.modelo, x.anio].filter(Boolean).join(' '), COMBUSTIBLES[x.combustible], x.tanque && `${num(x.tanque)} litros`, x.cilindrada && `motor ${num(x.cilindrada, 1)}`].filter(Boolean).join(', ')} valor={`${num(d.viajes.filter((v) => v.auto === x.id).reduce((s, v) => s + v.km, 0))} km`} />)}{!d.autos.length && <Fila nombre="Todavía no cargó ninguno" tenue />}</Lista>
        <Lista titulo="Celus">{d.celus.map((x, i) => <Fila key={i} nombre={x.nombre} detalle={`Versión ${x.version || '--'}. Desde el ${fechaCorta(x.creado)}`} icono="celu" valor={hace(x.visto)} />)}{!d.celus.length && <Fila nombre="Ninguno" tenue />}</Lista>
        <Lista titulo="Cuentas de Google">{d.googles.map((g) => <Fila key={g.email} nombre={g.email} detalle={g.nombre} icono="persona" />)}</Lista>
        <Lista titulo="La cuenta"><Fila nombre="Empezó" valor={fechaCorta(d.creada)} icono="info" /><Fila nombre="Ocupa" valor={peso(d.peso)} icono="nube" /></Lista></div></Rollo>}
      {parte === 3 && <Rollo><div className="adentro"><Lista titulo="Viajes que no quedaron" dato={String(d.sueltos.length)} pie="Se borran solos a los seis meses.">{d.sueltos.map((s) => <Bajar key={s.de + s.inicio} url={urlSuelto(s)} nombre={s.porque} detalle={`${dia(s.inicio)}, ${hora(s.inicio)}. ${s.equipo ?? ''}`} dato={peso(s.peso)} />)}{!d.sueltos.length && <Fila nombre="Ninguno" tenue />}</Lista>
        <Lista titulo="De cada viaje" dato={String(d.viajes.filter((v) => v.registro).length)}>{d.viajes.filter((v) => v.registro).map((v) => <Bajar key={v.id} url={urlRegistro(v.id)} nombre={`${num(v.km, 1)} km`} detalle={`${dia(v.inicio)}, ${hora(v.inicio)}. ${v.equipo ?? ''}`} />)}</Lista></div></Rollo>}
    </div></Andar.Provider></section>;
}
const Bajar = ({ url, nombre, detalle, dato }) => <a className="fila toca" href={url} download><Icono n="estado" t={25} /><span className="crece"><span style={{ display: 'block' }}>{nombre}</span><span className="explica" style={{ display: 'block' }}>{detalle}</span></span><span className="valor" style={{ color: 'var(--gris)' }}>{dato ?? 'Bajar'}</span></a>;

function Panel({ yo }) {
  const [cs, ponCs] = useState(null), [total, ponTotal] = useState(0), [cual, ponCual] = useState(location.hash.slice(1) || null), [d, ponD] = useState(null), [pila, ponPila] = useState([]), [tema, ponTema] = useState(inicial.ajustes.tema), [aviso, avisar] = useState(''), n = useRef(0);
  useEffect(() => { document.documentElement.dataset.tema = tema; localStorage.tema = tema; }, [tema]);
  const leer = useCallback(() => pedir('api/cuentas').then((x) => { ponCs(x.cuentas); ponTotal(x.peso); }).catch((e) => avisar(e.message)), []);
  useEffect(() => { leer(); const t = setInterval(() => !document.hidden && leer(), 60_000); return () => clearInterval(t); }, []);
  const c = cs?.find((x) => x.id === cual);
  useEffect(() => { history.replaceState(null, '', cual ? `#${cual}` : location.pathname); ponD(null); ponPila([]); if (!c?.comparte) return; let vivo = true; pedir(`api/${cual}`).then((x) => { if (!vivo) return; usar(x); ponD(x); const l = x.viajes, k = l[0] && dia(l[0].inicio); if (k && ancha()) ponPila([{ id: ++n.current, que: 'dia', p: { ids: l.filter((v) => dia(v.inicio) === k).map((v) => v.id) } }]); }).catch((e) => avisar(e.message)); return () => { vivo = false; }; }, [cual, c?.comparte, c?.ultimo?.id]);
  useEffect(() => { if (!aviso) return; const t = setTimeout(() => avisar(''), 4000); return () => clearTimeout(t); }, [aviso]);
  const a = useMemo(() => {
    const volver = () => ponPila((l) => { const u = l.findLast((x) => !x.va); if (!u) return l; setTimeout(() => ponPila((z) => z.filter((x) => x.id !== u.id)), 360); return l.map((x) => (x === u ? { ...x, va: true } : x)); });
    return { panel: { urlRegistro }, volver, avisar, cambio: () => {}, ir: () => {}, pedir: () => {}, ajustar: () => {}, terminar: () => {}, aj: { tema }, permisos: [], faltan: [], cambios: 0, parte: 1, hacer: async (g) => { try { return await g(); } catch (e) { avisar(e?.message || 'Algo salió mal'); } }, abrir: (que, p = {}) => ENCIMA[que] && ponPila((l) => [...l, { id: ++n.current, que, p }]) };
  }, [tema]);
  // Desde la lista, un día toma el lugar del que estaba.
  const abierto = pila.find((x) => x.que === 'dia' && !x.va)?.p.ids[0];
  const deLista = useMemo(() => ({ ...a, abierto, abrir: (que, p = {}) => ENCIMA[que] && ponPila([{ id: ++n.current, que, p }]) }), [a, abierto]);
  useEffect(() => { const k = (e) => { if (e.key === 'Escape') ponPila((l) => { if (l.filter((x) => !x.va).length > (ancha() ? 1 : 0)) setTimeout(a.volver); return l; }); }; addEventListener('keydown', k); return () => removeEventListener('keydown', k); }, [a]);
  if (!cs) return <div className="entrar"><Explica>{aviso || 'Cargando…'}</Explica></div>;
  const hay = pila.some((x) => !x.va), elegir = (id) => ponCual(id ?? 'resumen');
  return <div className="pn" data-nivel={hay ? 2 : cual ? 1 : 0}><Costado cs={cs} cual={c?.id} alElegir={elegir} tema={tema} alTema={() => ponTema(tema === 'oscuro' ? 'claro' : 'oscuro')} yo={yo} />
    {!c ? <div className="ancho"><span className="solo-angosta sube"><Redonda icono="antes" d="Volver" onClick={() => ponCual(null)} /></span><Resumen cs={cs} total={total} alElegir={elegir} /></div>
      : !c.comparte ? <div className="ancho centro"><span className="solo-angosta sube"><Redonda icono="antes" d="Volver" onClick={() => ponCual(null)} /></span><Vacio icono="escudo" t={`${c.nombre} no comparte sus registros`}>Sus viajes no se pueden ver. Se activa desde la app, en Ajustes, Cuenta.</Vacio><Lista titulo="Celus">{c.celus.map((x, i) => <Fila key={i} nombre={x.nombre} detalle={`Versión ${x.version || '--'}`} icono="celu" valor={hace(x.visto)} />)}</Lista></div>
        : !d || d.id !== c.id ? <div className="ancho centro"><Explica>Cargando…</Explica></div>
          : <><Persona key={d.id} c={c} d={d} aBase={deLista} alVolver={() => ponCual(null)} /><main className="escena">{!pila.length && <div className="centro llena"><Vacio icono="viaje" t="Elegí un día">Acá se ve el recorrido, los viajes y todos los datos.</Vacio></div>}
            <Andar.Provider value={a}>{pila.map((x, i) => <Encima key={x.id + tema} x={x} C={ENCIMA[x.que]} quieta tapada={pila.slice(i + 1).filter((y) => !y.va)} f={null} />)}</Andar.Provider></main></>}
    {aviso && <div className="avisos" role="status"><div className="aviso">{aviso}</div></div>}</div>;
}

await Promise.all([500, 600, 700].map((p) => document.fonts.load(`${p} 14px Inter`)));
const s = await pedir('api/sesion');
createRoot(document.getElementById('app')).render(s.yo ? <Panel yo={s.yo} /> : <Entrar google={s.google} clave={s.clave} />);
