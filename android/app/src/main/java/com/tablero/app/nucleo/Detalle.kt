package com.tablero.app.nucleo

import android.content.Context
import com.tablero.app.datos.Punto
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.*
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.abs

/**
 * Todo lo que se puede decir de un viaje terminado: cada dato con su curva, su mínimo y su máximo, y lo que se deduce de
 * ellos. Sale del registro segundo a segundo, que pesa y dura 100 viajes; esto, unos pocos KB, queda para siempre y va a
 * los otros celus. Sin registro ni resumen, se hace con los puntos del recorrido, que traen menos.
 */
object Detalle {
    /** Un segundo del viaje. */
    class Fila(val t: Long, val km: Double?, val litros: Double?, val d: Array<Double?>) { operator fun get(k: Clave) = d[k.ordinal] }

    private fun archivo(c: Context, id: Long) = File(c.filesDir, "detalles/$id.gz")
    fun borrar(c: Context, id: Long) { archivo(c, id).delete() }
    /** El guardado o, si está su registro, hecho ahora. Comprimido, como viaja. */
    @Synchronized fun guardado(c: Context, id: Long): ByteArray? {
        val f = archivo(c, id); if (f.exists()) return f.readBytes()
        val m = Nucleo.base.viaje(id) ?: return null; val fin = m["fin"] as? Long ?: return null; val r = Registro.datosDe(id).takeIf { it.exists() } ?: return null
        val l = r.bufferedReader().useLines { leer(it, m["inicio"] as Long, fin) }; if (l.size < 2) return null
        return guardar(c, id, java.io.ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(calcular(l, true).toString().toByteArray()) } }.toByteArray())
    }
    private fun guardar(c: Context, id: Long, z: ByteArray) = z.also { val f = archivo(c, id); f.parentFile!!.mkdirs(); val x = File(f.path + ".tmp"); x.writeBytes(z); x.renameTo(f) }
    private fun abrir(z: ByteArray) = JSONObject(GZIPInputStream(z.inputStream()).bufferedReader().readText())

    fun de(c: Context, id: Long): JSONObject? {
        val m = Nucleo.base.viaje(id) ?: return null; val nuevo = !archivo(c, id).exists()
        guardado(c, id)?.let { z -> if (nuevo && m["puntos"] == 0L && m["simulado"] != 1L) Nube.subirDetalle(m["uid"] as String, z); return abrir(z) }
        // Lo grabó otro celu: si ese ya lo subió, está en el servidor.
        if (m["simulado"] != 1L) Nube.bajarDetalle(m["uid"] as String)?.let { z -> runCatching { abrir(z) }.getOrNull()?.let { guardar(c, id, z); return it } }
        return calcular(Nucleo.base.puntos(id).map(::fila), false)
    }
    /** Los que tienen registro y todavía no su resumen: antes de que el registro se vaya. */
    fun ponerAlDia(c: Context) { for (id in Registro.guardados()) runCatching { guardado(c, id) }.onFailure { android.util.Log.w("Detalle", "Viaje $id", it) } }

    private fun fila(p: Punto) = Fila(p.t, null, null, arrayOfNulls<Double>(Clave.entries.size).also { d -> d[Clave.VELOCIDAD.ordinal] = p.vel; d[Clave.ALTURA.ordinal] = p.altura; d[Clave.NIVEL.ordinal] = p.nivel; d[Clave.PENDIENTE.ordinal] = p.pendiente })

    /** El registro lleva la hora sin el día: se cuenta desde el inicio, y al pasar la medianoche sigue. */
    fun leer(l: Sequence<String>, inicio: Long, fin: Long): List<Fila> {
        val dia = 86_400_000L; val c = Calendar.getInstance().apply { timeInMillis = inicio }; val cero = ((c[Calendar.HOUR_OF_DAY] * 60 + c[Calendar.MINUTE]) * 60 + c[Calendar.SECOND]) * 1000L + c[Calendar.MILLISECOND]
        var nombres = emptyList<String>(); var claves = emptyList<Clave?>(); var iKm = -1; var iL = -1; var antes = Long.MIN_VALUE; val sale = ArrayList<Fila>()
        for (x in l) {
            val p = x.split(',')
            if (nombres.isEmpty()) { nombres = p; claves = p.map { Clave.porId[it] }; iKm = p.indexOf("km"); iL = p.indexOf("litrosObd"); continue }
            val h = p[0]; if (p.size != nombres.size || h.length != 12) continue   // la última puede haber quedado cortada
            val ms = runCatching { ((h.substring(0, 2).toLong() * 60 + h.substring(3, 5).toLong()) * 60 + h.substring(6, 8).toLong()) * 1000 + h.substring(9).toLong() }.getOrNull() ?: continue
            var t = inicio + ms - cero; while (t < maxOf(antes, inicio) - dia / 2) t += dia
            antes = t; if (t > fin) break
            val d = arrayOfNulls<Double>(Clave.entries.size); for (i in 1 until p.size) claves[i]?.let { d[it.ordinal] = p[i].toDoubleOrNull() }
            sale += Fila(t, p.getOrNull(iKm)?.toDoubleOrNull(), p.getOrNull(iL)?.toDoubleOrNull(), d)
        }
        return sale
    }

    private fun red(v: Double, dec: Int) = java.math.BigDecimal(v).setScale(dec, java.math.RoundingMode.HALF_UP).stripTrailingZeros().let { if (it.signum() == 0) 0.0 else it.toDouble() }
    /** Lo que no tiene sentido promediar ni dibujar, o diría dónde se estuvo. */
    private val NO = setOf(Clave.LATITUD, Clave.LONGITUD, Clave.RUMBO, Clave.ESTADO_MEZCLA, Clave.RESERVA)

    fun calcular(l: List<Fila>, completo: Boolean): JSONObject {
        val r = JSONObject().put("completo", completo); if (l.size < 2) return r
        val t0 = l.first().t; val t1 = l.last().t; val n = ((t1 - t0) / 4000).toInt().coerceIn(20, 240); val datos = JSONObject()
        fun poner(id: String, dec: Int, f: (Fila) -> Double?) {
            var min = Double.MAX_VALUE; var max = -Double.MAX_VALUE; var tMax = 0L; var tMin = 0L; var suma = 0.0; var c = 0; var ini: Double? = null; var fin = 0.0; val s = DoubleArray(n); val k = IntArray(n)
            for (x in l) { val v = f(x) ?: continue; if (v < min) { min = v; tMin = x.t }; if (v > max) { max = v; tMax = x.t }; suma += v; c++; if (ini == null) ini = v; fin = v; val i = ((x.t - t0) * n / (t1 - t0 + 1)).toInt().coerceIn(0, n - 1); s[i] += v; k[i]++ }
            if (c < 2) return
            datos.put(id, JSONObject().put("min", red(min, dec + 1)).put("max", red(max, dec + 1)).put("prom", red(suma / c, dec + 1)).put("ini", red(ini!!, dec + 1)).put("fin", red(fin, dec + 1)).put("tMin", tMin).put("tMax", tMax)
                .put("s", JSONArray().apply { for (i in 0 until n) put(if (k[i] == 0) JSONObject.NULL else red(s[i] / k[i], dec + 1)) }))
        }
        for (q in Clave.entries) if (q !in NO) poner(q.id, q.decimales) { it[q] }
        fun nm(x: Fila): Double? { val p = x[Clave.PAR] ?: return null; return p / 100 * (x[Clave.PAR_MAXIMO] ?: return null) }
        // En caballos: el par que informa el motor por sus vueltas.
        poner("nm", 0, ::nm); poner("cv", 0) { x -> nm(x)?.let { p -> x[Clave.RPM]?.let { p * it / 9549 * 1.35962 } } }
        return r.put("desde", t0).put("hasta", t1).put("datos", datos).put("manejo", manejo(l)).put("tramos", tramos(l))
    }

    private fun manejo(l: List<Fila>): JSONObject {
        val bandas = LongArray(5); val rpm = LongArray(4); var ralenti = 0L; var ralentiL = 0.0; var hayL = false; var corte = 0L; var hayCorte = false; var sube = 0L; var baja = 0L; var llano = 0L
        var frena = 0.0; var acelera = 0.0; var nFrena = 0; var nAcelera = 0; var enF = false; var enA = false; var arrancadas = 0; var quieto = false
        for (i in 0 until l.size - 1) {
            val x = l[i]; val dt = l[i + 1].t - x.t; if (dt !in 1..15_000) continue
            val v = x[Clave.VELOCIDAD]; val w = x[Clave.RPM]; val lh = x[Clave.CAUDAL] ?: x[Clave.CONSUMO_LH]
            if (v != null) { bandas[when { v < 2 -> 0; v < 40 -> 1; v < 80 -> 2; v < 120 -> 3; else -> 4 }] += dt; if (v < 2) quieto = true else if (v > 8 && quieto) { quieto = false; arrancadas++ } }
            if (w != null && w > 300) rpm[when { w < 1500 -> 0; w < 2500 -> 1; w < 3500 -> 2; else -> 3 }] += dt
            if (v != null && v < 2 && w != null && w > 300) { ralenti += dt; if (lh != null) { hayL = true; ralentiL += lh * dt / 3_600_000 } }
            if (v != null && v > 10 && w != null && lh != null) { hayCorte = true; if (w > 800 && lh < 0.25) corte += dt }
            if (v != null && v > 2) x[Clave.PENDIENTE]?.let { if (it > 2) sube += dt else if (it < -2) baja += dt else llano += dt }
            // Cuánto cambió la velocidad en dos segundos: de a uno, el redondeo del OBD2 inventa sacudones.
            var j = i + 1; while (j < l.size && l[j].t - x.t < 1800) j++
            val y = l.getOrNull(j); val v2 = y?.get(Clave.VELOCIDAD)
            if (v != null && v2 != null && y.t - x.t < 3500) {
                val a = (v2 - v) / ((y.t - x.t) / 1000.0); if (a < frena) frena = a; if (a > acelera) acelera = a
                if (a < -11) { if (!enF) nFrena++; enF = true } else if (a > -5) enF = false
                if (a > 9) { if (!enA) nAcelera++; enA = true } else if (a > -99 && a < 4) enA = false
            }
        }
        /** Lo que tardó de parado a esa velocidad, la mejor vez. */
        fun hasta(meta: Double): Double? {
            var mejor: Double? = null; var desde: Fila? = null; var a: Fila? = null
            for (x in l) { val v = x[Clave.VELOCIDAD]; if (v == null || a != null && x.t - a.t > 3500) { desde = null; a = x; continue }
                if (v < 1.5) desde = x else if (v >= meta && desde != null) { val va = a?.get(Clave.VELOCIDAD) ?: 0.0; val t = a!!.t + (x.t - a.t) * ((meta - va) / (v - va).coerceAtLeast(0.1)).coerceIn(0.0, 1.0); val s = (t - desde.t) / 1000; if (s < 60 && (mejor == null || s < mejor)) mejor = s; desde = null }
                a = x }
            return mejor?.let { red(it, 1) }
        }
        val o = JSONObject().put("bandas", JSONArray(bandas.toList())).put("frenadas", nFrena).put("aceleradas", nAcelera).put("frenada", red(abs(frena), 0)).put("acelerada", red(acelera, 0)).put("arrancadas", arrancadas)
        if (rpm.sum() > 0) o.put("rpm", JSONArray(rpm.toList())).put("ralenti", ralenti); if (hayL) o.put("ralentiL", red(ralentiL, 3)); if (hayCorte) o.put("corte", corte)
        if (sube + baja + llano > 0) o.put("cuestas", JSONArray(listOf(sube, llano, baja)))
        hasta(60.0)?.let { o.put("a60", it) }; hasta(100.0)?.let { o.put("a100", it) }
        // Cuánto tardó en calentar, si arrancó frío.
        val frio = l.firstOrNull { it[Clave.TEMP_MOTOR] != null }; if (frio != null && frio[Clave.TEMP_MOTOR]!! < 60) l.firstOrNull { (it[Clave.TEMP_MOTOR] ?: 0.0) >= 80 }?.let { o.put("calento", it.t - frio.t) }
        return o
    }

    /** El viaje en partes iguales, no más de veinte. */
    private fun tramos(l: List<Fila>): JSONArray {
        val km = DoubleArray(l.size); for (i in 1 until l.size) km[i] = maxOf(km[i - 1], l[i].km ?: (km[i - 1] + if (l[i].t - l[i - 1].t < 15_000) (l[i][Clave.VELOCIDAD] ?: 0.0) * (l[i].t - l[i - 1].t) / 3_600_000 else 0.0))
        val total = km.last(); val paso = listOf(1.0, 2.0, 5.0, 10.0, 20.0, 50.0, 100.0).first { total / it <= 20 || it == 100.0 }; val r = JSONArray(); var a = 0
        while (a < l.size - 1) {
            val hasta = (Math.floor(km[a] / paso + 1e-6) + 1) * paso; var b = a + 1; while (b < l.size - 1 && km[b] < hasta) b++
            val d = km[b] - km[a]; val x = l[a]; val y = l[b]
            if (d >= 0.1) r.put(JSONObject().put("de", red(km[a], 1)).put("a", red(km[b], 1)).put("ms", y.t - x.t).apply {
                val li = (y.litros ?: 0.0) - (x.litros ?: 0.0); if (li > 0) put("l100", red(li / d * 100, 1))
                l.subList(a, b + 1).mapNotNull { it[Clave.VELOCIDAD] }.maxOrNull()?.let { put("max", red(it, 0)) }
                val h = l.subList(a, b + 1).mapNotNull { it[Clave.ALTURA] }; if (h.size > 1) put("sube", red(h.last() - h.first(), 0)) })
            a = b
        }
        return r
    }
}
