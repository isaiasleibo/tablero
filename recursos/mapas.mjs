// Los mapas del celu: las capas de OpenFreeMap con los colores de Tablero, y los nombres en castellano.
// El suelo es el mismo color que el fondo de la app, para que el mapa se funda con la pantalla. `node recursos/mapas.mjs`
import { readFileSync, writeFileSync } from 'fs'
const P = {
  noche: { suelo: '#0E0F11', agua: '#15232C', verde: '#121A17', edificio: '#131518', calle: '#1F2327', avenida: '#30363C', autopista: '#434B53', tren: '#1C1F23', limite: '#3A4148', nombre: '#727B84', lugar: '#A3ACB5' },
  dia: { suelo: '#F6F7F8', agua: '#CBDFE8', verde: '#E3EDE4', edificio: '#EEF0F2', calle: '#E1E5E8', avenida: '#CDD4D9', autopista: '#B6C0C7', tren: '#E4E7EA', limite: '#AEB7BE', nombre: '#7B858D', lugar: '#4C565E' },
}
const SACAR = /oneway|_dashline|_casing|highway_name_motorway|ice_shelf|glacier/
for (const [n, c] of Object.entries(P)) {
  const e = JSON.parse(readFileSync('recursos/mapa-base.json')); delete e.sources.ne2_shaded; e.name = `Tablero ${n}`
  e.layers = e.layers.filter(l => !SACAR.test(l.id))
  for (const l of e.layers) {
    const p = l.paint ??= {}, i = l.id
    if (l.type === 'background') p['background-color'] = c.suelo
    else if (l.type === 'fill') { p['fill-color'] = i === 'water' ? c.agua : /wood|park/.test(i) ? c.verde : i === 'building' ? c.edificio : /aeroway/.test(i) ? c.calle : c.suelo; delete p['fill-pattern']; if (p['fill-outline-color']) p['fill-outline-color'] = c.calle }
    else if (l.type === 'line') p['line-color'] = i === 'waterway' ? c.agua : /motorway/.test(i) ? c.autopista : /major|runway/.test(i) ? c.avenida : /rail/.test(i) ? c.tren : /boundary/.test(i) ? c.limite : i === 'road_pier' ? c.suelo : c.calle
    else if (l.type === 'symbol') { l.layout['text-field'] = ['coalesce', ['get', 'name:es'], ['get', 'name:latin'], ['get', 'name']]; p['text-color'] = /highway|water/.test(i) ? c.nombre : c.lugar; p['text-halo-color'] = c.suelo; p['text-halo-width'] = 1.2; delete l.layout['text-transform']; delete l.layout['icon-image'] }
  }
  writeFileSync(`src/calles/mapa-${n}.json`, JSON.stringify(e))
}
