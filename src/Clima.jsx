import { Bloque, Boton, Datos, Encabezado, Explica, Icono, Lista, Pagina, Redonda, usarAndar } from './piezas.jsx';
import { tablero } from './lib/puente.js';
import { TINTES } from './Inicio.jsx';
import { hora, num } from './lib/formato.js';

const DIA = new Intl.DateTimeFormat('es-AR', { weekday: 'long' }), color = (i) => ({ color: TINTES[i] ?? 'var(--gris)' });
/** Cómo está, las próximas horas y los días que vienen. */
export function Clima({ f }) {
  const a = usarAndar(), c = f.clima, ahora = f.hora, e = f.climaEs, ya = () => a.hacer(() => tablero.actualizarClima()), boton = <Redonda icono="actualizar" d="Actualizar el clima" onClick={ya} />;
  if (!c) return <Pagina titulo="Clima" acciones={boton}><Explica>{e?.porque ?? 'Buscando el clima…'}</Explica><Boton tipo="suave" disabled={e?.pidiendo} onClick={ya}>{e?.pidiendo ? 'Buscando…' : 'Probar ahora'}</Boton></Pagina>;
  const min = Math.min(...c.dias.map((d) => d.min)), max = Math.max(...c.dias.map((d) => d.max));
  return <Pagina titulo="Clima" acciones={boton}>
    <Bloque linea={false}><div className="fila-h g16"><Icono n={c.icono} t={64} style={color(c.icono)} /><span className="numero" style={{ fontSize: 76 }}>{num(c.temp)}°</span></div><div className="t-titulo" style={{ marginTop: 6 }}>{c.cielo}</div>{c.lluvia && <Explica style={{ color: 'var(--azul)', marginTop: 2 }}>{c.lluvia.cielo} desde las {new Date(c.lluvia.t).getHours()}</Explica>}<Explica style={{ marginTop: 6 }}>{e?.pidiendo ? 'Actualizando…' : e?.porque ?? (e?.hora ? `Actualizado a las ${hora(e.hora)}` : '')}</Explica>
      <div style={{ marginTop: 22 }}><Datos tam={24} l={[['Sensación', num(c.sensacion), '°'], ['Humedad', num(c.humedad), '%'], ['Viento', num(c.viento), 'km/h'], ['Ráfagas', num(c.rafagas), 'km/h']]} /></div></Bloque>
    <Bloque><Encabezado t="Próximas horas" /><div className="horas">{c.horas.filter((h) => h.t > ahora).map((h) => <div key={h.t}><span className="etiqueta">{new Date(h.t).getHours()} h</span><Icono n={h.icono ?? 'nube'} t={26} style={color(h.icono)} /><span className="numero" style={{ fontSize: 18 }}>{num(h.temp)}°</span><span className="etiqueta" style={{ color: 'var(--azul)', opacity: h.lluvia >= 20 ? 1 : 0 }}>{h.lluvia} %</span></div>)}</div></Bloque>
    <Lista titulo="Los próximos días" pie={`Datos de ${c.fuente}. Para pedirlo sale del celu sólo tu zona, redondeada a un kilómetro.`}>{c.dias.map((d, i) => { const n = i === 0 ? 'Hoy' : DIA.format(d.t); return <div key={d.t} className="fila dia-clima"><span className="n">{n[0].toUpperCase() + n.slice(1)}</span><Icono n={d.icono ?? 'nube'} t={24} style={color(d.icono)} /><span className="etiqueta ll" style={{ opacity: d.lluvia >= 20 ? 1 : 0 }}>{d.lluvia} %</span><span className="gris">{num(d.min)}°</span><span className="rango"><i style={{ left: `${((d.min - min) / (max - min || 1)) * 100}%`, right: `${((max - d.max) / (max - min || 1)) * 100}%` }} /></span><span>{num(d.max)}°</span></div>; })}</Lista>
  </Pagina>;
}
