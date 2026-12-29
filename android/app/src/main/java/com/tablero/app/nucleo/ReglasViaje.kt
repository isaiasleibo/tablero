package com.tablero.app.nucleo

object ReglasViaje {
    const val MIN_KM = 0.5
    /** Se guarda con 500 m recorridos, dure lo que dure. */
    fun seGuarda(km: Double) = km >= MIN_KM

    /** Para un viaje empezado a mano, sin Android Auto: cuánto quieto para darlo por terminado. */
    const val QUIETO = 5 * 60_000L

    /**
     * Con Android Auto conectado el viaje nunca se cierra solo. Si se desconectó hace `desconectadoMs`, se
     * cierra a los `esperaMin` minutos aunque el celu se siga moviendo: puede ser la persona caminando.
     */
    fun termino(conectado: Boolean, desconectadoMs: Long?, esperaMin: Int, quietoMs: Long): Boolean = when {
        conectado -> false
        desconectadoMs != null -> desconectadoMs >= esperaMin * 60_000L
        else -> quietoMs >= QUIETO
    }
}
