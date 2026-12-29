package com.tablero.app.nucleo

import kotlin.math.abs

/** Una carga que la app dedujo del nivel del tanque. */
class Cargado(val litros: Double, val antes: Double, val despues: Double, val hora: Long) {
    /** Con el nivel casi arriba de todo, lo más probable es que se haya llenado. */
    val lleno get() = despues >= 95
    /** La misma carga, que siguió después de avisar: con el auto en marcha el surtidor puede hacer una pausa. Tiene que seguir desde donde quedó: si el nivel bajó en el medio, es otra. */
    fun seguida(x: Cargado) = if (x.hora - hora in 0..15 * 60_000L && abs(x.antes - despues) < 5) Cargado(litros + x.litros, antes, x.despues, hora) else x
    fun texto() = "$litros;$antes;$despues;$hora"
    companion object { fun de(s: String?) = s?.split(';')?.mapNotNull { it.toDoubleOrNull() }?.takeIf { it.size == 4 }?.let { Cargado(it[0], it[1], it[2], it[3].toLong()) } }
}

/**
 * Se da cuenta de que se cargó nafta: el nivel queda bastante más alto que antes y se mantiene. Lo de antes se
 * guarda, porque casi siempre se carga con el auto apagado y el celu desconectado. El nivel también se mueve
 * con las subidas y las curvas, así que un salto chico o que vuelve atrás no cuenta.
 */
class Recarga(var antes: Double? = null) {
    private var alto: Double? = null
    private var desde = 0L; private var firme = 0L; private var referencia = 0.0

    fun sumar(nivel: Double, t: Long, tanque: Double): Cargado? {
        val a = antes ?: run { antes = nivel; return null }
        if (nivel < a + 4) {
            // Sin nada raro: se sigue el nivel de a poco, y lo que parecía una carga se descarta.
            alto = null; antes = a + (nivel - a) * 0.02
            return null
        }
        val h = alto?.let { it + (nivel - it) * 0.3 } ?: nivel.also { desde = t; firme = t; referencia = nivel }
        alto = h
        // Mientras el surtidor sigue, el nivel sube: se espera a que quede quieto. Un salto claro alcanza con unos
        // segundos; uno chico puede ser el auto inclinado, y se le da más tiempo.
        if (abs(h - referencia) > 1) { referencia = h; firme = t }
        if (t - firme < if (h - a >= CLARO) QUIETO else QUIETO_CHICO) return null
        alto = null
        if (h - a < MINIMO) { antes = h; return null }
        antes = h
        return Cargado((h - a) / 100 * tanque, a, h, desde)
    }

    companion object {
        const val QUIETO = 10_000L
        const val QUIETO_CHICO = 90_000L
        /** Desde acá el salto no puede ser una subida: en un tanque de 55 litros son unos 6,5. */
        const val CLARO = 12.0
        /** En puntos de tanque: en uno de 55 litros son casi 4. */
        const val MINIMO = 7.0
    }
}
