import { Icono, usarAndar, usarPedido } from './piezas.jsx';
import { tablero } from './lib/puente.js';

/** Los autos de la persona. Con uno solo no hace falta decir en cuál: nada de esto se ve. */
export function usarAutos() { const a = usarAndar(); return usarPedido(async () => (await tablero.autos()).autos ?? [], [a.cambios], []) ?? []; }
/** Elegir un auto. `todos`: también se pueden ver juntos, y ahí `cual` es null. */
export const CualAuto = ({ l, cual, onCambio, todos, ...p }) => l.length > 1 && <div className="cual-auto" role="radiogroup" aria-label="Auto" {...p}>{[...(todos ? [{ id: null, nombre: 'Todos' }] : []), ...l].map((x) => <button key={x.id ?? 'todos'} type="button" role="radio" aria-checked={x.id === cual} className={x.id === cual ? 'si' : ''} onClick={() => onCambio(x.id)}>{x.nombre}</button>)}</div>;
/** A pie, en bici o en un vehículo. */
export const aPie = (v) => v.modo === 'PIE' || v.modo === 'BICI';
export const SIN_AUTO = 'Vehículo no identificado', MODOS = { PIE: 'A pie', BICI: 'En bici' };
/** Con qué se hizo: el auto, un vehículo que no se pudo identificar, a pie o en bici. */
export const conQue = (v) => MODOS[v.modo] ?? v.autoNombre ?? SIN_AUTO;
export const iconoDe = (v) => (v.modo === 'PIE' ? 'pie' : v.modo === 'BICI' ? 'bici' : 'auto');
/** Para elegir qué ver: la clave de cada viaje, y las que hay entre ésos, los autos primero. */
export const grupoDe = (v) => (aPie(v) ? v.modo : v.auto ?? 'SIN');
export const gruposDe = (vs, autos) => { const hay = new Set(vs.map(grupoDe)); return [...autos.filter((x) => hay.has(x.id)), ...[['SIN', 'No identificado'], ['PIE', 'A pie'], ['BICI', 'En bici']].filter(([k]) => hay.has(k)).map(([id, nombre]) => ({ id, nombre }))]; };
/** «2 viajes y 1 caminata». */
export const contar = (vs) => { const l = [[vs.filter((v) => !aPie(v)).length, 'viaje', 'viajes'], [vs.filter((v) => v.modo === 'PIE').length, 'caminata', 'caminatas'], [vs.filter((v) => v.modo === 'BICI').length, 'vuelta en bici', 'vueltas en bici']].filter((x) => x[0]).map(([n, u, m]) => `${n} ${n === 1 ? u : m}`); return l.length < 2 ? l[0] ?? '' : `${l.slice(0, -1).join(', ')} y ${l.at(-1)}`; };
/** Lo mismo, sin palabras: el dibujo de cada forma de moverse y cuántas veces. */
export const Cuantos = ({ vs }) => <span className="cuantos" role="img" aria-label={contar(vs)}>{[['auto', (v) => !aPie(v)], ['pie', (v) => v.modo === 'PIE'], ['bici', (v) => v.modo === 'BICI']].map(([ic, es]) => [ic, vs.filter(es).length]).filter(([, n]) => n).map(([ic, n]) => <span key={ic}><Icono n={ic} t={17} />{n}</span>)}</span>;
