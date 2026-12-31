/** Lo que hay entre un trayecto y otro: ratos parado y ratos de los que no se sabe nada. Sin `b`, después del último: sólo lo que falta. */
export function partes(a, b, huecos) {
  const l = [], fin = b ?? Infinity; let t = a;
  for (const h of huecos) { const x = Math.max(h.desde, t), y = Math.min(h.hasta, fin); if (y <= x) continue; if (b != null && x - t >= 120_000) l.push({ desde: t, hasta: x }); l.push({ ...h, desde: x, hasta: y }); t = y; }
  if (b != null && (b - t >= 120_000 || !l.length)) l.push({ desde: t, hasta: b }); return l;
}
