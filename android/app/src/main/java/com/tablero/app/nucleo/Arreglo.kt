package com.tablero.app.nucleo

import android.content.ContentValues
import com.tablero.app.datos.Base
import java.io.File
import java.time.*
import kotlin.math.abs

/**
 * Arreglos de una sola vez para viajes ya grabados. El del 28/12/2026 se cargó nafta en el medio y la 2.8.2 no se dio
 * cuenta: subió el nivel de a poco. El registro tiene el dato crudo de cada segundo, así que se vuelve a calcular.
 */
object Arreglo {
    /** Hasta la 3.5.3, un viaje medido entero podía quedar «Estimado» por el último segundo. El registro dice cuánto se midió. */
    fun medidos(base: Base, datosDe: (Long) -> File) {
        for (m in base.viajes(null)) {
            if (m["medido"] == 1L || (m["fuente"] as? String)?.startsWith("OBD2, presión") != true) continue
            val id = m["id"] as Long; val f = datosDe(id).takeIf { it.exists() } ?: continue; var con = 0; var medidas = 0
            f.useLines { ls -> val it = ls.iterator(); if (!it.hasNext()) return@useLines; val c = it.next().split(','); val lh = c.indexOf("lh"); val q = c.indexOf("caudal"); if (lh < 0 || q < 0) return@useLines
                for (l in it) { val x = l.split(','); if (x.size == c.size && x[lh].isNotEmpty()) { con++; if (x[q].isNotEmpty()) medidas++ } } }
            if (con > 60 && medidas >= con * 0.95) base.actualizarViaje(id, ContentValues().apply { put("medido", 1); put("fuente", "OBD2, caudal de combustible") })
        }
    }

    class Fila(val t: Long, val vel: Double?, val crudo: Double?, val litros: Double?)
    /** El nivel de cada segundo, ya en la escala de la aguja, y la carga que hubo. */
    class Hecho(val niveles: List<Pair<Long, Double>>, val carga: Cargado?, val tope: Double, val final: Double?)

    fun leer(f: File, inicio: Long, zona: ZoneId = ZoneId.systemDefault()): List<Fila> = f.useLines { ls ->
        val it = ls.iterator(); if (!it.hasNext()) return@useLines emptyList()
        val c = it.next().split(','); val ih = c.indexOf("hora"); val iv = c.indexOf("vel"); val ic = c.indexOf("nivelCrudo"); val il = c.indexOf("litrosObd")
        if (minOf(ih, iv, ic, il) < 0) return@useLines emptyList()
        val dia = Instant.ofEpochMilli(inicio).atZone(zona).toLocalDate(); val r = ArrayList<Fila>()
        for (l in it) {
            val x = l.split(','); if (x.size != c.size) continue
            var t = runCatching { LocalTime.parse(x[ih]).atDate(dia).atZone(zona).toInstant().toEpochMilli() }.getOrNull() ?: continue
            if (t < inicio - 60_000) t += 86_400_000   // pasó la medianoche
            r += Fila(t, x[iv].toDoubleOrNull(), x[ic].toDoubleOrNull(), x[il].toDoubleOrNull())
        }
        r
    }

    fun rehacer(filas: List<Fila>, litros: Double): Hecho {
        fun pasada(x: Tanque, ver: (Fila, Boolean, Long) -> Unit) {
            var ult = 0L; var antes = 0.0
            for (f in filas) {
                val g = ((f.litros ?: antes) - antes).coerceAtLeast(0.0); antes = f.litros ?: antes
                val c = f.crudo ?: continue
                if (ult > 0 && f.t - ult > Nucleo.PAUSA) x.arranco()
                x.sumar(c, f.vel, g, litros, 1.0); ver(f, x.salto, ult); ult = f.t
            }
        }
        // Primero se busca hasta dónde llega el flotador; después se calcula todo con esa escala.
        val tope = Tanque().also { pasada(it) { _, _, _ -> } }.tope
        val x = Tanque(tope = tope); val r = ArrayList<Pair<Long, Double>>(); var carga: Cargado? = null; var previo: Double? = null; var corte = 0L
        pasada(x) { f, salto, ult ->
            if (ult > 0 && f.t - ult > Nucleo.PAUSA) corte = ult
            val n = x.aguja(x.nivel)
            if (n != null) {
                val p = previo; if (salto && p != null && carga == null) carga = Cargado((n - p) / 100 * litros, p, n, if (corte > 0 && f.t - corte < 15 * 60_000) corte else f.t)
                // Mientras se vuelve a medir, lo de antes ya no vale.
                r += f.t to n; previo = n
            }
        }
        return Hecho(r, carga, tope, x.nivel)
    }

    val VIAJE_CON_CARGA: Long = Instant.parse("2026-12-28T23:04:03Z").toEpochMilli()

    /** Devuelve la carga para preguntar, si hace falta. Nunca toca el recorrido, los km ni los litros del viaje. */
    fun delViajeConCarga(base: Base, auto: com.tablero.app.datos.Auto, ajustes: Ajustes, clave: String, registro: (Long) -> File): Cargado? {
        val vs = base.viajes(auto.id); val m = vs.firstOrNull { abs((it["inicio"] as Long) - VIAJE_CON_CARGA) < 5000 && it["simulado"] != 1L } ?: return null
        val id = m["id"] as Long; val f = registro(id).takeIf { it.exists() } ?: return null; val litros = auto.tanque ?: return null
        val h = rehacer(leer(f, m["inicio"] as Long), litros); val c = h.carga ?: return null
        base.cambiarNiveles(id, h.niveles)
        val viejo = ajustes.tanque(clave)
        if (h.tope < 100 && viejo.tope == 100.0) {
            ajustes.guardarTope(clave, h.tope)
            ajustes.guardarNivel(clave, ajustes.nivel(clave).apply { escalar(100 / h.tope) }); ajustes.nivelAntes(clave)?.let { ajustes.guardarAntes(clave, minOf(100.0, it * 100 / h.tope)) }
        }
        // Lo que quedó guardado de ese viaje venía de la suba lenta. Si después hubo otros, ya se acomodó solo.
        if (vs.first()["id"] == id) { ajustes.guardarTanque(clave, h.final); ajustes.guardarNivel(clave, PorNivel()); ajustes.guardarAntes(clave, h.niveles.last().second) }
        // Sin repetir la pregunta si ya la anotó o si la 2.8.2 la notó tarde, en el viaje siguiente: ésa se cambia por la buena.
        if (base.cargas(auto.id).any { it.hora in c.hora - 90 * 60_000L..c.hora + 86_400_000L }) return null
        return c.takeIf { ajustes.recarga.let { r -> r == null || r.hora > c.hora && r.antes < 40 } }
    }
}
