// Saca todas las pantallas del celu con datos de muestra y revisa que ninguna falle. Quedan en `capturas/`.
//   node pruebas/pantallas.mjs [filtro] [--mapas]      (con --mapas baja las calles de verdad)
import puppeteer from 'puppeteer-core';
import { createServer } from 'vite';
import { mkdirSync } from 'node:fs';
const filtro = process.argv.slice(2).find((x) => !x.startsWith('--')) ?? '', mapas = process.argv.includes('--mapas'), T = (ms) => new Promise((r) => setTimeout(r, ms));
mkdirSync('capturas', { recursive: true });
const s = await createServer({ server: { port: 3123, strictPort: false }, logLevel: 'error' }); await s.listen(); const base = s.resolvedUrls.local[0];
const b = await puppeteer.launch({ executablePath: process.env.NAVEGADOR ?? '/usr/bin/brave-browser', headless: true, args: ['--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--ignore-gpu-blocklist', '--no-first-run'] });
const toca = (t) => async (p) => { const ok = await p.evaluate((t) => { const v = (e) => { const r = e.getBoundingClientRect(); return r.width && getComputedStyle(e).visibility !== 'hidden'; }; const e = [...document.querySelectorAll('button')].filter(v).reverse().find((e) => e.getAttribute('aria-label') === t || e.innerText.trim().startsWith(t)); e?.scrollIntoView({ block: 'nearest' }); e?.click(); return !!e; }, t); if (!ok) throw new Error(`No está «${t}»`); await T(750); };
const etapa = async (p) => { await p.evaluate(() => document.querySelector('.etapa.viaje').click()); await T(900); };
const baja = async (p) => { await p.evaluate(() => { for (const e of document.querySelectorAll('.rollo')) if (getComputedStyle(e).visibility !== 'hidden') e.scrollTop = 99999; }); await T(1300); }, medio = (y) => async (p) => { await p.evaluate((y) => { for (const e of document.querySelectorAll('.rollo')) e.scrollTop = y; }, y); await T(1300); };
const escribe = (n, v) => async (p) => { await p.type(`input[aria-label="${n}"]`, v); await T(100); }, espera = (ms) => () => T(ms);
const ve = (t) => async (p) => { await p.evaluate((t) => { [...document.querySelectorAll('.grupo > .fila')].find((e) => e.textContent.startsWith(t))?.scrollIntoView({ block: 'start' }); for (const e of document.querySelectorAll('.con-mapa .rollo')) e.scrollTop -= 130; }, t); await T(1300); };
const PANTALLAS = {
  '0_inicio': ['', []], '0_inicio_abajo': ['', [baja]], '1_viajes': ['', [toca('Viajes'), espera(1500)]], '2_consumo': ['', [toca('Consumo')]], '2_consumo_abajo': ['', [toca('Consumo'), baja]], '3_obd': ['', [toca('OBD2')]], '3_obd_abajo': ['', [toca('OBD2'), baja]], '4_ajustes': ['', [toca('Ajustes')]], '4_ajustes_abajo': ['', [toca('Ajustes'), baja]],
  parado_inicio: ['parado', []], parado_abajo: ['parado', [baja]], vacio_inicio: ['vacio', []], vacio_consumo: ['vacio', [toca('Consumo')]], vacio_obd: ['vacio', [toca('OBD2')]], vacio_viajes: ['vacio', [toca('Viajes')]],
  dia: ['parado', [toca('Hoy'), espera(1200)]], dia_abajo: ['parado', [toca('Hoy'), baja, espera(900)]], viaje: ['parado', [toca('Hoy'), baja, etapa, espera(900)]], viaje_abajo: ['parado', [toca('Hoy'), baja, etapa, baja]], ...Object.fromEntries(['Manejo', 'Por tramos', 'Consumo', 'Motor', 'Temperaturas'].map((g) => [`viaje_${g.replace(' ', '_').toLowerCase()}`, ['parado', [toca('Hoy'), baja, etapa, espera(1800), toca(g), espera(700), ...(g === 'Motor' ? [toca('Potencia'), espera(1500)] : []), ve(g)]]])),
  repite: ['parado', [toca('Ver recorrido'), espera(mapas ? 9000 : 6000)]], repite_fin: ['parado', [toca('Ver recorrido'), espera(5600), async (p) => { const e = await p.$('.perfil'), r = await e.boundingBox(); await p.mouse.click(r.x + r.width - 1, r.y + 20); await T(1800); }]],
  carga_llena: ['', [toca('Consumo'), toca('Anotar carga'), escribe('Litros', '42.35'), escribe('Cuánto pagaste', '79947')]], hoja_cuando: ['', [toca('Consumo'), toca('Anotar carga'), toca('Cambiar la fecha'), toca('Fecha y hora')]], hoja_aguja: ['', [toca('Consumo'), toca('Anotar qué')]], hoja_terminar: ['', [toca('Terminar viaje')]],
  duda: ['duda', []], dudas: ['parado&dudas', []],
  cuenta_sin: ['', [toca('Ajustes'), toca('Tus viajes en')]], cuenta: ['nube', [toca('Ajustes'), toca('ana@')]], cuenta_abajo: ['nube', [toca('Ajustes'), toca('ana@'), baja]], conflictos: ['parado&nube', [toca('Dos viajes')]], nube_inicio: ['parado&nube&cedido', []],
  version_aviso: ['parado&version', []], version: ['parado&version', [toca('Hay una versión')]],
  varios_inicio: ['parado&varios', []], varios_viajes: ['parado&varios', [toca('Viajes'), espera(1500)]], varios_viajes_uno: ['parado&varios', [toca('Viajes'), toca('Etios'), espera(900)]], varios_dia: ['parado&varios', [toca('Hoy'), baja, espera(1200)]], varios_viaje: ['parado&varios', [toca('Hoy'), baja, etapa, espera(900), baja, medio(330)]], varios_cambia: ['parado&varios', [toca('Hoy'), baja, etapa, espera(1200), toca('Etios'), espera(600)]], varios_consumo: ['varios', [toca('Consumo')]], varios_consumo_otro: ['varios', [toca('Consumo'), toca('Etios'), espera(600)]], varios_carga: ['varios', [toca('Consumo'), toca('Etios'), toca('Anotar carga')]],
  clima: ['', [toca('Clima')]], ajustes_todo: ['', [toca('Ajustes'), baja]], clima_abajo: ['', [toca('Clima'), baja]],
  autos: ['', [toca('Ajustes'), toca('Rampage')]], auto: ['', [toca('Ajustes'), toca('Rampage'), toca('Rampage')]], permisos: ['', [toca('Ajustes'), toca('Permisos')]], altura: ['', [toca('Ajustes'), toca('Corregir la altura')]], diagnostico: ['', [toca('Ajustes'), toca('Diagnóstico')]], adaptador: ['', [toca('OBD2'), toca('Cambiar')]], registro: ['', [toca('OBD2'), toca('Registro')]], tema: ['', [toca('Ajustes'), toca('Tema')]],
  claro_inicio: ['tema=claro', []], claro_consumo: ['tema=claro', [toca('Consumo')]], claro_ajustes: ['tema=claro', [toca('Ajustes')]], claro_viajes: ['tema=claro', [toca('Viajes'), espera(1500)]], letra_inicio: ['corte&recarga&faltan', []], asistente_0: ['asistente', []], asistente_6: ['asistente&paso=6', []], asistente_8: ['asistente&paso=8', []], ventana: ['ventana', []], ventana_recarga: ['ventana&recarga', []],
};
let mal = 0; const cola = Object.entries(PANTALLAS).filter(([n]) => n.includes(filtro));
async function una([n, [q, pasos]]) {
  const x = await b.createBrowserContext(), p = await x.newPage(); const errores = []; p.on('pageerror', (e) => errores.push(e.message)); p.on('console', (m) => { if (m.type() === 'error' && !/Failed to load|ERR_/.test(m.text())) errores.push(m.text()); });
  await p.setViewport({ width: 393, height: 873, deviceScaleFactor: 2, hasTouch: true, isMobile: true });
  if (!mapas) { await p.setRequestInterception(true); p.on('request', (r) => (r.url().startsWith(base) || r.url().startsWith('data:') || r.url().startsWith('blob:') ? r.continue() : r.abort())); }
  try { await p.goto(`${base}?${q}`); await p.waitForSelector('.seccion, .asistente, .ventana-carga', { timeout: 15000 }); await T(mapas ? 6000 : 1800); for (const f of pasos) await f(p); } catch (e) { errores.push(e.message); }
  await p.screenshot({ path: `capturas/${n}.png` }); await x.close(); if (errores.length) { mal++; console.log(`✗ ${n}: ${[...new Set(errores)].slice(0, 3).join(' | ').slice(0, 400)}`); }
}
await Promise.all(Array.from({ length: Number(process.env.A_LA_VEZ) || (mapas ? 2 : 5) }, async () => { while (cola.length) await una(cola.shift()); }));
await b.close(); await s.close(); console.log(mal ? `${mal} con errores` : 'Todas bien'); process.exit(mal ? 1 : 0);
