/*
 * Los mapas: calles de OpenFreeMap (datos de OpenStreetMap, sin clave) con los colores de Tablero, que van en la app
 * (`recursos/mapas.mjs`). Sin internet queda el recorrido solo. Un tramo es una lista de [lat, lon].
 */
import { memo, useEffect, useMemo, useRef, useState } from 'react';
import maplibre from 'maplibre-gl';

import noche from './calles/mapa-noche.json';
import claro from './calles/mapa-dia.json';
import { Explica, Icono, usarTam, usarVisto } from './piezas.jsx';
import { distancia, encuadre } from './lib/pelicula.js';
import { capa } from './estela.js';

const Mapa = maplibre.Map;
const css = (v) => getComputedStyle(document.documentElement).getPropertyValue(v).trim();
export const esOscuro = () => document.documentElement.dataset.tema !== 'claro';
const estilo = () => (esOscuro() ? noche : claro);
const NARANJA = '#FFA02E';
const linea = (t) => ({ type: 'Feature', properties: {}, geometry: { type: 'MultiLineString', coordinates: t.filter((x) => x.length >= 2).map((x) => x.map(([la, lo]) => [lo, la])) } });
const punto = ([la, lo]) => ({ type: 'Feature', properties: {}, geometry: { type: 'Point', coordinates: [lo, la] } });
const nada = { type: 'FeatureCollection', features: [] };
const trazo = (id, color, ancho, alfa = 1, source = id) => ({ id, source, type: 'line', layout: { 'line-cap': 'round', 'line-join': 'round' }, paint: { 'line-color': color, 'line-width': ancho, 'line-opacity': alfa } });
const circulo = (id, color, borde, radio = 6, ancho = 3, source = id) => ({ id, source, type: 'circle', paint: { 'circle-radius': radio, 'circle-color': color, 'circle-stroke-width': ancho, 'circle-stroke-color': borde } });
/** La salida es un aro, la llegada un punto lleno y las paradas, naranjas. Las paradas van abajo, por si coinciden. */
const marcas = (t, paradas = []) => { const tinta = css('--tinta'), suelo = css('--fondo'); return [...t.slice(0, -1).map((p) => p.at(-1)), ...paradas].map((d, i) => ({ id: `para${i}`, d, color: NARANJA, borde: suelo })).concat({ id: 'sale', d: t[0][0], color: suelo, borde: tinta }, { id: 'llega', d: t.at(-1).at(-1), color: tinta, borde: suelo }); };
const camara = (t, w, h, aire) => { const e = encuadre(t.flat(), w, h, aire); return { center: [e.lon, e.lat], zoom: e.zoom, pitch: 0, bearing: 0, padding: { top: 0, bottom: 0, left: 0, right: 0 } }; };

/** Un mapa en su caja. `alListo(mapa)` llega con el estilo cargado; si se desarma antes, no llega. */
function usarMapa(caja, seToca, alListo, opciones = {}) {
  const r = useRef(null), f = useRef(alListo); f.current = alListo;
  useEffect(() => {
    let m;
    try { m = new Mapa({ container: caja.current, style: estilo(), interactive: seToca, dragRotate: false, pitchWithRotate: false, touchPitch: false, attributionControl: { compact: false }, fadeDuration: 200, ...opciones }); } catch (e) { console.warn('Sin mapa:', e); return; }
    m.touchZoomRotate?.disableRotation(); m.keyboard?.disable(); m.on('error', (e) => console.warn('Mapa:', e.error?.message)); m.once('style.load', () => { r.current = m; f.current(m); });
    return () => { r.current = null; m.remove(); };
  }, []);
  return r;
}

/**
 * El recorrido, dibujado por nosotros en el mismo encuadre que tendría el mapa. La línea avanza de la salida a la
 * llegada y cada parada salta cuando la línea la alcanza.
 */
export function Dibujado({ tramos, aire = { lados: 28 }, grosor = 4.5, espera = 150, dibuja = true, paradas = [], cuadro }) {
  const [r, tam] = usarTam(), v = usarVisto(tramos.length), hay = tramos.filter((x) => x.length >= 2);
  const d = useMemo(() => {
    if (!tam || !hay.length || tam.w < 1) return null;
    const e = encuadre(hay.flat(), tam.w, tam.h, aire), o = ([la, lo]) => [e.x(lo), e.y(la)], P = hay.map((t) => t.map(o));
    const largo = P.map((p) => { let s = 0; for (let i = 1; i < p.length; i++) s += Math.hypot(p[i][0] - p[i - 1][0], p[i][1] - p[i - 1][1]); return s; }), total = largo.reduce((a, b) => a + b, 0) || 1;
    let ac = 0; const T = 1100; return { o, P, caminos: P.map((p, i) => { const x = { d: `M${p.map((q) => `${q[0].toFixed(1)} ${q[1].toFixed(1)}`).join('L')}`, de: espera + (ac / total) * T, dura: (largo[i] / total) * T }; ac += largo[i]; x.fin = espera + (ac / total) * T; return x; }) };
  }, [tam, tramos, aire.arriba, aire.abajo, aire.lados]);
  const S = 'var(--fondo)', g = grosor, pinta = (q, relleno, borde, k, t) => <g key={k} className="punto" style={{ '--d': `${t}ms` }}><circle cx={q[0]} cy={q[1]} r={g * 1.65} fill={borde} /><circle cx={q[0]} cy={q[1]} r={g * 1.1} fill={relleno} /></g>;
  const c = cuadro && d ? hasta(hay, cuadro).map((t) => `M${t.map((p) => d.o(p).map((x) => x.toFixed(1)).join(' ')).join('L')}`) : null;
  return <div className="llena" ref={r}><svg className={`dibujado ${dibuja && !cuadro ? '' : 'fijo'}`} ref={v}>{d && (c
    ? <>{d.caminos.map((x, i) => <path key={i} className="via" d={x.d} strokeWidth={g} opacity=".28" />)}{c.map((x, i) => <path key={i} className="via" d={x} strokeWidth={g} />)}{[...d.P.slice(0, -1).map((p) => p.at(-1)), ...paradas.map(d.o)].map((p, i) => pinta(p, 'var(--naranja)', S, i, 0))}{(([x, y]) => <><circle cx={x} cy={y} r="11" fill="#fff" /><circle cx={x} cy={y} r="8" fill="var(--turquesa)" /></>)(d.o([cuadro.lat, cuadro.lon]))}</>
    : <>{d.caminos.map((x, i) => <path key={i} className={`via ${dibuja ? 'anima' : ''}`} d={x.d} strokeWidth={g} pathLength={dibuja ? 1 : undefined} style={{ '--t': `${x.dura}ms`, '--d': `${x.de}ms` }} />)}
      {d.P.slice(0, -1).map((p, i) => pinta(p.at(-1), 'var(--naranja)', S, `p${i}`, d.caminos[i].fin))}{paradas.map((p, i) => pinta(d.o(p), 'var(--naranja)', S, `q${i}`, espera + 900))}{pinta(d.P[0][0], S, 'var(--tinta)', 's', espera)}{pinta(d.P.at(-1).at(-1), 'var(--tinta)', S, 'l', espera + 1040)}</>)}</svg></div>;
}
/** Los tramos hasta el lugar del cuadro. `nodo` cuenta los puntos de todos, uno atrás del otro. */
function hasta(tramos, q) { const van = []; let n = 0; for (const t of tramos) { const k = Math.min(t.length, Math.max(0, q.nodo + 1 - n)); if (k > 0) van.push(q.nodo + 1 - n <= t.length ? [...t.slice(0, k), [q.lat, q.lon]] : t); n += t.length; } return van; }

/* ---------- la foto de las calles ---------- */

// El número es la versión del estilo del mapa: al cambiarlo se sube, y las fotos se sacan de nuevo.
const VERSION = 'calles-6', aMano = new Map(); let turno = Promise.resolve();
function sacar(tramos, w, h, aire) {
  return new Promise((bien) => {
    const caja = document.createElement('div'); caja.style.cssText = `position:fixed;left:-9999px;top:0;width:${w}px;height:${h}px`; document.body.append(caja);
    let m, fallo = false; const fin = (b) => { clearTimeout(t); m?.remove(); caja.remove(); bien(b); }, t = setTimeout(() => fin(null), 15000);
    try {
      m = new Mapa({ container: caja, style: estilo(), interactive: false, attributionControl: false, fadeDuration: 0, canvasContextAttributes: { preserveDrawingBuffer: true }, ...camara(tramos, w, h, aire) });
      m.on('error', () => { fallo = true; }); m.once('idle', () => (fallo ? fin(null) : m.getCanvas().toBlob(fin, 'image/webp', 0.92)));
    } catch { fin(null); }
  });
}
async function foto(nombre, tramos, tam, aire) {
  const url = `https://tablero.local/${encodeURIComponent(nombre)}`, c = await caches.open(VERSION); let r = await c.match(url);
  if (!r) {
    // De a una: varias a la vez traban la pantalla. Sin internet saldría sin calles, y quedaría guardada así.
    const b = await (turno = turno.then(async () => { const ya = await c.match(url); return ya ? ya.blob() : navigator.onLine ? sacar(tramos, tam.w, tam.h, aire) : null; }));
    if (!b) return null; r = new Response(b); await c.put(url, r.clone());
    for (const k of await caches.keys()) if (k.startsWith('calles-') && k !== VERSION) caches.delete(k);
    const ks = await c.keys(); for (const k of ks.slice(0, Math.max(0, ks.length - 60))) c.delete(k);
  }
  return URL.createObjectURL(await r.blob());
}
/** Las calles, en una foto que se saca una vez y queda guardada, y encima el recorrido, que se dibuja. */
export function FotoRecorrido({ clave, tramos, aire, paradas, tema }) {
  const [r, tam] = usarTam(), nombre = tam && `${clave}|${esOscuro() ? 'n' : 'd'}|${tam.w}x${tam.h}`, [url, pon] = useState(null);
  useEffect(() => { if (!nombre || !tramos.length) return; pon(aMano.get(nombre) ?? null); if (aMano.has(nombre)) return; let vivo = true; foto(nombre, tramos, tam, aire).then((u) => { if (!u) return; aMano.set(nombre, u); if (aMano.size > 6) { const [k, x] = aMano.entries().next().value; aMano.delete(k); URL.revokeObjectURL(x); } if (vivo) pon(u); }).catch((e) => console.warn('Foto:', e)); return () => { vivo = false; }; }, [nombre, tramos.length, tema]);
  return <div className="llena" ref={r}>{url && <img key={url} className="calles" src={url} alt="" />}{tramos.length > 0 && <Dibujado tramos={tramos} aire={aire} paradas={paradas} />}</div>;
}

/** Primero la foto y la línea, que se dibuja; el mapa de verdad se arma cuando la pantalla ya entró, y toma su lugar. */
/** `ahora`: además, dónde está y lo que va del viaje en marcha: { aca, traza }. */
export function MapaRecorrido({ clave, tramos, aire, paradas, ahora, huecos }) {
  const [vivo, pon] = useState(false), [listo, ponListo] = useState(false), [tapa, ponTapa] = useState(true);
  useEffect(() => { const t = setTimeout(() => pon(true), 1500); return () => clearTimeout(t); }, []);
  useEffect(() => { if (listo) { const t = setTimeout(() => ponTapa(false), 900); return () => clearTimeout(t); } }, [listo]);
  if (ahora && (tramos.length || ahora.aca || ahora.traza.length > 1)) return <MapaFijo tramos={tramos} aire={aire} paradas={paradas} ahora={ahora} huecos={huecos} />;
  if (!tramos.length) return <div className="llena sin-datos"><Explica>Sin ubicación: no hay recorrido para mostrar.</Explica></div>;
  return <>{vivo && <MapaFijo tramos={tramos} aire={aire} paradas={paradas} huecos={huecos} alListo={() => ponListo(true)} />}{tapa && <div className={`tapa-mapa ${listo ? 'fuera' : ''}`}><FotoRecorrido clave={clave} tramos={tramos} aire={aire} paradas={paradas} /></div>}</>;
}
function MapaFijo({ tramos, aire, paradas, alListo, ahora, huecos }) {
  const caja = useRef(null), [listo, pon] = useState(false), t = ahora?.traza ?? [], aca = ahora?.aca, visto = useRef(null);
  // Quieto, el GPS tiembla unos metros: no se vuelve a dibujar.
  if (aca && (!visto.current || distancia(...visto.current, ...aca) > 0.004)) visto.current = aca; const en = aca ? visto.current : null;
  const r = usarMapa(caja, true, (m) => {
    const todo = ahora ? [...tramos, ...(t.length > 1 ? [t] : []), ...(!tramos.length && t.length < 2 && en ? [[en, en]] : t.length > 1 && en ? [[en]] : [])] : tramos;
    // Lo que no se grabó: una línea de puntos, derecha, porque no se sabe por dónde fue.
    m.addSource('huecos', { type: 'geojson', data: huecos?.length ? linea(huecos) : nada }); m.addLayer({ id: 'huecos', source: 'huecos', type: 'line', paint: { 'line-color': css('--gris'), 'line-width': 2.5, 'line-dasharray': [1.5, 2] } });
    m.addSource('viaje', { type: 'geojson', data: linea(tramos) }); m.addLayer(trazo('viaje', css('--turquesa'), 4.5, ahora && t.length > 1 ? 0.55 : 1));
    for (const x of tramos.length ? marcas(tramos, paradas) : []) { m.addSource(x.id, { type: 'geojson', data: punto(x.d) }); m.addLayer(circulo(x.id, x.color, x.borde, 5, 2.5)); }
    if (ahora) { const c = css('--turquesa'); m.addSource('ahora', { type: 'geojson', data: nada }); m.addLayer(trazo('ahora', c, 5)); m.addSource('aca', { type: 'geojson', data: nada }); m.addLayer({ ...circulo('halo', c, c, 19, 0, 'aca'), paint: { 'circle-radius': 19, 'circle-color': c, 'circle-opacity': 0.22 } }); m.addLayer(circulo('aca', c, '#ffffff', 8, 3)); }
    const k = camara(todo, caja.current.clientWidth, caja.current.clientHeight, aire); m.jumpTo({ ...k, zoom: Math.min(k.zoom, 16) }); if (alListo) m.once('idle', alListo); pon(true);
  });
  useEffect(() => { r.current?.getSource('huecos')?.setData(huecos?.length ? linea(huecos) : nada); }, [huecos, listo]);
  useEffect(() => { const m = r.current; if (m && ahora) m.getSource('ahora').setData(t.length > 1 ? linea([en ? [...t, en] : t]) : nada); }, [t.length, t[0]?.[0], en, listo]);
  useEffect(() => { const m = r.current; if (m && ahora) m.getSource('aca').setData(en ? punto(en) : nada); }, [en, listo]);
  return <><div className="llena" ref={caja} />{en && <button type="button" className="donde-estoy" aria-label="Ir a donde estoy" onClick={(e) => { e.stopPropagation(); const m = r.current; m?.easeTo({ center: [en[1], en[0]], zoom: Math.max(m.getZoom(), 15.5), offset: [0, -10], duration: 700 }); }}><Icono n="lugar" t={24} /></button>}</>;
}

/**
 * Dónde está el auto ahora, y lo que va del viaje. El GPS avisa una vez por segundo: el auto va de un lugar al otro sin
 * parar, con la cámara siempre encima y la línea saliendo de él. Con el auto en una fuente del mapa, saltaba al lugar
 * nuevo y la cámara lo alcanzaba después.
 */
export function MapaVivo({ aca, traza, abajo = 40, activa }) {
  const caja = useRef(null), [listo, pon] = useState(0), g = useRef({ p: null, rastro: [], km: 0, cada: 1000, antes: 0, cola: null });
  const r = usarMapa(caja, false, (m) => {
    const c = css('--turquesa'), e = g.current; m.addSource('viaje', { type: 'geojson', data: nada }); m.addLayer(trazo('viaje', c, 5));
    e.cola = capa('cola', [], () => (e.rastro.length > 1 ? [{ radio: 2.5, color: c, hasta: e.km }] : [])); m.addLayer(e.cola);
    m.addLayer(capa('auto', [], () => (e.p ? [{ radio: 20, color: c, alfa: 0.22, en: e.p }, { radio: 11, color: '#ffffff', en: e.p }, { radio: 8, color: c, en: e.p }] : []))); pon((x) => x + 1);
  }, { center: [aca[1], aca[0]], zoom: 15.2 });
  // Quieto, el GPS tiembla unos metros: el punto no se mueve y el mapa no se vuelve a dibujar.
  const visto = useRef(null); if (!visto.current || distancia(...visto.current, ...aca) > 0.006) visto.current = aca; const [la, lo] = visto.current, hay = traza.length > 1;
  // Los dos últimos puntos no van: pueden estar adelante del auto, que todavía está llegando. Esa punta la dibuja la cola.
  useEffect(() => { const m = r.current; if (m && activa) m.getSource('viaje').setData(traza.length > 3 ? linea([traza.slice(0, -2)]) : nada); }, [traza.length, traza[0]?.[0], listo, activa]);
  useEffect(() => {
    const m = r.current, e = g.current; if (!m || !activa) return; let vivo = true;
    const poner = (p) => { e.p = p; m.jumpTo({ center: [p[1], p[0]], zoom: 15.2, padding: { top: 0, left: 0, right: 0, bottom: abajo } }); };
    const cola = (l) => { let km = 0; e.cola.poner(l.slice(1).map((b, i) => { const a = l[i], k = km; km += distancia(...a, ...b); return [...a, k, ...b, km]; })); return km; };
    const t0 = performance.now(), lejos = !e.p || distancia(...e.p, la, lo) > 0.3;
    // Recién abierto, o después de un rato sin mirar: aparece donde está.
    if (lejos || !hay) e.rastro = hay ? traza.slice(-4) : [];
    if (lejos) { if (hay) { e.rastro.push([la, lo]); e.km = cola(e.rastro); } e.antes = t0; poner([la, lo]); return; }
    // Tarda lo que viene tardando en llegar cada aviso, y un poco más: si llegara antes, se quedaría esperando y se notaría.
    if (e.antes) e.cada += (Math.min(2000, Math.max(400, t0 - e.antes)) - e.cada) * 0.3; e.antes = t0;
    const de = e.p, dura = e.cada * 1.1; let kmA = 0, kmB = 0;
    if (hay) { e.rastro.push(de); if (e.rastro.length > 240) e.rastro.shift(); kmB = cola([...e.rastro, [la, lo]]); kmA = kmB - distancia(...de, la, lo); e.km = kmA; } else e.rastro = [];
    // Va encendido todo el viaje: a 120 cuadros por segundo gastaría batería y no se nota. Con 30 alcanza.
    let ultimo = 0; const f = (t) => { if (!vivo) return; const k = Math.min(1, Math.max(0, (t - t0) / dura)); if (t - ultimo > 30 || k >= 1) { ultimo = t; e.km = kmA + (kmB - kmA) * k; poner([de[0] + (la - de[0]) * k, de[1] + (lo - de[1]) * k]); } if (k < 1) requestAnimationFrame(f); };
    requestAnimationFrame(f); return () => { vivo = false; };
  }, [la, lo, hay, listo, activa]);
  return <div className="llena" ref={caja} />;
}

/** El mapa de la repetición: el camino que falta, apenas marcado; el hecho, encendido; y la cámara atrás del auto. `T` es una referencia al milisegundo: el mapa la mira solo, sin que la pantalla se vuelva a armar. */
export const MapaPelicula = memo(function MapaPelicula({ peli, T, anda, ritmo, camara: cam, alGesto, aire, alListo }) {
  const caja = useRef(null), [listo, pon] = useState(false), [vivo, ponVivo] = useState(false), [fuera, ponFuera] = useState(false), estado = useRef({}); Object.assign(estado.current, { ritmo, anda, alGesto, ...cam });
  const tramos = useMemo(() => { const g = []; for (const n of peli.nodos) (g[n.viaje] ??= []).push([n.lat, n.lon]); return g; }, [peli]), dentro = useMemo(() => peli.paradas.filter((p) => p.dentro).map((p) => [peli.nodos[p.nodo].lat, peli.nodos[p.nodo].lon]), [peli]), salida = useMemo(() => peli.en(0), [peli]);
  useEffect(() => { const t = setTimeout(() => ponVivo(true), 420), u = setTimeout(() => alListo(), 5000); return () => { clearTimeout(t); clearTimeout(u); }; }, []);
  useEffect(() => { if (listo) { const t = setTimeout(() => ponFuera(true), 850); return () => clearTimeout(t); } }, [listo]);
  return <>{vivo && <Lienzo {...{ caja, tramos, dentro, aire, estado, peli, T }} alListo={() => { pon(true); alListo(); }} />}{!fuera && <div className={`tapa-mapa ${listo ? 'fuera' : ''}`}><Dibujado tramos={tramos} aire={aire} paradas={dentro} cuadro={salida} /></div>}</>;
});
function Lienzo({ caja, tramos, dentro, aire, estado, peli, T, alListo }) {
  const [n, pon] = useState(0), dibujo = useRef({ q: peli.en(T.current), halo: 22, alfa: 0.25 });
  const r = usarMapa(caja, true, (m) => {
    const c = css('--turquesa'), N = peli.nodos, d = dibujo.current, segmentos = N.slice(1).flatMap((b, i) => (b.viaje === N[i].viaje ? [[N[i].lat, N[i].lon, N[i].km, b.lat, b.lon, b.km]] : []));
    m.addSource('todo', { type: 'geojson', data: linea(tramos) }); m.addLayer(trazo('todo', c, 4, 0.3)); m.addLayer(capa('hecho', segmentos, () => [{ radio: 3, color: c, hasta: d.q.km }]));
    for (const x of marcas(tramos, dentro)) { m.addSource(x.id, { type: 'geojson', data: punto(x.d) }); m.addLayer(circulo(x.id, x.color, x.borde)); }
    m.addLayer(capa('auto', [], () => { const en = [d.q.lat, d.q.lon]; return [{ radio: d.halo, color: c, alfa: d.alfa, en }, { radio: 12.5, color: '#ffffff', en }, { radio: 9, color: c, en }]; }));
    m.jumpTo(camara(tramos, caja.current.clientWidth, caja.current.clientHeight, aire)); pon(1);
    // Arranca con las calles ya puestas: cargarlas mientras se acerca lo trababa. Con poca señal, no se espera.
    let ya = false; const va = () => { if (!ya) { ya = true; alListo(); } }; m.once('idle', va); setTimeout(va, 1200);
    // Los nombres se acomodan cada tanto y no todo el tiempo, y con dos puntos por píxel alcanza: se está moviendo.
  }, { fadeDuration: 400, pixelRatio: Math.min(window.devicePixelRatio, 2) });
  /*
   * La cámara. Si sigue al punto y si elige sola el zoom lo decide la persona, con los botones o con los dedos: arrastrar
   * el mapa la suelta, y pellizcar deja el zoom a mano. Mientras hay un dedo no se toca: moverla corta el gesto.
   */
  useEffect(() => {
    const m = r.current, d = dibujo.current, e = estado.current, c = caja.current; if (!m) return; if (import.meta.env.DEV) window.mapaDePrueba = m; let vivo = true;
    const dedos = new Set(); let varios = false, arrastro = false, zoomeo = false;
    const baja = (x) => { if (!dedos.size) varios = arrastro = false; dedos.add(x.pointerId); if (dedos.size > 1) varios = true; };
    const sube = (x) => { if (dedos.delete(x.pointerId) && !dedos.size && arrastro && !varios) e.alGesto('sigue'); };
    c.addEventListener('pointerdown', baja, true); for (const k of ['pointerup', 'pointercancel']) window.addEventListener(k, sube, true);
    m.on('dragstart', (x) => { if (x.originalEvent) arrastro = true; }); m.on('zoomstart', (x) => { if (x.originalEvent) { zoomeo = true; e.alGesto('zoom'); } }); m.on('zoomend', () => { zoomeo = false; });
    const calma = () => { d.halo = 22; d.alfa = 0.25; };
    let z, incl, la, lo, ab, antes = performance.now(), parado = 0, visto = T.current, arranco = false, suelta = true, general = false, era = '';
    const f = (ya) => {
      if (!vivo) return; requestAnimationFrame(f);
      // Por tiempo y no por cuadro: así va igual en un celu lento.
      const ms = Math.min(100, Math.max(1, ya - antes)), k = ms / 16.7, lento = 1 - 0.965 ** k, rapido = 1 - 0.91 ** k, t = T.current, movio = t !== visto, q = movio ? peli.en(t) : d.q; antes = ya; visto = t; d.q = q;
      // En la parada, una onda sale del auto y se apaga.
      if (q.parada && e.anda) { parado += ms; const o = (parado % 800) / 800; d.halo = 12 + 38 * o; d.alfa = 0.5 * (1 - o); m.triggerRepaint(); } else if (parado > 0) { parado = 0; calma(); m.triggerRepaint(); }
      if (movio) m.triggerRepaint();
      // Hasta que arranca se ve todo el recorrido, y al terminar también.
      const como = `${e.sigue}${e.zoom}${e.ritmo}`; if (e.anda || movio || (era && como !== era)) { arranco = true; general = false; } era = como;
      if (dedos.size || zoomeo || !e.sigue || !arranco || general) { suelta = true; return; }
      if (q.fin && !e.anda && e.zoom) { general = suelta = true; m.easeTo({ ...camara(tramos, c.clientWidth, c.clientHeight, aire), duration: 1400 }); return; }
      // La retoma desde donde haya quedado; se acerca, y después lo sigue suave, sin temblar con cada punto.
      if (suelta) { suelta = false; z = m.getZoom(); incl = m.getPitch(); ({ lat: la, lng: lo } = m.getCenter()); ab = m.getPadding().bottom ?? 0; }
      const dz = e.zoom ? peli.cerca(e.ritmo) - z : 0, di = 48 - incl, da = q.lat - la, dn = q.lon - lo, db = aire.abajo * 0.8 - ab;
      // Ya llegó: en pausa no hay nada que volver a dibujar.
      if (Math.abs(dz) < 0.002 && Math.abs(di) < 0.05 && Math.abs(db) < 0.3 && Math.hypot(da, dn) * 2 ** z < 0.15) return;
      z += dz * lento; incl += di * lento; la += da * rapido; lo += dn * rapido; ab += db * lento;
      m.jumpTo({ center: [lo, la], zoom: z, pitch: incl, bearing: 0, padding: { top: 0, left: 0, right: 0, bottom: ab } });
    };
    requestAnimationFrame(f); return () => { vivo = false; c.removeEventListener('pointerdown', baja, true); for (const k of ['pointerup', 'pointercancel']) window.removeEventListener(k, sube, true); };
  }, [n]);
  return <div className="llena" ref={caja} />;
}
