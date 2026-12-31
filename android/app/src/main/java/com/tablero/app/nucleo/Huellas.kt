package com.tablero.app.nucleo

import java.security.MessageDigest

/**
 * Por qué cosas se reconoce un auto: el número de chasis que da el OBD2, lo que dice Android Auto y el Bluetooth de su
 * radio. Se guardan resumidas (no se puede volver atrás), así el chasis no queda escrito en ningún lado.
 */
object Huellas {
    /** De la más segura a la menos: el chasis es único; la marca y el modelo los comparten todos los iguales. */
    const val CHASIS = "vin"; const val RADIO = "aaid"; const val BLUETOOTH = "bt"; const val ADAPTADOR = "obd"; const val MODELO = "aa"
    val ORDEN = listOf(CHASIS, RADIO, BLUETOOTH, ADAPTADOR, MODELO)
    val NOMBRES = mapOf(CHASIS to "el OBD2", RADIO to "Android Auto", BLUETOOTH to "su Bluetooth", ADAPTADOR to "su adaptador OBD2", MODELO to "Android Auto")
    fun de(tipo: String, valor: String?): String? = valor?.trim()?.uppercase()?.takeIf { it.isNotEmpty() && it.any { c -> c != '0' } }
        ?.let { v -> "$tipo:" + MessageDigest.getInstance("SHA-256").digest("tablero|$tipo|$v".toByteArray()).take(12).joinToString("") { "%02x".format(it) } }
    fun tipo(h: String) = h.substringBefore(':')

    /**
     * De qué auto son estas huellas, o null si no se sabe. [conocidas] dice de quién es cada una; las que comparten dos
     * autos (dos iguales) van con null y no deciden.
     */
    fun quien(vistas: Collection<String>, conocidas: Map<String, Long?>): Long? = vistas.sortedBy { ORDEN.indexOf(tipo(it)) }.firstNotNullOfOrNull { conocidas[it] }
    /** Si esta huella contradice al auto: ya se le conoce otro chasis. */
    fun choca(vistas: Collection<String>, auto: Long, conocidas: Map<String, Long?>): Boolean {
        val v = vistas.firstOrNull { tipo(it) == CHASIS } ?: return false
        return conocidas.any { (h, a) -> a == auto && tipo(h) == CHASIS && h != v }
    }
}
