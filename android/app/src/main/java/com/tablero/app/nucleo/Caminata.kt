package com.tablero.app.nucleo

import com.tablero.app.datos.Punto

/** Las caminatas cortas de antes o después de un viaje: cuentas solas, sin nada del celu. */
object Caminata {
    private fun m(a: Punto, b: Punto) = Paradas.metros(a.lat!!, a.lon!!, b.lat!!, b.lon!!)

    /** Si con esos puntos alguien caminó de verdad: se alejó del lugar, con velocidad de caminar y no de vehículo. Los saltos del wifi adentro de una casa no traen velocidad. */
    fun es(ps: List<Punto>, desde: Punto): Boolean {
        return aPie(ps) && ps.any { m(it, desde) >= ReglasViaje.SALIO_PEGADO }
    }

    private fun aPie(ps: List<Punto>): Boolean { val vs = ps.mapNotNull { it.vel }.sorted(); return vs.count { it > 1.5 } >= 5 && vs[vs.size * 95 / 100] <= ReglasViaje.RODANDO }

    /**
     * Lo que caminó hasta subirse al auto, y desde qué momento ya es el viaje. [ps] es por dónde anduvo antes de que
     * empezara; [sube], si se sabe la hora en que se subió. Null: no llegó caminando. Sin [pie], fueron unos pasos que no
     * vale la pena guardar, pero que tampoco son del viaje.
     */
    class Llegada(val pie: List<Punto>?, val sube: Long)
    fun hasta(ps: List<Punto>, sube: Long? = null): Llegada? {
        // Se subió donde estuvo quieto por última vez: abrir, sentarse y arrancar lleva sus segundos.
        val i = if (sube != null) ps.lastIndex else ps.indices.lastOrNull { k -> parado(ps, k, 10.0) >= 20_000 } ?: return null
        if (i < 3) return null; val auto = ps[i]
        // Llegó cuando pisó ese lugar y ya no se fue.
        var llega = i; while (llega > 0 && m(ps[llega - 1], auto) < 10) llega--
        // Y salió de donde había estado un buen rato. Si no paró en ningún lado, desde donde se sabe.
        val q = (llega downTo 0).firstOrNull { parado(ps, it, ReglasViaje.LUGAR) >= ReglasViaje.QUIETO }
        val sale = if (q == null) 0 else { val j = primero(ps, q, ReglasViaje.LUGAR); val medio = (ps[j].t + ps[q].t) / 2; val centro = ps.first { it.t >= medio }; (q downTo j).first { m(ps[it], centro) < 20 } }
        val pie = ps.subList(sale, llega + 1).toList()
        if (!aPie(pie)) return null
        return Llegada(pie.takeIf { auto.t - it.last().t < 10 * 60_000 && es(it, auto) }, sube ?: auto.t)
    }
    /** Desde qué punto, sin cortes, está a menos de [radio] metros del punto [k]; y cuánto hace. */
    private fun primero(ps: List<Punto>, k: Int, radio: Double): Int { var j = k; while (j > 0 && m(ps[j - 1], ps[k]) < radio) j--; return j }
    private fun parado(ps: List<Punto>, k: Int, radio: Double) = ps[k].t - ps[primero(ps, k, radio)].t
}
