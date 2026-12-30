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

/** Por qué empezó un viaje. */
enum class Origen(val texto: String) { AUTO("Android Auto"), OBD("el OBD2"), MOVIMIENTO("el movimiento"), MANO("a mano") }

/** El viaje que se está grabando. */
class Viaje(val id: Long, val inicio: Long, @Volatile var auto: Long, @Volatile var simulado: Boolean, val origen: Origen = Origen.AUTO, @Volatile var duda: Int = SEGURO) {
    /** Cuándo se preguntó qué auto es: primero se le da un rato para que se identifique solo. */
    @Volatile var pregunto = false
    /** La persona lo empezó a mano aunque otro celu ya estaba grabando: no se cede. */
    @Volatile var insiste = false
    /** Cuándo se avisó por última vez que se está grabando. */
    var tVivo = 0L
    companion object {
        const val SEGURO = 0
        /** Se grabó por moverse: falta saber si era un auto suyo. */
        const val ES_MIO = 1
        /** Es un auto suyo, pero tiene varios y no se sabe cuál. */
        const val CUAL = 2
    }
    /** La última vez que fue a velocidad de auto, y cómo estaba el viaje ahí: después, puede ser la persona caminando. */
    var ultimoAuto = inicio; var fotoAuto: List<Double?>? = null
    /** Hubo un auto que decía que estaba (Android Auto o el motor por OBD2). Si no, el final se decide por la velocidad. */
    var huboAuto = false
    var km = 0.0; var segMov = 0.0; var velMax = 0.0
    var ultimoMov = inicio
    var kmObd = 0.0; var litrosObd = 0.0
    /** Cuántos litros contó cada fuente. Con la última sola, un viaje medido entero que terminaba con un segundo estimado quedaba «Estimado». */
    private val fuentes = HashMap<String, DoubleArray>()
    fun contar(c: Consumo, litros: Double) { val x = fuentes.getOrPut(c.fuente) { DoubleArray(2) }; x[0] += litros; if (c.medido) x[1] += litros }
    /** La fuente de la mayor parte, y si casi todo fue medido. Sólo si se contó el viaje entero: si Android cerró la app en el medio, no se sabe. */
    fun deDonde(): Pair<String, Boolean>? { val t = fuentes.values.sumOf { it[0] }; if (t <= 0 || t < litrosObd * 0.8) return null; return fuentes.maxBy { it.value[0] }.key to (fuentes.values.sumOf { it[1] } >= t * 0.95) }
    val desnivel = Desnivel()

    /** La foto del viaje al desconectar Android Auto: hora, km, segundos en movimiento, máxima y desnivel. */
    @Volatile var corte: List<Double?>? = null
    fun foto(ahora: Long) = listOf(ahora.toDouble(), km, segMov, velMax, desnivel.min, desnivel.max, desnivel.subida, desnivel.bajada, kmObd, litrosObd)
    fun fotografiar(ahora: Long) = foto(ahora).also { corte = it }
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
    /** La hora de la pared. Es una variable para que las pruebas puedan pasar un viaje entero en un instante. */
    internal var pared: () -> Long = System::currentTimeMillis
    private var listo = false
    private lateinit var olfato: Olfato
    /** Hasta cuándo se está mirando si empezó un viaje: el OBD2 y, menos tiempo, el GPS. En el reloj de Android. */
    private var hueleObd = 0L; private var hueleGps = 0L; private var tOlio = 0L
    /** El motor en marcha, según el OBD2: vale lo mismo que tener Android Auto conectado. */
    @Volatile var motor = false; private set
    private var tMotor = 0L; private var rapido = 0
    /** Cuándo se frenó un viaje a mano, y hasta cuándo no preguntar por movimiento porque dijo que no era su auto. */
    private var tFrenado = 0L; private var callado = 0L
    @Volatile var dudas: List<Map<String, Any?>> = emptyList(); private set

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
    fun faltaParaCerrar(): Long? = viaje?.corte?.get(0)?.let { (it.toLong() + ajustes.espera * 60_000L - pared()).coerceAtLeast(0) }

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
    /** Sin saber qué auto es, el nivel va aparte: no se mezcla con el de ninguno. */
    private val claveNivel get() = if (simulado) "prueba" else if (viaje?.duda == Viaje.CUAL) "duda" else "${auto?.id}"

    @Synchronized fun iniciar(c: Context) {
        if (listo) return
        listo = true
        ctx = c.applicationContext
        // Si algo falla, se vuelve a levantar a los 3 segundos y el viaje sigue donde estaba.
        val deAntes = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e -> Registro.caida(e); runCatching { if (hacenFalta()) Vigia.programar(ctx, 3000) }; deAntes?.uncaughtException(t, e) }
        ajustes = Ajustes(ctx); base = Base(ctx); Registro.iniciar(ctx); Nube.iniciar(ctx); Clima.iniciar(ctx)
        com.tablero.app.auto.ServicioTactil.acomodar(ctx)
        // Hasta la 2.1 el nivel del OBD2 se usaba crudo: lo que se dedujo con él no sirve.
        if (!ajustes.p.getBoolean("nivelFiltrado", false)) ajustes.p.edit().apply { ajustes.p.all.keys.filter { it.startsWith("nivel/") || it.startsWith("antes/") || it == "recarga" }.forEach { remove(it) }; putBoolean("nivelFiltrado", true) }.apply()
        sensores = Sensores(ctx, datos, h, altimetro)
        altimetro.correccion = ajustes.correccionAltura
        olfato = Olfato(ctx, h, ::oler)
        obd = Obd(datos, { mirando.isNotEmpty() || viaje != null || hueleObd > 0 }, ::abrirObd, ::cambioObd)
        obd.preferida = ajustes.p.getInt("obdForma", -1); obd.alAnotar = Registro::lineaObd
        h.post {
            auto = base.autos().let { l -> l.firstOrNull { it.id == ajustes.autoActivo } ?: l.firstOrNull() }
            arreglar()
            leerNiveles()
            recalcularCargas(); dudas = base.dudas()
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
            v?.corte = null; ajustes.corte = null; if (v != null) { v.huboAuto = true; esMio(v) }
            // Cada conexión nueva graba, aunque en la anterior se haya frenado a mano. Un microcorte no cuenta como nueva.
            if (!antes) { if (obd.estado != EstadoObd.CONECTADO) obd.reintentar(); terminoSolo = false; if (SystemClock.elapsedRealtime() - sueltoDesde > 8_000) paradoAMano = false }
        } else if (antes) { sueltoDesde = SystemClock.elapsedRealtime(); if (v != null && !motor) guardarCorte(v) }
        if (!conectado && antes && viaje == null) vistas.clear()
        if (antes != conectado) { Registro.evento("Android Auto ${if (conectado) "conectado" else "desconectado"}"); acomodar(); Servicio.actualizar() }
    }
    private fun guardarCorte(v: Viaje) { ajustes.corte = "${v.id};" + v.fotografiar(pared()).joinToString(";") }

    /* ---------- quién lo necesita prendido ---------- */

    /** Tablero a la vista, en el celu o en el auto. Estar conectado a Android Auto no alcanza, salvo con la interfaz común, que no avisa. */
    private val aLaVista get() = mirando.any { it != "auto" || !ajustes.tactil }
    private var ultima: android.location.Location? = null; private var tUltima = -9999L

    fun mirar(quien: String, si: Boolean) = h.post {
        if (si) Nube.cadaTanto(60_000)
        if (si) { mirando += quien; if (obd.estado != EstadoObd.CONECTADO) obd.reintentar() } else mirando -= quien
        acomodar()
    }

    private val despierto by lazy { ctx.getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tablero:viaje").apply { setReferenceCounted(false) } }

    /** Si tiene que seguir viva: hay un viaje, está el auto, o se está esperando a Android Auto (sin GPS, para no gastar). */
    fun hacenFalta() = viaje != null || autoConectado || (ajustes.asistente && (ajustes.iniciarAuto || ajustes.iniciarObd && ajustes.obdEquipo != null || ajustes.iniciarMov))

    /** Con el aviso a la vista: siempre que esté haciendo algo, y mientras espera, si la persona no lo ocultó. */
    fun conServicio() = viaje != null || autoConectado || cedido || maxOf(hueleObd, hueleGps) > SystemClock.elapsedRealtime() || ajustes.avisoEspera

    /** Prende y apaga lo que haga falta: el GPS y el servicio. */
    fun acomodar() = h.post {
        val t = SystemClock.elapsedRealtime(); sensores.prender(mirando.isNotEmpty() || viaje != null || t < hueleGps)
        Actividad.poner(ctx, ajustes.asistente && (ajustes.iniciarMov || ajustes.iniciarObd && ajustes.obdEquipo != null))
        olfato.prestar(viaje == null && !conectado && ajustes.asistente && (ajustes.iniciarMov || ajustes.iniciarObd && ajustes.obdEquipo != null))
        // El OBD2 se busca sólo con el auto, un viaje o la app a la vista: todo el día gastaría batería.
        if (hayObd && !cedido && (viaje != null || conectado || mirando.isNotEmpty() || t < hueleObd)) obd.arrancar() else obd.parar()
        if (hacenFalta()) { if (conServicio()) Servicio.prender(ctx) else Servicio.apagar(ctx); Vigia.programar(ctx) } else { Servicio.apagar(ctx); Vigia.apagar(ctx) }
        // Grabando, el procesador no se duerme con la pantalla apagada.
        if (viaje != null || t < maxOf(hueleObd, hueleGps)) { if (!despierto.isHeld) despierto.acquire() } else if (despierto.isHeld) despierto.release()
    }

    /**
     * Una señal de que quizás empezó un viaje ([Olfato]): se mira el OBD2 un par de minutos y la velocidad por un rato
     * corto. Si no era nada se apaga todo, y la próxima señal espera: caminando por la casa el sensor también avisa.
     */
    fun senal(por: String) = h.post { oler(por) }

    /** Android dice que va en un vehículo, y todavía no dijo lo contrario. */
    private var enVehiculo = false
    /** Desde cuándo camina. */
    private var tPie = 0L
    fun actividad(q: Actividad.Que, entra: Boolean, hace: Long) = h.post {
        when (q) {
            Actividad.Que.VEHICULO -> { enVehiculo = entra; if (entra) { tPie = 0; if (hace < 10 * 60_000L) oler("vehículo") } }
            // Se bajó: si había dicho que no era su auto, el próximo puede serlo.
            Actividad.Que.A_PIE -> if (entra) { enVehiculo = false; tPie = pared() - hace; callado = 0; if (viaje == null) dejarDeOler() }
            // Un semáforo largo también es estar quieto: el viaje lo cierra el tiempo sin andar, no esto.
            Actividad.Que.QUIETO -> if (entra && viaje == null && hace < 10 * 60_000L) { enVehiculo = false; if (hueleGps > 0) dejarDeOler() }
        }
    }
    private fun oler(por: String) {
        val t = SystemClock.elapsedRealtime(); if (viaje != null || conectado || !ajustes.asistente || t < maxOf(hueleObd, hueleGps)) return
        val seguro = por == "Bluetooth del auto" || por == "otra app" || por == "vehículo"; if (!seguro && tOlio > 0 && t - tOlio < 3 * 60_000) return
        tOlio = t; rapido = 0
        if (ajustes.iniciarObd && ajustes.obdEquipo != null && !emulador) hueleObd = t + 150_000
        if (ajustes.iniciarMov && t > callado) hueleGps = t + if (seguro) 120_000 else 45_000
        if (maxOf(hueleObd, hueleGps) <= t) return
        android.util.Log.i("Nucleo", "Puede ser un viaje: $por"); obd.reintentar(); acomodar()
    }
    /** Un celu sin el sensor de movimiento: se mira cada tanto, cuando suena la alarma de [Vigia]. */
    fun alarma() { if (enVehiculo) oler("sigue en un vehículo") else if (!Actividad.activa && !olfato.conSensor) oler("reloj"); Nube.cadaTanto(30 * 60_000) }
    private fun dejarDeOler() { if (hueleObd == 0L && hueleGps == 0L) return; hueleObd = 0; hueleGps = 0; acomodar() }

    /** Contesta «¿era tu auto?», con el viaje en marcha o ya terminado. */
    fun confirmarViaje(id: Long, si: Boolean, cual: Long? = null) = h.post { confirmar(id, si, cual) }
    /** Apareció Android Auto o el motor: no hace falta preguntar si es suyo. Si tiene varios, puede faltar cuál. */
    private fun esMio(v: Viaje) { if (v.duda == Viaje.ES_MIO) { if (base.autos().size > 1) { v.duda = Viaje.CUAL; base.actualizarViaje(v.id, ContentValues().apply { put("duda", Viaje.CUAL) }); com.tablero.app.AvisoViaje.sacar(ctx, v.id); leerNiveles(); resolverAuto() } else confirmar(v.id, true, null) } }
    private fun confirmar(id: Long, si: Boolean, cual: Long?) {
        com.tablero.app.AvisoViaje.sacar(ctx, id); val v = viaje?.takeIf { it.id == id }; val m = base.viaje(id) ?: return
        if (((v?.duda ?: (m["duda"] as? Long)?.toInt()) ?: 0) == 0) return
        val a = cual ?: base.autos().let { l -> if (l.size == 1) l[0].id else m["auto"] as Long }
        // Aprende: la próxima vez que se vean estas huellas, ya se sabe qué auto es.
        if (si) aprender((m["huellas"] as? String)?.split(' ').orEmpty() + if (v != null) vistas else emptyList(), a, true)
        Registro.evento(if (si) "Se sabe qué auto es" else "No era un auto suyo")
        if (si) {
            v?.duda = Viaje.SEGURO; v?.auto = a; base.actualizarViaje(id, ContentValues().apply { put("duda", 0); put("auto", a) })
            // Los km recién cuentan para el consumo desde que se sabe que son del auto.
            if (v != null) { elegirAuto(a); andKm += v.km; andKmObd += v.kmObd; andLitros += v.litrosObd } else { val d = { k: String -> (m[k] as? Number)?.toDouble() ?: 0.0 }; base.sumarAndado(a, m["fin"] as? Long ?: pared(), d("km"), d("kmObd"), d("litrosObd")); if (viaje == null) elegirAuto(a) }
        } else {
            // En un colectivo o un taxi el viaje sigue: por un rato largo no se vuelve a preguntar.
            callado = SystemClock.elapsedRealtime() + 60 * 60_000
            if (v != null) { viaje = null; ajustes.corte = null; pendientes = ArrayList(); Registro.cerrar(); acomodar(); Servicio.actualizar() }
            Registro.descartar(ctx, id, base, "no-era-mio"); base.borrarViaje(id); Nube.pronto()
        }
        dudas = base.dudas(); recalcularCargas(); com.tablero.app.celu.Puente.avisarCambio()
    }

    /** Ese viaje ya lo grabó otro celu: se descarta sin preguntar. */
    fun repetido(id: Long, otro: String) = h.post {
        if (viaje?.id == id || ((base.viaje(id) ?: return@post)["duda"] as? Long ?: 0L) == 0L) return@post
        android.util.Log.i("Nucleo", "El viaje $id ya lo grabó $otro"); com.tablero.app.AvisoViaje.sacar(ctx, id); Registro.descartar(ctx, id, base, "otro-celu"); base.borrarViaje(id)
        dudas = base.dudas(); com.tablero.app.celu.Puente.avisarCambio()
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
            if (e == EstadoObd.CONECTADO) { huboObd = true; ver(Huellas.CHASIS, obd.vin); if (!emulador) ajustes.p.edit().putInt("obdForma", obd.preferida).apply() }
            else if (huboObd && e == EstadoObd.DESCONECTADO) { huboObd = false; /* Con el motor apagado no se cortó nada: la camioneta duerme sus centralitas. */ if (viaje != null && motor && detalle != "Apagado") avisar("Se cortó el OBD2. Sigo grabando sin él.") }
        }
    }

    fun avisar(t: String) { Registro.evento("Aviso: $t"); aviso = pared() to t; alAvisar.forEach { it(t) } }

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
        ver(Huellas.MODELO, listOfNotNull(marca, modelo, anio?.toString()).joinToString("|").ifEmpty { null })
    }

    /* ---------- qué auto es ---------- */

    /** Las huellas que se vieron desde que empezó el viaje, o desde que se conectó. */
    private val vistas = LinkedHashSet<String>()
    /** Algo que identifica al auto en el que se está. Se puede llamar desde cualquier hilo. */
    fun ver(tipo: String, valor: String?) { val k = Huellas.de(tipo, valor) ?: return; h.post { if (!simulado && vistas.add(k)) { viaje?.let { base.actualizarViaje(it.id, ContentValues().apply { put("huellas", vistas.joinToString(" ")) }) }; resolverAuto() } } }

    /** El auto en el que se está, si se sabe. Con uno solo no hay duda posible: nunca se pregunta. */
    private fun reconocer(): Long? {
        val l = base.autos(); if (l.size <= 1) return l.firstOrNull()?.id
        val c = base.huellas(); Huellas.quien(vistas, c)?.let { return it }
        // Lo que dice Android Auto, tal cual está escrito en uno solo de los autos.
        return l.filter { x -> modeloAuto != null && x.modelo.equals(modeloAuto, true) && x.marca.equals(marcaAuto, true) }.singleOrNull()?.id?.takeIf { !Huellas.choca(vistas, it, c) }
    }
    private fun aprender(claves: Collection<String>, id: Long, aMano: Boolean) {
        val c = base.huellas(); if (!aMano && Huellas.choca(claves, id, c)) return
        for (k in claves.filter { ':' in it }) when {
            k !in c -> base.ponerHuella(k, id)
            // La misma marca y modelo en dos autos: desde ahora eso solo no alcanza para decidir.
            c[k] != null && c[k] != id && aMano -> base.ponerHuella(k, if (Huellas.tipo(k) == Huellas.MODELO) null else id)
        }
    }
    private fun resolverAuto() {
        if (simulado) return
        val id = reconocer() ?: return; val v = viaje
        aprender(vistas, id, false)
        if (v == null) { if (id != auto?.id) elegirAuto(id) }
        else if (v.duda == Viaje.CUAL) confirmar(v.id, true, id)
        // El chasis no se equivoca: si el viaje estaba anotado en otro auto, se corrige.
        else if (v.duda == Viaje.SEGURO && v.auto != id && base.autos().size > 1 && Huellas.quien(vistas.filter { Huellas.tipo(it) == Huellas.CHASIS }, base.huellas()) == id) {
            bajarAndado(); v.auto = id; base.actualizarViaje(v.id, ContentValues().apply { put("auto", id) }); elegirAuto(id); Registro.evento("El chasis dice que es otro auto: se corrige")
        }
    }
    /** Los autos entre los que hay que elegir: primero el preferido, después el último que se usó. */
    fun opciones(): List<Auto> = base.autos().sortedWith(compareBy({ !it.preferido }, { it.id != ajustes.autoActivo }))
    /** La pregunta «¿En qué auto vas?», si hay que hacerla ahora. */
    fun preguntaAuto(): Viaje? = viaje?.takeIf { it.duda == Viaje.CUAL && it.pregunto }

    fun elegirAuto(id: Long) { ajustes.autoActivo = id; releerAuto() }
    fun releerAuto() {
        val l = base.autos()
        auto = l.firstOrNull { it.id == ajustes.autoActivo } ?: l.firstOrNull()
        leerNiveles()
        recalcularCargas()
    }
    private fun leerNiveles() { porNivel = ajustes.nivel(claveNivel); recarga = Recarga(ajustes.nivelAntes(claveNivel)); tanque = ajustes.tanque(claveNivel); tNivel = 0 }

    private fun arreglar() {
        if (!ajustes.p.getBoolean("arreglo360", false)) { ajustes.p.edit().putBoolean("arreglo360", true).apply(); runCatching { Arreglo.medidos(base, Registro::datosDe) }.onFailure { android.util.Log.e("Nucleo", "No se pudo corregir de dónde salió el consumo", it) } }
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
        ajustes.recarga = y; ajustes.recargaAuto = a.id
        com.tablero.app.AvisoCarga.mostrar(ctx, y)
    }

    fun descartarRecarga() { ajustes.recarga = null; com.tablero.app.AvisoCarga.sacar(ctx) }

    /** El consumo de un auto que no es el que está en uso: lo medido con el OBD2 y, si no, lo que dicen sus cargas. */
    fun promedioDe(id: Long): Consumo? {
        if (id == auto?.id) promedio?.let { return it }
        val tr = Cargas.tramos(base.cargas(id)) { d, x -> base.andado(id, d, x) }; val k = Cargas.correccion(tr) { d, x -> base.medido(id, d, x) }
        return base.medido(id, pared() - 60L * 86400_000).takeIf { it.first >= 20 && it.second > 0 }?.let { Consumo(it.second / it.first * 100 * k, "Lo medido con el OBD2", false) } ?: Cargas.promedio(tr)
    }
    /** Lo que marcaba el tanque la última vez, y cuándo. No es el nivel de ahora: va siempre con su hora. */
    fun ultimoNivel(id: Long): Pair<Double, Long>? { val x = ajustes.tanque("$id"); val n = x.aguja(x.nivel) ?: return null; return n to (base.viajes(id).firstOrNull()?.get("fin") as? Long ?: return null) }
    fun cambiarAuto(viaje: Long, id: Long) = h.post { val m = base.viaje(viaje) ?: return@post; bajarAndado(); base.pasarAndado(m, id); base.actualizarViaje(viaje, ContentValues().apply { put("auto", id) }); recalcularCargas(); com.tablero.app.celu.Puente.avisarCambio() }

    fun recalcularCargas() { leerCargas(); com.tablero.app.WidgetCarga.actualizar(ctx) }
    private fun leerCargas() {
        val a = auto ?: run { cargasCache = null; historicoObd = null; precioLitro = null; return }
        val cs = base.cargas(a.id)
        val and = { d: Long, x: Long -> base.andado(a.id, d, x) }
        val tr = Cargas.tramos(cs, and)
        cargasCache = Cargas.promedio(tr)
        historicoObd = base.medido(a.id, pared() - 60L * 86400_000).takeIf { it.first >= 20 && it.second > 0 }?.let { Consumo(it.second / it.first * 100 * factor, "Lo medido con el OBD2", false) }
        precioLitro = cs.firstOrNull { it.precio != null && it.litros > 0 }?.let { it.precio!! / it.litros }
        factor = Cargas.correccion(tr) { d, x -> base.medido(a.id, d, x) }
    }

    /* ---------- grabar ---------- */

    fun empezar(alTerminar: (() -> Unit)? = null) = h.post { val insiste = cedido; cedido = false; abrir(Origen.MANO); viaje?.insiste = insiste; alTerminar?.invoke() }
    fun detener(alTerminar: ((Boolean) -> Unit)? = null) = h.post {
        val g = cerrar(aMano = true)
        alTerminar?.invoke(g)
    }

    private fun abrir(origen: Origen) {
        if (viaje != null) return
        var a = auto ?: run { val id = base.guardarAuto(null, ContentValues()); elegirAuto(id); auto!! }
        val t = pared()
        val id = if (simulado) a.id else reconocer(); val duda = if (simulado) Viaje.SEGURO else if (origen == Origen.MOVIMIENTO) Viaje.ES_MIO else if (id == null) Viaje.CUAL else Viaje.SEGURO
        if (id != null && id != a.id) { elegirAuto(id); a = auto ?: a }
        val v = Viaje(base.abrirViaje(a.id, t, simulado), t, a.id, simulado, origen, duda); v.huboAuto = conectado || motor
        base.actualizarViaje(v.id, ContentValues().apply { put("origen", origen.name); put("duda", duda); put("huellas", vistas.joinToString(" ")) })
        viaje = v; if (duda == Viaje.CUAL) { ajustes.olvidarNivel("duda"); leerNiveles() }; hueleObd = 0; hueleGps = 0
        Registro.abrir(v.id, obd.registro()); Registro.evento("El viaje empezó por ${origen.texto}"); if (duda == Viaje.ES_MIO) com.tablero.app.AvisoViaje.mostrar(ctx, v.id, t, duda)
        paradoAMano = false; terminoSolo = false; ultimoPunto = 0; lugares.olvidar(); sensores.ultimoRumbo = null
        acomodar(); Servicio.actualizar()
    }

    /** Devuelve si se guardó. */
    private fun cerrar(aMano: Boolean): Boolean {
        val v = viaje ?: return false
        bajarPuntos()
        // Si terminó solo, lo que pasó después de desconectar (o los minutos quietos del final) no es parte del viaje.
        val fin = if (aMano) pared() else v.volverAlCorte() ?: v.ultimoMov
        ajustes.corte = null
        viaje = null
        if (aMano) { paradoAMano = true; tFrenado = pared() } else terminoSolo = true
        Registro.evento("Fin del viaje, ${if (aMano) "a mano" else "solo"}"); Registro.cerrar()
        val guarda = ReglasViaje.seGuarda(v.km)
        if (guarda) {
            base.borrarPuntosDesde(v.id, fin)
            base.actualizarViaje(v.id, resumen(v).apply { put("fin", fin) }); base.buscarParadas(v.id)
            Thread { Detalle.ponerAlDia(ctx) }.start()
        } else {
            Registro.descartar(ctx, v.id, base, "corto"); base.borrarViaje(v.id)
            avisar("No se guardó: hiciste menos de 500 m")
        }
        vistas.clear(); Nube.dejo(); Nube.pronto()
        if (v.duda != Viaje.SEGURO) { leerNiveles(); if (guarda) com.tablero.app.AvisoViaje.mostrar(ctx, v.id, v.inicio, v.duda, fin, v.km) else com.tablero.app.AvisoViaje.sacar(ctx, v.id); dudas = base.dudas() }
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
        if (v.litrosObd > 0 && resto < 0.1 + v.km * 0.03) return v.deDonde()?.let { (f, m) -> Consumo(v.litrosObd, f, m) } ?: Consumo(v.litrosObd, fuenteObd ?: "OBD2", obdMedido)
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
        val v = Viaje(id, inicio, m["auto"] as Long, m["simulado"] == 1L, Origen.entries.firstOrNull { it.name == m["origen"] } ?: Origen.AUTO, (m["duda"] as? Long)?.toInt() ?: 0); (m["huellas"] as? String)?.split(' ')?.filterTo(vistas) { ':' in it }; v.huboAuto = v.origen == Origen.AUTO || v.origen == Origen.OBD
        fun d(k: String) = (m[k] as? Number)?.toDouble()
        v.km = d("km") ?: 0.0; v.segMov = d("segMov") ?: 0.0; v.velMax = d("velMax") ?: 0.0
        v.kmObd = d("kmObd") ?: 0.0; v.litrosObd = d("litrosObd") ?: 0.0
        v.ultimoMov = ult; v.ultimoAuto = ult
        v.desnivel.restaurar(d("altMin"), d("altMax"), d("subida") ?: 0.0, d("bajada") ?: 0.0)
        base.puntos(id).forEach { if (it.lat != null && it.lon != null) v.trazar(it.lat, it.lon) }
        ajustes.corte?.split(';')?.takeIf { it[0] == "$id" }?.let { c -> v.corte = c.drop(1).map { it.toDoubleOrNull() } }
        viaje = v; Registro.abrir(id, obd.registro()); Registro.evento("Android había cerrado la app: se retoma")
        if (pared() - ult > 10 * 60_000L) { cerrar(aMano = false); terminoSolo = false } else acomodar()
    }

    private fun bajarPuntos() {
        val v = viaje ?: return
        if (pendientes.isNotEmpty()) base.guardarPuntos(v.id, pendientes)
        pendientes = ArrayList()
        base.actualizarViaje(v.id, resumen(v))
    }
    private fun bajarAndado() {
        val a = auto
        if (a != null && andKm > 0.001 && !simulado) base.sumarAndado(a.id, pared(), andKm, andKmObd, andLitros)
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
        val t = SystemClock.elapsedRealtime(); val ahora = pared()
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
        if (c != null) { fuenteObd = c.fuente; obdMedido = c.medido; if ((viaje?.duda ?: 0) == 0) { andKmObd += km; andLitros += (base0?.valor ?: 0.0) * dt / 3600 }; viaje?.let { it.kmObd += km; it.litrosObd += gastado; it.contar(c, gastado) } }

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
            // Se compara con lo que había justo antes: el nivel filtrado baja con lo que se gasta, y el de la última vez que estuvo quieto puede ser de hace dos viajes.
            if (tanque.salto) { tSalto = t; previo?.let { recarga.antes = tanque.aguja(it) }; Registro.evento("El nivel saltó de ${previo?.roundToInt()} a ${tanque.nivel?.roundToInt()} % (sin escalar)") }
            datos.poner(Clave.NIVEL, tanque.aguja(tanque.nivel), crudo.fuente, 45_000)
        }
        porNivel.sumar(datos.valor(Clave.NIVEL), km)
        // Con el viaje cortado no: la persona puede haberse bajado con el celu.
        if ((vel ?: 99.0) <= 5 && viaje != null && viaje?.corte == null) sensores.ultimoRumbo?.let { datos.poner(Clave.RUMBO, it, Fuente.GPS, 2500) }
        // Con el flotador sólo cuenta una medida asentada, y si hubo tiempo de cargar: recién arrancado, o parado un minuto. O si el nivel ya saltó.
        val cap = a?.tanque; val n = datos.leer(Clave.NIVEL)?.let { if (it.fuente == Fuente.AUTO) it.valor else if (tSalto > 0 && t - tSalto < 30_000) it.valor else tanque.aguja(tanque.firme)?.takeIf { trasPausa || parado > 60 } }
        if (cap != null && n != null) recarga.sumar(n, t, cap)?.let { x -> detectada(a, Cargado(x.litros, x.antes, x.despues, ahora - (t - x.hora))) }
        // Sólo los km del auto: sin un viaje ni un auto conectado, puede ser la persona caminando con la app abierta.
        if (viaje?.duda == Viaje.SEGURO || viaje == null && (conectado || motor)) andKm += km
        mirarMotor(t)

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

        if (v != null) { grabar(v, ahora, dt, vel, km, alt); Registro.fila(datos, v.km, v.litrosObd); if (t - tCelu > 60_000) { tCelu = t; Registro.celu(ctx) } } else empezarSolo(vel, t)
        if (t - tAndado > 60_000) bajarAndado()
        if (aLaVista) { val l = if (datos.valor(Clave.LATITUD) == null && t - tUltima > 5000) sensores.ultima().also { ultima = it; tUltima = t } else ultima; Clima.revisar(datos.valor(Clave.LATITUD) ?: l?.latitude, datos.valor(Clave.LONGITUD) ?: l?.longitude) }
        if (t - tControl > 15_000) { tControl = t; controlarConexion(t) }
        if (v != null && ahora / 1000 % 5 == 0L) Servicio.actualizar()
    }

    /** Cuánto se espera a que el auto se identifique antes de preguntar: el OBD2 tarda en conectar. */
    const val ESPERA_AUTO = 45_000L
    private fun grabar(v: Viaje, ahora: Long, dt: Double, vel: Double?, km: Double, alt: Double?) {
        if (v.duda == Viaje.CUAL && !v.pregunto && ahora - v.inicio > ESPERA_AUTO) { v.pregunto = true; com.tablero.app.AvisoViaje.mostrar(ctx, v.id, v.inicio, v.duda) }
        v.km += km
        avisarQueGraba(v, SystemClock.elapsedRealtime())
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
        if ((vel ?: 0.0) >= ReglasViaje.A_PIE) { v.ultimoAuto = ahora; v.fotoAuto = null } else if (v.fotoAuto == null) v.fotoAuto = v.foto(ahora)
        val enAuto = conectado || motor; val cortado = v.corte?.get(0)?.let { ahora - it.toLong() }
        // Se cayó el OBD2 pero se sigue andando a velocidad de auto: es el mismo viaje, y ahora termina cuando deje de andar.
        if (cortado != null && !enAuto && v.origen != Origen.AUTO && (vel ?: 0.0) >= ReglasViaje.DE_AUTO) { v.corte = null; ajustes.corte = null; v.huboAuto = false; Registro.evento("Sin OBD2, pero se sigue andando") }
        else if (!enAuto && cortado == null && !v.huboAuto && v.origen != Origen.MANO) { if (ahora - v.ultimoAuto >= ReglasViaje.sinAndar(Actividad.activa, tPie > v.ultimoAuto, ajustes.espera)) { v.corte = v.fotoAuto; cerrar(aMano = false) } }
        else if (ReglasViaje.termino(enAuto, cortado, ajustes.espera, ahora - v.ultimoMov)) cerrar(aMano = false)
    }

    /* ---------- con varios celus ---------- */

    /** Otro celu de la cuenta está grabando este mismo viaje: éste no graba ni usa el adaptador, y cada minuto pregunta si el otro sigue. */
    @Volatile var cedido = false; private set
    private var tCedido = 0L
    private fun avisarQueGraba(v: Viaje, t: Long) {
        if (!Nube.hay || Nube.equipos < 2 || v.simulado || v.insiste || t - v.tVivo < 25_000) return
        v.tVivo = t; Nube.vivo(v, datos.valor(Clave.LATITUD), datos.valor(Clave.LONGITUD)) { manda, otro, desde -> if (!manda) h.post { if (viaje === v) ceder(v, otro ?: "otro celu", desde) } }
    }
    private fun ceder(v: Viaje, otro: String, desde: Long) {
        Registro.evento("Graba $otro: este celu deja de grabar"); bajarPuntos(); viaje = null; ajustes.corte = null; Registro.cerrar(); vistas.clear(); com.tablero.app.AvisoViaje.sacar(ctx, v.id)
        // Lo de antes de que empezara el otro es de este celu; lo demás ya lo tiene el otro.
        if (v.duda != Viaje.SEGURO || !recortar(v.id, desde)) { Registro.descartar(ctx, v.id, base, "otro-celu"); base.borrarViaje(v.id) }
        // Lo que se sumó desde entonces lo cuenta el otro.
        andKm = 0.0; andKmObd = 0.0; andLitros = 0.0; base.writableDatabase.execSQL("DELETE FROM andado WHERE viaje IS NULL AND auto=${v.auto} AND t>$desde")
        cedido = true; tCedido = SystemClock.elapsedRealtime(); avisar("Está grabando $otro. Este celu deja de grabar, para no repetir el viaje.")
        dudas = base.dudas(); leerNiveles(); acomodar(); Servicio.actualizar(); com.tablero.app.celu.Puente.avisarCambio(); Nube.dejo(); Nube.pronto()
    }
    private fun esperarAlOtro(t: Long) {
        if (t - tCedido < 60_000) return; tCedido = t
        Nube.vivo(null, null, null) { manda, _, _ -> if (manda) h.post { if (cedido) { cedido = false; acomodar(); Servicio.actualizar() } } }
    }
    /** Deja el viaje hasta esa hora, con los números de esa parte. Devuelve si vale la pena guardarlo. */
    private fun recortar(id: Long, fin: Long): Boolean {
        val m = base.viaje(id) ?: return false; val ps = base.puntos(id).filter { it.t <= fin }; val r = FloatArray(1); var km = 0.0; var mov = 0.0
        val u = ps.filter { it.lat != null && it.lon != null }; for ((a, b) in u.zipWithNext()) { android.location.Location.distanceBetween(a.lat!!, a.lon!!, b.lat!!, b.lon!!, r); km += r[0] / 1000 }
        for ((a, b) in ps.zipWithNext()) if ((b.vel ?: 0.0) > 1.5) mov += (b.t - a.t).coerceAtMost(10_000) / 1000.0
        if (!ReglasViaje.seGuarda(km)) return false
        val d = { k: String -> (m[k] as? Number)?.toDouble() }; val parte = (km / (d("km") ?: km).coerceAtLeast(0.001)).coerceAtMost(1.0); val alt = ps.mapNotNull { it.altura }
        base.borrarPuntosDesde(id, fin); base.actualizarViaje(id, ContentValues().apply { put("fin", fin); put("km", km); put("segMov", mov); put("velMax", ps.mapNotNull { it.vel }.maxOrNull()); put("altMin", alt.minOrNull()); put("altMax", alt.maxOrNull())
            for (k in listOf("litros", "litrosObd", "kmObd", "subida", "bajada")) d(k)?.let { put(k, it * parte) } }); base.buscarParadas(id)
        return true
    }
    /** Dos autos eran el mismo, cargado en dos celus. */
    fun seUnieron(va: Long, queda: Long) { h.post { if (ajustes.autoActivo == va) ajustes.autoActivo = queda; viaje?.takeIf { it.auto == va }?.auto = queda; releerAuto() } }

    private fun empezarSolo(vel: Double?, t: Long) {
        if ((vel ?: 0.0) > 5) terminoSolo = false
        if (maxOf(hueleObd, hueleGps) in 1 until t) dejarDeOler() else if (hueleGps in 1 until t) { hueleGps = 0; acomodar() }
        if (!ajustes.asistente) return
        if (cedido) return esperarAlOtro(t)
        if (ajustes.iniciarAuto && conectado && !paradoAMano && !terminoSolo) return abrir(Origen.AUTO)
        if (motor && ajustes.iniciarObd && !mismaMarcha()) return abrir(Origen.OBD)
        // Unos segundos seguidos: el GPS recién prendido puede inventar una velocidad.
        val gps = datos.leer(Clave.VELOCIDAD, Fuente.GPS)?.valor ?: 0.0; rapido = if (gps >= if (enVehiculo) ReglasViaje.A_PIE else ReglasViaje.DE_AUTO) rapido + 1 else 0
        // Recién frenado a mano no se vuelve a preguntar: fue la persona la que no quiso grabar.
        // Si Android ya dijo que es un vehículo, alcanza con ver que anda.
        if (rapido >= (if (enVehiculo) 4 else 8) && ajustes.iniciarMov && !conectado && !motor && t > callado && pared() - tFrenado > 30 * 60_000) { rapido = 0; abrir(Origen.MOVIMIENTO) }
    }
    /** El motor no se apagó desde que la persona frenó el viaje: no quiere grabar éste. */
    private fun mismaMarcha(): Boolean {
        if (tFrenado == 0L) return false
        val lleva = datos.valor(Clave.TIEMPO_MOTOR) ?: return pared() - tFrenado < 30 * 60_000
        return pared() - (lleva * 1000).toLong() - 60_000 < tFrenado
    }

    /** Al sacar la llave, la Rampage sigue diciendo 175 vueltas unos segundos: con menos de 300 el motor no anda. */
    private fun mirarMotor(t: Long) {
        if ((datos.leer(Clave.RPM, Fuente.OBD)?.valor ?: 0.0) > 300) tMotor = t
        val anda = tMotor > 0 && t - tMotor < 12_000; if (anda == motor) return
        motor = anda; val v = viaje; Registro.evento("Motor ${if (anda) "en marcha" else "apagado"}, por el OBD2")
        if (v != null && !conectado) { if (anda) { v.corte = null; ajustes.corte = null } else if (v.huboAuto) guardarCorte(v) }
        if (v != null && anda) { v.huboAuto = true; esMio(v) }
        if (!anda) paradoAMano = paradoAMano && conectado
        Servicio.actualizar()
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
        val v = viaje ?: return if (cedido) "Graba otro celu" to "Este viaje ya lo está guardando el otro" else if (conectado) "Tablero" to "Conectado a Android Auto" else "Esperando un viaje" to "Se graba solo al salir"
        if (v.duda != Viaje.SEGURO) return (if (v.duda == Viaje.CUAL) "¿En qué auto vas?" else "¿Es un viaje en tu auto?") to "Lo grabo por las dudas: ${"%.1f".format(v.km).replace('.', ',')} km"
        val min = ((pared() - v.inicio) / 60000).toInt()
        if (v.corte != null) return (if (v.origen == Origen.OBD) "Motor apagado" else "Android Auto desconectado") to "El viaje se cierra solo si no lo volvés a conectar"
        return "Grabando el viaje" to "${"%.1f".format(v.km).replace('.', ',')} km, $min min"
    }
}
