package com.tablero.app.nucleo

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow

/**
 * La altura sobre el nivel del mar. Con barómetro, los cambios los da la presión (precisa de un
 * momento al otro) y el GPS corrige de a poco el valor absoluto. Sin barómetro, el GPS filtrado.
 */
class Altimetro {
    var correccion = 0.0
    private var base: Double? = null       // lo que hay que sumarle al barómetro para llegar al GPS
    private var alt: Double? = null
    private var trepa = 0.0                // m/s
    private var tGps = 0L
    private var pa = 0.0; private var pb = 0.0; private var pc = 0.0
    private var barometrica: Double? = null
    private var tBaro = 0L
    private val tramo = ArrayDeque<DoubleArray>()  // km, altura
    var conBarometro = false; private set

    /** Cambió de dónde viene la ubicación y no es el mismo lugar: lo anterior no sirve. */
    fun reiniciar() { alt = null; base = null; n = 0; trepa = 0.0; tramo.clear() }

    fun presion(hPa: Double, t: Long) {
        val h = 44330.77 * (1 - (hPa / 1013.25).pow(0.190263))
        val v = barometrica
        barometrica = if (v == null || t - tBaro > 5000) h else v + (h - v) * (1 - exp(-(t - tBaro) / 1000.0))
        tBaro = t
    }

    fun gps(altura: Double, errorVertical: Double?, t: Long) {
        val r = max(errorVertical ?: 12.0, 3.0)
        barometrica?.takeIf { t - tBaro < 5000 }?.let { b ->
            val falta = altura - b
            val v = base
            // Al principio se le cree al GPS; después, un minuto y medio para moverse.
            base = if (v == null) falta else v + (falta - v) * (if (n++ < 20) 1.0 / (n + 1) else 1 / 90.0)
        }
        // Filtro de Kalman de altura y trepada: sigue una subida de verdad sin copiar el ruido.
        val a = alt
        val dt = (t - tGps) / 1000.0
        if (a == null || dt > 60 || dt < 0) { alt = altura; trepa = 0.0; pa = r * r; pb = 0.0; pc = 4.0; tGps = t; return }
        tGps = t
        val q = 0.004
        val pred = a + trepa * dt
        pa += dt * (2 * pb + dt * pc) + q * dt * dt * dt * dt / 4
        pb += dt * pc + q * dt * dt * dt / 2
        pc += q * dt * dt
        val s = pa + r * r
        val ka = pa / s; val kb = pb / s
        val e = altura - pred
        alt = pred + ka * e; trepa = (trepa + kb * e).coerceIn(-15.0, 15.0)
        val viejoPb = pb
        pc -= kb * viejoPb; pb -= ka * viejoPb; pa -= ka * pa
    }
    private var n = 0

    /** Sin GPS reciente no hay altura, salvo que el barómetro siga y ya esté corregido. */
    fun altura(t: Long): Double? {
        val b = barometrica; val o = base
        conBarometro = b != null && o != null && t - tBaro < 5000
        if (conBarometro) return b!! + o!! + correccion
        return alt?.takeIf { t - tGps < 15000 }?.plus(correccion)
    }

    /** Pendiente en %, con la altura de los últimos metros recorridos. */
    fun pendiente(km: Double, altura: Double?): Double? {
        if (altura == null) { tramo.clear(); return null }
        if (tramo.isNotEmpty() && km < tramo.last()[0]) tramo.clear()
        if (tramo.isEmpty() || km - tramo.last()[0] >= 0.005) tramo.addLast(doubleArrayOf(km, altura))
        val largo = if (conBarometro) 0.08 else 0.3
        while (tramo.size > 2 && km - tramo[1][0] >= largo) tramo.removeFirst()
        if (tramo.last()[0] - tramo.first()[0] < largo * 0.6 || tramo.size < 4) return null
        val mx = tramo.sumOf { it[0] } / tramo.size; val my = tramo.sumOf { it[1] } / tramo.size
        val sxx = tramo.sumOf { (it[0] - mx).pow(2) }
        return (tramo.sumOf { (it[0] - mx) * (it[1] - my) } / sxx / 10).coerceIn(-40.0, 40.0)
    }

    /** «La altura real acá es tal»: se guarda la diferencia. */
    fun corregir(real: Double, t: Long): Boolean {
        val a = altura(t) ?: return false
        correccion += real - a
        return true
    }
}

/** Mínima, máxima y desnivel. Con un margen, para que el ruido no sume subida. */
class Desnivel {
    var min: Double? = null; private set
    var max: Double? = null; private set
    var subida = 0.0; private set
    var bajada = 0.0; private set
    private var ancla: Double? = null

    /** Con el GPS solo, la altura se mueve más: hace falta un cambio más grande para creerlo. */
    fun sumar(a: Double, conBarometro: Boolean) {
        val margen = if (conBarometro) 2.0 else 5.0
        min = minOf(min ?: a, a); max = maxOf(max ?: a, a)
        val b = ancla
        if (b == null) { ancla = a; return }
        if (a - b >= margen) { subida += a - b; ancla = a } else if (b - a >= margen) { bajada += b - a; ancla = a }
    }
    /** La próxima altura no se compara con la anterior. */
    fun soltar() { ancla = null }
    fun restaurar(mn: Double?, mx: Double?, s: Double, b: Double) { min = mn; max = mx; subida = s; bajada = b; ancla = null }
}
