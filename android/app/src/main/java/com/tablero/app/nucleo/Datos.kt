package com.tablero.app.nucleo

import java.util.concurrent.ConcurrentHashMap

/** De dónde sale un dato. El orden de preferencia lo pone cada [Clave]. */
enum class Fuente(val nombre: String) {
    AUTO("Auto"), OBD("OBD2"), GPS("GPS del celu"), CELU("Sensor del celu"), CALCULO("Calculado")
}

private val ORDEN = listOf(Fuente.AUTO, Fuente.OBD, Fuente.GPS, Fuente.CELU, Fuente.CALCULO)

/** Qué se puede mostrar. `id` es el nombre que usan la base, el CSV y la interfaz del celu. */
enum class Clave(
    val id: String, val nombre: String, val unidad: String, val decimales: Int = 0,
    val orden: List<Fuente> = ORDEN,
) {
    VELOCIDAD("vel", "Velocidad", "km/h"),
    RPM("rpm", "RPM", "rpm"),
    TEMP_MOTOR("tempMotor", "Refrigerante", "°C"),
    TEMP_ACEITE("tempAceite", "Aceite", "°C"),
    TEMP_ADMISION("tempAdmision", "Aire de admisión", "°C"),
    TEMP_AFUERA("tempAfuera", "Temperatura exterior", "°C"),
    TEMP_CATALIZADOR("tempCat", "Catalizador", "°C"),
    TURBO("turbo", "Presión de turbo", "bar", 2),
    MAP("map", "Presión de admisión", "kPa"),
    BAROMETRO("baro", "Presión atmosférica", "kPa", 1),
    CARGA("carga", "Carga del motor", "%"),
    CARGA_ABS("cargaAbs", "Carga absoluta", "%"),
    ACELERADOR("acelerador", "Mariposa", "%"),
    PEDAL("pedal", "Pedal del acelerador", "%"),
    MAF("maf", "Caudal de aire (MAF)", "g/s", 1),
    CAUDAL("caudal", "Caudal de combustible", "L/h", 2),
    CAUDAL_MASA("caudalMasa", "Combustible inyectado", "g/s", 2),
    LAMBDA("lambda", "Mezcla (lambda)", "", 2),
    ESTADO_MEZCLA("mezcla", "Estado de la mezcla", ""),
    AJUSTE_CORTO("ajusteCorto", "Ajuste corto de mezcla", "%", 1),
    AJUSTE_LARGO("ajusteLargo", "Ajuste largo de mezcla", "%", 1),
    AVANCE("avance", "Avance de encendido", "°", 1),
    PRESION_RIEL("riel", "Presión de inyección", "bar"),
    PAR("par", "Par del motor", "%"),
    PAR_MAXIMO("parRef", "Par de referencia", "Nm"),
    ETANOL("etanol", "Etanol en la nafta", "%"),
    VOLTAJE("voltaje", "Voltaje", "V", 1),
    TIEMPO_MOTOR("tiempoMotor", "Tiempo con el motor en marcha", "s"),
    KM_BORRADO("kmBorrado", "Km desde que se borraron fallas", "km"),
    KM_FALLA("kmFalla", "Km con la luz de falla", "km"),
    NIVEL("nivel", "Combustible", "%", 0),
    /** El flotador, tal como lo da el OBD2. Lo que se muestra es [NIVEL], ya filtrado por [Tanque]. */
    NIVEL_CRUDO("nivelCrudo", "Combustible, sin filtrar", "%", 0),
    AUTONOMIA("autonomia", "Autonomía", "km", 0),
    RESERVA("reserva", "Reserva", "", 0),
    ODOMETRO("odometro", "Odómetro", "km", 0),
    RUMBO("rumbo", "Rumbo", "°", 0),
    ALTURA("altura", "Altura", "m"),
    PENDIENTE("pendiente", "Pendiente", "%", 1),
    LATITUD("lat", "Latitud", "°", 5),
    LONGITUD("lon", "Longitud", "°", 5),
    PRECISION("precision", "Precisión del GPS", "m", 0),
    PRESION_CELU("presionCelu", "Barómetro del celu", "hPa", 1),
    CONSUMO_LH("lh", "Consumo por hora", "L/h", 1),
    CONSUMO_L100("l100", "Consumo instantáneo", "L/100 km", 1);

    companion object { val porId = entries.associateBy { it.id } }
}

/** Un valor con su fuente. `vence` es cuándo deja de valer, en el reloj de [Datos.reloj]. */
class Medida(val valor: Double, val fuente: Fuente, val hora: Long, val vence: Long)

/**
 * Los datos en vivo, de todas las fuentes. Regla de oro: un dato vencido no existe.
 * `leer` devuelve null y la pantalla muestra «--»; nunca el último valor viejo.
 */
class Datos(val reloj: () -> Long) {
    private val todo = ConcurrentHashMap<Clave, ConcurrentHashMap<Fuente, Medida>>()

    /** `dura` en milisegundos. Lo que el auto avisa sólo cuando cambia va con SIEMPRE y se borra al desconectar. */
    fun poner(c: Clave, valor: Double?, f: Fuente, dura: Long) {
        if (valor == null || valor.isNaN() || valor.isInfinite()) { todo[c]?.remove(f); return }
        val t = reloj()
        val vence = if (dura == SIEMPRE) Long.MAX_VALUE else t + dura
        todo.getOrPut(c) { ConcurrentHashMap() }[f] = Medida(valor, f, t, vence)
    }

    fun leer(c: Clave): Medida? {
        val m = todo[c] ?: return null
        val t = reloj()
        for (f in c.orden) m[f]?.let { if (it.vence >= t) return it }
        return null
    }

    fun leer(c: Clave, f: Fuente): Medida? = todo[c]?.get(f)?.takeIf { it.vence >= reloj() }
    fun valor(c: Clave): Double? = leer(c)?.valor

    /** Todas las fuentes vigentes de un dato, para Diagnóstico. */
    fun fuentes(c: Clave): List<Medida> = c.orden.mapNotNull { leer(c, it) }

    fun borrar(f: Fuente) = todo.values.forEach { it.remove(f) }

    companion object { const val SIEMPRE = -1L }
}
