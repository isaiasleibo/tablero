import { useEffect, useState } from 'react';
import { AvisoCaja, Bloque, Boton, Buscando, Datos, Encabezado, Explica, Fila, Linea, Lista, Pagina, Redonda, usarAndar, usarCada } from './piezas.jsx';
import { ChapaObd } from './Inicio.jsx';
import { usarAutos } from './autos.jsx';
import { num, reloj } from './lib/formato.js';
import { CLAVES, tablero } from './lib/puente.js';

const PARTES = {
  Consumo: ['lh', 'l100', 'nivel', 'nivelCrudo', 'caudal', 'caudalMasa', 'maf', 'lambda', 'ajusteCorto', 'ajusteLargo', 'etanol', 'riel'], Motor: ['rpm', 'carga', 'cargaAbs', 'acelerador', 'pedal', 'avance', 'par', 'parRef', 'tiempoMotor'],
  'Turbo y aire': ['turbo', 'map', 'baro', 'tempAdmision', 'tempAfuera'], Temperaturas: ['tempMotor', 'tempAceite', 'tempCat'], Varios: ['voltaje', 'odometro', 'kmBorrado', 'kmFalla'],
};
export function Obds({ f }) {
  const autos = usarAutos(), a = usarAndar(), o = f.obd, bien = o.estado === 'CONECTADO';
  return <>
    <Bloque linea={false}>
      <div className="fila-h entre"><ChapaObd f={f} />{bien && <Explica>{o.soportados} datos</Explica>}</div><h2 className="t-grande" style={{ marginTop: 10 }}>{o.equipo ?? 'Sin adaptador'}</h2>{autos.length > 1 && f.auto && <Explica>{f.auto.nombre}</Explica>}
      <Explica style={{ margin: '2px 0 20px' }}>{o.equipo == null ? 'Con un adaptador OBD2 se ve el consumo real, el motor y las temperaturas.' : bien ? o.protocolo ?? 'Conectado' : o.detalle}</Explica>
      {o.equipo == null ? <Boton icono="bluetooth" onClick={() => a.abrir('adaptador')}>Elegir adaptador</Boton> : <div className="fila-h g12"><Boton tipo="suave" onClick={() => a.abrir('adaptador')}>Cambiar</Boton><Boton tipo="suave" onClick={() => tablero.reintentar()}>Reintentar</Boton></div>}
    </Bloque>
    {autos.length > 1 && <Lista titulo="El de cada auto" pie="Al salir se busca solo. Si no se sabe en qué auto vas, se prueban todos, y el que contesta dice cuál es.">{autos.map((x) => <Fila key={x.id} nombre={x.nombre} detalle={x.obd ?? 'Sin adaptador. Tocá para elegirlo'} icono="auto" valor={bien && x.id === f.auto?.id ? 'Conectado' : null} colorValor="var(--verde)" onClick={() => a.abrir('adaptador', { auto: x })} />)}</Lista>}
    {bien && !f.instantaneo && f.auto?.cilindrada == null && <AvisoCaja onClick={() => a.abrir('auto', { auto: f.auto })}><div><div className="t-medio">Falta el tamaño del motor</div><Explica>Con eso se puede calcular el consumo. En la Rampage: 2,0</Explica></div></AvisoCaja>}
    {bien && Object.entries(PARTES).map(([t, ks]) => { const van = ks.filter((k) => ['OBD', 'CALCULO'].includes(f.datos[k]?.f)); return van.length > 0 && <Bloque key={t}><Encabezado t={t} /><Datos l={van.map((k) => (k === 'tiempoMotor' ? ['En marcha', reloj(f.datos[k].v * 1000)] : [CLAVES[k].nombre, num(f.datos[k].v, CLAVES[k].decimales), CLAVES[k].unidad]))} /></Bloque>; })}
    <Linea /><Lista><Fila nombre="Registro" detalle="Para mandarlo si algo no anda" icono="estado" onClick={() => a.abrir('registro')} /></Lista>
  </>;
}

/** Elegir el adaptador: el que se usa, los que parecen un OBD2 y, plegado, todo lo demás. Nada se saca: puede tener un nombre raro o no anunciarse. */
export function Adaptador({ auto, f }) {
  const de = auto ?? f.auto, id = de?.id ?? null, varios = usarAutos().length > 1;
  const a = usarAndar(), [r, pon] = useState({ equipos: [], buscando: true, falta: null }), [otros, ver] = useState(false);
  useEffect(() => () => { tablero.pararBusqueda(); }, []); useEffect(() => { if (!r.falta) tablero.equipos({ buscar: true }).then(pon).catch(() => {}); }, [r.falta]); usarCada(700, async () => pon(await tablero.equipos({ buscar: false })));
  const elegir = (e) => a.hacer(async () => { await tablero.elegirEquipo({ mac: e?.mac ?? 'wifi', auto: id }); a.cambio(); a.volver(); a.avisar(`Conectando con ${e?.nombre ?? 'el adaptador Wi-Fi'}`); });
  const l = r.equipos, suyo = (e) => e.autos?.includes(id), mio = l.find(suyo), obd = l.filter((e) => e.parece && !suyo(e)), resto = l.filter((e) => !e.parece && !suyo(e)), una = (e) => <Fila key={e.mac} nombre={e.nombre} detalle={e.cerca ? 'Cerca' : r.buscando ? 'Buscando…' : 'No se detecta cerca'} icono="bluetooth" tono={e.parece || suyo(e) ? undefined : 'var(--borde)'} onClick={() => elegir(e)} />;
  return <Pagina titulo={varios && de ? `El OBD2 de ${de.nombre}` : 'Elegir el adaptador'}>
    {r.falta ? <Bloque linea={false}><div className="t-medio" style={{ marginBottom: 16 }}>{{ permiso: 'Falta el permiso de Bluetooth', apagado: 'El Bluetooth está apagado' }[r.falta] ?? 'Este celu no tiene Bluetooth'}</div>{r.falta === 'permiso' ? <Boton onClick={() => a.pedir('bluetooth')}>Dar el permiso</Boton> : r.falta === 'apagado' && <Boton onClick={() => a.hacer(() => tablero.abrirAjuste({ cual: 'bluetooth' }))}>Abrir Bluetooth</Boton>}</Bloque> : <>
      {r.buscando && <Buscando />}{mio && <Lista titulo="El que usás ahora">{una(mio)}</Lista>}
      {(!mio?.cerca || obd.length > 0) && <Lista titulo={mio ? 'Otros OBD2' : 'Adaptadores OBD2'} pie="Tiene que estar enchufado y el auto en contacto. Si pide clave: 1234 o 0000.">{!obd.length && <Fila nombre={r.buscando ? 'Buscando…' : 'No se encontró ninguno cerca'} tenue />}{obd.map(una)}</Lista>}
      <Boton tipo="suave" disabled={r.buscando} onClick={() => a.hacer(async () => pon(await tablero.equipos({ buscar: true })))}>Buscar de nuevo</Boton>
      {resto.length > 0 && <Lista pie={otros ? 'Ninguno parece un OBD2 por el nombre. Elegí uno sólo si sabés que es el adaptador.' : null}><Fila nombre={`Otros equipos (${resto.length})`} valor={otros ? 'Ocultar' : 'Ver'} flecha={false} onClick={() => ver(!otros)} />{otros && resto.map(una)}</Lista>}
    </>}
    <Lista pie="Si el tuyo es Wi-Fi: primero conectá el celu a su red (suele llamarse WiFi_OBDII) y después elegí esto."><Fila nombre="Es un adaptador Wi-Fi" onClick={() => elegir(null)} />{(mio || de?.obd) && <Fila nombre={varios && de ? `Dejar de usarlo en ${de.nombre}` : 'Dejar de usar el OBD2'} peligro onClick={() => a.hacer(async () => { await tablero.dejarObd({ auto: id }); a.cambio(); a.volver(); a.avisar('Listo: sin adaptador'); })} />}</Lista>
  </Pagina>;
}
/** Lo que se habló con el adaptador, para mandarlo si algo no anda. */
export function Registro() {
  const a = usarAndar(), [t, pon] = useState(''); usarCada(1500, async () => pon((await tablero.registroObd()).texto));
  return <Pagina titulo="Registro del OBD2" acciones={<Redonda icono="compartir" d="Compartir" onClick={() => a.hacer(() => tablero.compartirRegistro())} />}><div className="mono">{t || 'Todavía no hay nada'}</div></Pagina>;
}
