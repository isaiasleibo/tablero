import { useEffect, useMemo, useRef, useState } from 'react';

/** Lo que se abre encima entra desde la derecha, entero; la repetición se abre desde adentro. `quieta`: no muestra nada en vivo, y no se vuelve a armar cuando llegan datos. */
export function Encima({ x, tapada, f, C, quieta }) {
  const [e, pon] = useState('antes'), [oculta, ponOculta] = useState(false), T = tapada.length > 0;
  useEffect(() => { const r = requestAnimationFrame(() => requestAnimationFrame(() => pon(''))); return () => cancelAnimationFrame(r); }, []);
  useEffect(() => { ponOculta(false); if (T) { const t = setTimeout(() => ponOculta(true), 480); return () => clearTimeout(t); } }, [T]);
  const cual = x.va ? 'ido' : e || (T ? `tapada ${tapada[0].que === 'repetir' ? 'bajo-peli' : ''}` : '');
  const g = useRef(f), activa = !T && !x.va; if (activa && !quieta) g.current = f; const ve = g.current;
  const cuerpo = useMemo(() => <C {...x.p} f={ve} activa={activa} />, [C, x.p, ve, activa]);
  return <div className={`encima ${x.que === 'repetir' ? 'adentro-de' : ''} ${cual} ${oculta ? 'oculta' : ''}`}>{cuerpo}</div>;
}
