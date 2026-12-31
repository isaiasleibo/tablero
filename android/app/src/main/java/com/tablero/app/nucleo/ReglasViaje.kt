package com.tablero.app.nucleo

/** Cómo se hizo un trayecto. En la base, el de un vehículo va vacío: así estaban todos los de antes. */
enum class Modo(val texto: String) {
    VEHICULO("En vehículo"), PIE("A pie"), BICI("En bici");
    val clave get() = if (this == VEHICULO) null else name
    companion object { fun de(s: String?) = entries.firstOrNull { it.name == s } ?: VEHICULO }
}

object ReglasViaje {
    const val MIN_KM = 0.5
    /** Se guarda con 500 m recorridos, dure lo que dure. */
    fun seGuarda(km: Double, modo: Modo = Modo.VEHICULO, pegado: Boolean = false) = km >= if (modo == Modo.VEHICULO) MIN_KM else if (pegado) MIN_PEGADO else MIN_PIE
    /** A pie o en bici, desde 300 m: menos que eso es dar vueltas por el mismo lugar. */
    const val MIN_PIE = 0.3
    /**
     * Pegada a un viaje (se bajó y siguió a pie, o llegó caminando y se subió) alcanza con mucho menos: ya se sabe que está
     * afuera. El 31/12/2026 bajaron a una playa a 80 m del auto y no quedó nada. En km (las puntas se recortan un poco), y cuánto alejarse en metros.
     */
    const val MIN_PEGADO = 0.05
    const val SALIO_PEGADO = 60.0
    /** Entre el viaje y la caminata, para que cuenten como pegados. */
    const val PEGADO = 3 * 60_000L
    /** Alejarse esto de donde estaba es haber salido. Adentro de una casa no se llega. En metros. */
    const val SALIO = 150.0
    /** Con peor precisión que ésta, un punto a pie no sirve: adentro de un edificio dibujaría garabatos. En metros. */
    const val PRECISA = 35.0
    /** A pie, quieto es no moverse más que esto: el GPS solo ya se corre un poco. En metros. */
    const val LUGAR = 50.0
    /** Cuánto camina antes de prender el GPS: ir de la cama a la cocina no es salir. */
    const val CAMINA = 60_000L
    /** Sin que Android diga qué hace: más rápido que esto, sostenido, es un vehículo. Quien corre o va en bici lo avisa Android, y se corrige. En km/h. */
    const val RODANDO = 9.0
    /** Desde esta velocidad ya no va a pie, o en bici. En km/h. */
    fun esVehiculo(modo: Modo) = if (modo == Modo.BICI) 45.0 else DE_AUTO

    /** Para un viaje empezado a mano, sin Android Auto: cuánto quieto para darlo por terminado. */
    const val QUIETO = 5 * 60_000L

    /** A esta velocidad no se camina ni se corre: es un vehículo. En km/h. */
    const val DE_AUTO = 25.0
    /** Y por debajo de ésta puede ser la persona a pie. */
    const val A_PIE = 12.0
    /** Un viaje que empezó por moverse termina con este rato sin velocidad de auto: un embotellamiento o un semáforo largo duran menos. */
    const val SIN_ANDAR = 8 * 60_000L
    /** Se bajó y camina: con esto alcanza. */
    const val BAJO = 2 * 60_000L
    /** Cuánto esperar sin velocidad de auto. Si Android avisa qué hace la persona, vale lo que eligió en Ajustes; si no, más, porque no se sabe si se bajó. */
    fun sinAndar(avisa: Boolean, camina: Boolean, espera: Int) = if (!avisa) SIN_ANDAR else if (camina) minOf(BAJO, espera * 60_000L) else espera * 60_000L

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
