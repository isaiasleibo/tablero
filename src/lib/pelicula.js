/*
 * La repetición de un día: el recorrido pasa a velocidad pareja según los km, sin importar cuánto se tardó de verdad,
 * y en cada parada se queda un momento. No sabe nada de mapas: dice dónde se está en cada milisegundo.
 * Un punto es [hora, lat, lon, velocidad, altura].
 */
const RAD = Math.PI / 180, entre = (x, a, b) => Math.min(b, Math.max(a, x));
export const PAUSA = 1600;
/** En km. */
export const distancia = (a, b, c, d) => Math.hypot((d - b) * RAD * Math.cos(((a + c) / 2) * RAD), (c - a) * RAD) * 6371;

export class Pelicula {
  constructor(viajes) {
    const l = [], ps = []; let km = 0;
    // Quieto en una parada, el GPS tiembla: esos puntos no van.
    const quieto = (v, t) => v.paradas?.some((x) => t > x.desde && t < x.hasta), van = viajes.map(({ viaje: v, puntos }) => ({ v, p: puntos.filter((x) => x[1] != null && x[2] != null && !quieto(v, x[0])) })).filter((x) => x.p.length >= 2);
    van.forEach(({ v, p }, i) => {
      if (i > 0) { const a = van[i - 1].v; ps.push({ nodo: l.length - 1, numero: ps.length + 1, duro: Math.max(0, v.inicio - a.fin), desde: a.fin, hasta: v.inicio }); }
      const dentro = [...(v.paradas ?? [])];
      // Uniendo puntos salteados se cortan las curvas y da un poco menos: se ajusta a lo que el viaje anotó.
      let medido = 0; for (let k = 1; k < p.length; k++) medido += distancia(p[k - 1][1], p[k - 1][2], p[k][1], p[k][2]);
      const r = v.km / medido, ajuste = r >= 0.8 && r <= 1.25 ? r : 1;
      p.forEach(([t, lat, lon, vel, alt], k) => {
        // Una parada adentro del viaje: va en el último punto antes de frenar.
        while (dentro.length && t >= dentro[0].hasta) { const x = dentro.shift(); if (k > 0) ps.push({ nodo: l.length - 1, numero: ps.length + 1, duro: x.hasta - x.desde, desde: x.desde, hasta: x.hasta, dentro: true }); }
        // Entre un viaje y otro no se anda: si el GPS arrancó en otro lado, es un salto y no suma.
        if (k > 0) { const u = l.at(-1); km += distancia(u.lat, u.lon, lat, lon) * ajuste; }
        l.push({ lat, lon, km, hora: t, vel, alt, viaje: i });
      });
    });
    this.nodos = l; this.paradas = ps;
    // Un viaje corto pasa rápido y un día largo no se hace eterno.
    this.msPorKm = km > 0 ? entre(10000 + 6500 * Math.sqrt(km), 9000, 60000) / km : 0;
    this.dura = Math.trunc(km * this.msPorKm) + ps.length * PAUSA;
  }
  get sirve() { return this.nodos.length >= 2 && this.nodos.at(-1).km > 0.02; }
  /** Qué tan cerca va la cámara: en un día largo pasan kilómetros por segundo y, si no se aleja, el auto se le escapa. Más lento se mira con más detalle: se acerca más. */
  cerca(ritmo) {
    const metros = this.msPorKm > 0 ? (1e6 / this.msPorKm) * ritmo : 1;
    return entre(Math.log2((220 * 40075016 * Math.cos(this.nodos[0].lat * RAD)) / 512 / metros), 9.5, 14.6 - Math.log2(Math.min(1, ritmo)));
  }
  /** A dónde se llega en `paso` ms de reloj. El ritmo vale sólo andando: cada parada dura lo mismo a cualquier velocidad. */
  avanza(ms, paso, ritmo) {
    let t = ms, queda = paso;
    for (const [i, p] of this.paradas.entries()) {
      const llega = this.nodos[p.nodo].km * this.msPorKm + i * PAUSA, sale = llega + PAUSA; if (t >= sale) continue;
      if (t < llega) { const falta = (llega - t) / ritmo; if (queda < falta) return t + queda * ritmo; queda -= falta; t = llega; }
      if (queda < sale - t) return t + queda; queda -= sale - t; t = sale;
    }
    return Math.min(this.dura, t + queda * ritmo);
  }
  en(ms) {
    const N = this.nodos, cuadro = (i, n, parada, fin) => ({ nodo: i, lat: n.lat, lon: n.lon, km: n.km, hora: n.hora, vel: parada ? 0 : n.vel, alt: n.alt, parada, fin });
    if (ms >= this.dura) return cuadro(N.length - 1, N.at(-1), null, true);
    let t = Math.max(0, ms);
    for (const p of this.paradas) { const llega = N[p.nodo].km * this.msPorKm; if (t < llega) break; if (t < llega + PAUSA) return cuadro(p.nodo, N[p.nodo], p, false); t -= PAUSA; }
    const km = this.msPorKm > 0 ? t / this.msPorKm : 0; let a = 0, b = N.length - 1;
    while (a < b) { const m = (a + b + 1) >> 1; if (N[m].km <= km) a = m; else b = m - 1; }
    const x = N[a], y = N[a + 1];
    if (!y || y.km - x.km < 1e-9 || y.viaje !== x.viaje) return cuadro(a, x, null, false);
    const f = entre((km - x.km) / (y.km - x.km), 0, 1), m = (p, q) => (p == null || q == null ? p ?? q : p + (q - p) * f);
    return { nodo: a, lat: m(x.lat, y.lat), lon: m(x.lon, y.lon), km, hora: Math.trunc(m(x.hora, y.hora)), vel: m(x.vel, y.vel), alt: m(x.alt, y.alt), parada: null, fin: false };
  }
}

/* ---------- la parte de la barra que se mira ---------- */
/** Lo más corto que se puede ver, en ms de la repetición. */
export const MINIMO = 600;
/** La ventana [desde, hasta] de ese largo, corrida lo que haga falta para no salirse. */
export const ventana = (desde, largo, dura) => { const l = entre(largo, Math.min(MINIMO, dura), dura), a = entre(desde, 0, dura - l); return [a, a + l]; };
/** Acerca (más de 1) o aleja la ventana, sin mover de lugar el momento `fijo`. */
export const acercar = ([a, b], dura, veces, fijo) => { const f = fijo >= a && fijo <= b ? fijo : (a + b) / 2, l = entre((b - a) / veces, Math.min(MINIMO, dura), dura); return ventana(f - ((f - a) / (b - a)) * l, l, dura); };

/** Dónde poner la cámara para que entre todo, dejando libres los bordes. El mundo mide 512 px en el nivel 0. */
const Y = (lat) => (1 - Math.log(Math.tan(lat * RAD) + 1 / Math.cos(lat * RAD)) / Math.PI) / 2;
export function encuadre(puntos, ancho, alto, { lados = 40, arriba = lados, abajo = lados }) {
  let x1 = 9, x2 = -9, y1 = 9, y2 = -9; for (const [la, lo] of puntos) { const x = (lo + 180) / 360, y = Y(la); x1 = Math.min(x1, x); x2 = Math.max(x2, x); y1 = Math.min(y1, y); y2 = Math.max(y2, y); }
  const w = x2 - x1, h = y2 - y1, lw = Math.max(ancho - 2 * lados, 40), lh = Math.max(alto - arriba - abajo, 40);
  const zoom = Math.min(16, Math.log2(Math.min(w > 0 ? lw / w : 1e12, h > 0 ? lh / h : 1e12) / 512)), e = 512 * 2 ** zoom;
  // El centro de lo libre no es el de la pantalla: se corre la diferencia.
  const cx = (x1 + x2) / 2, cy = (y1 + y2) / 2 + (abajo - arriba) / 2 / e;
  return { lat: Math.atan(Math.sinh(Math.PI * (1 - 2 * cy))) / RAD, lon: cx * 360 - 180, zoom, x: (lo) => ancho / 2 + ((lo + 180) / 360 - cx) * e, y: (la) => alto / 2 + (Y(la) - cy) * e };
}
