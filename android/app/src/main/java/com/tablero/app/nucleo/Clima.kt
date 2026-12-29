package com.tablero.app.nucleo

import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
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
 * El clima de donde está el auto. Se pide cada 15 minutos, o antes si se anduvo mucho, y sólo con alguien mirando o un
 * viaje en marcha. Lo único que sale del celu es la zona: la ubicación redondeada a un kilómetro.
 */
object Clima {
    private const val CADA = 15 * 60_000L
    /** Un dato viejo no se muestra. */
    private const val VENCE = 90 * 60_000L
    @Volatile private var ultimo: Tiempo? = null
    private var pedido = 0L; private var donde: Pair<Double, Double>? = null; @Volatile private var pidiendo = false; private var fallas = 0
    private val hilo = Executors.newSingleThreadExecutor()
    private fun ahora() = SystemClock.elapsedRealtime()
    fun actual(): Tiempo? = ultimo?.takeIf { ahora() - it.leido < VENCE }

    /** Lo llama [Nucleo] una vez por segundo, con la ubicación. */
    fun revisar(la: Double?, lo: Double?) {
        if (la == null || lo == null || pidiendo) return
        val t = ahora(); val d = donde; val lejos = d != null && Math.hypot(la - d.first, (lo - d.second) * Math.cos(Math.toRadians(la))) * 111 > 10
        // Si falla, se insiste cada vez más espaciado.
        val espera = if (fallas > 0) minOf(60_000L shl (fallas - 1).coerceAtMost(4), CADA) else if (lejos) 4 * 60_000L else CADA
        if (pedido != 0L && t - pedido < espera) return
        pedido = t; pidiendo = true
        hilo.execute {
            try { ultimo = pedir(la, lo); donde = la to lo; fallas = 0 }
            catch (e: Exception) { fallas++; android.util.Log.i("Clima", "Sin clima: ${e.message}") }
            finally { pidiendo = false }
        }
    }

    private fun pedir(la: Double, lo: Double): Tiempo {
        val u = "https://api.open-meteo.com/v1/forecast?latitude=${"%.2f".format(java.util.Locale.US, la)}&longitude=${"%.2f".format(java.util.Locale.US, lo)}&current=temperature_2m,apparent_temperature,weather_code,is_day,wind_speed_10m,wind_gusts_10m,relative_humidity_2m" +
            "&hourly=temperature_2m,precipitation_probability,weather_code,is_day&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max,weather_code&forecast_hours=13&forecast_days=6&timezone=auto&timeformat=unixtime"
        val c = URL(u).openConnection() as HttpURLConnection
        try { c.connectTimeout = 10_000; c.readTimeout = 10_000; if (c.responseCode != 200) error("contestó ${c.responseCode}"); return leer(c.inputStream.bufferedReader().readText(), ahora()) } finally { c.disconnect() }
    }

    fun leer(t: String, leido: Long): Tiempo {
        val j = JSONObject(t); val a = j.getJSONObject("current")
        fun num(o: JSONObject, k: String) = if (o.isNull(k)) null else o.getDouble(k)
        fun num(l: JSONArray?, i: Int) = if (l == null || i >= l.length() || l.isNull(i)) null else l.getDouble(i)
        fun lista(o: JSONObject): (String) -> JSONArray? = { k -> o.optJSONArray(k) }
        val h = lista(j.getJSONObject("hourly")); val d = lista(j.getJSONObject("daily")); val th = h("time")!!; val td = d("time")!!
        return Tiempo(leido, a.getDouble("temperature_2m"), num(a, "apparent_temperature"), num(a, "weather_code")?.toInt()?.let(Cielo::de), a.optInt("is_day", 1) == 1, num(a, "wind_speed_10m"), num(a, "wind_gusts_10m"), num(a, "relative_humidity_2m")?.toInt(),
            (0 until th.length()).mapNotNull { i -> Hora(th.getLong(i) * 1000, num(h("temperature_2m"), i) ?: return@mapNotNull null, num(h("precipitation_probability"), i)?.toInt(), num(h("weather_code"), i)?.toInt()?.let(Cielo::de), num(h("is_day"), i) != 0.0) },
            (0 until td.length()).mapNotNull { i -> Dia(td.getLong(i) * 1000, num(d("temperature_2m_max"), i) ?: return@mapNotNull null, num(d("temperature_2m_min"), i) ?: return@mapNotNull null, num(d("precipitation_probability_max"), i)?.toInt(), num(d("weather_code"), i)?.toInt()?.let(Cielo::de)) }, "Open-Meteo")
    }
}
