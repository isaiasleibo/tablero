import { useEffect, useRef, useState } from 'react';
import { Boton, Chapa, Icono, usarAndar, usarVolver } from './piezas.jsx';
import { DETALLES, DETECTAR, FormAuto, PUNTO } from './Ajustes.jsx';
import { inicial, tablero } from './lib/puente.js';

const PASOS = ['hola', ...Object.keys(DETALLES).filter((k) => k !== 'inicio'), 'detectar', ...(PUNTO ? ['punto'] : []), 'marca', 'miauto', 'fin'];
/** El primer uso: un permiso por pantalla, explicado. Todo se puede saltear. Hasta terminarlo no se usa en el auto. */
export function Asistente({ f, alTerminar }) {
  const a = usarAndar(), [n, pon] = useState(Number(new URLSearchParams(location.search).get('paso')) || 0), k = PASOS[n], es = k in DETALLES, dado = a.permisos.find((p) => p.id === k)?.si, antes = useRef({}), seguir = () => pon((x) => Math.min(x + 1, PASOS.length - 1));
  // Al darlo, sigue solo. Si ya estaba dado al llegar, se espera el botón.
  useEffect(() => { if (es && dado && antes.current.k === k && antes.current.dado === false) seguir(); antes.current = { k, dado }; }, [k, dado]);
  usarVolver(n > 0, () => pon(n - 1));
  const [, t, d, ic] = DETALLES[k] ?? { hola: [0, 'Tablero', 'Los datos de tu auto, en el celu y en Android Auto. Primero, unos permisos: te explico cada uno, y si falta alguno el resto anda igual.', 'tablero'], detectar: [0, 'Cómo darse cuenta de que salís', 'Lo podés cambiar cuando quieras en Ajustes.', 'viaje'], punto: PUNTO && [0, ...PUNTO, 'lugar'], marca: [0, 'Que el celu no la cierre', inicial.marca, 'pila'], miauto: [0, 'Tu auto', f.modelo ? 'Completé lo que comparte el auto. Revisalo.' : 'Hace falta para calcular el consumo.', 'auto'], fin: [0, 'Listo', 'Todos tus trayectos se graban solos: en tu auto, en otro vehículo, a pie o en bici. Se elige en Ajustes. Para que también lea el combustible y el odómetro, abrí Tablero en la pantalla del auto.', 'tilde'] }[k];
  return <div className="asistente"><div className="pasos" aria-label={`Paso ${n + 1} de ${PASOS.length}`}>{PASOS.map((p, i) => <i key={p} className={i <= n ? 'si' : ''} />)}</div>
    <div key={k} className={`paso ${k === 'miauto' ? 'arriba' : ''}`}><Icono n={ic} t={k === 'miauto' ? 40 : 64} /><h1 className="t-enorme">{t}</h1><p>{d}</p>{k === 'miauto' && <FormAuto auto={f.auto} f={f} boton="Seguir" alGuardar={seguir} />}{k === 'detectar' && <div className="elige" role="radiogroup">{DETECTAR.map(([v, n, d2]) => <button key={n} type="button" role="radio" aria-checked={a.aj.siempre === v} className={a.aj.siempre === v ? 'si' : ''} onClick={() => a.ajustar('siempre', v)}><span className="t-medio" style={{ display: 'block' }}>{n}</span><span className="explica">{d2}</span></button>)}</div>}{k === 'punto' && <Boton tipo="suave" style={{ width: 'auto', alignSelf: 'flex-start' }} onClick={() => a.hacer(() => tablero.abrirAjuste({ cual: 'desarrollador' }))}>Abrir esas opciones</Boton>}{k === 'marca' && <Boton tipo="suave" style={{ width: 'auto', alignSelf: 'flex-start' }} onClick={() => a.hacer(() => tablero.abrirAjuste({ cual: 'marca' }))}>Abrir esos ajustes</Boton>}{es && dado && <Chapa tono="var(--verde)">Permitido</Chapa>}</div>
    {k !== 'miauto' && <Boton onClick={() => (k === 'fin' ? alTerminar() : es && !dado ? a.pedir(k) : seguir())}>{k === 'hola' ? 'Empezar' : k === 'fin' ? 'Entrar' : es && !dado ? 'Permitir' : 'Seguir'}</Boton>}
    {((es && !dado) || k === 'miauto') && <Boton tipo="texto" style={{ marginTop: 4 }} onClick={seguir}>Ahora no</Boton>}
  </div>;
}
