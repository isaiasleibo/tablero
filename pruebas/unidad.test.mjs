import test from 'node:test';
import a from 'node:assert/strict';
import * as F from '../src/lib/formato.js';
import { partes } from '../src/lib/dia.js';
import { MINIMO, Pelicula, PAUSA, acercar, distancia, encuadre, ventana } from '../src/lib/pelicula.js';

test('números escritos a mano', () => { for (const [t, v] of [['42,3', 42.3], ['42.3', 42.3], ['79.947', 79947], ['79.947,50', 79947.5], ['$ 1.200.000', 1200000], ['', null], ['hola', null], ['-3', null], ['55', 55], ['42,', 42], ['1.500,5', 1500.5]]) a.equal(F.leerNumero(t), v, t); });
test('sin dato no hay número', () => {
  a.equal(F.num(null), '--'); a.equal(F.num(-0.04, 1), '0,0'); a.equal(F.num(0), '0'); a.equal(F.num(18432), '18.432'); a.equal(F.num(1840), '1.840'); a.equal(F.num(-2.4, 1), '-2,4'); a.equal(F.plata(3572.1), '$ 3.572');
  a.equal(F.cardinal(359), 'N'); a.equal(F.cardinal(225), 'SO'); a.equal(F.cardinal(null), ''); a.equal(F.reloj(3723000), '1:02:03'); a.equal(F.duracion(3900000), '1 h 5 min');
});
test('fechas', () => {
  const x = new Date(2026, 11, 25, 9, 5).getTime(); a.equal(F.hora(x), '09:05'); a.equal(F.fechaCorta(x), '25 dic 2026'); a.equal(F.dia(Date.now()), 'Hoy'); a.equal(F.dia(Date.now() - 86400000), 'Ayer');
  a.match(F.dia(new Date(2020, 4, 3).getTime()), /^3 de mayo de 2020$/);
});
test('escribir números', () => {
  const tipear = (t, d = 2) => [...t].reduce((s, k) => F.alEscribir(s, s + k, s.length + 1, d).t, '');
  for (const [k, t] of [['79947', '79.947'], ['1234567', '1.234.567'], ['42.35', '42,35'], ['42,35', '42,35'], ['1500.5', '1.500,5'], ['.5', '0,5'], ['4..2', '4,2'], ['12,345', '12,34'], ['007', '7']]) a.equal(tipear(k), t, k);
  a.equal(tipear('184.32', 0), '18.432'); a.deepEqual(F.alEscribir('1.234', '1.23', 4, 2), { t: '123', cursor: 3 }); a.deepEqual(F.alEscribir('1.234', '1234', 1, 2), { t: '234', cursor: 0 }); a.deepEqual(F.alEscribir('1.234', '1.9234', 3, 2), { t: '19.234', cursor: 3 });
  a.equal(F.alEscribir('', '42.3', 4, 2).t, '42,3'); a.equal(F.alEscribir('', '$ 79.947,50', 11, 2).t, '79.947,5'); a.equal(F.paraEscribir(79947), '79.947'); a.equal(F.paraEscribir(32.5), '32,5'); a.equal(F.paraEscribir(null), '');
});

const viaje = (t0, min, lat0, n = 60) => ({ viaje: { inicio: t0, fin: t0 + min * 60000, km: 5 }, puntos: Array.from({ length: n }, (_, i) => [t0 + (i * min * 60000) / (n - 1), lat0 + i * 0.0008, -64.2, 50, 400 + i]) });
test('la repetición pasa todo el día y se detiene en las paradas', () => {
  const p = new Pelicula([viaje(0, 20, -31.4), viaje(80 * 60000, 10, -31.4 + 59 * 0.0008)]); a.ok(p.sirve); a.equal(p.paradas.length, 1); a.equal(p.paradas[0].duro, 3600000);
  let km = -1, hora = -1, quieto = 0, antes = p.en(0);
  for (let ms = 0; ms <= p.dura; ms += 50) { const c = p.en(ms); a.ok(c.km >= km && c.hora >= hora); km = c.km; hora = c.hora; a.ok(distancia(antes.lat, antes.lon, c.lat, c.lon) < 0.15); antes = c; if (c.parada) quieto += 50; }
  a.ok(Math.abs(quieto - PAUSA) <= 100); const f = p.en(p.dura); a.ok(f.fin); a.equal(f.km, p.nodos.at(-1).km); a.ok(p.dura >= 9000 && p.dura <= 70000);
});
test('la repetición con datos raros no se rompe', () => {
  const v = { inicio: 0, fin: 600000 }; a.ok(!new Pelicula([]).sirve); a.ok(!new Pelicula([{ viaje: v, puntos: [] }]).sirve); a.ok(!new Pelicula([{ viaje: v, puntos: Array.from({ length: 5 }, (_, i) => [i * 1000, -31.4, -64.2, 0, null]) }]).sirve);
  const h = viaje(0, 10, -31.4); const p = new Pelicula([{ ...h, puntos: h.puntos.map((x, i) => (i >= 20 && i <= 40 ? [x[0], null, null, null, null] : x)) }]); a.ok(p.sirve); a.equal(p.en(Infinity).lat, h.puntos.at(-1)[1]); a.equal(p.en(-5).lat, h.puntos[0][1]);
  a.ok(new Pelicula([viaje(0, 10, -31.4), viaje(1200000, 10, -32.4)]).nodos.at(-1).km < 12); // el segundo arranca lejos: salta, pero no suma
});
test('la cámara: cerca en un viaje corto, lejos en uno largo o acelerado', () => { const c = new Pelicula([viaje(0, 10, -34.6)]); a.ok(Math.abs(c.cerca(1) - 14.6) < 0.001); a.ok(c.cerca(4) < 14.6); a.ok(c.cerca(0.25) >= c.cerca(0.5) && c.cerca(0.5) >= c.cerca(1)); a.ok(new Pelicula(Array.from({ length: 30 }, (_, i) => viaje(i * 3600000, 20, -34.6 + i * 0.05))).cerca(1) < 13); });
test('el recorrido queda adentro de lo libre, y pegado a dos de sus bordes', () => {
  const ps = [[-34.6037, -58.3816], [-34.558, -58.417], [-34.59, -58.375]], e = encuadre(ps, 390, 800, { lados: 40, arriba: 100, abajo: 290 }), xs = ps.map((p) => e.x(p[1])), ys = ps.map((p) => e.y(p[0]));
  a.ok(Math.min(...xs) >= 39.9 && Math.max(...xs) <= 350.1 && Math.min(...ys) >= 99.9 && Math.max(...ys) <= 510.1); a.ok(Math.max(...xs) - Math.min(...xs) > 309 || Math.max(...ys) - Math.min(...ys) > 409);
  a.equal(encuadre([ps[0], ps[0]], 390, 800, {}).zoom, 16);
});

test('la repetición también se detiene en las paradas de adentro de un viaje', () => {
  const v = viaje(0, 60, -31.4), t = (i) => v.puntos[i][0]; v.viaje.paradas = [{ desde: t(20), hasta: t(35), lat: 0, lon: 0 }]; const p = new Pelicula([v, viaje(80 * 60000, 10, -31.35)]);
  a.equal(p.paradas.length, 2); a.ok(p.paradas[0].dentro && !p.paradas[1].dentro); a.deepEqual(p.paradas.map((x) => x.numero), [1, 2]); a.equal(p.nodos[p.paradas[0].nodo].hora, t(20)); a.equal(p.nodos[p.paradas[0].nodo + 1].hora, t(35));
  let n = 0; for (let ms = 0; ms < p.dura; ms += 50) if (p.en(ms).parada === p.paradas[0]) n += 50; a.ok(Math.abs(n - PAUSA) <= 100);
});

test('acercar una parte del tiempo no mueve el momento elegido, ni se sale', () => {
  a.deepEqual(acercar([0, 8000], 8000, 2, 4000), [2000, 6000]); a.deepEqual(acercar([0, 8000], 8000, 2, 0), [0, 4000]); a.deepEqual(acercar([0, 8000], 8000, 2, 8000), [4000, 8000]); a.deepEqual(acercar([2000, 6000], 8000, 0.5, 3000), [0, 8000]);
  let v = [0, 8000]; for (let i = 0; i < 9; i++) v = acercar(v, 8000, 2, 5000); a.ok(Math.abs(v[1] - v[0] - MINIMO) < 0.01 && v[0] <= 5000 && v[1] >= 5000); a.deepEqual(acercar([4000, 6000], 8000, 2, 0), [4500, 5500]); a.deepEqual(ventana(7500, 2000, 8000), [6000, 8000]); a.deepEqual(ventana(-50, 2000, 8000), [0, 2000]); a.deepEqual(ventana(0, 10, 300), [0, 300]);
});

test('entre dos trayectos: lo parado, y lo que no se sabe', () => {
  const M = 60_000, h = (a, b) => ({ desde: a * M, hasta: b * M, por: 'cerrada' }), v = (l) => l.map((x) => [x.desde / M, x.hasta / M, !!x.por]);
  a.deepEqual(v(partes(0, 60 * M, [])), [[0, 60, false]]); a.deepEqual(v(partes(0, 60 * M, [h(20, 30)])), [[0, 20, false], [20, 30, true], [30, 60, false]]); a.deepEqual(v(partes(0, 60 * M, [h(1, 59)])), [[1, 59, true]]);
  a.deepEqual(v(partes(0, 60 * M, [h(-5, 10), h(50, 90)])), [[0, 10, true], [10, 50, false], [50, 60, true]]); a.deepEqual(v(partes(60 * M, undefined, [h(10, 20), h(80, 90)])), [[80, 90, true]]); a.deepEqual(v(partes(0, M, [])), [[0, 1, false]]);
});
test('cada parada dura lo mismo a cualquier velocidad', () => {
  const p = new Pelicula([viaje(0, 20, -31.4), viaje(80 * 60000, 10, -31.38), viaje(160 * 60000, 10, -31.37)]); a.equal(p.paradas.length, 2);
  for (const r of [0.25, 1, 4, 8]) for (const paso of [7, 16.7, 100]) {
    const quieto = [0, 0]; let t = 0, reloj = 0; while (t < p.dura) { t = p.avanza(t, paso, r); reloj += paso; const q = p.en(t).parada; if (q) quieto[q.numero - 1] += paso; }
    for (const x of quieto) a.ok(Math.abs(x - PAUSA) <= 2 * paso, `${r}x: ${x}`);
    a.ok(Math.abs(reloj - ((p.dura - 2 * PAUSA) / r + 2 * PAUSA)) <= 2 * paso);
  }
});
