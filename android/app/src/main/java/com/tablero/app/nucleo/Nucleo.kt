package com.tablero.app.nucleo

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.os.*
import androidx.car.app.connection.CarConnection
import com.tablero.app.datos.*
import com.tablero.app.obd.*
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.roundToInt

/** El viaje que se está grabando. */
class Viaje(val id: Long, val inicio: Long, val auto: Long, @Volatile var simulado: Boolean) {
    var km = 0.0; var segMov = 0.0; var velMax = 0.0
    var ultimoMov = inicio
    var kmObd = 0.0; var litrosObd = 0.0
    val desnivel = Desnivel()

    /** La foto del viaje al desconectar Android Auto: hora, km, segundos en movimiento, máxima y desnivel. */
    @Volatile var corte: List<Double?>? = null
    fun fotografiar(ahora: Long) = listOf(ahora.toDouble(), km, segMov, velMax, desnivel.min, desnivel.max, desnivel.subida, desnivel.bajada, kmObd, litrosObd).also { corte = it }
    fun volverAlCorte(): Long? {
        val c = corte ?: return null
        km = c[1] ?: km; segMov = c[2] ?: segMov; velMax = c[3] ?: velMax
        desnivel.restaurar(c[4], c[5], c[6] ?: 0.0, c[7] ?: 0.0)
        kmObd = c.getOrNull(8) ?: kmObd; litrosObd = c.getOrNull(9) ?: litrosObd
        return c[0]?.toLong()
    }
    /** El recorrido para dibujar en el auto: lat y lon, un punto cada 15 m, y con menos detalle si se hace muy largo. */
    @Volatile var traza: List<DoubleArray> = emptyList()
    private var cada = 15f
    fun borrarTraza() { traza = emptyList(); cada = 15f }
    fun trazar(lat: Double, lon: Double) {
        val u = traza.lastOrNull(); val r = FloatArray(1)
        if (u != null) { android.location.Location.distanceBetween(u[0], u[1], lat, lon, r); if (r[0] < cada) return }
        var n = traza + doubleArrayOf(lat, lon)
        if (n.size > 1500) { n = n.filterIndexed { i, _ -> i % 2 == 0 }; cada *= 2 }
        traza = n
    }
}

/**
 * El corazón: junta los datos una vez por segundo, calcula y graba. Vive en el proceso, no en una
 * pantalla: el celu, el auto y la notificación muestran lo mismo porque lo leen de acá.
 */
@SuppressLint("StaticFieldLeak")
object Nucleo {
    lateinit var ctx: Context; private set
    lateinit var ajustes: Ajustes; private set
    lateinit var base: Base; private set
    lateinit var sensores: Sensores; private set
    lateinit var obd: Obd; private set
    val datos = Datos { SystemClock.elapsedRealtime() }
    val altimetro = Altimetro()
    private val hilo = HandlerThread("nucleo").apply { start() }
    val h = Handler(hilo.looper)
    private var listo = false

    @Volatile var viaje: Viaje? = null; private set
    @Volatile var auto: Auto? = null; private set
    /** Lo que Android Auto dice del auto conectado, y si hay una sesión abierta. */
    @Volatile var autoConectado = false; private set
    /** Android Auto conectado, aunque Tablero no esté abierta. Lo avisa el sistema. */
    @Volatile private var proyectando = false
    val conectado get() = (proyectando || autoConectado) && !mudo
    /** El auto mandaba su ubicación y dejó de hacerlo hace rato: se apagó, aunque Android Auto no lo haya avisado. */
    @Volatile private var mudo = false
    private var oido = 0L
    private var sondaSirve = false
    private var sondaNo = 0
    private var autoDesde = 0L
    /** Recién conectado: conviene esperar a ver si el auto comparte su ubicación antes de usar la del celu para la altura. */
    val autoRecien get() = autoConectado && SystemClock.elapsedRealtime() - autoDesde < 10_000
    @Volatile var modeloAuto: String? = null
    @Volatile var marcaAuto: String? = null
    @Volatile var anioAuto: Int? = null
    @Volatile var combustibleAuto: String? = null
    @Volatile var emulador = false; private set
    /** Los emuladores de la PC avisan «hay OBD2» con el sensor de la tarjeta de peaje, que la app no usa para otra cosa. */
    @Volatile private var peaje = false
    fun tarjetaPeaje(puesta: Boolean) = h.post { if (peaje != puesta) { peaje = puesta; if (emulador) reiniciarObd() } }
    /** Si hay un OBD2 con el que hablar. En un emulador, sólo el simulado; en un auto de verdad, sólo el adaptador elegido. */
    val hayObd get() = if (emulador) peaje else ajustes.obdEquipo != null
    /** El último aviso para mostrar (por ejemplo, que no se guardó el viaje). */
    @Volatile var aviso: Pair<Long, String>? = null; private set
    val alAvisar = CopyOnWriteArraySet<(String) -> Unit>()

    private val mirando: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private var paradoAMano = false
    private var terminoSolo = false
    private var sueltoDesde = 0L
    private var tAnterior = 0L
    private var pendientes = ArrayList<Punto>()
    private var ultimoPunto = 0L
    private val lugares = Lugares { a, b, c, d -> FloatArray(1).also { android.location.Location.distanceBetween(a, b, c, d, it) }[0].toDouble() }
    private var andKm = 0.0; private var andKmObd = 0.0; private var andLitros = 0.0; private var tAndado = 0L
    private var kmTotal = 0.0
    private var porNivel = PorNivel()
    private var recarga = Recarga()
    var tanque = Tanque(); private set
    /** Cuándo llegó el último nivel, para saber si el auto estuvo apagado. */
    const val PAUSA = 30_000L
    private var tSalto = 0L
    private var tNivel = 0L; private var trasPausa = false; private var parado = 0.0
    /** Cuánto corregir el consumo estimado, según las cargas a tanque lleno. */
    @Volatile var factor = 1.0; private set
    val desnivelVivo = Desnivel()

    /** Cuántos milisegundos faltan para que el viaje se cierre solo, si Android Auto está desconectado. */
    fun faltaParaCerrar(): Long? = viaje?.corte?.get(0)?.let { (it.toLong() + ajustes.espera * 60_000L - System.currentTimeMillis()).coerceAtLeast(0) }

    /** Ya resuelto, para que todas las pantallas digan lo mismo. */
    @Volatile var promedio: Consumo? = null; private set         // L/100 km
    @Volatile private var cargasCache: Consumo? = null
    /** Ahora mismo, en L/h. Sólo con el OBD2. */
    @Volatile var instantaneo: Consumo? = null; private set
    @Volatile private var historicoObd: Consumo? = null
    @Volatile var precioLitro: Double? = null; private set

    /** La última hora de lo que se grafica, una muestra por segundo. */
    val GRAFICABLES = listOf(Clave.VELOCIDAD, Clave.ALTURA, Clave.PENDIENTE, Clave.NIVEL)
    const val MUESTRAS = 3600
    val RANGOS = listOf(60, 300, 600, 1800, 3600)
    private val series = GRAFICABLES.associateWith { ArrayDeque<Double?>() }
    private var tomadas = 0L
    private var tMuestra = 0L
    private var tControl = 0L

    /** Pasa al rango que sigue: el mismo para todos los gráficos, del auto y del celu. */
    fun otroRango() { ajustes.rango = RANGOS[(RANGOS.indexOf(ajustes.rango) + 1) % RANGOS.size] }
    fun textoRango() = ajustes.rango.let { if (it >= 3600) "1 hora" else "${it / 60} min" }

    /**
     * Los últimos segundos del rango elegido, resumidos en pocos puntos. Siempre ocupa el rango entero: lo que
     * todavía no se midió va en null, así todos los gráficos muestran el mismo tiempo.
     */
    fun serie(c: Clave): List<Double?> = synchronized(series) {
        // Cambia una vez por segundo: durante una animación no se vuelve a calcular en cada cuadro.
        val clave = tomadas * 10_000 + ajustes.rango
        hechas[c]?.let { if (it.first == clave) return it.second }
        calcular(c).also { hechas[c] = clave to it }
    }
    private val hechas = HashMap<Clave, Pair<Long, List<Double?>>>()
    private fun calcular(c: Clave): List<Double?> {
        val s = series[c] ?: return emptyList()
        val seg = ajustes.rango; val puntos = minOf(240, seg)
        val b = seg.toDouble() / puntos; val primera = tomadas - s.size
        // Los grupos quedan fijos en el tiempo: si no, la curva temblaría al correrse.
        val ultimo = kotlin.math.floor((tomadas - 1) / b).toLong()
        return List(puntos) { k ->
            val g = ultimo - puntos + 1 + k
            var suma = 0.0; var n = 0
            var i = kotlin.math.ceil(g * b).toLong(); val fin = kotlin.math.ceil((g + 1) * b).toLong()
            while (i < fin) { val v = (i - primera).takeIf { it >= 0 && it < s.size }?.let { s[it.toInt()] }; if (v != null) { suma += v; n++ }; i++ }
            if (n == 0) null else suma / n
        }
    }

    val simulado get() = emulador
    private val claveNivel get() = if (simulado) "prueba" else "${auto?.id}"

    @Synchronized fun iniciar(c: Context) {
        if (listo) return
        listo = true
        ctx = c.applicationContext
        // Si algo falla, se vuelve a levantar a los 3 segundos y el viaje sigue donde estaba.
        val deAntes = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e -> Registro.caida(e); runCatching { if (hacenFalta()) Vigia.programar(ctx, 3000) }; deAntes?.uncaughtException(t, e) }
        ajustes = Ajustes(ctx); base = Base(ctx); Registro.iniciar(ctx)
        com.tablero.app.auto.ServicioTactil.acomodar(ctx)
        // Hasta la 2.1 el nivel del OBD2 se usaba crudo: lo que se dedujo con él no sirve.
        if (!ajustes.p.getBoolean("nivelFiltrado", false)) ajustes.p.edit().apply { ajustes.p.all.keys.filter { it.startsWith("nivel/") || it.startsWith("antes/") || it == "recarga" }.forEach { remove(it) }; putBoolean("nivelFiltrado", true) }.apply()
        sensores = Sensores(ctx, datos, h, altimetro)
        altimetro.correccion = ajustes.correccionAltura
        obd = Obd(datos, { mirando.isNotEmpty() || viaje != null }, ::abrirObd, ::cambioObd)
        obd.preferida = ajustes.p.getInt("obdForma", -1); obd.alAnotar = Registro::lineaObd
        h.post {
            auto = base.autos().let { l -> l.firstOrNull { it.id == ajustes.autoActivo } ?: l.firstOrNull() }
            arreglar()
            leerNiveles()
            recalcularCargas()
            retomar()
            tAnterior = SystemClock.elapsedRealtime()
            h.postDelayed(latido, 1000)
            acomodar()
        }
        Handler(Looper.getMainLooper()).post {
            runCatching { CarConnection(ctx).type.observeForever { t -> h.post { Registro.evento("Android Auto avisa: $t (2 es conectado)"); if (t == CarConnection.CONNECTION_TYPE_PROJECTION) { cambioConexion { proyectando = true; mudo = false; oido = 0 }; if (ajustes.tactil) com.tablero.app.auto.Sentidos.prender(ctx) } else if (proyectando) cortado() } } }
                .onFailure { android.util.Log.w("Nucleo", "Sin aviso de conexión de Android Auto", it) }
        }
    }

    /** Se fue el auto: también se da por terminada la sesión, que con un apagado de golpe puede quedar colgada. */
    private fun cortado() {
        cambioConexion { proyectando = false; autoConectado = false; mudo = false }
        oido = 0; sondaNo = 0; mirando -= "auto"; datos.borrar(Fuente.AUTO)
        com.tablero.app.auto.Sentidos.apagar()
        if (ajustes.tactil) { modeloAuto = null; marcaAuto = null; anioAuto = null; ponerEmulador(false); peaje = false }
        acomodar()
    }
    /** Lo avisa [com.tablero.app.auto.Sentidos]: con la interfaz táctil no llega la ubicación del auto, que es como se notaba antes. */
    fun seFueElAuto() = h.post { Registro.evento("La conexión con el auto se cortó"); if (proyectando) cortado() }

    /** Llegó algo del auto: está. */
    fun oirAuto() { oido = SystemClock.elapsedRealtime(); if (mudo) { if (autoConectado) mirando += "auto"; cambioConexion { mudo = false } } }

    /**
     * Cada 15 segundos se controla que siga conectado de verdad, sin confiar sólo en el aviso (en la Rampage, al
     * apagarla, no llegó). Se le pregunta a Android Auto, y se mira si el auto dejó de mandar su ubicación.
     */
    private fun controlarConexion(t: Long) {
        if (!proyectando && !autoConectado) return
        val estado = runCatching {
            ctx.contentResolver.query(android.net.Uri.parse("content://androidx.car.app.connection"), arrayOf("CarConnectionState"), null, null, null)
                .use { c -> if (c != null && c.moveToNext()) c.getColumnIndex("CarConnectionState").let { if (it >= 0) c.getInt(it) else 0 } else 0 }
        }.getOrNull()
        if (estado != decia) { decia = estado; Registro.evento("Al preguntarle a Android Auto contesta $estado (2 es conectado)") }
        if (estado == CarConnection.CONNECTION_TYPE_PROJECTION) { sondaSirve = true; sondaNo = 0 }
        // Dos veces seguidas, para no cortar por una respuesta suelta.
        else if (estado != null && sondaSirve && ++sondaNo >= 2) return cortado()
        if (!mudo && oido > 0 && t - oido > 120_000) { mirando -= "auto"; datos.borrar(Fuente.AUTO); cambioConexion { mudo = true } }
    }

    /** Aplica un cambio de conexión y, si de verdad cambió, saca o borra la foto del viaje. */
    private fun cambioConexion(aplicar: () -> Unit) {
        val antes = conectado
        aplicar()
        val v = viaje
        if (conectado) {
            // Se volvió a conectar a tiempo: es el mismo viaje.
            v?.corte = null; ajustes.corte = null
            // Cada conexión nueva graba, aunque en la anterior se haya frenado a mano. Un microcorte no cuenta como nueva.
            if (!antes) { if (obd.estado != EstadoObd.CONECTADO) obd.reintentar(); terminoSolo = false; if (SystemClock.elapsedRealtime() - sueltoDesde > 8_000) paradoAMano = false }
        } else if (antes) { sueltoDesde = SystemClock.elapsedRealtime(); if (v != null) guardarCorte(v) }
        if (antes != conectado) { Registro.evento("Android Auto ${if (conectado) "conectado" else "desconectado"}"); acomodar(); Servicio.actualizar() }
    }
    private fun guardarCorte(v: Viaje) { ajustes.corte = "${v.id};" + v.fotografiar(System.currentTimeMillis()).joinToString(";") }

    /* ---------- quién lo necesita prendido ---------- */

    fun mirar(quien: String, si: Boolean) = h.post {
        if (si) { mirando += quien; if (obd.estado != EstadoObd.CONECTADO) obd.reintentar() } else mirando -= quien
        acomodar()
    }

    private val despierto by lazy { ctx.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tablero:viaje").apply { setReferenceCounted(false) } }

    /** Si tiene que seguir viva: hay un viaje, está el auto, o se está esperando a Android Auto (sin GPS, para no gastar). */
    fun hacenFalta() = viaje != null || autoConectado || (ajustes.asistente && ajustes.iniciarAuto)

    /** Prende y apaga lo que haga falta: el GPS y el servicio. */
    fun acomodar() = h.post {
        sensores.prender(mirando.isNotEmpty() || viaje != null)
        // El OBD2 se busca sólo con el auto, un viaje o la app a la vista: todo el día gastaría batería.
        if (hayObd && (viaje != null || conectado || mirando.isNotEmpty())) obd.arrancar() else obd.parar()
        if (hacenFalta()) { Servicio.prender(ctx); Vigia.programar(ctx) } else { Servicio.apagar(ctx); Vigia.apagar(ctx) }
        // Grabando, el procesador no se duerme con la pantalla apagada.
        if (viaje != null) { if (!despierto.isHeld) despierto.acquire() } else if (despierto.isHeld) despierto.release()
    }

    fun reiniciarObd() = h.post { obd.parar(); obd.olvidarRegistro(); acomodar() }

    private fun abrirObd(): Enlace? {
        if (emulador) return if (peaje) Simulador(datos) { emulador && peaje } else null
        val mac = ajustes.obdEquipo ?: return null
        if (mac == "wifi") return EnlaceWifi(ctx)
        if (Build.VERSION.SDK_INT >= 31 && ctx.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) return null
        val a = ctx.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter ?: return null
        if (!a.isEnabled) throw java.io.IOException("El Bluetooth está apagado: el adaptador no se puede buscar")
        val e = a.getRemoteDevice(mac)
        // Mientras el celu busca equipos, casi ningún adaptador acepta la conexión.
        runCatching { if (a.isDiscovering) { a.cancelDiscovery(); Thread.sleep(500) } }
        val tipo = when (e.type) { 1 -> "clásico"; 2 -> "bajo consumo"; 3 -> "los dos"; else -> "desconocido" }
        obd.cuenta("Equipo: ${ajustes.obdNombre} · Bluetooth $tipo · ${if (e.bondState == 12) "vinculado" else "sin vincular"}")
        if (ajustes.obdBle || e.type == 2) return EnlaceBle(ctx, e)
        return try { EnlaceClasico(e) { obd.cuenta(it) } } catch (x: java.io.IOException) {
            if (e.type != 3) throw x
            obd.cuenta("Probando por bajo consumo"); EnlaceBle(ctx, e)
        }
    }

    private var huboObd = false
    private fun cambioObd(e: EstadoObd, detalle: String) {
        Registro.evento("OBD2 ${e.texto.lowercase()}: $detalle")
        h.post {
            if (e == EstadoObd.CONECTADO) { huboObd = true; if (!emulador) ajustes.p.edit().putInt("obdForma", obd.preferida).apply() }
            else if (huboObd && e == EstadoObd.DESCONECTADO) { huboObd = false; if (viaje != null && detalle != "Apagado") avisar("Se cortó el OBD2. Sigo grabando sin él.") }
        }
    }

    fun avisar(t: String) { Registro.evento("Aviso: $t"); aviso = System.currentTimeMillis() to t; alAvisar.forEach { it(t) } }

    /* ---------- el auto ---------- */

    fun sesionAuto(si: Boolean) = h.post {
        cambioConexion { autoConectado = si; if (si) mudo = false }
        oido = 0
        autoDesde = SystemClock.elapsedRealtime()
        if (si) mirando += "auto" else {
            mirando -= "auto"; datos.borrar(Fuente.AUTO)
            modeloAuto = null; marcaAuto = null; anioAuto = null; combustibleAuto = null; ponerEmulador(false); peaje = false
        }
        acomodar()
    }

    private fun ponerEmulador(si: Boolean) { if (emulador == si) return; emulador = si; leerNiveles()
        reiniciarObd()
        // El viaje pudo empezar antes de saber que era un emulador.
        viaje?.takeIf { si && !it.simulado }?.let { it.simulado = true; base.actualizarViaje(it.id, ContentValues().apply { put("simulado", 1) }) }
    }

    fun datosDelAuto(marca: String?, modelo: String?, anio: Int?) = h.post {
        marcaAuto = marca; modeloAuto = modelo; anioAuto = anio
        val t = "$marca $modelo".lowercase()
        ponerEmulador("head unit" in t || "de test" in t)
        reconocerAuto()
    }

    /** Si el auto se identifica, se elige solo su perfil. */
    private fun reconocerAuto() {
        if (simulado) return
        val otro = base.autos().filter { modeloAuto != null && it.modelo.equals(modeloAuto, true) && it.marca.equals(marcaAuto, true) }.singleOrNull()
        if (otro != null && otro.id != auto?.id && viaje == null) elegirAuto(otro.id)
    }

    fun elegirAuto(id: Long) { ajustes.autoActivo = id; releerAuto() }
    fun releerAuto() {
        val l = base.autos()
        auto = l.firstOrNull { it.id == ajustes.autoActivo } ?: l.firstOrNull()
        leerNiveles()
        recalcularCargas()
    }
    private fun leerNiveles() { porNivel = ajustes.nivel(claveNivel); recarga = Recarga(ajustes.nivelAntes(claveNivel)); tanque = ajustes.tanque(claveNivel); tNivel = 0 }

    private fun arreglar() {
        val a = auto ?: return; if (ajustes.p.getBoolean("arreglo283", false)) return
        ajustes.p.edit().putBoolean("arreglo283", true).apply()
        runCatching { Arreglo.delViajeConCarga(base, a, ajustes, claveNivel, Registro::datosDe) }.onFailure { android.util.Log.e("Nucleo", "No se pudo arreglar el viaje", it) }
            .getOrNull()?.let { ajustes.recarga = it; com.tablero.app.AvisoCarga.mostrar(ctx, it) }
    }

    private fun detectada(a: Auto, x: Cargado) {
        ajustes.guardarAntes(claveNivel, recarga.antes); Registro.evento("Carga: de ${x.antes.roundToInt()} a ${x.despues.roundToInt()} %, unos ${x.litros.roundToInt()} litros")
        // Si ya la anotó por su cuenta, no se pregunta.
        if (!ajustes.avisarCarga || base.cargas(a.id).any { kotlin.math.abs(it.hora - x.hora) < 90 * 60_000L }) return
        val y = ajustes.recarga?.seguida(x) ?: x
        ajustes.recarga = y
        com.tablero.app.AvisoCarga.mostrar(ctx, y)
    }

    fun descartarRecarga() { ajustes.recarga = null; com.tablero.app.AvisoCarga.sacar(ctx) }

    fun recalcularCargas() { leerCargas(); com.tablero.app.WidgetCarga.actualizar(ctx) }
    private fun leerCargas() {
        val a = auto ?: run { cargasCache = null; historicoObd = null; precioLitro = null; return }
        val cs = base.cargas(a.id)
        val and = { d: Long, x: Long -> base.andado(a.id, d, x) }
        val tr = Cargas.tramos(cs, and)
        cargasCache = Cargas.promedio(tr)
        historicoObd = base.medido(a.id, System.currentTimeMillis() - 60L * 86400_000).takeIf { it.first >= 20 && it.second > 0 }?.let { Consumo(it.second / it.first * 100 * factor, "Lo medido con el OBD2", false) }
        precioLitro = cs.firstOrNull { it.precio != null && it.litros > 0 }?.let { it.precio!! / it.litros }
        factor = Cargas.correccion(tr) { d, x -> base.medido(a.id, d, x) }
    }

    /* ---------- grabar ---------- */

    fun empezar(alTerminar: (() -> Unit)? = null) = h.post { abrir(); alTerminar?.invoke() }
    fun detener(alTerminar: ((Boolean) -> Unit)? = null) = h.post {
        val g = cerrar(aMano = true)
        alTerminar?.invoke(g)
    }

    private fun abrir() {
        if (viaje != null) return
        val a = auto ?: run { val id = base.guardarAuto(null, ContentValues()); elegirAuto(id); auto!! }
        val t = System.currentTimeMillis()
        viaje = Viaje(base.abrirViaje(a.id, t, simulado), t, a.id, simulado)
        Registro.abrir(viaje!!.id, obd.registro())
        paradoAMano = false; terminoSolo = false; ultimoPunto = 0; lugares.olvidar(); sensores.ultimoRumbo = null
        acomodar(); Servicio.actualizar()
    }

    /** Devuelve si se guardó. */
    private fun cerrar(aMano: Boolean): Boolean {
        val v = viaje ?: return false
        bajarPuntos()
        // Si terminó solo, lo que pasó después de desconectar (o los minutos quietos del final) no es parte del viaje.
        val fin = if (aMano) System.currentTimeMillis() else v.volverAlCorte() ?: v.ultimoMov
        ajustes.corte = null
        viaje = null
        if (aMano) paradoAMano = true else terminoSolo = true
        Registro.evento("Fin del viaje, ${if (aMano) "a mano" else "solo"}"); Registro.cerrar()
        val guarda = ReglasViaje.seGuarda(v.km)
        if (guarda) {
            base.borrarPuntosDesde(v.id, fin)
            base.actualizarViaje(v.id, resumen(v).apply { put("fin", fin) }); base.buscarParadas(v.id)
        } else {
            base.borrarViaje(v.id); Registro.borrar(v.id)
            avisar("No se guardó: hiciste menos de 500 m")
        }
        bajarAndado(); recalcularCargas()
        acomodar(); Servicio.actualizar()
        return guarda
    }

    private fun resumen(v: Viaje) = ContentValues().apply {
        put("km", v.km); put("segMov", v.segMov); put("velMax", v.velMax); put("kmObd", v.kmObd); put("litrosObd", v.litrosObd)
        put("altMin", v.desnivel.min); put("altMax", v.desnivel.max); put("subida", v.desnivel.subida); put("bajada", v.desnivel.bajada)
        val c = consumoViaje(v)
        put("litros", c?.valor); put("medido", if (c?.medido == true) 1 else 0); put("fuente", c?.fuente); put("precio", precioLitro)
    }

    /** Litros del viaje: lo que contó el OBD2 y, en la parte sin él, los km por el promedio. */
    fun consumoViaje(v: Viaje): Consumo? {
        val resto = (v.km - v.kmObd).coerceAtLeast(0.0)
        if (v.litrosObd > 0 && resto < 0.1 + v.km * 0.03) return Consumo(v.litrosObd, fuenteObd ?: "OBD2", obdMedido)
        val p = estimado() ?: return if (v.litrosObd > 0 && resto < v.km * 0.2) Consumo(v.litrosObd, "OBD2, sin una parte del viaje", false) else null
        return if (v.litrosObd > 0) Consumo(v.litrosObd + resto * p.valor / 100, "OBD2 y, sin conexión, tu promedio", false) else Consumo(v.km * p.valor / 100, p.fuente, false)
    }
    private var fuenteObd: String? = null
    private var obdMedido = false

    private fun estimado(): Consumo? = historicoObd ?: porNivel.promedio(auto?.tanque) ?: cargasCache

    /** Si Android cerró el proceso en medio de un viaje, sigue donde estaba; si pasó mucho, lo cierra ahí. */
    private fun retomar() {
        val m = base.viajeAbierto() ?: return
        val id = m["id"] as Long; val inicio = m["inicio"] as Long
        val ult = base.ultimoPunto(id) ?: inicio
        val v = Viaje(id, inicio, m["auto"] as Long, m["simulado"] == 1L)
        fun d(k: String) = (m[k] as? Number)?.toDouble()
        v.km = d("km") ?: 0.0; v.segMov = d("segMov") ?: 0.0; v.velMax = d("velMax") ?: 0.0
        v.kmObd = d("kmObd") ?: 0.0; v.litrosObd = d("litrosObd") ?: 0.0
        v.ultimoMov = ult
        v.desnivel.restaurar(d("altMin"), d("altMax"), d("subida") ?: 0.0, d("bajada") ?: 0.0)
        base.puntos(id).forEach { if (it.lat != null && it.lon != null) v.trazar(it.lat, it.lon) }
        ajustes.corte?.split(';')?.takeIf { it[0] == "$id" }?.let { c -> v.corte = c.drop(1).map { it.toDoubleOrNull() } }
        viaje = v; Registro.abrir(id, obd.registro()); Registro.evento("Android había cerrado la app: se retoma")
        if (System.currentTimeMillis() - ult > 10 * 60_000L) { cerrar(aMano = false); terminoSolo = false } else acomodar()
    }

    private fun bajarPuntos() {
        val v = viaje ?: return
        if (pendientes.isNotEmpty()) base.guardarPuntos(v.id, pendientes)
        pendientes = ArrayList()
        base.actualizarViaje(v.id, resumen(v))
    }
    private fun bajarAndado() {
        val a = auto
        if (a != null && andKm > 0.001 && !simulado) base.sumarAndado(a.id, System.currentTimeMillis(), andKm, andKmObd, andLitros)
        andKm = 0.0; andKmObd = 0.0; andLitros = 0.0; tAndado = SystemClock.elapsedRealtime()
        if (a != null) { ajustes.guardarNivel(claveNivel, porNivel); ajustes.guardarAntes(claveNivel, recarga.antes); ajustes.guardarTanque(claveNivel, tanque.nivel) }
    }

    /* ---------- una vez por segundo ---------- */

    private var tCelu = 0L; private var decia: Int? = -9
    private val latido = object : Runnable {
        override fun run() {
            h.postDelayed(this, 1000)
            try { paso() } catch (e: Exception) { android.util.Log.e("Nucleo", "Falló un paso", e); Registro.falla("el paso de cada segundo", e) }
        }
    }

    private fun paso() {
        val t = SystemClock.elapsedRealtime(); val ahora = System.currentTimeMillis()
        val dt = ((t - tAnterior) / 1000.0).coerceIn(0.0, 5.0); tAnterior = t
        val a = auto
        val vel = datos.valor(Clave.VELOCIDAD)
        val km = (vel ?: 0.0) * dt / 3600
        kmTotal += km

        val base0 = if (obd.estado == EstadoObd.CONECTADO) Calculo.litrosHora({ k -> datos.leer(k, Fuente.OBD)?.valor }, Combustible.de(a?.combustible ?: obd.combustible), a?.cilindrada, 1.0) else null
        // Lo que informa la centralita no se toca; lo estimado con el aire se corrige con las cargas a tanque lleno.
        val c = base0?.let { if (it.medido || factor == 1.0) it else Consumo(it.valor * factor, it.fuente, false) }
        instantaneo = c
        datos.poner(Clave.CONSUMO_LH, c?.valor, Fuente.CALCULO, 2500)
        datos.poner(Clave.CONSUMO_L100, c?.let { Calculo.porCien(it.valor, vel) }, Fuente.CALCULO, 2500)
        val gastado = (c?.valor ?: 0.0) * dt / 3600
        if (c != null) { fuenteObd = c.fuente; obdMedido = c.medido; andKmObd += km; andLitros += (base0?.valor ?: 0.0) * dt / 3600; viaje?.let { it.kmObd += km; it.litrosObd += gastado } }

        // El del OBD2 es el flotador crudo y se filtra. El que da el auto por Android Auto ya viene como la aguja.
        val crudo = datos.leer(Clave.NIVEL_CRUDO)
        if ((vel ?: 99.0) < 2) parado += dt else parado = 0.0
        if (crudo != null) {
            // Se fue y volvió: casi seguro se apagó el auto, que es como se carga. El nivel se mide de nuevo.
            if (tNivel == 0L || t - tNivel > PAUSA) { trasPausa = true; tanque.arranco() }
            tNivel = t; if ((vel ?: 0.0) > 15) trasPausa = false
            val previo = tanque.nivel; val tope = tanque.tope
            tanque.sumar(crudo.valor, vel, gastado, a?.tanque, dt)
            if (tanque.tope != tope) {
                val f = tope / tanque.tope; porNivel.escalar(f); recarga.antes = recarga.antes?.let { minOf(100.0, it * f) }
                if (!simulado) ajustes.guardarTope(claveNivel, tanque.tope)
                Registro.evento("Tanque lleno: el flotador no pasa de ${"%.1f".format(tanque.tope)} %")
            }
            if (tanque.salto) { tSalto = t; Registro.evento("El nivel saltó de ${previo?.roundToInt()} a ${tanque.nivel?.roundToInt()} % (sin escalar)") }
            datos.poner(Clave.NIVEL, tanque.aguja(tanque.nivel), crudo.fuente, 45_000)
        }
        porNivel.sumar(datos.valor(Clave.NIVEL), km)
        // Con el viaje cortado no: la persona puede haberse bajado con el celu.
        if ((vel ?: 99.0) <= 5 && viaje != null && viaje?.corte == null) sensores.ultimoRumbo?.let { datos.poner(Clave.RUMBO, it, Fuente.GPS, 2500) }
        // Con el flotador sólo cuenta una medida asentada, y si hubo tiempo de cargar: recién arrancado, o parado un minuto. O si el nivel ya saltó.
        val cap = a?.tanque; val n = datos.leer(Clave.NIVEL)?.let { if (it.fuente == Fuente.AUTO) it.valor else if (tSalto > 0 && t - tSalto < 30_000) it.valor else tanque.aguja(tanque.firme)?.takeIf { trasPausa || parado > 60 } }
        if (cap != null && n != null) recarga.sumar(n, t, cap)?.let { x -> detectada(a, Cargado(x.litros, x.antes, x.despues, ahora - (t - x.hora))) }
        andKm += km

        val alt = altimetro.altura(t)
        val fAlt = if (altimetro.conBarometro) Fuente.CELU else if (sensores.alturaDelAuto) Fuente.AUTO else Fuente.GPS
        datos.poner(Clave.ALTURA, alt, fAlt, 2500)
        datos.poner(Clave.PENDIENTE, altimetro.pendiente(kmTotal, alt), Fuente.CALCULO, 2500)
        if (alt != null) desnivelVivo.sumar(alt, altimetro.conBarometro)

        val v = viaje
        promedio = if (v != null && c != null && v.kmObd >= 1) Consumo(v.litrosObd / v.kmObd * 100, "Este viaje, con el OBD2", c.medido) else estimado()
        val nivel = datos.valor(Clave.NIVEL); val p = promedio
        val gasta = if (v != null && c != null && v.kmObd > 0) Calculo.parejo(v.litrosObd, v.kmObd, estimado()?.valor) else p?.valor
        val calc = if (nivel != null && gasta != null && gasta > 1 && a?.tanque != null) nivel / 100 * a.tanque / gasta * 100 else null
        datos.poner(Clave.AUTONOMIA, calc, Fuente.CALCULO, 2500)

        synchronized(series) {
            // Si el celu estuvo dormido, esos segundos quedan como hueco y no se comprimen.
            val pasaron = if (tMuestra == 0L) 1 else ((t - tMuestra) / 1000.0).roundToInt().coerceIn(1, MUESTRAS)
            tMuestra = t; tomadas += pasaron
            for ((k, s) in series) { repeat(pasaron - 1) { s.addLast(null) }; s.addLast(datos.valor(k)); while (s.size > MUESTRAS) s.removeFirst() }
        }

        if (v != null) { grabar(v, ahora, dt, vel, km, alt); Registro.fila(datos, v.km, v.litrosObd); if (t - tCelu > 60_000) { tCelu = t; Registro.celu(ctx) } } else empezarSolo(vel)
        if (t - tAndado > 60_000) bajarAndado()
        if (v != null || mirando.isNotEmpty()) Clima.revisar(datos.valor(Clave.LATITUD), datos.valor(Clave.LONGITUD))
        if (t - tControl > 15_000) { tControl = t; controlarConexion(t) }
        if (v != null && ahora / 1000 % 5 == 0L) Servicio.actualizar()
    }

    private fun grabar(v: Viaje, ahora: Long, dt: Double, vel: Double?, km: Double, alt: Double?) {
        v.km += km
        if ((vel ?: 0.0) > 1.5) { v.segMov += dt; v.ultimoMov = ahora; terminoSolo = false }
        if (vel != null) v.velMax = maxOf(v.velMax, vel)
        if (alt != null) v.desnivel.sumar(alt, altimetro.conBarometro)
        // Los primeros segundos, el celu puede tener todavía su última ubicación y no la del auto.
        var la = datos.valor(Clave.LATITUD); var lo = datos.valor(Clave.LONGITUD)
        if (la == null || lo == null || autoRecien && datos.leer(Clave.LATITUD)?.fuente != Fuente.AUTO) { la = null; lo = null }
        else when (lugares.ver(la, lo, ahora)) {
            Lugares.Que.BIEN -> v.trazar(la, lo)
            Lugares.Que.DUDA -> { la = null; lo = null }
            Lugares.Que.MUDANZA -> { Registro.evento("La ubicación del comienzo estaba mal: sigo desde la nueva"); if (v.km < 0.5) olvidarLoAndado(v) else v.borrarTraza(); v.trazar(la, lo) }
        }
        // Quieto alcanza con un punto cada 10 segundos.
        if (ahora - ultimoPunto >= (if ((vel ?: 0.0) > 1.5) 950 else 10_000)) {
            ultimoPunto = ahora
            fun d(k: Clave) = datos.valor(k)
            pendientes += Punto(ahora, la, lo, vel, alt, d(Clave.NIVEL), d(Clave.RUMBO), d(Clave.PENDIENTE))
        }
        if (pendientes.size >= 10 || (pendientes.isNotEmpty() && ahora - pendientes[0].t > 15_000)) bajarPuntos()
        if (ReglasViaje.termino(conectado, v.corte?.get(0)?.let { ahora - it.toLong() }, ajustes.espera, ahora - v.ultimoMov)) cerrar(aMano = false)
    }

    private fun empezarSolo(vel: Double?) {
        if ((vel ?: 0.0) > 5) terminoSolo = false
        if (paradoAMano || terminoSolo || !ajustes.asistente) return
        if (ajustes.iniciarAuto && conectado) abrir()
    }

    private fun olvidarLoAndado(v: Viaje) {
        v.borrarTraza(); pendientes = ArrayList(pendientes.map { Punto(it.t, null, null, it.vel, null, it.nivel, it.rumbo, null) }); base.olvidarUbicacion(v.id)
    }

    /** Sólo pasa si el celu y el auto dicen estar en lugares distintos, como con el emulador. */
    fun saltoDeLugar() {
        // Si el viaje recién empezaba, lo grabado con la ubicación del celu no es de este recorrido.
        viaje?.takeIf { it.km < 0.3 }?.let { v ->
            olvidarLoAndado(v); lugares.olvidar()
        }
        altimetro.reiniciar(); desnivelVivo.restaurar(null, null, 0.0, 0.0); viaje?.desnivel?.soltar()
        synchronized(series) { series[Clave.ALTURA]?.let { s -> for (i in s.indices) s[i] = null } }
    }

    fun corregirAltura(real: Double?, alTerminar: (Boolean) -> Unit) = h.post {
        val ok = if (real == null) { altimetro.correccion = 0.0; true } else altimetro.corregir(real, SystemClock.elapsedRealtime())
        ajustes.correccionAltura = altimetro.correccion
        alTerminar(ok)
    }

    fun textoNotificacion(): Pair<String, String> {
        val v = viaje ?: return if (conectado) "Tablero" to "Conectado a Android Auto" else "Esperando a Android Auto" to "El viaje se graba solo al conectarte"
        val min = ((System.currentTimeMillis() - v.inicio) / 60000).toInt()
        if (v.corte != null) return "Android Auto desconectado" to "El viaje se cierra solo si no lo volvés a conectar"
        return "Grabando el viaje" to "${"%.1f".format(v.km).replace('.', ',')} km, $min min"
    }
}
