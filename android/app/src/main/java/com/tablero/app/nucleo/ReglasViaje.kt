package com.tablero.app.nucleo

object ReglasViaje {
    const val MIN_KM = 0.5
    /** Se guarda con 500 m recorridos, dure lo que dure. */
    fun seGuarda(km: Double) = km >= MIN_KM

    /** Para un viaje empezado a mano, sin Android Auto: cuánto quieto para darlo por terminado. */
    const val QUIETO = 5 * 60_000L

    /** A esta velocidad no se camina ni se corre: es un vehículo. En km/h. */
    const val DE_AUTO = 25.0
    /** Y por debajo de ésta puede ser la persona a pie. */
    const val A_PIE = 12.0
    /** Un viaje que empezó por moverse termina con este rato sin velocidad de auto: un embotellamiento o un semáforo largo duran menos. */
    const val SIN_ANDAR = 8 * 60_000L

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
