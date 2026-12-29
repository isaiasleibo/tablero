import { spawnSync, spawn } from 'node:child_process'; const f = process.argv[2], vivo = process.argv[3] === 'vivo', W = 540, H = 1200;
// Dónde buscar el círculo: en el mapa en vivo de Inicio, cerca de su lugar, para no confundirlo con los números.
const [Y0, Y1, X0, X1] = vivo ? [225, 345, 190, 350] : [250, 700, 0, W];
const t = spawnSync('ffprobe', ['-v', 'error', '-select_streams', 'v', '-show_entries', 'frame=pts_time', '-of', 'csv=p=0', f]).stdout.toString().split('\n').map(parseFloat).filter((x) => x >= 0);
const p = spawn('ffmpeg', ['-v', 'error', '-i', f, '-fps_mode', 'passthrough', '-vf', `scale=${W}:${H},crop=${W}:${Y1 - Y0}:0:${Y0}`, '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-']), h = Y1 - Y0, N = W * h * 3; let r = Buffer.alloc(0); const P = [];
const uno = (b) => { const K = 34, S = new Int32Array((W + 1) * (h + 1)); let tot = 0; const m = (x, y) => { const i = (y * W + x) * 3; return Math.min(b[i], b[i + 1], b[i + 2]); };
  for (let y = 0; y < h; y++) { let s = 0; for (let x = 0; x < W; x++) { if (x >= X0 && x < X1 && m(x, y) > 215) { s++; tot++; } S[(y + 1) * (W + 1) + x + 1] = S[y * (W + 1) + x + 1] + s; } }
  if (tot < 60) return null; let mejor = -1, X = 0, Y = 0; for (let y = 0; y + K <= h; y++) for (let x = 0; x + K <= W; x++) { const s = S[(y + K) * (W + 1) + x + K] - S[y * (W + 1) + x + K] - S[(y + K) * (W + 1) + x] + S[y * (W + 1) + x]; if (s > mejor) { mejor = s; X = x; Y = y; } }
  let sx = 0, sy = 0, q = 0; for (let y = Y - 3; y < Y + K + 3; y++) for (let x = X - 3; x < X + K + 3; x++) if (x >= 0 && y >= 0 && x < W && y < h) { const v = Math.max(0, m(x, y) - 120); sx += v * x; sy += v * y; q += v; } return [sx / q * 2, sy / q * 2]; };
for await (const c of p.stdout) { r = Buffer.concat([r, c]); while (r.length >= N) { P.push(uno(r)); r = r.subarray(N); } }
const pct = (l, k) => [...l].sort((a, b) => a - b)[Math.min(l.length - 1, Math.floor(l.length * k))] ?? NaN;
// El arranque se cuenta desde que el círculo deja su lugar; el 4×, desde el toque (7,4 s de grabado).
const T0 = t[0]; let sale = 0; const paso = (i) => (P[i] && P[i - 1] ? Math.hypot(P[i][0] - P[i - 1][0], P[i][1] - P[i - 1][1]) : 0);
// Seis cuadros seguidos moviéndose: un salto suelto es el fundido, que confunde el círculo con la llegada.
for (let i = 1; i + 6 < P.length && !sale; i++) if (t[i] - T0 > 1.3 && [0, 1, 2, 3, 4, 5].every((k) => paso(i + k) > 0.4 && paso(i + k) < 40)) sale = t[i] - T0;
if (process.argv[3] !== 'vivo') console.log(`  sale a los ${(sale - 0.7).toFixed(1)} s de tocar`);
for (const [n, a, b] of process.argv[3] === 'vivo' ? [['en vivo', 0.5, 7.5]] : [['arranque', sale - 0.1, sale + 2.4], ['1x', sale + 2.4, 7], ['4x', 8.2, 10.6]]) { const l = P.map((q, i) => ({ q, t: t[i] - t[0] })).filter((z) => z.t >= a && z.t < b), g = [], ac = [], v = [];
  for (let i = 1; i < l.length; i++) { g.push((l[i].t - l[i - 1].t) * 1000); const A = l[i - 2]?.q, B = l[i - 1].q, C = l[i].q; if (B && C) v.push(Math.hypot(C[0] - B[0], C[1] - B[1])); if (A && B && C) ac.push(Math.hypot(C[0] - 2 * B[0] + A[0], C[1] - 2 * B[1] + A[1])); }
  console.log(`  ${n.padEnd(9)} ${(l.length / (b - a)).toFixed(0)} cuadros/s, peor pausa ${Math.max(...g).toFixed(0)} ms, de más de 30: ${g.filter((x) => x > 30).length} (${g.filter((x) => x > 30).map((x) => x.toFixed(0)).join(', ')}) | círculo en px: paso ${pct(v, 0.5).toFixed(2)}, temblor medio ${(ac.reduce((x, y) => x + y, 0) / ac.length).toFixed(2)}, peor ${pct(ac, 0.98).toFixed(1)}`); }
