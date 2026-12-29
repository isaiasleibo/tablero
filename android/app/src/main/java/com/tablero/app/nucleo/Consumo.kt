package com.tablero.app.nucleo

import kotlin.math.abs

/** Constantes de cada combustible. La nafta argentina lleva cerca de 12 % de etanol. */
enum class Combustible(val id: String, val nombre: String, val relacionAire: Double, val gramosPorLitro: Double) {
    NAFTA("nafta", "Nafta", 14.1, 745.0),
    DIESEL("diesel", "Diésel", 14.5, 835.0),
    /** En GNC la «cantidad» son m³. */
    GNC("gnc", "GNC", 17.0, 720.0);

    companion object { fun de(id: String?) = entries.firstOrNull { it.id == id } ?: NAFTA }
}

/** Un consumo con su explicación: nunca se muestra un número sin decir de dónde sale. */
class Consumo(val valor: Double, val fuente: String, val medido: Boolean)

object Calculo {
    /**
     * Litros por hora según el OBD2, o null si el auto no da con qué. Del más confiable al menos:
     * caudal que informa la centralita, masa inyectada, caudal de aire (nunca en diésel) y presión de admisión.
     */
    fun litrosHora(d: (Clave) -> Double?, c: Combustible, cilindrada: Double?, factor: Double): Consumo? {
        // Los dos primeros los informa la centralita: son medidos. Se pide que el dato sea del OBD2.
        d(Clave.CAUDAL)?.let { return Consumo(it * factor, "OBD2, caudal de combustible", true) }
        d(Clave.CAUDAL_MASA)?.let { return Consumo(it * 3600 / c.gramosPorLitro * factor, "OBD2, combustible inyectado", true) }
        if (c == Combustible.DIESEL) return null
        val rpm = d(Clave.RPM)
        if (rpm != null && rpm < 1) return Consumo(0.0, "OBD2, motor apagado", true)
        val porAire = d(Clave.MAF)
        val aire = porAire ?: airePorPresion(d, cilindrada) ?: return null
        val lambda = d(Clave.LAMBDA)?.takeIf { it > 0.5 } ?: 1.0
        val origen = if (porAire != null) "OBD2, caudal de aire" else "OBD2, presión de admisión"
        // Al soltar el acelerador la inyección se corta aunque siga entrando aire.
        val corte = lambda > 1.9 || (d(Clave.ESTADO_MEZCLA)?.toInt() == 4 && (d(Clave.CARGA) ?: 100.0) < 20 && (rpm ?: 0.0) > 1100)
        if (corte) return Consumo(0.0, origen, false)
        return Consumo(aire * 3600 / (c.relacionAire * lambda * c.gramosPorLitro) * factor, origen, false)
    }

    /** Gramos de aire por segundo por gases ideales, con 85 % de llenado. */
    private fun airePorPresion(d: (Clave) -> Double?, litros: Double?): Double? {
        val map = d(Clave.MAP) ?: return null
        val rpm = d(Clave.RPM) ?: return null
        val t = d(Clave.TEMP_ADMISION) ?: return null
        if (litros == null || litros <= 0) return null
        return map * (litros * rpm / 120) * 0.85 * 28.97 / (8.314 * (t + 273.15))
    }

    /**
     * El promedio para la autonomía: el del viaje, sumado a unos 30 km de lo de siempre. Solo con el viaje, el primer
     * km en frío hacía caer la autonomía de 122 a 73 km, para volver a subir después.
     */
    fun parejo(litros: Double, km: Double, siempre: Double?): Double? = if (siempre == null) (litros / km * 100).takeIf { km >= 5 } else (litros + siempre * 0.3) / (km + 30) * 100

    /** L/100 km. Con el auto parado no existe: se muestra L/h. */
    fun porCien(lh: Double, kmh: Double?): Double? = if (kmh != null && kmh >= 5) (lh / kmh * 100).coerceAtMost(99.9) else null
}

/**
 * El promedio según el tanque: cuánto bajó el nivel y cuántos km se hicieron. El nivel se mueve solo
 * (curvas, subidas), así que se suaviza y no se da un número hasta que la baja sea clara.
 */
class PorNivel(
    var nivelInicio: Double? = null, var km: Double = 0.0, var nivel: Double? = null,
) {
    private var piso: Double? = nivel
    /** Cambió la escala con que se muestra el nivel: lo guardado se pasa a la nueva. */
    fun escalar(f: Double) { nivelInicio = nivelInicio?.times(f); nivel = nivel?.times(f); piso = piso?.times(f) }

    fun sumar(nivelAhora: Double?, kmHechos: Double) {
        km += kmHechos
        if (nivelAhora == null) return
        val antes = nivel
        // Una suba clara es una carga: se empieza de nuevo.
        if (antes == null || nivelInicio == null || nivelAhora > antes + 5) {
            nivel = nivelAhora; nivelInicio = nivelAhora; piso = nivelAhora; km = 0.0
        } else {
            val n = antes + (nivelAhora - antes) * 0.05
            nivel = n
            piso = minOf(piso ?: antes, n)
            // Una carga chica no salta de golpe, pero el nivel ya suavizado sólo sube desde su punto más bajo si entró combustible.
            if (n > piso!! + 2) { nivelInicio = nivelAhora; nivel = nivelAhora; piso = nivelAhora; km = 0.0 }
        }
    }

    fun promedio(tanque: Double?): Consumo? {
        val a = nivelInicio ?: return null
        val b = nivel ?: return null
        if (tanque == null || tanque <= 0 || a - b < 3 || km < 10) return null
        return Consumo((a - b) / 100 * tanque / km * 100, "Nivel del tanque y km recorridos", false)
    }
}

class Carga(
    val id: Long, val hora: Long, val litros: Double, val precio: Double?, val lleno: Boolean, val odometro: Double?,
)

object Cargas {
    class Tramo(val desde: Carga, val hasta: Carga, val km: Double, val litros: Double) { val l100 get() = litros / km * 100 }

    /** De tanque lleno a tanque lleno: lo cargado es exactamente lo que se gastó. */
    fun tramos(cargas: List<Carga>, andado: (Long, Long) -> Double): List<Tramo> {
        val o = cargas.sortedBy { it.hora }
        val r = ArrayList<Tramo>()
        var desde: Carga? = null
        var litros = 0.0
        for (c in o) {
            if (desde != null) litros += c.litros
            if (!c.lleno) continue
            if (desde != null) {
                val odo = if (c.odometro != null && desde.odometro != null) c.odometro - desde.odometro else null
                val km = odo?.takeIf { it > 0 } ?: andado(desde.hora, c.hora)
                val t = Tramo(desde, c, km, litros)
                if (km >= 30 && t.l100 in 1.0..60.0) r += t
            }
            desde = c; litros = 0.0
        }
        return r
    }

    /** Promedio de los últimos tramos, pesado por los km. */
    fun promedio(t: List<Tramo>): Consumo? {
        val u = t.takeLast(5)
        if (u.isEmpty()) return null
        return Consumo(u.sumOf { it.litros } / u.sumOf { it.km } * 100, "Cargas a tanque lleno", false)
    }

    /**
     * El consumo por el aire que entra es una cuenta, y en un turbo se corre. De tanque lleno a tanque lleno se sabe
     * cuánto entró de verdad: la diferencia corrige lo que sigue. Hace falta que el OBD2 haya visto casi todo el tramo.
     */
    fun correccion(t: List<Tramo>, medido: (Long, Long) -> Pair<Double, Double>): Double {
        val u = t.takeLast(4).mapNotNull { x ->
            val (km, l) = medido(x.desde.hora, x.hasta.hora)
            if (km < x.km * 0.85 || l <= 1) null else x.litros to l * x.km / km
        }
        if (u.isEmpty()) return 1.0
        return (u.sumOf { it.first } / u.sumOf { it.second }).coerceIn(0.6, 1.6)
    }

    /** Capacidad del tanque según una carga y la suba del nivel. Null si coincide con la anotada o no alcanza. */
    fun tanqueSugerido(litros: Double, antes: Double?, despues: Double?, anotado: Double): Double? {
        if (antes == null || despues == null || despues - antes < 30) return null
        val c = litros / (despues - antes) * 100
        return c.takeIf { it in 20.0..200.0 && abs(it - anotado) / anotado > 0.08 }
    }
}
