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
class Viaje(val id: Long, val inicio: Long, /** Null: un vehículo que no se pudo identificar, o va a pie. */ @Volatile var auto: Long?, @Volatile var simulado: Boolean, val origen: Origen = Origen.AUTO, @Volatile var modo: Modo = Modo.VEHICULO) {
    /** Android dijo que va así, y no se dedujo sólo de la velocidad. */
    var seguro = false
    val vehiculo get() = modo == Modo.VEHICULO
    /** A pie: hasta dónde se contó la distancia, y el lugar del que todavía no se fue. */
    var ancla: DoubleArray? = null; var lugar: DoubleArray? = null
    /** El adaptador puede cortarse muchas veces: se avisa una por viaje. */
    @Volatile var avisoObd = false
    /** La persona lo empezó a mano aunque otro celu ya estaba grabando: no se cede. */
    @Volatile var insiste = false
    /** Cuándo se avisó por última vez que se está grabando. */
    var tVivo = 0L
    /** La última vez que fue a velocidad de auto, y cómo estaba el viaje ahí: después, puede ser la persona caminando. */
    var ultimoAuto = inicio; var fotoAuto: List<Double?>? = null; var freno = false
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
    /** Cuándo se frenó a mano un viaje, o una caminata. */
    private var tFrenado = 0L; private var tFrenadoPie = 0L
    /** A pie o en bici, según Android, y desde cuándo. */
    private var andando: Modo? = null; private var desdePie = 0L
    /** Hasta cuándo se mira con el GPS si salió a caminar, cuándo se miró, y cuánto descansar si no era nada. */
    private var huelePie = 0L; private var tOlioPie = 0L; private var descanso = DESCANSO
    /** Lo que ya anduvo mientras se miraba: si salió, el trayecto empieza ahí. */
    private var previos = ArrayList<Punto>(); private var miraDesde = 0L
    /** Con la ubicación todo el tiempo: dónde está parado y desde cuándo, y por dónde fue desde que se movió de ahí. */
    private var reposo: Punto? = null; private var tReposo = 0L; private var salida = ArrayList<Punto>(); private var fuera = 0
    /** Hasta cuándo se mira con GPS, hasta cuándo no se escucha al sensor de movimiento, y cuánto descansa la próxima vez. */
    private var atento = 0L; private var sordo = 0L; private var pausa = SORDERA; private var sale = false
    private const val SORDERA = 60_000L
    /** Parado, alcanza con esto para dejar una marca buena de cuándo llegó ([Rastro.MARCA]) y volver a apagar el GPS. */
    private const val LLEGADA = 6 * 60_000L
    private val meneo by lazy { Meneo(ctx, h) { atender() } }
    /**
     * Algo dice que se mueve: se prende el GPS dos minutos. Si sigue donde estaba, se apaga, y cada vez descansa más (de 1 a
     * 4 minutos) antes de volver a escuchar al sensor, que también salta yendo de la cocina al baño.
     */
    private fun atender() {
        val t = SystemClock.elapsedRealtime(); if (viaje != null || !vigila || cedido || conectado || t < atento) return
        mirarHasta(t + 120_000); sordo = atento + pausa; pausa = minOf(pausa * 2, 4 * SORDERA); sale = true; acomodar()
    }
    private fun mirarHasta(x: Long) { atento = x; h.removeCallbacks(calma); h.postDelayed(calma, x - SystemClock.elapsedRealtime() + 500) }
    private val calma = object : Runnable { override fun run() { acomodar(); val t = SystemClock.elapsedRealtime(); if (sordo > t) { h.removeCallbacks(this); h.postDelayed(this, sordo - t + 500) } } }
    /** Por dónde anduvo la última media hora sin ningún trayecto en marcha: si llegó caminando al auto, eso también se guarda. */
    private var camino = ArrayDeque<Punto>()
    private fun anotarCamino(p: Punto) { if (p.t <= (camino.lastOrNull()?.t ?: 0)) return; camino.addLast(p); while (p.t - camino.first().t > 30 * 60_000) camino.removeFirst() }
    private val vigila get() = ajustes.asistente && ajustes.siempre && (ajustes.iniciarMov || ajustes.iniciarPie)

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
    private var sondaNo = 0; private var sondaLibre = true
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
    val hayObd get() = if (emulador) peaje else candidatos().isNotEmpty() || ajustes.obdEquipo != null
    /** El de cada auto. */
    @Volatile var adaptadores: List<Adaptador> = emptyList(); private set
    private val tieneObd get() = adaptadores.isNotEmpty() || ajustes.obdEquipo != null
    /** Con el que se está hablando, o probando; y cuál toca. */
    @Volatile private var enUso: Adaptador? = null; private var turno = 0
    /** Los que pueden ser: si se sabe en qué auto va, el suyo. Si no, todos, uno por vez, empezando por el del auto en uso: el que conteste dice qué auto es. */
    private fun candidatos(): List<Adaptador> { val v = viaje?.takeIf { it.vehiculo && it.auto != null }; return if (v != null) adaptadores.filter { it.auto == v.auto } else adaptadores.sortedBy { it.auto != auto?.id }.distinctBy { it.mac } }
    /** El que se muestra: el conectado y, si no, el del auto en uso. */
    val adaptador get() = enUso?.takeIf { obd.estado == EstadoObd.CONECTADO } ?: adaptadores.firstOrNull { it.auto == auto?.id }
    fun ponerAdaptador(cual: Long?, mac: String, nombre: String?, ble: Boolean) = h.post {
        val a = cual ?: auto?.id ?: base.guardarAuto(null, ContentValues()).also { elegirAuto(it) }
        base.ponerAdaptador(Adaptador(a, mac, nombre, ble)); releerAdaptadores()
        // Si es de un solo auto, encontrarlo dice en cuál va. El Wi-Fi no: no se sabe cuál es.
        if (mac != "wifi") Huellas.de(Huellas.ADAPTADOR, mac)?.let { base.ponerHuella(it, if (adaptadores.count { x -> x.mac == mac } > 1) null else a) }
        reiniciarObd()
    }
    fun sacarAdaptador(cual: Long?) = h.post {
        val a = cual ?: auto?.id ?: return@post; val mac = adaptadores.firstOrNull { it.auto == a }?.mac; base.sacarAdaptador(a); releerAdaptadores()
        if (mac != null) Huellas.de(Huellas.ADAPTADOR, mac)?.let { k -> base.writableDatabase.delete("huella", "clave=?", arrayOf(k)); adaptadores.singleOrNull { it.mac == mac && mac != "wifi" }?.let { base.ponerHuella(k, it.auto) } }
        reiniciarObd()
    }
    private fun releerAdaptadores() { adaptadores = base.adaptadores() }
    /** El que era único pasa al auto en uso. */
    private fun mudarAdaptador() {
        val mac = ajustes.obdEquipo; val a = auto
        if (mac != null && a != null) { if (base.adaptadores().none { it.auto == a.id }) { base.ponerAdaptador(Adaptador(a.id, mac, ajustes.obdNombre, ajustes.obdBle, ajustes.p.getInt("obdForma", -1))); if (mac != "wifi") Huellas.de(Huellas.ADAPTADOR, mac)?.let { if (it !in base.huellas()) base.ponerHuella(it, a.id) } }; ajustes.obdEquipo = null }
        releerAdaptadores()
    }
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
    /** Va en un vehículo que no se pudo identificar. */
    private val desconocido get() = viaje?.let { it.vehiculo && it.auto == null } == true
    /** Sin saber qué auto es, el nivel va aparte: no se mezcla con el de ninguno. */
    private val claveNivel get() = if (simulado) "prueba" else if (desconocido) "duda" else "${auto?.id}"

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
        obd = Obd(datos, { mirando.isNotEmpty() || hueleObd > 0 || viaje?.let { it.vehiculo && (it.huboAuto || pared() - it.inicio < 5 * 60_000) } == true }, ::abrirObd, ::cambioObd)
        obd.alAnotar = Registro::lineaObd
        h.post {
            auto = base.autos().let { l -> l.firstOrNull { it.id == ajustes.autoActivo } ?: l.firstOrNull() }
            mudarAdaptador(); arreglar()
            leerNiveles()
            recalcularCargas()
            ajustes.andando?.split(';')?.let { (m, t) -> if (pared() - t.toLong() < 3 * 3600_000L) { andando = Modo.de(m); desdePie = t.toLong() } }
            retomar()
            tAnterior = SystemClock.elapsedRealtime(); mirarHasta(tAnterior + LLEGADA); latir()
            h.postDelayed(latido, 1000); h.postDelayed({ repasar() }, 5000)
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
        oido = 0; sondaNo = 0; sondaLibre = false; mirando -= "auto"; datos.borrar(Fuente.AUTO)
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
        if (!proyectando && !autoConectado && viaje == null && !enVehiculo) return
        val estado = runCatching {
            ctx.contentResolver.query(android.net.Uri.parse("content://androidx.car.app.connection"), arrayOf("CarConnectionState"), null, null, null)
                .use { c -> if (c != null && c.moveToNext()) c.getColumnIndex("CarConnectionState").let { if (it >= 0) c.getInt(it) else 0 } else 0 }
        }.getOrNull()
        if (estado != decia) { decia = estado; Registro.evento("Al preguntarle a Android Auto contesta $estado (2 es conectado)") }
        // Se conectó y el aviso no llegó: con la app dormida, Android a veces no lo entrega. Después de un corte tiene que haber dicho que no, por si quedó vieja la respuesta.
        if (!proyectando && !autoConectado) { if (estado != null && estado != CarConnection.CONNECTION_TYPE_PROJECTION) sondaLibre = true else if (estado != null && sondaLibre) { sondaSirve = true; sondaNo = 0; Registro.evento("Android Auto estaba conectado, sin haber avisado"); cambioConexion { proyectando = true; mudo = false; oido = 0 }; if (ajustes.tactil) com.tablero.app.auto.Sentidos.prender(ctx) }; return }
        if (estado == CarConnection.CONNECTION_TYPE_PROJECTION) { sondaSirve = true; sondaNo = 0 }
        // Dos veces seguidas, para no cortar por una respuesta suelta.
        else if (estado != null && sondaSirve && ++sondaNo >= 2) return cortado()
        if (!mudo && oido > 0 && t - oido > 120_000) { mirando -= "auto"; datos.borrar(Fuente.AUTO); cambioConexion { mudo = true } }
    }

    /** Aplica un cambio de conexión y, si de verdad cambió, saca o borra la foto del viaje. */
    private fun cambioConexion(aplicar: () -> Unit) {
        val antes = conectado
        aplicar()
        val v = viaje?.takeIf { it.vehiculo }
        if (conectado) {
            // Se volvió a conectar a tiempo: es el mismo viaje.
            v?.corte = null; ajustes.corte = null; if (v != null) { v.huboAuto = true; if (v.auto == null) resolverAuto() }
            // Cada conexión nueva graba, aunque en la anterior se haya frenado a mano. Un microcorte no cuenta como nueva.
            if (!antes) { if (obd.estado != EstadoObd.CONECTADO) obd.reintentar(); terminoSolo = false; if (SystemClock.elapsedRealtime() - sueltoDesde > 8_000) paradoAMano = false }
        } else if (antes) { sueltoDesde = SystemClock.elapsedRealtime(); if (v != null && !motor) guardarCorte(v) }
        if (!conectado && antes && v == null) vistas.clear()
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
    fun hacenFalta() = viaje != null || autoConectado || (ajustes.asistente && (ajustes.iniciarAuto || ajustes.iniciarObd && tieneObd || ajustes.iniciarMov || ajustes.iniciarPie))

    /** Con el aviso a la vista: siempre que esté haciendo algo, y mientras espera, si la persona no lo ocultó. */
    fun conServicio() = viaje != null || autoConectado || cedido || maxOf(hueleObd, hueleGps, huelePie) > SystemClock.elapsedRealtime() || ajustes.avisoEspera || vigila

    /** Prende y apaga lo que haga falta: el GPS y el servicio. */
    fun acomodar() = h.post {
        val t = SystemClock.elapsedRealtime(); sensores.prender(mirando.isNotEmpty() || viaje != null || t < maxOf(hueleGps, huelePie))
        Rastreo.poner(ctx, when { viaje != null || t < maxOf(hueleGps, huelePie) -> Rastreo.Ritmo.VIAJE; !vigila || cedido || conectado -> Rastreo.Ritmo.NADA; t < atento -> Rastreo.Ritmo.ATENTO; meneo.hay || Actividad.activa -> Rastreo.Ritmo.QUIETO; else -> Rastreo.Ritmo.CIEGO }, hilo.looper)
        meneo.poner(Rastreo.ritmo == Rastreo.Ritmo.QUIETO && t >= sordo)
        Actividad.poner(ctx, ajustes.asistente && (ajustes.iniciarMov || ajustes.iniciarPie || ajustes.iniciarObd && tieneObd))
        olfato.prestar(viaje == null && !conectado && ajustes.asistente && (ajustes.iniciarMov || ajustes.iniciarObd && tieneObd))
        // El OBD2 se busca sólo con el auto, un viaje o la app a la vista: todo el día gastaría batería.
        enUso?.let { x -> if (!emulador && candidatos().none { it.mac == x.mac }) { obd.parar(); enUso = null } }
        if (hayObd && !cedido && (viaje?.vehiculo == true || conectado || mirando.isNotEmpty() || t < hueleObd)) obd.arrancar() else obd.parar()
        if (hacenFalta()) { if (conServicio()) Servicio.prender(ctx) else Servicio.apagar(ctx); Vigia.programar(ctx) } else { Servicio.apagar(ctx); Vigia.apagar(ctx) }
        // Grabando, el procesador no se duerme con la pantalla apagada.
        if (viaje != null || t < maxOf(hueleObd, hueleGps, huelePie)) { if (!despierto.isHeld) despierto.acquire() } else if (despierto.isHeld) despierto.release()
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
        val cuando = pared() - hace; val v = viaje
        when (q) {
            Actividad.Que.VEHICULO -> { enVehiculo = entra; if (entra) { tPie = 0; anda(null); if (v?.vehiculo == true) v.seguro = true else if (hace < 10 * 60_000L) {
                // Si sólo se había supuesto que iba a pie, todo el trayecto era en el vehículo.
                if (v != null && !v.seguro && v.velMax > ReglasViaje.RODANDO) convertir(v, Modo.VEHICULO) else { if (v != null) cerrar(false, cuando); oler("vehículo") }
            } } }
            Actividad.Que.A_PIE, Actividad.Que.BICI -> if (entra) {
                enVehiculo = false; tPie = cuando
                // Se bajó: lo que se vio del auto anterior no dice nada del próximo.
                if (v?.vehiculo != true && !conectado && !motor && tVista < cuando) vistas.clear()
                val m = if (q == Actividad.Que.BICI) Modo.BICI else Modo.PIE; anda(m, cuando)
                if (v != null && !v.seguro && v.modo != m && v.origen == Origen.MOVIMIENTO && !v.huboAuto && v.velMax < if (m == Modo.BICI) 45.0 else 22.0) convertir(v, m)
                else if (v != null && !v.vehiculo && v.modo != m) cerrar(false, cuando)
                else if (v?.modo == m) v.seguro = true
                if (viaje == null) { dejarDeOler(); atender(); mirarPie(); Vigia.programar(ctx) }
            }
            // Un semáforo largo también es estar quieto: el viaje lo cierra el tiempo sin andar, no esto.
            Actividad.Que.QUIETO -> if (entra && hace < 10 * 60_000L) { anda(null); if (viaje == null) { enVehiculo = false; if (maxOf(hueleGps, huelePie) > 0) dejarDeOler() } }
        }
    }
    private fun anda(m: Modo?, desde: Long = 0) { andando = m; desdePie = desde; ajustes.andando = m?.let { "${it.name};$desde" } }

    /* ---------- a pie y en bici ---------- */

    const val DESCANSO = 3 * 60_000L
    /** Cada cuánto suena la alarma de [Vigia]: grabando, cada minuto; esperando, cada diez, o apenas haga falta mirar si salió a caminar. */
    fun proximaAlarma(): Long = if (viaje != null) 60_000L else if (andando != null && ajustes.iniciarPie) (ReglasViaje.CAMINA - (pared() - desdePie)).let { if (it > 0) it + 1000 else maxOf(descanso - (SystemClock.elapsedRealtime() - tOlioPie), 60_000L) } else 600_000L
    /**
     * Camina hace un minuto: se prende el GPS un rato para ver si salió. Si no se aleja (anda por la casa) se apaga, y cada
     * vez descansa más antes de volver a mirar.
     */
    private fun mirarPie() {
        val t = SystemClock.elapsedRealtime(); if (andando == null || !ajustes.iniciarPie || !ajustes.asistente || viaje != null || conectado || motor || cedido || huelePie > 0) return
        if (pared() - desdePie < ReglasViaje.CAMINA || pared() - tFrenadoPie < 30 * 60_000 || tOlioPie > 0 && t - tOlioPie < descanso) return
        mirar(t); acomodar()
    }
    private fun mirar(t: Long) { tOlioPie = t; miraDesde = pared(); huelePie = t + 180_000; previos = ArrayList(salida) }
    private fun noSalio() {
        // Si no se alejó de donde estaba, el GPS ya miró bastante; si llegó a otro lado, falta ver que se quede.
        val lejos = reposo?.let { r -> previos.lastOrNull()?.let { Paradas.metros(r.lat!!, r.lon!!, it.lat!!, it.lon!!) > 60 } } ?: false
        huelePie = 0; previos = ArrayList(); descanso = minOf(descanso * 2, 4 * DESCANSO); quedarse(null); if (!lejos) mirarHasta(tReposo + 20_000); acomodar()
    }
    private fun quedarse(p: Punto?) { reposo = p; tReposo = SystemClock.elapsedRealtime(); if (p == null) mirarHasta(tReposo + LLEGADA); salida = if (p == null) ArrayList() else arrayListOf(p); fuera = 0 }

    /**
     * Llegó una ubicación de [Rastreo]. Sin viaje, se mira si se fue de donde estaba: con dos seguidas afuera, o una con
     * velocidad, se prende el GPS para confirmarlo. Lo andado desde ahí se guarda, y el trayecto empieza en el momento justo.
     */
    fun rastro(l: android.location.Location) {
        sensores.respaldo(l); latir(); SystemClock.elapsedRealtime().let { if (Rastreo.ritmo == Rastreo.Ritmo.ATENTO && it >= atento || Rastreo.ritmo == Rastreo.Ritmo.QUIETO && !meneo.armado && it >= sordo) acomodar() }; if (viaje != null || cedido || !l.hasAccuracy()) return
        val t = SystemClock.elapsedRealtime(); val p = Punto(pared() - ((SystemClock.elapsedRealtimeNanos() - l.elapsedRealtimeNanos) / 1_000_000).coerceIn(0, 60_000), l.latitude, l.longitude, if (l.hasSpeed()) l.speed * 3.6 else null, null, null, null, null)
        if (ajustes.asistente && !simulado) Pisada(p.t, p.lat!!, p.lon!!, p.vel, l.accuracy.toDouble()).let { if (Rastro.guarda(pisada, it, sale)) { pisada = it; if ((it.precision ?: 99.0) <= 35) sale = false; base.pisar(it) } }
        if (!vigila || conectado || l.accuracy > 60) return
        if (l.accuracy <= 30) anotarCamino(p)
        val r = reposo ?: return quedarse(p).also { acomodar() }; val d = Paradas.metros(r.lat!!, r.lon!!, p.lat!!, p.lon!!)
        val veloz = (p.vel ?: 0.0) > ReglasViaje.RODANDO && l.accuracy <= 30 && d > 25
        if (d <= maxOf(60.0, l.accuracy * 1.5) && !veloz) { fuera = 0; if (huelePie == 0L) {
            // Los últimos minutos quedan: los primeros metros, hasta notar que salió, también son del trayecto.
            salida += p; salida.removeAll { p.t - it.t > 180_000 } }; return }
        fuera++; if (t >= sordo) atender(); if (salida.size < 600 && p.t > (salida.lastOrNull()?.t ?: 0)) salida += p
        if (huelePie > 0 || fuera < 2 && !veloz || tOlioPie > 0 && t - tOlioPie < 30_000) return
        android.util.Log.i("Nucleo", "Se movió de donde estaba"); rapido = 0; pausa = SORDERA; sordo = 0
        if (ajustes.iniciarObd && tieneObd && !emulador) { hueleObd = t + 150_000; obd.reintentar() }
        if (ajustes.iniciarMov) hueleGps = t + 120_000
        mirar(t); acomodar()
    }
    /** Lo que estuvo sin moverse antes de salir no es del trayecto. */
    private fun desdeQueSalio(ps: List<Punto>): ArrayList<Punto> { val a = ps.firstOrNull() ?: return ArrayList(); return ArrayList(ps.drop(ps.indexOfLast { Paradas.metros(a.lat!!, a.lon!!, it.lat!!, it.lon!!) < 25 }.coerceAtLeast(0))) }
    /** Se había supuesto mal cómo iba: es el mismo trayecto, contado de otra forma. */
    private fun convertir(v: Viaje, m: Modo) {
        bajarPuntos(); v.auto?.let { bajarAndado(); base.sumarAndado(it, pared(), -v.km, -v.kmObd, -v.litrosObd) }
        v.modo = m; v.seguro = true; v.auto = if (m == Modo.VEHICULO) reconocer(false) else null; medir(v, base.puntos(v.id)); v.ultimoAuto = pared(); v.fotoAuto = null
        v.auto?.let { elegirAuto(it); andKm += v.km }
        base.actualizarViaje(v.id, resumen(v).apply { put("modo", m.clave); put("auto", v.auto) }); Registro.evento("En realidad va ${m.texto.lowercase()}"); acomodar(); Servicio.actualizar()
    }
    /** El lugar, si es bastante preciso para ir a pie. */
    private fun lugarPie(): Pair<Double, Double>? = if ((datos.valor(Clave.PRECISION) ?: 999.0) > ReglasViaje.PRECISA) null else datos.valor(Clave.LATITUD)?.let { a -> datos.valor(Clave.LONGITUD)?.let { a to it } }
    private fun verPie(t: Long, ahora: Long, alt: Double?) {
        // Un minuto largo sin un lugar bueno: está adentro.
        if (t >= huelePie || ahora - maxOf(miraDesde, previos.lastOrNull()?.t ?: 0) > 75_000) return noSalio()
        juntar(ahora, alt); val u = previos.lastOrNull() ?: return; val p = previos[0]; val d = Paradas.metros(p.lat!!, p.lon!!, u.lat!!, u.lon!!); if (previos.count { it.t > miraDesde } < 10 || d < ReglasViaje.SALIO) return
        val m = if (enVehiculo) Modo.VEHICULO else andando ?: if (previos.takeLast(10).mapNotNull { it.vel }.sorted().let { it.getOrNull(it.size / 2) ?: 0.0 } > ReglasViaje.RODANDO) Modo.VEHICULO else Modo.PIE
        // Más rápido de lo que se puede: el primer lugar estaba mal.
        if (d / ((u.t - p.t) / 1000.0).coerceAtLeast(1.0) * 3.6 > if (m == Modo.VEHICULO) 180.0 else ReglasViaje.esVehiculo(m)) { previos.removeAt(0); return }
        if (if (m == Modo.VEHICULO) !ajustes.iniciarMov || ahora - tFrenado < 30 * 60_000 else !ajustes.iniciarPie || ahora - tFrenadoPie < 30 * 60_000) return noSalio()
        if (m == Modo.VEHICULO) abrir(Origen.MOVIMIENTO) else abrirPie(m, desdeQueSalio(previos))
    }
    /** El lugar de este segundo, por si resulta que salió. */
    private fun juntar(ahora: Long, alt: Double?) { val (la, lo) = lugarPie() ?: return; if (ahora - (previos.lastOrNull()?.t ?: 0) >= 950) Punto(ahora, la, lo, datos.valor(Clave.VELOCIDAD), alt, null, datos.valor(Clave.RUMBO), datos.valor(Clave.PENDIENTE)).let { previos += it; anotarCamino(it) } }
    /* ---------- el rastro ---------- */
    private var pisada: Pisada? = null; private var despierta: Vigilia? = null; private var anotada = 0L; private var tPila = 0L; private var tLatir = 0L
    /** La app está viva: queda anotado, para saber después de qué ratos no hay datos. Lo llama todo lo que la despierta. */
    private fun latir() {
        if (simulado) return; val a = pared(); if (!ajustes.asistente) { if (!ajustes.pausada) ajustes.pausada = true; despierta = null; return }
        val v = despierta
        if (v == null || a - v.hasta > Rastro.DORMIDA) { val por = if (ajustes.pausada) "pausada" else if (v != null) "dormida" else porQueVolvio(a); ajustes.pausada = false; Vigilia(a, a, por).let { despierta = it; base.vigilar(it) }; anotada = a }
        else { despierta = Vigilia(v.desde, maxOf(a, v.hasta), v.por); if (a - anotada > 30_000) { anotada = a; base.vigilar(despierta!!) } }
        if (a - tPila > 10 * 60_000) { tPila = a; anotarPila(a) }
    }
    private fun porQueVolvio(a: Long): String {
        val h = base.ultimaVigilia()?.hasta ?: return "primera"
        return if (a - SystemClock.elapsedRealtime() > h) "celu" else if (runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).lastUpdateTime }.getOrDefault(0) > h) "actualizada" else "cerrada"
    }
    private fun anotarPila(a: Long) = runCatching {
        val b = ctx.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED)) ?: return@runCatching; val nivel = b.getIntExtra("level", -1).takeIf { it >= 0 } ?: return@runCatching
        base.anotarPila(a, nivel, b.getIntExtra("plugged", 0) > 0, "${if (viaje != null) "grabando" else if (cedido) "cedido" else "espera"} ${Rastreo.ritmo.name.lowercase()} gps ${Rastreo.conGps() / 60_000} min${if (ctx.getSystemService(PowerManager::class.java).isInteractive) " pantalla" else ""}")
    }
    /** Busca en el rastro los trayectos que no se notaron en su momento. Cada rato se mira una sola vez: si la persona borra uno, no vuelve. */
    private fun repasar() {
        if (viaje != null || cedido || simulado || !ajustes.asistente) return; val a = pared(); if (ajustes.repasado == 0L) { ajustes.repasado = a; return }
        val (van, desde) = Rastro.buscar(base.rastro(ajustes.repasado, a)); ajustes.repasado = maxOf(ajustes.repasado, desde ?: 0, a - 12 * 3600_000L)
        for (x in van) {
            val i = x.ps.first().t; val f = x.ps.last().t; if (!(if (x.modo == Modo.VEHICULO) ajustes.iniciarMov else ajustes.iniciarPie) || base.tramos(i, f).isNotEmpty()) continue
            android.util.Log.i("Nucleo", "Un trayecto que no se había notado"); guardarTrayecto(x.ps.map { it.punto() }, x.modo); base.borrarRastro(i + 1, f - 1); Nube.cambioRastro(i, f)
        }
    }
    /** La persona dice que en ese rato hubo un trayecto. Devuelve el viaje, o null si el rastro no alcanza. */
    fun armar(a: Long, b: Long, cual: Long?, modo: Modo, dice: (Long?) -> Unit) = h.post {
        val (de, ps) = Rastro.mejor(base, a, b); val id = if (ps.isEmpty() || base.tramos(ps.first().t, ps.last().t).isNotEmpty()) null else guardarTrayecto(ps.map { it.punto() }, modo)
        if (id != null) { if (de == null) { base.borrarRastro(ps.first().t + 1, ps.last().t - 1); Nube.cambioRastro(ps.first().t, ps.last().t) }; if (cual != null) cambiar(id, cual, modo) }; dice(id)
    }
    private fun guardarTrayecto(ps: List<Punto>, m: Modo, minimo: Double = 0.0): Long? {
        val v = Viaje(base.abrirViaje(null, ps[0].t, false), ps[0].t, null, false, Origen.MOVIMIENTO, m); medir(v, ps); if (v.km < minimo) { base.borrarViaje(v.id); return null }
        base.guardarPuntos(v.id, ps); base.actualizarViaje(v.id, resumen(v).apply { put("origen", v.origen.name); put("modo", v.modo.clave); put("registro", 0); put("fin", ps.last().t) }); base.buscarParadas(v.id)
        Nube.pronto(); com.tablero.app.celu.Puente.avisarCambio(); return v.id
    }
    /** Llegó caminando y se subió: la caminata se guarda aparte, y el viaje empieza al subirse. */
    private fun guardarLlegada(l: Caminata.Llegada) {
        guardarTrayecto(l.pie ?: return, Modo.PIE, ReglasViaje.MIN_PEGADO)
    }
    private fun abrirPie(m: Modo, ps: ArrayList<Punto>) {
        val v = Viaje(base.abrirViaje(null, ps[0].t, simulado), ps[0].t, null, simulado, Origen.MOVIMIENTO, m)
        base.actualizarViaje(v.id, ContentValues().apply { put("origen", v.origen.name); put("modo", m.clave) }); v.seguro = andando == m; quedarse(null)
        camino.clear(); viaje = v; hueleObd = 0; hueleGps = 0; huelePie = 0; previos = ArrayList(); descanso = DESCANSO; rapido = 0
        Registro.abrir(v.id, ""); Registro.evento("Salió ${m.texto.lowercase()}")
        lugares.olvidar(); medir(v, ps); for (p in ps) v.trazar(p.lat!!, p.lon!!); pendientes = ps; ultimoPunto = ps.last().t
        acomodar(); Servicio.actualizar()
    }
    /** La distancia a pie va de lugar en lugar: la velocidad del GPS, tan despacio, no sirve para sumarla. */
    private fun caminar(v: Viaje, la: Double, lo: Double, t: Long) {
        val a = v.ancla; val l = v.lugar; if (a == null || l == null) { v.ancla = doubleArrayOf(la, lo); v.lugar = v.ancla; v.ultimoMov = t; return }
        val d = Paradas.metros(a[0], a[1], la, lo); if (d >= 12) { v.km += d / 1000; v.ancla = doubleArrayOf(la, lo) }
        if (Paradas.metros(l[0], l[1], la, lo) > ReglasViaje.LUGAR) { v.lugar = doubleArrayOf(la, lo); v.ultimoMov = t }
    }
    /** Vuelve a contar un trayecto a pie con sus puntos. */
    private fun medir(v: Viaje, ps: List<Punto>) {
        v.km = 0.0; v.segMov = 0.0; v.velMax = 0.0; v.ancla = null; v.lugar = null; var antes: Punto? = null
        for (p in ps) { if (p.lat != null && p.lon != null) caminar(v, p.lat, p.lon, p.t); val s = p.vel ?: 0.0; if (s > 1.5) antes?.let { v.segMov += (p.t - it.t).coerceAtMost(10_000) / 1000.0 }; if (v.vehiculo || s < ReglasViaje.esVehiculo(v.modo)) v.velMax = maxOf(v.velMax, s); antes = p }
        // De lugar en lugar siempre falta el último tramo: en una caminata corta es una buena parte.
        val u = ps.lastOrNull { it.lat != null && it.lon != null }; v.ancla?.let { x -> if (u != null) { v.km += Paradas.metros(x[0], x[1], u.lat!!, u.lon!!) / 1000; v.ancla = doubleArrayOf(u.lat, u.lon) } }
    }
    private fun grabarPie(v: Viaje, ahora: Long, dt: Double, vel: Double?, alt: Double?) {
        avisarQueGraba(v, SystemClock.elapsedRealtime())
        if ((vel ?: 0.0) > 1.5) v.segMov += dt
        if (vel != null && vel < ReglasViaje.esVehiculo(v.modo)) v.velMax = maxOf(v.velMax, vel)
        if (alt != null) v.desnivel.sumar(alt, altimetro.conBarometro)
        val l = lugarPie()?.takeIf { (la, lo) -> when (lugares.ver(la, lo, ahora)) { Lugares.Que.BIEN -> true; Lugares.Que.DUDA -> false; Lugares.Que.MUDANZA -> { v.ancla = null; true } } }
        if (l != null) { caminar(v, l.first, l.second, ahora); v.trazar(l.first, l.second) }
        if (ahora - ultimoPunto >= if ((vel ?: 0.0) > 1.5) 2900 else 10_000) { ultimoPunto = ahora; pendientes += Punto(ahora, l?.first, l?.second, vel, alt, null, datos.valor(Clave.RUMBO), datos.valor(Clave.PENDIENTE)) }
        if (pendientes.size >= 10 || pendientes.isNotEmpty() && ahora - pendientes[0].t > 15_000) bajarPuntos()
        if (ahora - v.ultimoMov >= ReglasViaje.QUIETO) cerrar(aMano = false)
    }
    /** Cuándo llegó: [Viaje.ultimoMov] es de unos metros antes, así que se busca cuándo pisó por primera vez el lugar donde quedó. */
    private fun llego(v: Viaje): Long { val l = base.puntos(v.id).filter { it.t >= v.ultimoMov && it.lat != null && it.lon != null }; val u = l.lastOrNull() ?: return v.ultimoMov; return l.first { Paradas.metros(it.lat!!, it.lon!!, u.lat!!, u.lon!!) < 10 }.t }
    /** Iba a pie y ahora va en un vehículo: es otro trayecto. */
    private fun seSubio(v: Viaje, t: Long, ahora: Long) {
        if (maxOf(hueleObd, hueleGps) in 1 until t) { hueleObd = 0; hueleGps = 0; acomodar() }
        rapido = if ((datos.leer(Clave.VELOCIDAD, Fuente.GPS)?.valor ?: 0.0) >= ReglasViaje.esVehiculo(v.modo)) rapido + 1 else 0
        if (rapido < 8 && !(conectado && ajustes.iniciarAuto) && !(motor && ajustes.iniciarObd)) return
        val r = rapido; cerrar(false, ahora - r * 1000L); if (r >= 8) { anda(null); rapido = r }
    }

    private fun oler(por: String) {
        val t = SystemClock.elapsedRealtime(); if (viaje?.vehiculo == true || conectado || !ajustes.asistente || t < maxOf(hueleObd, hueleGps)) return
        val seguro = por == "Bluetooth del auto" || por == "otra app" || por == "vehículo"; if (!seguro && tOlio > 0 && t - tOlio < 3 * 60_000) return
        tOlio = t; rapido = 0; if (huelePie == 0L) previos = ArrayList(salida)
        if (ajustes.iniciarObd && tieneObd && !emulador) hueleObd = t + 150_000
        if (ajustes.iniciarMov) hueleGps = t + if (seguro) 120_000 else 45_000
        if (maxOf(hueleObd, hueleGps) <= t) return
        android.util.Log.i("Nucleo", "Puede ser un viaje: $por"); obd.reintentar(); acomodar()
    }
    /** Un celu sin el sensor de movimiento: se mira cada tanto, cuando suena la alarma de [Vigia]. */
    fun alarma() { acomodar(); if (enVehiculo) oler("sigue en un vehículo") else if (!Actividad.activa && !olfato.conSensor) oler("reloj"); latir(); mirarPie(); repasar(); Nube.cadaTanto(30 * 60_000) }
    private fun dejarDeOler() { if (maxOf(hueleObd, hueleGps, huelePie) == 0L) return; hueleObd = 0; hueleGps = 0; huelePie = 0; previos = ArrayList(); acomodar() }

    fun reiniciarObd() = h.post { obd.parar(); obd.olvidarRegistro(); acomodar() }

    private fun abrirObd(): Enlace? {
        if (emulador) return if (peaje) Simulador(datos) { emulador && peaje } else null
        val l = candidatos(); val x = l.getOrNull(turno++ % maxOf(1, l.size)) ?: return null; enUso = x; obd.preferida = x.forma; val mac = x.mac
        if (mac == "wifi") return EnlaceWifi(ctx)
        if (Build.VERSION.SDK_INT >= 31 && ctx.checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) return null
        val a = ctx.getSystemService(android.bluetooth.BluetoothManager::class.java)?.adapter ?: return null
        if (!a.isEnabled) throw java.io.IOException("El Bluetooth está apagado: el adaptador no se puede buscar")
        val e = a.getRemoteDevice(mac)
        // Mientras el celu busca equipos, casi ningún adaptador acepta la conexión.
        runCatching { if (a.isDiscovering) { a.cancelDiscovery(); Thread.sleep(500) } }
        val tipo = when (e.type) { 1 -> "clásico"; 2 -> "bajo consumo"; 3 -> "los dos"; else -> "desconocido" }
        obd.cuenta("Equipo: ${x.nombre} · Bluetooth $tipo · ${if (e.bondState == 12) "vinculado" else "sin vincular"}")
        if (x.ble || e.type == 2) return EnlaceBle(ctx, e)
        return try { EnlaceClasico(e) { obd.cuenta(it) } } catch (falla: java.io.IOException) {
            if (e.type != 3) throw falla
            obd.cuenta("Probando por bajo consumo"); EnlaceBle(ctx, e)
        }
    }

    private var huboObd = false
    private fun cambioObd(e: EstadoObd, detalle: String) {
        Registro.evento("OBD2 ${e.texto.lowercase()}: $detalle")
        h.post {
            if (e == EstadoObd.CONECTADO) { huboObd = true; turno = maxOf(0, turno - 1); ver(Huellas.CHASIS, obd.vin)
                enUso?.takeIf { !emulador }?.let { x -> if (x.mac != "wifi") ver(Huellas.ADAPTADOR, x.mac); if (x.forma != obd.preferida) { base.ponerAdaptador(Adaptador(x.auto, x.mac, x.nombre, x.ble, obd.preferida)); releerAdaptadores() } } }
            else if (huboObd && e == EstadoObd.DESCONECTADO) { huboObd = false; /* Con el motor apagado no se cortó nada: la camioneta duerme sus centralitas. */ if (viaje?.avisoObd == false && motor && detalle != "Apagado") { viaje?.avisoObd = true; avisar("Se cortó el OBD2. Sigo grabando sin él.") } }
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

    /** Las huellas que se vieron desde que empezó el viaje, o desde que se conectó; y cuándo se vio la última. */
    private val vistas = LinkedHashSet<String>(); private var tVista = 0L
    /** Algo que identifica al auto en el que se está. Se puede llamar desde cualquier hilo. */
    fun ver(tipo: String, valor: String?) { val k = Huellas.de(tipo, valor) ?: return; h.post { if (!simulado) { tVista = pared(); if (vistas.add(k)) { viaje?.takeIf { it.vehiculo }?.let { base.actualizarViaje(it.id, ContentValues().apply { put("huellas", vistas.joinToString(" ")) }) }; resolverAuto() } } } }

    /**
     * El auto en el que se está, o null si no se sabe: nunca se pregunta ni se supone. Con uno solo cargado, alcanza con que
     * haya un auto que lo diga ([hayAuto]: Android Auto, el OBD2, o la persona al grabar a mano) y nada lo contradiga.
     */
    private fun reconocer(hayAuto: Boolean): Long? {
        val l = base.autos(); val c = base.huellas(); Huellas.quien(vistas, c)?.let { id -> return id.takeIf { !Huellas.choca(vistas, id, c) } }
        if (l.size == 1) return l[0].id.takeIf { hayAuto && !esAjeno(it, c) }
        // Lo que dice Android Auto, tal cual está escrito en uno solo de los autos.
        return l.filter { x -> modeloAuto != null && x.modelo.equals(modeloAuto, true) && x.marca.equals(marcaAuto, true) }.singleOrNull()?.id?.takeIf { !Huellas.choca(vistas, it, c) }
    }
    /** Es otro auto: tiene otro chasis, o Android Auto dice un modelo que no es el que se le conoce. */
    private fun esAjeno(id: Long, c: Map<String, Long?>) = Huellas.choca(vistas, id, c) || vistas.any { Huellas.tipo(it) == Huellas.MODELO && it !in c } && c.any { (k, a) -> a == id && Huellas.tipo(k) == Huellas.MODELO }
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
        val v = viaje?.takeIf { it.vehiculo }; val c = base.huellas()
        val id = reconocer(conectado || motor || v != null && (v.huboAuto || v.origen == Origen.MANO)) ?: run { v?.auto?.let { if (esAjeno(it, c)) desconocer(v, it) }; return }
        // Con Android Auto se espera a saber el modelo: si no, se aprendería como propio el Bluetooth de un auto prestado.
        if (Huellas.quien(vistas, c) != null || motor && !conectado || vistas.any { Huellas.tipo(it) == Huellas.MODELO || Huellas.tipo(it) == Huellas.CHASIS }) aprender(vistas, id, false)
        if (v == null) { if (id != auto?.id) elegirAuto(id) }
        else if (v.auto == null) {
            v.auto = id; base.actualizarViaje(v.id, ContentValues().apply { put("auto", id) }); elegirAuto(id); Registro.evento("Se sabe qué auto es")
            // Los km recién cuentan para el consumo desde que se sabe que son del auto.
            andKm += v.km; andKmObd += v.kmObd; andLitros += v.litrosObd; com.tablero.app.celu.Puente.avisarCambio()
        }
        // El chasis no se equivoca: si el viaje estaba anotado en otro auto, se corrige.
        else if (v.auto != id && Huellas.quien(vistas.filter { Huellas.tipo(it) == Huellas.CHASIS }, base.huellas()) == id) {
            bajarAndado(); v.auto = id; base.actualizarViaje(v.id, ContentValues().apply { put("auto", id) }); elegirAuto(id); Registro.evento("El chasis dice que es otro auto: se corrige")
        }
    }
    /** Se había anotado en el único auto que hay, y resultó ser otro. */
    private fun desconocer(v: Viaje, id: Long) {
        bajarAndado(); base.sumarAndado(id, pared(), -v.km, -v.kmObd, -v.litrosObd); v.auto = null; base.actualizarViaje(v.id, ContentValues().apply { putNull("auto") })
        ajustes.olvidarNivel("duda"); leerNiveles(); Registro.evento("No es un auto conocido")
    }
    /** Los autos entre los que hay que elegir: primero el preferido, después el último que se usó. */
    fun opciones(): List<Auto> = base.autos().sortedWith(compareBy({ !it.preferido }, { it.id != ajustes.autoActivo }))
    fun elegirAuto(id: Long) { ajustes.autoActivo = id; releerAuto(); acomodar() }
    fun releerAuto() {
        val l = base.autos()
        auto = l.firstOrNull { it.id == ajustes.autoActivo } ?: l.firstOrNull(); mudarAdaptador()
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
        if (base.cargas(a.id).any { kotlin.math.abs(it.hora - x.hora) < 90 * 60_000L }) return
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
    /** La persona corrige cómo fue un viaje terminado: en qué auto (null, uno que no es suyo), a pie o en bici. */
    fun cambiar(cual: Long, id: Long?, modo: Modo) = h.post {
        if (viaje?.id == cual) return@post; val m = base.viaje(cual) ?: return@post; val a = id.takeIf { modo == Modo.VEHICULO }; bajarAndado(); base.pasarAndado(m, a)
        // Lo que midió el OBD2 vale para cualquiera. Lo estimado salía del promedio de otro auto.
        val medido = modo == Modo.VEHICULO && ((m["litrosObd"] as? Number)?.toDouble() ?: 0.0) > 0; val c = if (medido) null else a?.let { promedioDe(it) }; val precio = a?.let { x -> base.cargas(x).firstOrNull { it.precio != null && it.litros > 0 }?.let { it.precio!! / it.litros } }
        base.actualizarViaje(cual, ContentValues().apply { put("auto", a); put("modo", modo.clave); put("precio", precio); if (!medido) { put("litros", c?.let { it.valor * ((m["km"] as? Number)?.toDouble() ?: 0.0) / 100 }); put("medido", 0); put("fuente", c?.fuente) } })
        // Aprende: la próxima vez que se vean estas huellas, ya se sabe qué auto es.
        if (a != null) aprender((m["huellas"] as? String)?.split(' ').orEmpty(), a, true)
        recalcularCargas(); com.tablero.app.celu.Puente.avisarCambio()
    }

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
        if (auto == null && origen != Origen.MOVIMIENTO) elegirAuto(base.guardarAuto(null, ContentValues()))
        // Por movimiento, empieza donde y cuando salió, no cuando se confirmó.
        val llega = if (simulado || !ajustes.asistente || !ajustes.iniciarPie || pared() - tFrenadoPie < 30 * 60_000) null else Caminata.hasta(camino.toList(), if (origen == Origen.MOVIMIENTO) null else pared())
        val ps = if (origen == Origen.MOVIMIENTO) (if (llega != null) camino.filterTo(ArrayList()) { it.t >= llega.sube } else desdeQueSalio(previos)).takeIf { it.size > 1 } else null
        llega?.let(::guardarLlegada); camino.clear()
        val t = ps?.get(0)?.t ?: pared(); val id = if (simulado) auto?.id else reconocer(origen != Origen.MOVIMIENTO); if (id != null && id != auto?.id) elegirAuto(id)
        val v = Viaje(base.abrirViaje(id, t, simulado), t, id, simulado, origen); v.huboAuto = conectado || motor; v.seguro = origen != Origen.MOVIMIENTO || enVehiculo; quedarse(null)
        base.actualizarViaje(v.id, ContentValues().apply { put("origen", origen.name); put("huellas", vistas.joinToString(" ")) })
        viaje = v; if (desconocido) { ajustes.olvidarNivel("duda"); leerNiveles() }; hueleObd = 0; hueleGps = 0; huelePie = 0; previos = ArrayList()
        Registro.abrir(v.id, obd.registro()); Registro.evento("El viaje empezó por ${origen.texto}${if (id == null) ", en un vehículo no identificado" else ""}")
        paradoAMano = false; terminoSolo = false; ultimoPunto = 0; lugares.olvidar(); sensores.ultimoRumbo = null
        if (ps != null) { medir(v, ps); for (p in ps) v.trazar(p.lat!!, p.lon!!); pendientes = ps; ultimoPunto = ps.last().t; v.ultimoAuto = pared(); if (id != null) andKm += v.km }
        resolverAuto(); acomodar(); Servicio.actualizar()
    }

    private fun cerrar(aMano: Boolean) = cerrar(aMano, null)
    /** Devuelve si se guardó. Con [hasta], termina a esa hora: después ya era otro trayecto. */
    private fun cerrar(aMano: Boolean, hasta: Long?): Boolean {
        val v = viaje ?: return false; val ahora = pared()
        bajarPuntos()
        // Si terminó solo, lo que pasó después de desconectar (o los minutos quietos del final) no es parte del viaje.
        val fin = hasta ?: if (aMano) ahora else if (v.vehiculo) v.volverAlCorte() ?: v.ultimoMov else llego(v)
        // Pero puede ser el comienzo de una caminata: se bajó y siguió a pie.
        val sigue = if (v.vehiculo && !aMano && !v.simulado && ajustes.iniciarPie) base.puntos(v.id).filterTo(ArrayList()) { it.t > fin && it.lat != null && it.lon != null } else null
        val noSabia = desconocido
        ajustes.corte = null
        viaje = null
        if (aMano) { if (v.vehiculo) { paradoAMano = true; tFrenado = ahora } else tFrenadoPie = ahora } else if (v.vehiculo) terminoSolo = true
        Registro.evento("Fin del viaje, ${if (aMano) "a mano" else "solo"}"); Registro.cerrar()
        // Lo que no queda en el viaje, queda en el rastro. Si lo frenó la persona, no se vuelve a armar solo.
        if (!v.simulado) base.alRastro(v.id, fin); if (aMano) ajustes.repasado = ahora
        base.borrarPuntosDesde(v.id, fin); if (!v.vehiculo) medir(v, base.puntos(v.id))
        // Con [hasta], una caminata se cerró porque se subió a algo.
        val guarda = ReglasViaje.seGuarda(v.km, v.modo, pegado = !v.vehiculo && (hasta != null || base.terminoViaje(v.inicio - ReglasViaje.PEGADO, v.inicio)))
        if (guarda) {
            base.actualizarViaje(v.id, resumen(v).apply { put("fin", fin) }); base.buscarParadas(v.id)
            Thread { Detalle.ponerAlDia(ctx) }.start()
        } else {
            if (!v.simulado) base.alRastro(v.id); Registro.descartar(ctx, v.id, base, "corto"); base.borrarViaje(v.id)
            // De lo que se grabó sin que nadie lo pidiera no hace falta avisar.
            if (aMano || v.origen != Origen.MOVIMIENTO) avisar("No se guardó: hiciste menos de ${if (v.vehiculo) 500 else 300} m")
        }
        // Subiéndose al auto, el Bluetooth ya puede haber dicho cuál es.
        if (v.vehiculo) vistas.clear(); quedarse(null)
        Nube.dejo(); Nube.pronto(); if (noSabia) leerNiveles()
        bajarAndado(); recalcularCargas()
        if (sigue != null && sigue.size >= 10) {
            // Android puede tardar varios minutos en decir que camina, o no decirlo: si se ve en el recorrido, alcanza.
            val dijo = tPie > 0 && tPie > fin - ReglasViaje.PEGADO
            if (Caminata.es(sigue, sigue[0]) || dijo && sigue.any { Paradas.metros(sigue[0].lat!!, sigue[0].lon!!, it.lat!!, it.lon!!) >= ReglasViaje.SALIO }) abrirPie(andando ?: Modo.PIE, sigue)
            else if (dijo && andando != null) { previos = sigue; tOlioPie = SystemClock.elapsedRealtime(); huelePie = tOlioPie + 120_000 }
        }
        acomodar(); Servicio.actualizar(); if (guarda) com.tablero.app.celu.Puente.avisarCambio()
        return guarda
    }

    private fun resumen(v: Viaje) = ContentValues().apply {
        put("km", v.km); put("segMov", v.segMov); put("velMax", v.velMax); put("kmObd", v.kmObd); put("litrosObd", v.litrosObd)
        put("altMin", v.desnivel.min); put("altMax", v.desnivel.max); put("subida", v.desnivel.subida); put("bajada", v.desnivel.bajada)
        val c = consumoViaje(v)
        put("litros", c?.valor); put("medido", if (c?.medido == true) 1 else 0); put("fuente", c?.fuente); put("precio", if (v.auto != null) precioLitro else null)
    }

    /** Litros del viaje: lo que contó el OBD2 y, en la parte sin él, los km por el promedio. */
    fun consumoViaje(v: Viaje): Consumo? {
        if (!v.vehiculo) return null
        val resto = (v.km - v.kmObd).coerceAtLeast(0.0)
        if (v.litrosObd > 0 && resto < 0.1 + v.km * 0.03) return v.deDonde()?.let { (f, m) -> Consumo(v.litrosObd, f, m) } ?: Consumo(v.litrosObd, fuenteObd ?: "OBD2", obdMedido)
        // De un vehículo que no se conoce no se sabe cuánto gasta.
        val p = (if (v.auto == null) null else estimado()) ?: return if (v.litrosObd > 0 && resto < v.km * 0.2) Consumo(v.litrosObd, "OBD2, sin una parte del viaje", false) else null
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
        val v = Viaje(id, inicio, m["auto"] as? Long, m["simulado"] == 1L, Origen.entries.firstOrNull { it.name == m["origen"] } ?: Origen.AUTO, Modo.de(m["modo"] as? String)); (m["huellas"] as? String)?.split(' ')?.filterTo(vistas) { ':' in it }; v.huboAuto = v.origen == Origen.AUTO || v.origen == Origen.OBD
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
        if (c != null) { fuenteObd = c.fuente; obdMedido = c.medido; if (!desconocido) { andKmObd += km; andLitros += (base0?.valor ?: 0.0) * dt / 3600 }; viaje?.let { it.kmObd += km; it.litrosObd += gastado; it.contar(c, gastado) } }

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
        if (cap != null && n != null && !desconocido) recarga.sumar(n, t, cap)?.let { x -> detectada(a, Cargado(x.litros, x.antes, x.despues, ahora - (t - x.hora))) }
        // Sólo los km del auto: sin un viaje ni un auto conectado, puede ser la persona caminando con la app abierta.
        if (viaje?.auto != null || viaje == null && (conectado || motor)) andKm += km
        mirarMotor(t)

        val alt = altimetro.altura(t)
        val fAlt = if (altimetro.conBarometro) Fuente.CELU else if (sensores.alturaDelAuto) Fuente.AUTO else Fuente.GPS
        datos.poner(Clave.ALTURA, alt, fAlt, 2500)
        datos.poner(Clave.PENDIENTE, altimetro.pendiente(kmTotal, alt), Fuente.CALCULO, 2500)
        if (alt != null) desnivelVivo.sumar(alt, altimetro.conBarometro)

        viaje?.takeIf { !it.vehiculo }?.let { seSubio(it, t, ahora) }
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

        if (v != null) { if (v.vehiculo) grabar(v, ahora, dt, vel, km, alt) else grabarPie(v, ahora, dt, vel, alt); Registro.fila(datos, v.km, v.litrosObd); if (t - tCelu > 60_000) { tCelu = t; Registro.celu(ctx) } } else empezarSolo(vel, t, ahora, alt)
        if (t - tAndado > 60_000) bajarAndado()
        if (t - tLatir > 60_000) { tLatir = t; latir() }
        if (aLaVista) { val l = if (datos.valor(Clave.LATITUD) == null && t - tUltima > 5000) sensores.ultima().also { ultima = it; tUltima = t } else ultima; Clima.revisar(datos.valor(Clave.LATITUD) ?: l?.latitude, datos.valor(Clave.LONGITUD) ?: l?.longitude) }
        if (t - tControl > 15_000) { tControl = t; controlarConexion(t) }
        if (v != null && ahora / 1000 % 5 == 0L) Servicio.actualizar()
    }

    private fun grabar(v: Viaje, ahora: Long, dt: Double, vel: Double?, km: Double, alt: Double?) {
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
        if ((vel ?: 0.0) >= ReglasViaje.A_PIE) { v.ultimoAuto = ahora; v.fotoAuto = null; v.freno = false } else if (v.fotoAuto == null) v.fotoAuto = v.foto(ahora)
        // Los últimos metros se hacen despacio, buscando dónde estacionar: el viaje llega hasta que frena.
        if (v.fotoAuto != null && !v.freno && vel != null && vel <= 1.5 && ahora - v.ultimoAuto < 3 * 60_000) { v.freno = true; v.fotoAuto = v.foto(ahora) }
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
        Registro.evento("Graba $otro: este celu deja de grabar"); bajarPuntos(); viaje = null; ajustes.corte = null; Registro.cerrar(); vistas.clear()
        // Lo de antes de que empezara el otro es de este celu; lo demás ya lo tiene el otro.
        if (!recortar(v.id, desde)) { Registro.descartar(ctx, v.id, base, "otro-celu"); base.borrarViaje(v.id) }
        // Lo que se sumó desde entonces lo cuenta el otro.
        andKm = 0.0; andKmObd = 0.0; andLitros = 0.0; base.writableDatabase.execSQL("DELETE FROM andado WHERE viaje IS NULL AND auto=${v.auto ?: -1} AND t>$desde")
        cedido = true; tCedido = SystemClock.elapsedRealtime(); avisar("Está grabando $otro. Este celu deja de grabar, para no repetir el viaje.")
        leerNiveles(); acomodar(); Servicio.actualizar(); com.tablero.app.celu.Puente.avisarCambio(); Nube.dejo(); Nube.pronto()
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
        if (!ReglasViaje.seGuarda(km, Modo.de(m["modo"] as? String))) return false
        val d = { k: String -> (m[k] as? Number)?.toDouble() }; val parte = (km / (d("km") ?: km).coerceAtLeast(0.001)).coerceAtMost(1.0); val alt = ps.mapNotNull { it.altura }
        base.borrarPuntosDesde(id, fin); base.actualizarViaje(id, ContentValues().apply { put("fin", fin); put("km", km); put("segMov", mov); put("velMax", ps.mapNotNull { it.vel }.maxOrNull()); put("altMin", alt.minOrNull()); put("altMax", alt.maxOrNull())
            for (k in listOf("litros", "litrosObd", "kmObd", "subida", "bajada")) d(k)?.let { put(k, it * parte) } }); base.buscarParadas(id)
        return true
    }
    /** Dos autos eran el mismo, cargado en dos celus. */
    fun seUnieron(va: Long, queda: Long) { h.post { if (ajustes.autoActivo == va) ajustes.autoActivo = queda; viaje?.takeIf { it.auto == va }?.auto = queda; releerAuto() } }

    private fun empezarSolo(vel: Double?, t: Long, ahora: Long, alt: Double?) {
        if ((vel ?: 0.0) > 5) terminoSolo = false
        if (maxOf(hueleObd, hueleGps) in 1 until t) { hueleObd = 0; hueleGps = 0; acomodar() } else if (hueleGps in 1 until t) { hueleGps = 0; acomodar() }
        if (!ajustes.asistente) return
        if (cedido) return esperarAlOtro(t)
        if (ajustes.iniciarAuto && conectado && !paradoAMano && !terminoSolo) return abrir(Origen.AUTO)
        if (motor && ajustes.iniciarObd && !mismaMarcha()) return abrir(Origen.OBD)
        // Unos segundos seguidos: el GPS recién prendido puede inventar una velocidad.
        val gps = datos.leer(Clave.VELOCIDAD, Fuente.GPS)?.valor ?: 0.0; rapido = if (gps >= if (enVehiculo) ReglasViaje.A_PIE else ReglasViaje.esVehiculo(andando ?: Modo.VEHICULO)) rapido + 1 else 0
        // Recién frenado a mano no se vuelve a grabar: fue la persona la que no quiso grabar.
        // Si Android ya dijo que es un vehículo, alcanza con ver que anda.
        if (rapido >= (if (enVehiculo) 4 else 8) && ajustes.iniciarMov && !conectado && !motor && pared() - tFrenado > 30 * 60_000) { rapido = 0; return abrir(Origen.MOVIMIENTO) }
        if (huelePie > 0) verPie(t, ahora, alt) else { if (hueleGps > 0) juntar(ahora, alt); mirarPie() }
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
        motor = anda; val v = viaje?.takeIf { it.vehiculo }; Registro.evento("Motor ${if (anda) "en marcha" else "apagado"}, por el OBD2")
        if (v != null && !conectado) { if (anda) { v.corte = null; ajustes.corte = null } else if (v.huboAuto) guardarCorte(v) }
        if (v != null && anda) { v.huboAuto = true; if (v.auto == null) resolverAuto() }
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
        val v = viaje ?: return if (cedido) "Graba otro celu" to "Este viaje ya lo está guardando el otro" else if (conectado) "Tablero" to "Conectado a Android Auto" else "Esperando que salgas" to "Tus trayectos se graban solos"
        val min = ((pared() - v.inicio) / 60000).toInt()
        if (v.corte != null) return (if (v.origen == Origen.OBD) "Motor apagado" else "Android Auto desconectado") to "El viaje se cierra solo si no lo volvés a conectar"
        return when { v.modo == Modo.PIE -> "Grabando la caminata"; v.modo == Modo.BICI -> "Grabando la vuelta en bici"; else -> "Grabando el viaje" } to "${"%.1f".format(v.km).replace('.', ',')} km, $min min"
    }
}
