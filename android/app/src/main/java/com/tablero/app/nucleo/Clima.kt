package com.tablero.app.nucleo

import android.content.Context
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/** Cómo está el cielo, con el dibujo y el nombre. Los números son los de la Organización Meteorológica Mundial. */
enum class Cielo(val icono: String, val deNoche: String, val nombre: String) {
    DESPEJADO("sol", "luna", "Despejado"), ALGO("solnube", "lunanube", "Algo nublado"), NUBLADO("nube", "nube", "Nublado"), NIEBLA("niebla", "niebla", "Niebla"), LLOVIZNA("lluvia", "lluvia", "Llovizna"),
    LLUVIA("lluvia", "lluvia", "Lluvia"), CHAPARRONES("lluvia", "lluvia", "Chaparrones"), HIELO("nieve", "nieve", "Lluvia helada"), NIEVE("nieve", "nieve", "Nieve"), TORMENTA("tormenta", "tormenta", "Tormenta");
    val moja get() = ordinal >= LLOVIZNA.ordinal
    companion object {
        fun de(c: Int) = when (c) { 0, 1 -> DESPEJADO; 2 -> ALGO; 3 -> NUBLADO; 45, 48 -> NIEBLA; 51, 53, 55 -> LLOVIZNA; 56, 57, 66, 67 -> HIELO; 61, 63, 65 -> LLUVIA; 71, 73, 75, 77, 85, 86 -> NIEVE; 80, 81, 82 -> CHAPARRONES; 95, 96, 99 -> TORMENTA; else -> null }
    }
}

class Hora(val t: Long, val temp: Double, val lluvia: Int?, val cielo: Cielo?, val dia: Boolean) { val icono get() = cielo?.let { if (dia) it.icono else it.deNoche } }
class Dia(val t: Long, val max: Double, val min: Double, val lluvia: Int?, val cielo: Cielo?)
class Tiempo(val leido: Long, val temp: Double, val sensacion: Double?, val cielo: Cielo?, val dia: Boolean, val viento: Double?, val rafagas: Double?, val humedad: Int?, val horas: List<Hora>, val dias: List<Dia>, val fuente: String) {
    val icono get() = cielo?.let { if (dia) it.icono else it.deNoche } ?: "nube"
    /** Lo que conviene saber manejando: si va a empezar a llover en las próximas horas, a qué hora. */
    fun lluviaDesde(ahora: Long): Hora? = if (cielo?.moja == true) null else horas.firstOrNull { it.t > ahora && it.t < ahora + 4 * 3600_000L && (it.lluvia ?: 0) >= 50 && it.cielo?.moja == true }
}

/**
 * El clima de donde está el auto. Se pide cada 10 minutos, o antes si se anduvo mucho, y sólo con la app a la vista, en el
 * celu o en el auto. Lo único que sale del celu es la zona: la ubicación redondeada a un kilómetro.
 *
 * El cielo de ahora es el que mide el aeropuerto más cercano, si hay uno a mano: los pronósticos son calculados, y pueden
 * dar lluvia con el cielo despejado. Sin aeropuerto, y para lo que viene, vale lo que diga la mayoría de los modelos.
 */
object Clima {
    private const val CADA = 10 * 60_000L
    /** Un dato viejo no se muestra. */
    private const val VENCE = 90 * 60_000L
    private lateinit var ctx: Context
    @Volatile private var ultimo: Tiempo? = null
    @Volatile private var pedido = 0L; private var donde: Pair<Double, Double>? = null; @Volatile private var fallas = 0; @Volatile private var falla: String? = null; @Volatile private var sinLugar = true
    /** Se está pidiendo ahora. */
    @Volatile var pidiendo = false; private set
    /** Cuándo llegó el último, en hora de verdad. */
    @Volatile var hora = 0L; private set
    private val hilo = Executors.newSingleThreadExecutor()
    private fun ahora() = SystemClock.elapsedRealtime()
    fun actual(): Tiempo? = ultimo?.takeIf { ahora() - it.leido < VENCE }

    fun iniciar(c: Context) { ctx = c; Red.alVolver(c) { if (fallas > 0 || ultimo == null) { fallas = 0; pedido = 0 } } }
    /** La persona tocó actualizar: sale ya, sin esperar el turno. */
    fun ya() { fallas = 0; pedido = 0; falla = null }
    /** Por qué no hay clima, o por qué no se pudo renovar. Null si está todo bien. */
    fun porQue(): String? = when {
        pidiendo -> "Buscando el clima…"
        actual() != null && fallas == 0 -> null
        ::ctx.isInitialized && !Red.hay(ctx) -> "Sin internet. Se actualiza solo cuando vuelve"
        sinLugar -> "Esperando la ubicación del GPS"
        falla != null -> "$falla. Vuelve a probar solo"
        else -> "Buscando el clima…"
    }

    /** Lo llama [Nucleo] una vez por segundo con la app a la vista, en el celu o en el auto. */
    fun revisar(la: Double?, lo: Double?) {
        sinLugar = la == null || lo == null
        if (la == null || lo == null || pidiendo) return
        val t = ahora(); val d = donde; val lejos = d != null && Math.hypot(la - d.first, (lo - d.second) * Math.cos(Math.toRadians(la))) * 111 > 10
        // Si falla, se insiste seguido: antes se espaciaba hasta 15 minutos, y volviendo de la montaña con señal seguía sin clima.
        val espera = if (fallas > 0) minOf(15_000L shl (fallas - 1).coerceAtMost(2), 60_000L) else if (lejos) 4 * 60_000L else CADA
        if (pedido != 0L && t - pedido < espera) return
        pedido = t; pidiendo = true
        hilo.execute {
            try { ultimo = pedir(la, lo); donde = la to lo; if (fallas > 0) Registro.evento("Clima: volvió"); fallas = 0; falla = null; hora = System.currentTimeMillis() }
            catch (e: Exception) { fallas++; falla = if (e is java.io.IOException) "No hay conexión con el servicio del clima" else "El servicio del clima ${e.message}"; if (fallas < 4) Registro.evento("Clima: ${e.javaClass.simpleName} ${e.message}, internet ${Red.hay(ctx)}"); android.util.Log.i("Clima", "Sin clima: ${e.message}") }
            finally { pidiendo = false }
        }
    }

    private const val MODELOS = "ecmwf_ifs025,gfs_seamless,icon_seamless,gem_seamless,meteofrance_seamless"
    private const val CERCA = 40.0
    private fun bajar(u: String, ms: Int): String {
        val c = Red.abrir(ctx, u)
        try { c.connectTimeout = ms; c.readTimeout = ms; if (c.responseCode !in 200..204) error("contestó ${c.responseCode}"); return c.inputStream.bufferedReader().readText() } finally { c.disconnect() }
    }
    private fun pedir(la: Double, lo: Double): Tiempo {
        fun n(x: Double, d: Int = 1) = "%.${d}f".format(java.util.Locale.US, x)
        val visto = runCatching { medido(bajar("https://aviationweather.gov/api/data/metar?format=json&hours=2&bbox=${n(la - 0.5)},${n(lo - 0.6)},${n(la + 0.5)},${n(lo + 0.6)}", 6_000), la, lo, System.currentTimeMillis()) }.getOrNull()
        val u = "https://api.open-meteo.com/v1/forecast?latitude=${"%.2f".format(java.util.Locale.US, la)}&longitude=${"%.2f".format(java.util.Locale.US, lo)}&current=temperature_2m,apparent_temperature,weather_code,is_day,wind_speed_10m,wind_gusts_10m,relative_humidity_2m" +
            "&hourly=temperature_2m,precipitation_probability,weather_code,is_day&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max,weather_code&forecast_hours=13&forecast_days=6&timezone=auto&timeformat=unixtime&models=best_match,$MODELOS"
        return leer(bajar(u, 10_000), ahora(), visto)
    }

    /** Lo que se ve desde un aeropuerto, y cuál es. */
    class Visto(val cielo: Cielo, val donde: String)
    /** Los aeropuertos informan cada hora, o antes si cambia. Vale el último del más cercano que diga cómo está el cielo. */
    fun medido(t: String, la: Double, lo: Double, ahora: Long): Visto? {
        if (t.isBlank()) return null
        val l = JSONArray(t).let { a -> List(a.length()) { a.getJSONObject(it) } }
        fun km(o: JSONObject) = Math.hypot(la - o.getDouble("lat"), (lo - o.getDouble("lon")) * Math.cos(Math.toRadians(la))) * 111
        return l.filter { ahora - it.getLong("obsTime") * 1000 < VENCE && km(it) < CERCA }.groupBy { it.getString("icaoId") }.values.map { x -> x.maxBy { it.getLong("obsTime") } }
            .sortedBy(::km).firstNotNullOfOrNull { o -> cielo(o.optString("wxString"), if (o.isNull("cover")) null else o.getString("cover"))?.let { Visto(it, o.getString("icaoId")) } }
    }
    private fun cielo(tiempo: String, nubes: String?): Cielo? {
        // «VC» es en los alrededores y «RE», hace un rato: ahí no está lloviendo.
        val w = tiempo.split(' ').filter { !it.startsWith("VC") && !it.startsWith("RE") }; fun hay(vararg k: String) = w.any { x -> k.any { it in x } }
        return when {
            hay("TS") -> Cielo.TORMENTA; hay("FZRA", "FZDZ") -> Cielo.HIELO; hay("SN", "SG", "PL") -> Cielo.NIEVE; hay("SHRA") -> Cielo.CHAPARRONES; hay("RA") -> Cielo.LLUVIA; hay("DZ") -> Cielo.LLOVIZNA; hay("FG") -> Cielo.NIEBLA
            else -> when (nubes) { "CAVOK", "CLR", "SKC", "NSC", "NCD", "FEW" -> Cielo.DESPEJADO; "SCT" -> Cielo.ALGO; "BKN", "OVC", "OVX" -> Cielo.NUBLADO; else -> null }
        }
    }
    /** Lo que dice la mayoría: moja sólo si lo dicen más de la mitad, y dentro de cada grupo, el del medio. */
    fun acuerdo(l: List<Int>): Cielo? { val (moja, seco) = l.partition { it >= 51 }; val g = (if (moja.size * 2 > l.size) moja else seco).sorted(); return g.getOrNull(g.size / 2)?.let(Cielo::de) }

    fun leer(t: String, leido: Long, visto: Visto? = null): Tiempo {
        val j = JSONObject(t); val a = j.getJSONObject("current")
        fun num(o: JSONObject, k: String) = if (o.isNull(k)) null else o.getDouble(k)
        fun num(l: JSONArray?, i: Int) = if (l == null || i >= l.length() || l.isNull(i)) null else l.getDouble(i)
        fun lista(o: JSONObject): (String) -> JSONArray? = { k -> o.optJSONArray(k) ?: o.optJSONArray("${k}_best_match") }
        fun cielo(o: JSONObject, i: Int) = acuerdo(MODELOS.split(',').mapNotNull { num(o.optJSONArray("weather_code_$it"), i)?.toInt() }) ?: num(lista(o)("weather_code"), i)?.toInt()?.let(Cielo::de)
        val jh = j.getJSONObject("hourly"); val jd = j.getJSONObject("daily")
        val h = lista(jh); val d = lista(jd); val th = h("time")!!; val td = d("time")!!
        return Tiempo(leido, a.getDouble("temperature_2m"), num(a, "apparent_temperature"), visto?.cielo ?: (if (jh.has("weather_code_best_match")) cielo(jh, 0) else null) ?: num(a, "weather_code")?.toInt()?.let(Cielo::de), a.optInt("is_day", 1) == 1, num(a, "wind_speed_10m"), num(a, "wind_gusts_10m"), num(a, "relative_humidity_2m")?.toInt(),
            (0 until th.length()).mapNotNull { i -> Hora(th.getLong(i) * 1000, num(h("temperature_2m"), i) ?: return@mapNotNull null, num(h("precipitation_probability"), i)?.toInt(), cielo(jh, i), num(h("is_day"), i) != 0.0) },
            (0 until td.length()).mapNotNull { i -> Dia(td.getLong(i) * 1000, num(d("temperature_2m_max"), i) ?: return@mapNotNull null, num(d("temperature_2m_min"), i) ?: return@mapNotNull null, num(d("precipitation_probability_max"), i)?.toInt(), cielo(jd, i)) }, if (visto == null) "Open-Meteo" else "Open-Meteo, y el cielo de ahora, del aeropuerto más cercano (${visto.donde})")
    }
}
