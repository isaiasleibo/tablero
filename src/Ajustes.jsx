import { useState } from 'react';
import { Bloque, Boton, Campo, CampoNumero, Dato, Explica, Fila, FilaLlave, Hoja, Icono, Lista, Opciones, Pagina, Pregunta, Redonda, usarAndar, usarCada, usarPedido } from './piezas.jsx';
import { val } from './Inicio.jsx';
import { COMBUSTIBLES, fechaCorta, leerNumero, num, paraEscribir } from './lib/formato.js';
import { CLAVES, inicial, tablero } from './lib/puente.js';

const ESPERAS = [[2, 'A los 2 min'], [5, 'A los 5 min'], [10, 'A los 10 min'], [15, 'A los 15 min']], TEMAS = [['auto', 'Automático'], ['oscuro', 'Oscuro'], ['claro', 'Claro']];
const describir = (x) => [COMBUSTIBLES[x.combustible], x.tanque != null && `tanque de ${num(x.tanque)} ${x.combustible === 'gnc' ? 'm³' : 'litros'}`, x.anio].filter(Boolean).join(', ') || 'Faltan datos';
/** Cada permiso, explicado: lo usan la lista de permisos y el asistente. */
export const DETECTAR = [[true, 'Ubicación todo el tiempo', 'Lo más preciso: graba desde el momento en que salís. Quieto apaga el GPS; igual gasta algo más de batería.'], [false, 'Actividad física', 'Espera a que Android avise que te movés. Gasta menos, pero puede empezar unos minutos tarde.']];
export const DETALLES = {
  avisos: ['Ver el viaje que se graba', 'Notificaciones', 'Mientras se graba un viaje queda un aviso con la distancia y el tiempo.', 'campana'],
  ubicacion: ['Recorrido, altura y velocidad', 'Ubicación', 'Para el recorrido, la altura y la velocidad cuando el auto no las comparte. Elegí «Mientras se usa la app» y la ubicación precisa.', 'lugar'],
  siempre: ['Grabar con la pantalla bloqueada', 'Ubicación, todo el tiempo', 'Para que siga grabando con la pantalla bloqueada o con otra app abierta. En la pantalla que se abre, elegí «Permitir todo el tiempo».', 'lugar'],
  actividad: ['Darse cuenta de que saliste', 'Actividad física', 'Android avisa cuando caminás, vas en bici o en un vehículo, sin usar la ubicación. Recién ahí se prende el GPS y se graba.', 'viaje'],
  bluetooth: ['Conectarse al OBD2', 'Bluetooth', 'Para conectarse a un adaptador OBD2, si tenés. La app sólo lee: nunca escribe nada en el auto.', 'bluetooth'],
  auto: ['Combustible, velocidad y kilometraje', 'Datos del auto', 'El combustible, la velocidad y el kilometraje que el auto comparte por Android Auto.', 'auto'],
  inicio: ['Que se vuelva a abrir si el celu la cierra', 'Inicio automático', 'Es de Xiaomi: sin esto, si el celu cierra la app en medio de un viaje, se pierde el resto.', 'grabar'],
  bateria: ['Que Android no la cierre', 'Batería sin restricciones', 'Si no, Android puede cerrar la app en medio de un viaje. En la pantalla o el cartel que se abre, elegí «Sin restricciones» o «Permitir».', 'pila'],
};

export function LosAjustes({ f }) {
  const a = usarAndar(), { aj, faltan } = a, [elige, pon] = useState(''), [borrado, ponBorrado] = useState(0), rastro = usarPedido(() => tablero.rastro(), [borrado, a.cambios]);
  return <>
    <Lista titulo="Auto"><Fila nombre={f.auto?.nombre ?? 'Agregar tu auto'} detalle={f.auto?.tanque != null ? describir(f.auto) : 'Falta la capacidad del tanque'} icono="auto" onClick={() => a.abrir('autos')} /></Lista>
    <Lista titulo="Grabar solo" pie={`${aj.siempre ? 'La ubicación queda prendida para saber en qué momento salís' : 'Mientras espera, el GPS está apagado: se prende cuando el celu nota que saliste'}. En vehículo se guarda desde 500 m, y a pie o en bici, desde 300. Lo que caminás hasta el auto o al bajarte, desde 60.`}>
      <Fila nombre="Cómo darse cuenta de que salís" detalle={DETECTAR.find((x) => x[0] === aj.siempre)?.[1]} icono="lugar" onClick={() => pon('siempre')} />
      <FilaLlave nombre="Al conectar Android Auto" detalle="Sin abrir la app en ningún lado" icono="grabar" si={aj.iniciarAuto} onCambio={(x) => a.ajustar('iniciarAuto', x)} />
      <FilaLlave nombre="Al arrancar, con el OBD2" detalle={f.obd.equipo ? 'Se conecta solo al adaptador de ese auto' : 'Cuando elijas un adaptador'} icono="motor" si={aj.iniciarObd} onCambio={(x) => a.ajustar('iniciarObd', x)} />
      <FilaLlave nombre="En cualquier vehículo" detalle="Si no se sabe cuál es, queda como no identificado" icono="viaje" si={aj.iniciarMov} onCambio={(x) => a.ajustar('iniciarMov', x)} />
      <FilaLlave nombre="Caminatas y bici" detalle="Con el recorrido y las paradas" icono="pie" si={aj.iniciarPie} onCambio={(x) => a.ajustar('iniciarPie', x)} />
      {aj.iniciarPie && !aj.siempre && faltan.some((x) => x.id === 'actividad') && <Fila nombre="Falta «Actividad física»" detalle="Sin ese permiso no se detectan las caminatas. Tocá para darlo" icono="aviso" tono="var(--naranja)" onClick={() => a.pedir('actividad')} />}
      <Fila nombre="Rastro entre trayectos" detalle={rastro?.marcas ? `${num(rastro.marcas)} marcas desde el ${fechaCorta(rastro.desde)}. ${rastro.sincroniza ? 'Sincronizado con tus celus' : 'Sólo en este celu'}` : 'Todavía no hay'} icono="viaje" onClick={() => pon('rastro')} />
      <Fila nombre="Terminar al apagar el auto" detalle={`${ESPERAS.find((x) => x[0] === aj.espera)?.[1] ?? `A los ${aj.espera} min`}. Si lo volvés a prender antes, sigue el mismo viaje`} icono="detener" onClick={() => pon('espera')} />
    </Lista>
    <Lista titulo="Cargas de nafta"><Fila nombre="Widget para anotar cargas" detalle="En la pantalla de inicio del celu" icono="widget" onClick={() => a.hacer(() => tablero.ponerWidget())} /></Lista>
    <Lista titulo="Android Auto" pie="Si Tablero no aparece en el auto, apagala: vuelve la de siempre, que tarda más en responder pero anda en todos y lee la velocidad que comparte el auto. Después de cambiarla, volvé a conectar el celu."><FilaLlave nombre="Interfaz táctil" detalle="Responde al instante" icono="auto" si={aj.tactil} onCambio={(x) => a.ajustar('tactil', x)} /></Lista>
    <Lista titulo="Cuenta"><Fila nombre={f.nube.hay ? f.nube.mail ?? 'Tu cuenta' : 'Tus viajes en varios celus'} detalle={f.nube.hay ? f.nube.error ?? 'Sincronizada' : 'Entrando con Google. Es optativo'} icono="nube" tono={f.nube.error ? 'var(--naranja)' : undefined} onClick={() => a.abrir('cuenta')} /></Lista>
    <Lista titulo="App" pie={`${f.nube.hay ? '' : 'Todo se guarda sólo en este celu. '}Mapas de OpenFreeMap, con datos de OpenStreetMap.`}>
      <Fila nombre="Permisos" detalle={faltan.length ? `Faltan ${faltan.length}: ${faltan.map((x) => x.nombre).join(', ')}` : 'Todos dados'} icono="escudo" tono={faltan.length ? 'var(--naranja)' : 'var(--verde)'} onClick={() => a.abrir('permisos')} />
      <Fila nombre="Notificaciones" detalle="Cuáles llegan, y cómo" icono="campana" onClick={() => a.abrir('notificaciones')} />
      <Fila nombre="Tema" detalle={TEMAS.find((x) => x[0] === aj.tema)?.[1]} icono="tema" onClick={() => pon('tema')} />
      <Fila nombre="Corregir la altura" detalle={f.correccion ? `Con una corrección de ${num(f.correccion)} m` : 'Si sabés la altura real de donde estás'} icono="altimetro" onClick={() => a.abrir('altura')} />
      <Fila nombre={f.version?.nueva ? `Hay una versión nueva: ${f.version.nueva.numero}` : 'Buscar actualizaciones'} detalle={`Tenés la ${f.version?.actual ?? '--'}`} icono="celu" tono={f.version?.nueva ? 'var(--turquesa)' : undefined} onClick={() => (f.version?.nueva ? a.abrir('version') : a.hacer(async () => ((await tablero.buscarVersion()).hay ? a.abrir('version') : a.avisar('Tenés la última versión'))))} />
      <Fila nombre="Diagnóstico" detalle="Qué datos llegan y de dónde" icono="info" onClick={() => a.abrir('diagnostico')} />
    </Lista>
    {elige === 'espera' && <Elegir titulo="Terminar al apagar el auto" texto="El viaje queda guardado hasta el momento en que lo apagaste o desconectaste." l={ESPERAS} cual={aj.espera} alCerrar={() => pon('')} alElegir={(x) => a.ajustar('espera', x)} />}
    {elige === 'rastro' && <Hoja titulo="Rastro entre trayectos" texto={`Dónde estuvo este celu cuando no se estaba grabando nada. Si la app no nota un trayecto, lo arma con esto; y tocando una parada del día lo podés armar vos. ${rastro?.sincroniza ? 'Se sincroniza con tus otros celus. Al borrarlo se borra de todos.' : f.nube.hay ? 'No sale de este celu. Para tenerlo en todos, prendé «Sincronizar el rastro» en Cuenta.' : 'No sale de este celu.'}`} alCerrar={() => pon('')}>{(cerrar) => <>{rastro?.marcas > 0 && <Boton tipo="peligro" icono="borrar" onClick={() => cerrar(() => a.hacer(async () => { await tablero.borrarRastro(); ponBorrado((x) => x + 1); a.avisar('Rastro borrado'); }))}>Borrar el rastro</Boton>}<Boton tipo="suave" onClick={() => cerrar()}>Cerrar</Boton></>}</Hoja>}
    {elige === 'siempre' && <Hoja titulo="Cómo darse cuenta de que salís" alCerrar={() => pon('')}>{(cerrar) => DETECTAR.map(([k, n, d]) => <Fila key={n} nombre={n} detalle={d} final={k === aj.siempre ? <Icono n="tilde" t={24} style={{ color: 'var(--turquesa)' }} /> : <span />} onClick={() => cerrar(() => a.ajustar('siempre', k))} />)}</Hoja>}
    {elige === 'tema' && <Elegir titulo="Tema" texto="En el auto, el día y la noche los maneja Android Auto." l={TEMAS} cual={aj.tema} alCerrar={() => pon('')} alElegir={(x) => a.ajustar('tema', x)} />}
  </>;
}
const Elegir = ({ titulo, texto, l, cual, alCerrar, alElegir }) => <Hoja titulo={titulo} texto={texto} alCerrar={alCerrar}>{(cerrar) => l.map(([k, n]) => <Fila key={k} nombre={n} final={k === cual ? <Icono n="tilde" t={24} style={{ color: 'var(--turquesa)' }} /> : <span />} onClick={() => cerrar(() => alElegir(k))} />)}</Hoja>;

/** El auto. Se completa solo con lo que se haya podido leer; lo que no, se pide. */
export function FormAuto({ auto: x, f, boton = 'Guardar', alGuardar }) {
  const a = usarAndar(), lee = !x, claves = Object.keys(COMBUSTIBLES);
  const [d, pon] = useState({ nombre: x ? (x.nombre === 'Mi auto' ? '' : x.nombre) : f.modelo ?? '', marca: x ? x.marca ?? '' : f.marca ?? '', modelo: x ? x.modelo ?? '' : f.modelo ?? '', anio: String((x ? x.anio : f.anio) ?? ''), tanque: paraEscribir(x?.tanque, 1), motor: x?.cilindrada != null ? num(x.cilindrada, 1) : '', combustible: x?.combustible ?? (lee && COMBUSTIBLES[f.combustible] ? f.combustible : 'nafta') });
  const c = (k) => ({ v: d[k], onCambio: (v) => pon((y) => ({ ...y, [k]: v })) }), t = leerNumero(d.tanque);
  return <div className="col g14">
    <Campo n="Nombre" autoCapitalize="words" {...c('nombre')} /><Opciones l={Object.values(COMBUSTIBLES)} cual={claves.indexOf(d.combustible)} onCambio={(i) => pon({ ...d, combustible: claves[i] })} />
    <CampoNumero n="Tanque" dec={1} despues={d.combustible === 'gnc' ? 'm³' : 'litros'} ayuda="Está en el manual: el auto no lo informa" {...c('tanque')} /><CampoNumero n="Motor, para el OBD2" dec={1} despues="litros" ayuda="Por ejemplo, 2,0" {...c('motor')} />
    <div className="fila-h g12"><div className="crece"><Campo n="Marca" autoCapitalize="words" {...c('marca')} /></div><div className="crece"><Campo n="Modelo" autoCapitalize="words" {...c('modelo')} /></div></div>
    <Campo n="Año" teclado="numeric" v={d.anio} onCambio={(v) => pon({ ...d, anio: v.replace(/\D/g, '').slice(0, 4) })} />
    <Boton disabled={!(t >= 5 && t <= 300)} onClick={() => a.hacer(async () => { await tablero.guardarAuto({ id: x?.id ?? null, ...d, anio: Number(d.anio) || null, tanque: t, cilindrada: leerNumero(d.motor) }); a.cambio(); alGuardar(); })}>{boton}</Boton>
  </div>;
}
export function LosAutos({ f }) {
  const a = usarAndar(), l = usarPedido(async () => (await tablero.autos()).autos, [a.cambios, f.auto?.id], []) ?? [];
  return <Pagina titulo="Autos">{l.length > 0 && <Lista pie={l.length > 1 ? 'Cada viaje se anota solo en el auto que corresponde. Si no se puede saber cuál es, queda como vehículo no identificado.' : null}>{l.map((x) => <Fila key={x.id} nombre={x.nombre} detalle={describir(x)} icono="auto" valor={x.id === f.auto?.id ? 'En uso' : null} colorValor="var(--turquesa)" onClick={() => a.abrir('auto', { auto: x })} />)}</Lista>}<Boton tipo="suave" icono="mas" onClick={() => a.abrir('auto', {})}>Agregar otro auto</Boton></Pagina>;
}
export function UnAuto({ auto: x, f }) {
  const a = usarAndar(), [borrar, pon] = useState(false);
  return <><Pagina titulo={x?.nombre ?? 'Tu auto'} acciones={x && <Redonda icono="borrar" d="Borrar auto" onClick={() => pon(true)} />}><FormAuto auto={x} f={f} alGuardar={() => { a.volver(); a.avisar('Auto guardado'); }} />{x && <SuReconocer id={x.id} />}{x && x.id !== f.auto?.id && <Boton tipo="suave" onClick={() => a.hacer(async () => { await tablero.elegirAuto({ id: x.id }); a.cambio(); a.volver(); })}>Usar este auto</Boton>}</Pagina>
    {borrar && <Pregunta titulo={`¿Borrar ${x.nombre}?`} texto="También se borran sus viajes y sus cargas." si="Borrar" alNo={() => pon(false)} alSi={() => a.hacer(async () => { await tablero.borrarAuto({ id: x.id }); a.cambio(); a.volver(); })} />}</>;
}

/** Por qué se lo reconoce. */
function SuReconocer({ id }) {
  const a = usarAndar(), l = usarPedido(async () => (await tablero.autos()).autos, [a.cambios], []) ?? [], x = l.find((y) => y.id === id); if (!x) return null;
  return <Lista pie={x.reconoce?.length ? null : 'Todavía no se reconoce solo. Se aprende al usarlo con Android Auto o el OBD2, o si abrís un viaje no identificado y elegís este auto.'}>
    <Fila nombre="Adaptador OBD2" detalle={x.obd ?? 'Sin adaptador'} icono="motor" onClick={() => a.abrir('adaptador', { auto: x })} />
    {x.reconoce?.length > 0 && <Fila nombre="Se reconoce solo" detalle={`Por ${x.reconoce.join(' y ')}`} icono="tilde" valor="Olvidar" onClick={() => a.hacer(async () => { await tablero.olvidarAuto({ id }); a.cambio(); a.avisar('Listo: ya no se reconoce solo'); })} flecha={false} />}
  </Lista>;
}

const MODOS = [['silencio', 'En silencio'], ['sonido', 'Con sonido'], ['no', 'Apagada']];
/** Qué avisa y cómo. Lo que se apaga acá se sigue viendo adentro de la app. */
export function LasNotificaciones() {
  const a = usarAndar(), { aj } = a, [elige, pon] = useState(''), falta = (id) => a.permisos.some((p) => p.id === id && !p.si);
  const modo = (k) => MODOS.find((x) => x[0] === aj[k])?.[1], elegibles = { avisoNafta: ['Carga de nafta', 'Cuando sube el nivel del tanque, para anotar cuánto pagaste.'] };
  return <Pagina titulo="Notificaciones">
    {falta('avisos') && <Lista><Fila nombre="Android no las deja mostrar" detalle="Tocá para permitirlas" icono="aviso" tono="var(--naranja)" onClick={() => a.pedir('avisos')} /></Lista>}
    <Lista titulo="Preguntas" pie="No salta en la pantalla. Si la apagás, te espera adentro de la app.">{Object.entries(elegibles).map(([k, [n, d]]) => <Fila key={k} nombre={n} detalle={d} icono={k === 'avisoNafta' ? 'consumo' : 'auto'} valor={modo(k)} onClick={() => pon(k)} />)}</Lista>
    <Lista titulo="Mientras funciona" pie="Grabando, Android obliga a mostrarla: sin ella corta la ubicación y al viaje le faltarían partes. No suena, y se va al terminar.">
      <Fila nombre="Grabando un trayecto" detalle="La distancia y el tiempo" icono="grabar" valor="Siempre" />
      {aj.siempre ? <Fila nombre="Esperando que salgas" detalle="Con la ubicación todo el tiempo, Android obliga a mostrarla" icono="campana" valor="Siempre" /> : <FilaLlave nombre="Esperando que salgas" detalle="Si la ocultás, en algunos celus (Xiaomi, Redmi, POCO) puede empezar tarde o no detectar un viaje" icono="campana" si={aj.avisoEspera} onCambio={(x) => a.ajustar('avisoEspera', x)} />}
      {!aj.siempre && !aj.avisoEspera && falta('actividad') && <Fila nombre="Falta «Actividad física»" detalle="Sin ese permiso y con la espera oculta, se pueden perder viajes. Tocá para darlo" icono="aviso" tono="var(--naranja)" onClick={() => a.pedir('actividad')} />}
    </Lista>
    <Lista titulo="En la pantalla del auto"><FilaLlave nombre="Carteles" detalle="Aparecen un momento. Por ejemplo, si se corta el OBD2" icono="auto" si={aj.cartelesAuto} onCambio={(x) => a.ajustar('cartelesAuto', x)} /></Lista>
    <Lista><Fila nombre="Notificaciones en Android" detalle="Los ajustes del celu para Tablero" icono="celu" onClick={() => a.hacer(() => tablero.abrirAjuste({ cual: 'avisos' }))} /></Lista>
    {elige && <Elegir titulo={elegibles[elige][0]} texto={elegibles[elige][1]} l={MODOS} cual={aj[elige]} alCerrar={() => pon('')} alElegir={(x) => a.ajustar(elige, x)} />}
  </Pagina>;
}

export function LosPermisos() {
  const a = usarAndar();
  return <Pagina titulo="Permisos">
    <Lista pie="Si falta alguno, el resto de la app anda igual.">{a.permisos.map((p) => <Fila key={p.id} nombre={p.nombre} detalle={DETALLES[p.id][0]} icono={DETALLES[p.id][3]} valor={p.si ? 'Listo' : 'Permitir'} colorValor={p.si ? 'var(--verde)' : 'var(--naranja)'} onClick={p.si ? undefined : () => a.pedir(p.id)} />)}</Lista>
    <Lista titulo="Para que el celu no la cierre" pie={inicial.marca}><Fila nombre="Ajustes de este celu" icono="pila" onClick={() => a.hacer(() => tablero.abrirAjuste({ cual: 'marca' }))} /><Fila nombre="Información de la app" icono="info" onClick={() => a.hacer(() => tablero.abrirAjuste({ cual: 'app' }))} /></Lista>
  </Pagina>;
}
export function CorregirAltura({ f }) {
  const a = usarAndar(), co = f.correccion, [t, pon] = useState(''), h = val(f, 'altura'), v = leerNumero(t), poner = (altura) => a.hacer(async () => { await tablero.corregirAltura({ altura }); a.volver(); a.avisar(altura == null ? 'Sin corrección' : 'Altura corregida'); });
  return <Pagina titulo="Corregir la altura"><Bloque linea={false}><Dato n="Ahora marca" v={num(h)} u="m" tam={44} /><Explica style={{ marginTop: 8 }}>{co ? `Con una corrección de ${num(co)} m. ` : ''}Si sabés la altura real de donde estás, escribila.</Explica></Bloque><CampoNumero n="Altura real" dec={1} despues="m" v={t} onCambio={pon} /><Boton disabled={v == null || h == null || v > 7000} onClick={() => poner(v)}>Corregir</Boton>{!!co && <Boton tipo="suave" onClick={() => poner(null)}>Sacar la corrección</Boton>}</Pagina>;
}
export function Diagnostico() {
  const [l, pon] = useState([]); usarCada(1000, async () => pon((await tablero.diagnostico()).datos));
  const x = (k, v) => num(v, CLAVES[k].decimales) + (CLAVES[k].unidad ? ` ${CLAVES[k].unidad}` : ''), hay = l.filter((d) => d.fuentes.length), no = l.filter((d) => !d.fuentes.length);
  return <Pagina titulo="Diagnóstico">
    {hay.length > 0 && <Lista titulo="Datos que llegan" dato={String(hay.length)} pie="El primero de cada uno es el que se muestra; los otros quedan de respaldo.">{hay.map(({ id, fuentes: g }) => <Fila key={id} nombre={CLAVES[id].nombre} detalle={g.map((y) => y.nombre + (g.length > 1 ? ` ${x(id, y.v)}` : '')).join(', ')} valor={x(id, g[0].v)} />)}</Lista>}
    {no.length > 0 && <Lista titulo="Sin datos" dato={String(no.length)}>{no.map(({ id }) => <Fila key={id} nombre={CLAVES[id].nombre} valor="--" tenue />)}</Lista>}
  </Pagina>;
}
