import { useEffect, useRef, useState } from 'react';
import { AvisoCaja, Bloque, Boton, Chapa, Cifras, Contando, Curva, Datos, Encabezado, Explica, Icono, Nivel, Numero, Opciones, Redonda, Rollo, usarAndar, usarAparece, usarCada, usarPedido } from './piezas.jsx';
import { FotoRecorrido, MapaVivo } from './mapas.jsx';
import { usarAutos } from './autos.jsx';
import { cardinal, dia, hora, num, plata, reloj } from './lib/formato.js';
import { CLAVES, tablero } from './lib/puente.js';

const AIRE = { lados: 44, arriba: 110, abajo: 84 }, CON_CLIMA = { ...AIRE, arriba: 138 }, RANGOS = [60, 300, 600, 1800, 3600];
export const val = (f, k) => f.datos[k]?.v ?? null;
export const unidad = (f) => (f.auto?.combustible === 'gnc' ? 'm³' : 'L');
export const Velo = () => <><div className="velo a" /><div className="velo b" /></>;
export function ChapaObd({ f }) { return f.obd.equipo == null ? <Chapa tono="var(--borde)">Sin OBD2</Chapa> : <Chapa tono={{ CONECTADO: 'var(--verde)', CONECTANDO: 'var(--naranja)' }[f.obd.estado] ?? 'var(--rojo)'}>OBD2 {f.obd.texto.toLowerCase()}</Chapa>; }

/** El mapa, que se funde con el fondo, y sobre él los datos. Andando, dónde estás; parado, tu último día. */
export function Inicio({ f, activa }) {
  const porque = f.climaEs?.porque, conClima = !!(f.clima || porque);
  const a = usarAndar(), la = val(f, 'lat'), lo = val(f, 'lon'), anda = !!f.viaje || (val(f, 'vel') ?? 0) >= 3, mapa = useRef(null);
  const u = usarPedido(async () => {
    const l = (await tablero.viajes()).viajes; if (!l.length) return { vs: [] };
    const d = dia(l[0].inicio), vs = l.filter((v) => dia(v.inicio) === d), ids = vs.map((v) => v.id).reverse();
    return { dia: d, vs, ids, tramos: (await tablero.trazos({ ids })).trazos.filter((t) => t.length >= 2), clave: vs.map((v) => `${v.id}-${v.fin}`).join() };
  }, [a.cambios, !f.viaje, f.auto?.id]);
  // Hasta saber si hay viajes no se muestra nada: si no, aparecería un velocímetro vacío por un instante.
  if (u === null) return null;
  const d = !anda && u?.vs.length ? u : null, hayMapa = (la != null && lo != null) || d?.tramos.length > 0;
  const bajar = (y) => { const m = mapa.current; if (m) { m.style.transform = `translateY(${-y * 0.7}px)`; m.style.opacity = 1 - Math.min(1, y / (m.offsetHeight * 0.6)); } };
  return <div className="llena inicio">
    {hayMapa && <div className="mapa-inicio" ref={mapa}>{d?.tramos.length ? <FotoRecorrido clave={`${d.clave}${conClima ? '|clima' : ''}`} tramos={d.tramos} aire={conClima ? CON_CLIMA : AIRE} tema={a.aj.tema} /> : la != null && <MapaVivo key={a.aj.tema} aca={[la, lo]} traza={f.viaje?.traza ?? []} activa={activa} />}<Velo /></div>}
    <Rollo barra alBajar={bajar}>
      <div className="estado"><Chapa tono={f.conectado ? 'var(--verde)' : 'var(--borde)'}>{f.conectado ? 'Android Auto' : 'Sin Android Auto'}</Chapa><button onClick={() => a.ir(3)}><ChapaObd f={f} /></button></div>
      {f.clima ? <ElClima c={f.clima} onClick={() => a.abrir('clima')} /> : porque && <button className="el-clima" aria-label="Clima" onClick={() => a.abrir('clima')}><Icono n="nube" t={26} style={{ color: 'var(--gris)' }} /><span className="explica" style={{ marginLeft: 10 }}>{porque}</span></button>}
      {/* Tocar el mapa del último día lo abre. */}
      <div style={{ height: hayMapa ? `calc(clamp(300px, 52vh, 520px) - ${conClima ? 126 : 78}px - var(--arriba))` : conClima ? 20 : 'max(0px, calc(52px - var(--arriba)))' }} onClick={d ? () => a.abrir('dia', { ids: d.ids }) : undefined} />
      <div className="adentro"><Panel f={f} u={d} activa={activa} /></div>
    </Rollo>
  </div>;
}

export const TINTES = { sol: 'var(--naranja)', solnube: 'var(--naranja)', lluvia: 'var(--azul)', tormenta: 'var(--azul)', nieve: 'var(--azul)' };
/** El clima, chico y sobre el mapa. Si va a llover, lo dice en vez de cómo está el cielo. */
const ElClima = ({ c, onClick }) => <button className="el-clima" aria-label="Clima" onClick={onClick}><Icono n={c.icono} t={28} style={{ color: TINTES[c.icono] ?? 'var(--gris)' }} /><span className="numero" style={{ fontSize: 26 }}>{num(c.temp)}°</span><span className="t-chico gris">{c.lluvia ? `${c.lluvia.cielo} a las ${new Date(c.lluvia.t).getHours()}` : c.cielo}</span></button>;

function Panel({ f, u, activa }) {
  const autos = usarAutos(), a = usarAndar(), v = f.viaje, vel = val(f, 'vel'), U = unidad(f), pen = val(f, 'pendiente'), r = val(f, 'rumbo'), l100 = val(f, 'l100'), nivel = val(f, 'nivel'), rel = usarAparece();
  const tono = pen == null || Math.abs(pen) <= 0.5 ? 'var(--gris)' : pen > 0 ? 'var(--naranja)' : 'var(--azul)';
  // Gira por el lado corto: de 350° a 10° son 20, no 340.
  const giro = useRef(r ?? 0); if (r != null) { const x = ((((r - giro.current) % 360) + 540) % 360) - 180; if (Math.abs(x) >= 2) giro.current += x; }   // con menos, es el sensor que tiembla
  const prom = [`Promedio`, num(f.promedio?.valor, 1), `${U}/100`];
  return <>
    {u ? <div key="dia" className="cabeza-dia fila-h"><button className="crece" onClick={() => a.abrir('dia', { ids: u.ids })}><h1 className="t-enorme">{u.dia}</h1><Explica><Contando v={u.vs.reduce((s, x) => s + x.km, 0)} dec={1} /> km, {u.vs.length === 1 ? 'un viaje' : `${u.vs.length} viajes`}</Explica></button>{u.tramos.length > 0 && <Redonda icono="play" d="Ver recorrido" t={56} llena onClick={() => a.abrir('repetir', { ids: u.ids })} />}</div>
      : <div key="vel" className="cabeza-dia fila-h" style={{ alignItems: 'flex-end' }}>
        <div className="crece fila-h" style={{ alignItems: 'baseline' }}><span className={`numero velocidad ${v ? 'graba' : ''} ${vel == null ? 'sin' : ''}`}><Cifras t={num(vel)} /></span><span className="t-medio gris" style={{ marginLeft: 8 }}>km/h</span></div>
        {v && <div className="fin" style={{ paddingBottom: 18 }}><div className="fila-h" style={{ justifyContent: 'flex-end' }}><i className="vivo-punto" /><span className="numero" style={{ fontSize: 22 }}><Cifras t={reloj(f.hora - v.inicio)} /></span></div><span className="numero" style={{ fontSize: 22 }}><Cifras t={num(v.km, 1)} /><small style={{ fontSize: 13 }}>km</small></span></div>}
      </div>}
    {v?.duda > 0 && <Duda duda={v.duda} id={v.id} autos={f.autos}>Lo grabo igual. También podés contestar después.</Duda>}
    {f.dudas?.map((d) => <Duda key={d.id} duda={d.duda} id={d.id} autos={f.autos} termino>{num(d.km, 1)} km, {fechaHora(d.inicio, d.fin)}</Duda>)}
    {v?.cierraEn != null && <AvisoCaja><div className="crece"><div className="t-medio">{v.origen === 'OBD' ? 'Motor apagado' : 'Android Auto desconectado'}</div><Explica>{v.origen === 'OBD' ? 'El viaje termina solo si no lo volvés a arrancar.' : 'El viaje termina solo si no lo volvés a conectar.'}</Explica></div><span className="numero" style={{ fontSize: 26, color: 'var(--naranja)', marginLeft: 12 }}>{reloj(v.cierraEn)}</span></AvisoCaja>}
    {f.nube?.conflictos > 0 && <Pendiente icono="aviso" tono="var(--naranja)" t={f.nube.conflictos === 1 ? 'Dos viajes a la misma hora' : `${f.nube.conflictos} viajes repetidos`} d="Se grabaron en dos celus. Tocá para elegir cuál queda" onClick={() => a.abrir('conflictos')} />}
    {f.nube?.cedido && <AvisoCaja tono="var(--turquesa)"><div><div className="t-medio">Está grabando otro celu</div><Explica>Este viaje lo guarda el otro, y acá aparece al terminar.</Explica></div></AvisoCaja>}
    {a.faltan.length > 0 && <Pendiente icono="aviso" tono="var(--naranja)" t={a.faltan.length === 1 ? 'Falta un permiso' : `Faltan ${a.faltan.length} permisos`} d={a.faltan.map((x) => x.nombre).join(', ')} onClick={() => a.abrir('permisos')} />}
    {f.version?.nueva && !f.version.callada && !f.viaje && <Pendiente icono="celu" t={`Hay una versión nueva: ${f.version.nueva.numero}`} d="Tocá para ver qué cambia y descargarla" onClick={() => a.abrir('version')} />}
    {f.recarga && <Pendiente icono="consumo" t={`¿Cargaste unos ${num(f.recarga.litros)} litros?`} d="Tocá para poner cuánto pagaste" onClick={() => a.abrir('carga', { recarga: f.recarga })} />}
    {f.auto?.tanque == null && <Pendiente icono="auto" t="Completá los datos del auto" d="Con la capacidad del tanque se calcula el consumo" onClick={() => a.abrir('auto', { auto: f.auto })} />}
    {/* Con varios autos, de cuál son la nafta y la autonomía. */}
    {autos.length > 1 && f.auto && !(v?.duda > 0) && <button className="de-auto" onClick={() => a.abrir('autos')}><Icono n="auto" t={20} /><b>{f.auto.nombre}</b><Icono n="despues" t={15} /></button>}
    <div className="relojes" ref={rel}>
      <Reloj n="Altura" icono={<Icono n="altimetro" t={26} style={{ color: tono }} />} v={num(val(f, 'altura'))} u="m" bajo={pen != null ? `${num(pen, 1)} %` : 'Altura'} tono={pen != null ? tono : undefined} /><i />
      <Reloj n="Rumbo" icono={r != null ? <Icono n="flecha" t={26} clase="giro" style={{ color: 'var(--turquesa)', transform: `rotate(${giro.current}deg)` }} /> : <Icono n="brujula" t={26} style={{ color: 'var(--gris)' }} />} v={r == null ? '--' : cardinal(r)} bajo={r != null ? `${num(r)}°` : 'Rumbo'} /><i />
      <Reloj n="Autonomía" icono={<Icono n="consumo" t={26} style={{ color: 'var(--violeta)' }} />} v={num(val(f, 'autonomia'))} u="km" bajo={nivel != null ? `${num(nivel)} %` : 'Autonomía'} onClick={() => a.ir(2)} />
    </div>
    {!v && <Boton icono="grabar" tintaIcono="var(--grabar)" onClick={() => tablero.empezar()}>Grabar viaje</Boton>}
    {/* Parado y sin ningún dato, esta parte serían sólo guiones. */}
    {(v || [f.promedio?.valor, nivel, val(f, 'odometro')].some((x) => x != null)) && <Bloque onClick={() => a.ir(2)}>
      <Datos tam={24} columnas={f.instantaneo ? 3 : 2} l={[f.instantaneo ? (l100 != null ? ['Ahora', num(l100, 1), `${U}/100`] : ['Ahora', num(val(f, 'lh'), 1), `${U}/h`]) : prom, ...(f.instantaneo ? [prom] : []), v ? ['Gastaste', plata(v.consumo && f.precioLitro != null ? f.precioLitro * v.consumo.valor : null)] : ['Odómetro', num(val(f, 'odometro')), 'km']]} />
      <div style={{ padding: '18px 0 10px' }}><Nivel f={nivel} /></div>
    </Bloque>}
    {v && <div><Boton tipo="suave terminar" icono="detener" onClick={a.terminar}>Terminar viaje</Boton><Boton tipo="texto" icono="compartir" onClick={() => a.hacer(() => tablero.compartirRegistroViaje({ id: v.id }))}>Compartir el registro hasta ahora</Boton></div>}
    {(f.desnivel?.min != null || v) && <Bloque><Encabezado t="Altímetro"><Explica>{f.datos.altura ? { CELU: 'Barómetro y GPS', AUTO: 'GPS del auto' }[f.datos.altura.f] ?? 'GPS del celu' : 'Sin señal'}</Explica></Encabezado><Datos l={[['Mínima', num(f.desnivel?.min), 'm'], ['Máxima', num(f.desnivel?.max), 'm'], ['Subida', num(f.desnivel?.subida), 'm'], ['Bajada', num(f.desnivel?.bajada), 'm']]} /></Bloque>}
    <Graficos rango={f.rango} activa={activa} />
  </>;
}
const Reloj = ({ n, icono, v, u, bajo, tono, onClick }) => { const T = onClick ? 'button' : 'div'; return <T aria-label={n} className={onClick ? 'toca' : ''} onClick={onClick}>{icono}<Numero v={v} u={u} tam={29} /><div className="bajo" style={{ color: tono }}>{bajo}</div></T>; };
const Pendiente = ({ icono, tono = 'var(--turquesa)', t, d, onClick }) => <AvisoCaja tono={tono} onClick={onClick}><Icono n={icono} t={25} style={{ color: tono, marginRight: 16 }} /><div><div className="t-medio">{t}</div><Explica>{d}</Explica></div></AvisoCaja>;

const fechaHora = (a, b) => `${dia(a).toLowerCase()} de ${hora(a)} a ${hora(b)}`;
/** Un viaje que no se sabe si era en un auto suyo (1), o en cuál (2). Hasta que conteste no cuenta para nada. */
function Duda({ duda, id, autos = [], termino, children }) {
  const a = usarAndar(), varios = autos.length > 1, dice = (si, auto) => a.hacer(async () => { await tablero.confirmarViaje({ id, si, auto: auto?.id ?? null }); a.cambio(); a.avisar(si ? `Anotado${auto ? `: ${auto.nombre}` : ''}` : 'No se guarda'); });
  return <div className="duda"><div className="t-medio">{duda === 2 || varios ? (termino ? '¿En qué auto viajaste?' : '¿En qué auto vas?') : termino ? '¿Viajaste en tu auto?' : '¿Estás viajando en tu auto?'}</div><Explica>{children}</Explica>
    <div className="respuestas">{varios ? autos.map((x) => <Boton key={x.id} tipo="suave" onClick={() => dice(true, x)}>{x.nombre}</Boton>) : <Boton onClick={() => dice(true)}>Sí, en mi auto</Boton>}{duda === 1 && <Boton tipo="suave" onClick={() => dice(false)}>{varios ? 'En ninguno' : 'No'}</Boton>}</div></div>;
}

const GRAFICOS = [['vel', 'Velocidad', 0, 60, 'var(--turquesa)'], ['altura', 'Altura', undefined, undefined, 'var(--verde)'], ['pendiente', 'Pendiente', -5, 5, 'var(--naranja)'], ['nivel', 'Combustible', 0, 100, 'var(--violeta)']];
function Graficos({ rango, activa }) {
  const [cual, pon] = useState(0), [serie, ponSerie] = useState([]), [r, ponR] = useState(rango), [k, , min, max, color] = GRAFICOS[cual];
  useEffect(() => ponR(rango), [rango]);
  usarCada(1000, async () => { if (activa) { const s = (await tablero.serie({ clave: k })).serie; ponSerie((x) => (JSON.stringify(x) === JSON.stringify(s) ? x : s)); } }, [k, r, activa]);
  return <Bloque><Encabezado t="Gráficos" /><Opciones l={GRAFICOS.map((g) => g[1])} cual={cual} onCambio={pon} />
    <div style={{ padding: '18px 0' }}><Curva datos={serie} color={color} unidad={CLAVES[k].unidad} minimo={min} maximo={max} rango={k === 'altura' ? 50 : 0} dec={CLAVES[k].decimales} derecha={`últimos ${r >= 3600 ? '1 hora' : `${r / 60} min`}`} /></div>
    {/* El mismo tiempo para todos los gráficos, acá y en el auto. */}
    <Opciones l={['1 min', '5', '10', '30', '1 h']} cual={RANGOS.indexOf(r)} onCambio={(i) => { ponR(RANGOS[i]); tablero.ponerAjuste({ cual: 'rango', valor: RANGOS[i] }); }} /></Bloque>;
}
