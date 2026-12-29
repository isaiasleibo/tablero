package com.tablero.app.obd

import com.tablero.app.nucleo.Clave

/** Un dato del modo 01: cuántos bytes trae, cómo se lee y cada cuánto pedirlo. */
class Pid(val codigo: Int, val bytes: Int, val clave: Clave, val rapido: Boolean = false, val leer: (IntArray) -> Double?) {
    val pedido = "01%02X".format(codigo)
}

/** Los datos estándar (SAE J1979) que la app sabe leer. Ninguno escribe nada en el auto. */
object Pids {
    private fun ab(d: IntArray) = d[0] * 256 + d[1]
    private fun pct(d: IntArray) = d[0] * 100.0 / 255
    private fun temp(d: IntArray) = d[0] - 40.0

    val lista = listOf(
        Pid(0x0C, 2, Clave.RPM, true) { ab(it) / 4.0 },
        Pid(0x0D, 1, Clave.VELOCIDAD, true) { it[0].toDouble() },
        Pid(0x0B, 1, Clave.MAP, true) { it[0].toDouble() },
        Pid(0x5E, 2, Clave.CAUDAL, true) { ab(it) * 0.05 },
        Pid(0x9D, 4, Clave.CAUDAL_MASA, true) { ab(it) * 0.02 },
        Pid(0x10, 2, Clave.MAF, true) { ab(it) / 100.0 },
        Pid(0x44, 2, Clave.LAMBDA, true) { ab(it) * 2.0 / 65536 },
        Pid(0x03, 2, Clave.ESTADO_MEZCLA, true) { it[0].toDouble() },
        Pid(0x04, 1, Clave.CARGA, true) { pct(it) },
        Pid(0x11, 1, Clave.ACELERADOR, true) { pct(it) },
        Pid(0x05, 1, Clave.TEMP_MOTOR) { temp(it) },
        Pid(0x5C, 1, Clave.TEMP_ACEITE) { temp(it) },
        Pid(0x0F, 1, Clave.TEMP_ADMISION) { temp(it) },
        Pid(0x46, 1, Clave.TEMP_AFUERA) { temp(it) },
        Pid(0x3C, 2, Clave.TEMP_CATALIZADOR) { ab(it) / 10.0 - 40 },
        Pid(0x33, 1, Clave.BAROMETRO) { it[0].toDouble() },
        Pid(0x43, 2, Clave.CARGA_ABS) { ab(it) * 100.0 / 255 },
        Pid(0x49, 1, Clave.PEDAL) { pct(it) },
        Pid(0x06, 1, Clave.AJUSTE_CORTO) { it[0] / 1.28 - 100 },
        Pid(0x07, 1, Clave.AJUSTE_LARGO) { it[0] / 1.28 - 100 },
        Pid(0x0E, 1, Clave.AVANCE) { it[0] / 2.0 - 64 },
        Pid(0x23, 2, Clave.PRESION_RIEL) { ab(it) * 10 / 100.0 },
        Pid(0x62, 1, Clave.PAR) { it[0] - 125.0 },
        Pid(0x63, 2, Clave.PAR_MAXIMO) { ab(it).toDouble() },
        Pid(0x52, 1, Clave.ETANOL) { pct(it) },
        Pid(0x42, 2, Clave.VOLTAJE) { ab(it) / 1000.0 },
        Pid(0x1F, 2, Clave.TIEMPO_MOTOR) { ab(it).toDouble() },
        Pid(0x31, 2, Clave.KM_BORRADO) { ab(it).toDouble() },
        Pid(0x21, 2, Clave.KM_FALLA) { ab(it).toDouble() },
        Pid(0xA6, 4, Clave.ODOMETRO) { (it[0] * 16777216.0 + it[1] * 65536 + it[2] * 256 + it[3]) / 10 },
    )

    /** Combustible según el PID 51: sólo los que la app distingue. */
    fun combustible(codigo: Int): String? = when (codigo) {
        1, 3, 9, 11, 17, 18 -> "nafta"
        4, 19, 23 -> "diesel"
        6, 14, 21 -> "gnc"
        else -> null
    }
}

/** Entiende las respuestas de un ELM327, también las de los clones. */
object Respuesta {
    private val ERRORES = listOf("NODATA", "UNABLETOCONNECT", "ERROR", "STOPPED", "BUFFERFULL", "BUSINIT", "?")

    fun esError(t: String): Boolean {
        val s = t.uppercase().replace(" ", "")
        return s.isBlank() || ERRORES.any { it in s }
    }

    private fun renglones(t: String) = t.uppercase().split('\r', '\n').map { it.replace(" ", "").replace("SEARCHING...", "") }.filter { it.isNotEmpty() }

    /** Los bytes que siguen al encabezado (`41` + PID). Si contestan varias centralitas, una lista por cada una. */
    fun datos(texto: String, modo: Int, pid: Int): List<IntArray> {
        val cabeza = "%02X%02X".format(modo + 0x40, pid)
        val r = renglones(texto)
        val sueltas = r.filter { ':' !in it }.filter { it.startsWith(cabeza) }
        // «0:4902…», «1:…» son los pedazos de una respuesta larga. Pero si contestan dos centralitas a la vez, el
        // adaptador también numera así a la segunda, con el largo adelante: «1:06410098180001» (visto en la Rampage).
        val numeradas = r.filter { it.length > 2 && it[1] == ':' }.map { it.substring(2) }
        val segundas = numeradas.filter { it.startsWith(cabeza, 2) }.map { l ->
            val n = l.take(2).toIntOrNull(16) ?: 0
            l.substring(2).let { if (n > 0 && it.length > n * 2) it.take(n * 2) else it }
        }
        val lineas = if (sueltas.isNotEmpty() || segundas.isNotEmpty()) sueltas + segundas else if (numeradas.isNotEmpty()) listOf(numeradas.joinToString("")) else emptyList()
        return lineas.filter { it.startsWith(cabeza) && it.length % 2 == 0 && it.all { c -> c in '0'..'9' || c in 'A'..'F' } }
            .map { l -> IntArray((l.length - 4) / 2) { i -> l.substring(4 + i * 2, 6 + i * 2).toInt(16) } }
    }

    /** Qué PID soporta, según la máscara de `0100`, `0120`, etc. */
    fun soportados(texto: String, base: Int): Set<Int> {
        val s = HashSet<Int>()
        for (d in datos(texto, 1, base)) if (d.size >= 4)
            for (i in 0 until 32) if (d[i / 8] and (0x80 shr (i % 8)) != 0) s += base + i + 1
        return s
    }

    fun vin(texto: String): String? {
        val d = datos(texto, 9, 2)
        if (d.isEmpty()) return null
        // Por CAN el primer byte es la cantidad; en los protocolos viejos cada renglón trae su número.
        val b = if (d.size == 1) d[0].drop(1) else d.flatMap { it.drop(1) }
        return b.filter { it in 0x30..0x5A }.map { it.toChar() }.joinToString("").takeIf { it.length == 17 }
    }

    /**
     * La respuesta de cada centralita, con los encabezados prendidos (`ATH1`): «18DAF11003412F7F» es la 10, el motor,
     * y «7E803412F7F» la 7E8. Así, si dos dan el mismo dato con valores distintos, no se mezclan.
     */
    fun porCentralita(texto: String, modo: Int, pid: Int): Map<String, IntArray> {
        val e = Regex("^(?:18DAF1([0-9A-F]{2})|(7E[89A-F]))([0-9A-F]{2})%02X%02X((?:[0-9A-F]{2})*)$".format(modo + 0x40, pid))
        return renglones(texto).mapNotNull { e.find(it) }.associate { m ->
            val n = (m.groupValues[3].toInt(16) - 2).coerceAtLeast(0)
            m.groupValues[1].ifEmpty { m.groupValues[2] } to m.groupValues[4].chunked(2).take(n).map { it.toInt(16) }.toIntArray()
        }.filterValues { it.isNotEmpty() }
    }

    fun voltaje(texto: String) = Regex("""(\d{1,2}[.,]\d+)""").find(texto)?.value?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it in 5.0..32.0 }
}
