package com.tablero.app.nucleo

import com.tablero.app.datos.Punto

/** Una parada adentro de un viaje: más de diez minutos en el mismo lugar, sin que el viaje se haya cerrado. */
class Parada(val desde: Long, val hasta: Long, val lat: Double, val lon: Double)

object Paradas {
    const val MINIMO = 10 * 60_000L
    /** Lo que el GPS se mueve solo con el auto quieto, y lo que se corre uno en una estación de servicio. */
    private const val RADIO = 80.0

    /** El auto quieto se nota por el lugar y no por la velocidad: si se cortó la grabación o el GPS, al volver sigue ahí. */
    fun de(puntos: List<Punto>, distancia: (Double, Double, Double, Double) -> Double = ::metros): List<Parada> {
        val p = puntos.filter { it.lat != null && it.lon != null }; val r = ArrayList<Parada>(); var i = 0
        while (i < p.size - 1) {
            // Andando, cada punto ya está lejos del anterior: se avanza de a uno.
            var j = i; while (j + 1 < p.size && distancia(p[i].lat!!, p[i].lon!!, p[j + 1].lat!!, p[j + 1].lon!!) <= RADIO) j++
            if (p[j].t - p[i].t >= MINIMO) {
                // Se cuenta desde que frenó y hasta que arrancó, no desde que entró en el radio.
                val quietos = p.subList(i, j + 1).filter { (it.vel ?: 0.0) < 3 }; val a = quietos.firstOrNull()?.t ?: p[i].t; val b = quietos.lastOrNull()?.t ?: p[j].t
                if (b - a >= MINIMO) { val m = quietos.getOrNull(quietos.size / 2) ?: p[i]; r += Parada(a, b, m.lat!!, m.lon!!); i = j + 1; continue }
            }
            i++
        }
        // Al principio o al final no es una parada: es que todavía no había salido, o que ya había llegado.
        val ini = p.firstOrNull()?.t ?: 0; val fin = p.lastOrNull()?.t ?: 0
        return r.filter { it.desde - ini > 60_000 && fin - it.hasta > 60_000 }
    }
    private fun metros(a: Double, b: Double, c: Double, d: Double) = kotlin.math.hypot(Math.toRadians(d - b) * kotlin.math.cos(Math.toRadians((a + c) / 2)), Math.toRadians(c - a)) * 6_371_000

    fun texto(l: List<Parada>) = l.joinToString(";") { "${it.desde},${it.hasta},${it.lat},${it.lon}" }
    fun leer(t: String?) = t.orEmpty().split(';').mapNotNull { x -> x.split(',').takeIf { it.size == 4 }?.let { Parada(it[0].toLong(), it[1].toLong(), it[2].toDouble(), it[3].toDouble()) } }
}
