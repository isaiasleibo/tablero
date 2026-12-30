package com.tablero.app.nucleo

import com.tablero.app.datos.Punto
import kotlin.math.abs

/** Si dos celus grabaron el mismo viaje: a la misma hora, los dos estaban en el mismo lugar. Dos autos de la misma cuenta que salen a la vez no se confunden. */
object Repetidos {
    private const val CERCA = 400.0
    private const val JUNTO = 60_000L

    /** Si casi todo [mio] está también en [otro]. El otro puede haber empezado antes o terminado después. */
    fun esElMismo(mio: List<Punto>, otro: List<Punto>, metros: (Double, Double, Double, Double) -> Double = Paradas::metros): Boolean {
        val a = mio.filter { it.lat != null && it.lon != null }; val b = otro.filter { it.lat != null && it.lon != null }.sortedBy { it.t }
        if (a.size < 5 || b.size < 5) return false
        val cada = maxOf(1, a.size / 80); var vistos = 0; var iguales = 0
        for (i in a.indices step cada) {
            val p = a[i]; vistos++
            var x = 0; var y = b.size - 1; while (x < y) { val m = (x + y) / 2; if (b[m].t < p.t) x = m + 1 else y = m }
            // Andando, un minuto son dos kilómetros: se mira el más cercano en hora, y los de al lado.
            if ((x - 1..x + 1).any { k -> b.getOrNull(k)?.let { q -> abs(q.t - p.t) < JUNTO && metros(p.lat!!, p.lon!!, q.lat!!, q.lon!!) < CERCA } == true }) iguales++
        }
        return iguales >= vistos * 0.7
    }
}
