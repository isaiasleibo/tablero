package com.tablero.app.nucleo

import com.tablero.app.datos.Base
import com.tablero.app.datos.Punto

/** Un lugar del rastro. Sin [precision], salió de un trayecto que no quedó guardado. */
class Pisada(val t: Long, val lat: Double, val lon: Double, val vel: Double?, val precision: Double?) { fun punto() = Punto(t, lat, lon, vel, null, null, null, null) }
/** Un rato en que la app estuvo despierta, y por qué empezó: qué había pasado antes. */
class Vigilia(val desde: Long, val hasta: Long, val por: String)
/** Un rato del que no se sabe nada, con lo último que se supo antes y lo primero de después. */
class Hueco(val desde: Long, val hasta: Long, val por: String, val de: Pisada?, val a: Pisada?) { val metros get() = if (de == null || a == null) null else Paradas.metros(de.lat, de.lon, a.lat, a.lon) }

/**
 * El rastro: dónde estuvo el celu fuera de los trayectos. Se guarda siempre y no depende de que la app se dé cuenta de
 * nada: si no notó un trayecto (o lo descartó por corto), se arma después con esto. Queda en este celu, y va a los otros
 * de la cuenta sólo si la persona lo aceptó aparte ([Nube.rastro]).
 */
object Rastro {
    /** Quieto, igual deja una marca cada tanto: así se sabe que estaba ahí, y no que faltan datos. */
    const val MARCA = 5 * 60_000L
    /** Más tiempo que esto sin una marca, y la app no estaba. Dormido, el celu la despierta cada 10 a 15 minutos. */
    const val DORMIDA = 20 * 60_000L
    const val DIA = 24 * 3600_000L
    private const val LUGAR = 60.0

    /** Lo de otro celu de la cuenta. */
    class Otro(val de: String, val vigilias: List<Vigilia>, val ps: List<Pisada>)
    fun leer(de: String, dias: List<ByteArray>): Otro {
        val v = ArrayList<Vigilia>(); val p = ArrayList<Pisada>()
        for (d in dias) runCatching { java.util.zip.GZIPInputStream(d.inputStream()).bufferedReader().readLines() }.getOrDefault(emptyList()).forEach { l -> val x = l.split(','); runCatching { if (x[0] == "v") v += Vigilia(x[1].toLong(), x[2].toLong(), x[3]) else if (x[0] == "p") p += Pisada(x[1].toLong(), x[2].toDouble(), x[3].toDouble(), x[4].toDoubleOrNull(), x[5].toDoubleOrNull()) } }
        return Otro(de, v, p)
    }
    private fun otros(b: Base, desde: Long, hasta: Long) = b.ajenos(desde / DIA - 1, hasta / DIA + 1).map { (de, d) -> leer(de, d) }
    /** El celu que mejor vio lo que se movió en ese rato: éste (null) u otro de la cuenta. */
    fun mejor(b: Base, desde: Long, hasta: Long): Triple<String?, List<Pisada>, Int> = (listOf(null to b.rastro(desde, hasta)) + otros(b, desde, hasta).map { o -> o.de to o.ps.filter { it.t in desde..hasta } }).map { (de, l) -> Triple(de, movido(l), l.size) }.sortedWith(compareByDescending<Triple<String?, List<Pisada>, Int>> { largo(it.second) }.thenByDescending { it.third }).first()
    /** Con que uno de los celus estuviera despierto, se sabe. */
    private fun unir(l: List<Vigilia>): List<Vigilia> { val r = ArrayList<Vigilia>(); for (v in l.sortedBy { it.desde }) { val u = r.lastOrNull(); if (u != null && v.desde <= u.hasta + 60_000) r[r.size - 1] = Vigilia(u.desde, maxOf(u.hasta, v.hasta), u.por) else r += v }; return r }
    /** Para armarlo solo tiene que haber ido a algún lado. En metros, sin las puntas: de verdad son unos 130. */
    private const val LEJOS = 90.0; private const val LARGO = 90.0
    private const val CORTE = 3 * 60_000L
    private fun m(a: Pisada, b: Pisada) = Paradas.metros(a.lat, a.lon, b.lat, b.lon)

    /** Con [sale], recién avisaron que se mueve: hace falta un lugar bueno de ese momento, para saber de dónde salió. */
    fun guarda(u: Pisada?, p: Pisada, sale: Boolean = false): Boolean { val pr = p.precision ?: 0.0; return if (sale && pr <= 35 && u != null && p.t - u.t >= 30_000) true else if (u == null || p.t - u.t >= MARCA) pr <= 500 else pr <= 60 && m(u, p) >= maxOf(15.0, pr * 0.7) }

    class Hallado(val ps: List<Pisada>, val modo: Modo)
    /** Los trayectos que hay entre una parada y otra, y desde cuándo hay que volver a mirar la próxima vez. */
    fun buscar(todas: List<Pisada>): Pair<List<Hallado>, Long?> {
        val l = todas.filter { (it.precision ?: 0.0) <= 35 }; val quietos = ArrayList<IntRange>(); var i = 0
        while (i < l.size) { var j = i; while (j + 1 < l.size && m(l[i], l[j + 1]) < LUGAR) j++; if (l[j].t - l[i].t >= ReglasViaje.QUIETO) { quietos += i..j; i = j + 1 } else i++ }
        val van = quietos.zipWithNext().mapNotNull { (a, b) -> armar(l.subList(centro(l, a).let { c -> a.last { m(l[it], c) < 20 } }, centro(l, b).let { c -> b.first { m(l[it], c) < 20 } } + 1)) }
        return van to quietos.lastOrNull()?.let { maxOf(l[it.first].t, l[it.last].t - 3 * MARCA - 60_000) }
    }
    private fun centro(l: List<Pisada>, r: IntRange): Pisada { val t = (l[r.first].t + l[r.last].t) / 2; return l[r.minByOrNull { kotlin.math.abs(l[it].t - t) }!!] }
    private fun armar(ps: List<Pisada>): Hallado? {
        // Con un agujero en el medio no se inventa por dónde fue; y los saltos del wifi no traen velocidad.
        if (ps.size < 6 || ps.zipWithNext().any { (a, b) -> b.t - a.t > CORTE }) return null
        val vs = ps.mapNotNull { it.vel }.filter { it > 1.5 }.sorted(); if (vs.size < 5 || ps.maxOf { m(ps[0], it) } < LEJOS) return null
        val modo = modo(vs); return if (largo(ps) >= if (modo == Modo.VEHICULO) ReglasViaje.MIN_KM * 1000 else LARGO) Hallado(ps, modo) else null
    }
    private fun modo(vs: List<Double>) = if (vs.isNotEmpty() && vs[vs.size / 2] > ReglasViaje.RODANDO) Modo.VEHICULO else Modo.PIE
    fun largo(ps: List<Pisada>) = ps.zipWithNext().sumOf { (a, b) -> m(a, b) }
    /** Lo que se movió en un rato que elige la persona, sin lo quieto de las puntas. Vacío: no se movió. */
    fun movido(todas: List<Pisada>): List<Pisada> {
        val l = todas.filter { (it.precision ?: 0.0) <= 60 }; if (l.size < 2) return emptyList()
        val a = l.indexOfFirst { m(it, l.first()) > 25 }; val b = l.indexOfLast { m(it, l.last()) > 25 }; if (a < 0 || b < 0) return emptyList()
        return l.subList((a - 1).coerceAtLeast(0), minOf(b + 2, l.size)).takeIf { it.size >= 3 && it.maxOf { x -> m(it[0], x) } >= 40 } ?: emptyList()
    }

    /**
     * Los ratos sin datos entre dos horas. Cuentan si en el medio se movió, o si fueron largos. Lo que grabó otro celu de
     * la cuenta no falta. De antes de que se anotara no se dice nada.
     */
    fun huecos(b: Base, desde: Long, hasta: Long): List<Hueco> {
        val viajes = b.tramos(desde - 24 * 3600_000L, hasta).sortedBy { it.first }; val r = ArrayList<Hueco>(); val otros = otros(b, desde, hasta)
        fun antes(t: Long) = (otros.mapNotNull { o -> o.ps.lastOrNull { it.t <= t } } + listOfNotNull(b.lugarAntes(t))).maxByOrNull { it.t }
        fun despues(t: Long) = (otros.mapNotNull { o -> o.ps.firstOrNull { it.t >= t } } + listOfNotNull(b.lugarDespues(t))).minByOrNull { it.t }
        fun ver(x: Long, y: Long, por: String, minimo: Long) {
            var a = maxOf(x, desde); var z = minOf(y, hasta)
            for ((i, f) in viajes) { if (i <= a + 60_000 && f > a) a = minOf(f, z); if (f >= z - 60_000 && i < z) z = maxOf(i, a) }
            if (z - a < minimo || viajes.sumOf { (i, f) -> (minOf(f, z) - maxOf(i, a)).coerceAtLeast(0) } > (z - a) * 0.6) return
            val h = Hueco(a, z, por, antes(a + 1000), despues(z - 1000)?.takeIf { it.t < z + DORMIDA }); if ((h.metros ?: 0.0) >= ReglasViaje.SALIO || z - a >= DORMIDA) r += h
        }
        for ((x, y) in unir(b.vigilias(desde, hasta) + otros.flatMap { it.vigilias }).zipWithNext()) ver(x.hasta, y.desde, y.por, 2 * 60_000)
        // Despierta, pero sin ubicación: apagada, o sin señal.
        val ps = (b.rastro(desde, hasta) + otros.flatMap { o -> o.ps.filter { it.t in desde..hasta } }).sortedBy { it.t }
        for ((x, y) in ps.zipWithNext()) if (y.t - x.t >= DORMIDA && m(x, y) >= ReglasViaje.SALIO && r.none { it.desde < y.t && it.hasta > x.t }) ver(x.t, y.t, "ubicacion", DORMIDA)
        return r.sortedBy { it.desde }
    }
}
