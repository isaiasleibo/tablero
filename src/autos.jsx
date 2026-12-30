import { usarAndar, usarPedido } from './piezas.jsx';
import { tablero } from './lib/puente.js';

/** Los autos de la persona. Con uno solo no hace falta decir en cuál: nada de esto se ve. */
export function usarAutos() { const a = usarAndar(); return usarPedido(async () => (await tablero.autos()).autos ?? [], [a.cambios], []) ?? []; }
/** Elegir un auto. `todos`: también se pueden ver juntos, y ahí `cual` es null. */
export const CualAuto = ({ l, cual, onCambio, todos, ...p }) => l.length > 1 && <div className="cual-auto" role="radiogroup" aria-label="Auto" {...p}>{[...(todos ? [{ id: null, nombre: 'Todos' }] : []), ...l].map((x) => <button key={x.id ?? 'todos'} type="button" role="radio" aria-checked={x.id === cual} className={x.id === cual ? 'si' : ''} onClick={() => onCambio(x.id)}>{x.nombre}</button>)}</div>;
/** «Rampage», «Rampage y Etios»: los de esos viajes, sin repetir. */
export const nombresDe = (vs) => { const l = [...new Set(vs.map((v) => v.autoNombre).filter(Boolean))]; return l.length < 2 ? l[0] ?? '' : `${l.slice(0, -1).join(', ')} y ${l.at(-1)}`; };
