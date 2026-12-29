package com.tablero.app.obd

import android.util.Log
import com.tablero.app.nucleo.Clave
import com.tablero.app.nucleo.Datos
import com.tablero.app.nucleo.Fuente
import java.io.IOException

enum class EstadoObd(val texto: String) { DESCONECTADO("Desconectado"), CONECTANDO("Conectando"), CONECTADO("Conectado") }

/**
 * Habla con el ELM327 en un hilo propio, y se reconecta solo. Sólo lectura: los únicos pedidos que
 * salen son los `AT` de configuración del adaptador y los modos 01 y 09 (ver [pedir]).
 */
class Obd(private val datos: Datos, private val apuro: () -> Boolean, private val abrir: () -> Enlace?, private val cambio: (EstadoObd, String) -> Unit) {
    @Volatile var estado = EstadoObd.DESCONECTADO; private set
    @Volatile var detalle = "Sin configurar"; private set
    @Volatile var vin: String? = null; private set
    @Volatile var combustible: String? = null; private set
    @Volatile var protocolo: String? = null; private set
    @Volatile var adaptador: String? = null; private set
    @Volatile var soportados: Set<Int> = emptySet(); private set
    /** El último nivel que dio cada centralita, en %. */
    @Volatile var niveles: Map<String, Double> = emptyMap(); private set
    /** Cada cosa que se habla, para el registro del viaje. */
    @Volatile var alAnotar: (String) -> Unit = {}
    private var hilo: Thread? = null
    @Volatile private var vivo = false
    @Volatile private var enlace: Enlace? = null

    @Synchronized fun arrancar() {
        if (vivo) return
        vivo = true
        hilo = Thread({ bucle() }, "obd").apply { start() }
    }

    @Synchronized fun parar() {
        vivo = false
        hilo?.interrupt()
        runCatching { enlace?.close() }
        hilo = null
        poner(EstadoObd.DESCONECTADO, "Apagado")
    }

    /** Vuelve a probar ya, sin esperar el próximo intento. */
    fun reintentar() { fallas = 0; synchronized(espera) { pronto = true; espera.notifyAll() } }
    /** Si el pedido llega en medio de un intento, vale para el que sigue. */
    private var pronto = false
    @Volatile private var fallas = 0
    private val espera = Object()

    private fun poner(e: EstadoObd, d: String) {
        if (e != EstadoObd.CONECTADO) datos.borrar(Fuente.OBD)
        if (e == estado && d == detalle) return
        estado = e; detalle = d
        cambio(e, d)
    }

    private fun bucle() {
        val yo = Thread.currentThread()
        while (vivo && hilo === yo) {
            try {
                poner(EstadoObd.CONECTANDO, "Buscando el adaptador")
                val e = abrir()
                if (e == null) { poner(EstadoObd.DESCONECTADO, "Falta elegir el adaptador o el permiso de Bluetooth"); dormir(20_000); continue }
                enlace = e
                e.use {
                    preparar(it)
                    fallas = 0
                    poner(EstadoObd.CONECTADO, adaptador ?: "ELM327")
                    leer(it, yo)
                }
            } catch (_: InterruptedException) {
            } catch (x: Exception) {
                Log.i("Obd", "Sin conexión: ${x.message}"); anotar("--", "corte: ${x.message}", System.nanoTime())
                if (hilo === yo && vivo) poner(EstadoObd.DESCONECTADO, x.message?.takeIf { x is SinAuto || "adaptador" in it } ?: "No se encuentra el adaptador")
            } finally { enlace = null }
            if (!vivo || hilo !== yo) break
            fallas++
            // Sin nadie mirando ni señales del auto, buscar seguido sólo gasta batería: al conectarse el auto se reintenta enseguida.
            val pausa = if (apuro()) longArrayOf(2000, 4000, 8000, 15000, 25000)[(fallas - 1).coerceAtMost(4)] else if (fallas < 3) 15_000L else 180_000L
            try { dormir(pausa) } catch (_: InterruptedException) {}
        }
    }

    private fun dormir(ms: Long) = synchronized(espera) { if (!pronto) espera.wait(ms); pronto = false }

    private val lineas = ArrayDeque<String>()
    private val primeras = ArrayList<String>()
    /** Guarda el arranque entero y lo último que se habló: con eso se ve qué falla sin tener la camioneta. */
    private fun anotar(c: String, r: String, t: Long) = synchronized(lineas) {
        val l = "$c → $r (${(System.nanoTime() - t) / 1_000_000} ms)"
        alAnotar(l)
        if (primeras.size < 200) primeras += l else { lineas.addLast(l); while (lineas.size > 60) lineas.removeFirst() }
        Unit
    }
    fun registro(): String = synchronized(lineas) { "Estado: ${estado.texto} · $detalle\nAdaptador: $adaptador · $protocolo\nPID: ${soportados.sorted().joinToString(" ") { "%02X".format(it) }}\n\n" + (primeras + (if (lineas.isEmpty()) emptyList() else listOf("…")) + lineas).joinToString("\n") }
    /** Cómo va la conexión: se ve en la pantalla y queda en el registro. */
    fun cuenta(t: String) { anotar("··", t, System.nanoTime()); if (estado != EstadoObd.CONECTADO) detalle = t }
    fun olvidarRegistro() = synchronized(lineas) { lineas.clear(); primeras.clear() }

    private class SinAuto : IOException("El adaptador anda, pero el auto no contesta. ¿Está en contacto?")

    private fun pedir(e: Enlace, c: String, ms: Long = 2500): String {
        // El candado de «sólo lectura»: cualquier otra cosa no sale nunca.
        require(c.startsWith("AT") || c.startsWith("01") || c.startsWith("09")) { "Pedido no permitido: $c" }
        val t = System.nanoTime()
        return try {
            e.pedir(c, ms).also { anotar(c, if (c == "0902") "(VIN)" else it.replace('\r', ' ').replace('\n', ' ').trim(), t) }
        } catch (x: Exception) { anotar(c, "✗ ${x.message}", t); throw x }
    }

    private fun preparar(e: Enlace) {
        adaptador = pedir(e, "ATZ", 4000).lines().map { it.trim() }.firstOrNull { "ELM" in it.uppercase() || "OBD" in it.uppercase() } ?: "ELM327"
        for (c in BASE) pedir(e, c)
        poner(EstadoObd.CONECTANDO, "Hablando con el auto")
        // El voltaje lo mide el adaptador solo: por encima de 13 el motor está en marcha.
        val voltaje = runCatching { Respuesta.voltaje(pedir(e, "ATRV")) }.getOrNull()
        var r = ""
        val orden = queProbar(voltaje)
        for ((n, x) in orden.withIndex()) {
            cuenta("Probando cómo habla el auto: ${n + 1} de ${orden.size} (${x.nombre})")
            try {
                for (c in x.antes) pedir(e, c)
                r = pedir(e, "0100", x.espera)
                if (Respuesta.soportados(r, 0).isNotEmpty()) { preferida = FORMAS.indexOf(x); break }
            } catch (y: IOException) {
                // Quedó buscando: cualquier comando lo interrumpe, y el segundo lo deja en orden.
                if (runCatching { pedir(e, "ATI", 4000) }.isFailure && runCatching { pedir(e, "ATI", 4000) }.isFailure) throw y
                runCatching { pedir(e, "ATI") }
            }
            r = ""
        }
        if (r.isNotEmpty()) apagado = 0 else apagado++
        if (r.isNotEmpty()) pedir(e, "ATST64")
        val s = HashSet(Respuesta.soportados(r, 0))
        if (s.isEmpty()) throw SinAuto()
        var base = 0x20
        while (base in s && base <= 0xC0) { s += Respuesta.soportados(pedir(e, "01%02X".format(base)), base); base += 0x20 }
        soportados = s
        protocolo = pedir(e, "ATDP").trim().removePrefix("AUTO,").trim().ifEmpty { null }
        vin = runCatching { Respuesta.vin(pedir(e, "0902", 4000)) }.getOrNull()
        combustible = if (0x51 in s) Respuesta.datos(pedir(e, "0151"), 1, 0x51).firstOrNull()?.firstOrNull()?.let { Pids.combustible(it) } else null
    }

    /**
     * Si ya se sabe cómo habla este auto, se prueba sólo eso: que no conteste quiere decir que está apagado. Probar todo
     * termina en el modo automático, que deja al adaptador 45 segundos sin contestar, y a veces colgado: en la Rampage se
     * perdía el comienzo después de cada parada. Las otras formas vuelven con el motor en marcha, o cada tanto.
     */
    private var apagado = 0
    private fun queProbar(voltaje: Double?): List<Forma> {
        val x = FORMAS.getOrNull(preferida) ?: return FORMAS
        val otras = FORMAS.filterIndexed { k, _ -> k != preferida }
        return listOf(x) + if ((voltaje ?: 0.0) > 13.2) otras else if (apagado % 8 == 7) otras.filter { it.espera <= 8000 } else emptyList()
    }

    /**
     * Una sola vez, y con la conexión ya andando, todo lo que el auto dice que tiene y la app no usa, con la centralita que lo contesta:
     * queda en el registro, por si hay un dato mejor. Son los mismos pedidos de lectura de siempre (modo 01).
     */
    private var recorrido = false
    private fun recorrer(e: Enlace) {
        // Antes de empezar: si algún pedido cuelga al adaptador, al reconectar no se repite.
        recorrido = true
        cuenta("Una vuelta por todo lo que ofrece el auto")
        try { pedir(e, "ATH1"); for (p in soportados.sorted()) if (p % 0x20 != 0) pedir(e, "01%02X".format(p)) } catch (x: IOException) { runCatching { pedir(e, "ATI") } } finally { pedir(e, "ATH0") }
    }

    /** Una forma de hablar con el auto: los comandos que la preparan y cuánto esperar la primera respuesta. */
    private class Forma(val nombre: String, val antes: List<String>, val espera: Long)
    /** La que anduvo la última vez va primero. */
    @Volatile var preferida = -1

    private fun leer(e: Enlace, yo: Thread) {
        val mios = Pids.lista.filter { it.codigo in soportados }
        // Con el caudal informado no hace falta pedir lo que se usa para estimarlo.
        val directo = 0x5E in soportados || 0x9D in soportados
        val (rapidos, lentos) = mios.partition { it.rapido && !(directo && it.codigo in listOf(0x10, 0x44, 0x03)) }
        var i = 0; var mudo = 0; var tNivel = 0L; niveles = emptyMap(); val desde = System.nanoTime()
        while (vivo && hilo === yo) {
            val inicio = System.nanoTime()
            var hubo = false
            for (p in rapidos) hubo = medir(e, p, 3000) || hubo
            for (k in 0 until 2) if (lentos.isNotEmpty()) hubo = medir(e, lentos[i++ % lentos.size], 45_000) || hubo
            if (0x2F in soportados && System.nanoTime() - tNivel > 1_500_000_000) { tNivel = System.nanoTime(); medirNivel(e) }
            if (0x42 !in soportados && i % 10 < 2) datos.poner(Clave.VOLTAJE, Respuesta.voltaje(pedir(e, "ATRV")), Fuente.OBD, 45_000)
            turbo()
            if (!recorrido && System.nanoTime() - desde > 40_000_000_000) recorrer(e)
            mudo = if (hubo) 0 else mudo + 1
            if (mudo >= 4) throw SinAuto()
            val falta = 250 - (System.nanoTime() - inicio) / 1_000_000
            if (falta > 0) Thread.sleep(falta)
        }
    }

    private fun medir(e: Enlace, p: Pid, dura: Long): Boolean {
        val d = Respuesta.datos(pedir(e, p.pedido), 1, p.codigo).firstOrNull { it.size >= p.bytes } ?: return false
        datos.poner(p.clave, p.leer(d), Fuente.OBD, dura)
        return true
    }

    private var conEncabezados = true
    /**
     * El nivel se pide seguido, porque hay que filtrarlo, y con los encabezados prendidos, para saber qué centralita
     * lo dice: en la Rampage contestan dos. Vale siempre la del motor; si no lo da, la primera que lo dio.
     */
    private fun medirNivel(e: Enlace) {
        var m = emptyMap<String, Double>()
        if (conEncabezados) {
            pedir(e, "ATH1")
            val r = try { pedir(e, "012F") } finally { pedir(e, "ATH0") }
            m = Respuesta.porCentralita(r, 1, 0x2F).mapValues { it.value[0] * 100.0 / 255 }
            // Hay clones que no los muestran bien: se vuelve al modo de siempre.
            if (m.isEmpty() && !Respuesta.esError(r)) conEncabezados = false
        }
        if (!conEncabezados) Respuesta.datos(pedir(e, "012F"), 1, 0x2F).firstOrNull { it.isNotEmpty() }?.let { m = mapOf("?" to it[0] * 100.0 / 255) }
        if (m.isEmpty()) return
        niveles = niveles + m
        val cual = listOf("10", "7E8").firstOrNull { it in niveles } ?: niveles.keys.first()
        m[cual]?.let { datos.poner(Clave.NIVEL_CRUDO, it, Fuente.OBD, 45_000) }
    }

    /** El turbo no tiene un dato propio: es la presión de admisión menos la de afuera. */
    private fun turbo() {
        val m = datos.leer(Clave.MAP, Fuente.OBD) ?: return
        val afuera = datos.leer(Clave.BAROMETRO, Fuente.OBD)?.valor ?: datos.leer(Clave.PRESION_CELU)?.valor?.div(10) ?: return
        datos.poner(Clave.TURBO, (m.valor - afuera) / 100, Fuente.OBD, 3000)
    }

    private companion object {
        val BASE = listOf("ATE0", "ATL0", "ATS0", "ATH0", "ATAT1", "ATSTFF")
        /**
         * El modo automático de los clones tarda mucho o se cuelga, así que va al final. Fiat y las marcas del grupo
         * suelen usar CAN de 29 bits. Las que dicen «motor» le preguntan sólo a esa centralita, por si la general no contesta.
         */
        val FORMAS = listOf(
            Forma("CAN 29 bits", listOf("ATSP7"), 8000), Forma("CAN 11 bits", listOf("ATSP6"), 8000),
            Forma("CAN 11, motor", listOf("ATSP6", "ATSH7E0"), 8000), Forma("CAN 29, motor", listOf("ATSP7", "ATCP18", "ATSHDA10F1"), 8000),
            Forma("automático", listOf("ATD") + BASE + "ATSP0", 45_000),
            Forma("CAN 11 lento", listOf("ATSP8"), 8000), Forma("CAN 29 lento", listOf("ATSP9"), 8000),
        )
    }
}
