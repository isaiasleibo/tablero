import { Boton, Bloque, Explica, Fila, Lista, Pagina, usarAndar } from './piezas.jsx';
import { tablero } from './lib/puente.js';

/** Hay una versión nueva. Lleva a descargarla y dice cómo instalarla; no la instala. */
export function Actualizar({ f }) {
  const a = usarAndar(), v = f.version?.nueva; if (!v) return <Pagina titulo="Actualización"><Explica>Tenés la última versión.</Explica></Pagina>;
  const notas = v.notas.split('\n').map((x) => x.replace(/^[-*#\s]+/, '').replace(/\*\*/g, '').trim()).filter(Boolean);
  return <Pagina titulo={`Tablero ${v.numero}`}>
    <Bloque linea={false}><Explica style={{ marginBottom: 18 }}>Tenés la {f.version.actual}. El archivo se descarga con el navegador.</Explica><Boton onClick={() => window.open(v.url, '_blank')}>Descargar el APK</Boton></Bloque>
    <Lista titulo="Para instalarla"><Fila nombre="Mejor con KingInstaller" detalle="Abrí el archivo desde esa app. Instalado de otra forma, Tablero puede no aparecer en Android Auto." icono="auto" /><Fila nombre="Encima de la que tenés" detalle="No desinstales la anterior: se borrarían los viajes de este celu." icono="escudo" /></Lista>
    {notas.length > 0 && <Lista titulo="Qué cambia">{notas.map((x, i) => <Fila key={i} nombre={x} />)}</Lista>}
    {!f.version.callada && <Boton tipo="texto" onClick={() => a.hacer(async () => { await tablero.callarVersion(); a.volver(); })}>No avisarme más de esta</Boton>}
  </Pagina>;
}
