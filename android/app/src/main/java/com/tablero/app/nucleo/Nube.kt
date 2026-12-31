package com.tablero.app.nucleo

import android.app.job.*
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.SystemClock
import com.tablero.app.celu.Aviso
import com.tablero.app.datos.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * La cuenta y la sincronización entre celus. Es optativa: sin entrar con Google, acá no pasa nada y nada sale del celu.
 * Va en un hilo propio; si no hay internet, lo que falte sale la próxima vez.
 */
object Nube {
    @Volatile var servidor = "https://tablero.isaiasleibo.site"
    private lateinit var ctx: Context
    // Aparte de los ajustes, que van enteros en el registro que se comparte: la llave no puede ir ahí.
    private val p by lazy { ctx.getSharedPreferences("cuenta", Context.MODE_PRIVATE) }
    private val hilo = Executors.newSingleThreadExecutor(); private val latidos = Executors.newSingleThreadExecutor()
    private val base get() = Nucleo.base

    val hay get() = ::ctx.isInitialized && p.contains("llave")
    val equipos get() = p.getInt("equipos", 1)
    @Volatile var ultima = 0L; private set
    @Volatile var error: String? = null; private set
    @Volatile var ocupada = false; private set
    /** Los viajes que se pisan con otro de la cuenta, de a pares: falta que la persona elija. */
    @Volatile var conflictos: List<Pair<String, String>> = emptyList(); private set

    fun iniciar(c: Context) { ctx = c.applicationContext
        // Hasta la 3.9.0, un viaje sin auto que llegaba de otro celu se salteaba: se baja todo una vez más. Lo que ya está no se toca.
        if (hay && !p.getBoolean("sinAuto", false)) p.edit().putBoolean("sinAuto", true).remove("rev").apply()
        conflictos = leerPares(p.getString("conflictos", "")); ultima = p.getLong("ultima", 0) }
    private fun leerPares(s: String?) = s.orEmpty().split(' ').mapNotNull { x -> x.split('-').takeIf { it.size == 2 }?.let { it[0] to it[1] } }

    /* ---------- hablar con el servidor ---------- */

    private class Respuesta(val codigo: Int, val cuerpo: ByteArray) { val json get() = JSONObject(String(cuerpo).ifEmpty { "{}" }) }
    /** El servidor pidió confirmar antes de juntar dos cuentas. */
    class Juntar(m: String) : Exception(m)
    private fun pedir(m: String, ruta: String, cuerpo: ByteArray? = null, conLlave: Boolean = true, comprimido: Boolean = false): Respuesta {
        val c = Red.abrir(ctx, servidor + ruta)
        try {
            c.requestMethod = m; c.connectTimeout = 10_000; c.readTimeout = 30_000
            if (conLlave) c.setRequestProperty("Authorization", "Bearer ${p.getString("llave", "")}")
            if (cuerpo != null) { c.doOutput = true; if (comprimido) c.setRequestProperty("Content-Encoding", "gzip"); c.setFixedLengthStreamingMode(cuerpo.size); c.outputStream.use { it.write(cuerpo) } }
            val n = try { c.responseCode } catch (e: java.io.IOException) { throw Aviso("No hay conexión con el servidor.") }
            val b = (if (n < 400) c.inputStream else c.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
            if (n < 400) return Respuesta(n, b)
            val j = runCatching { JSONObject(String(b)) }.getOrNull()
            // La llave no vale más: sacaron este celu desde otro, o borraron la cuenta.
            if (n == 401 && conLlave) { olvidar(); throw Aviso(j?.optString("error") ?: "Hay que volver a entrar con Google.") }
            if (j?.optBoolean("juntar") == true) throw Juntar(j.getString("error"))
            throw if (n == 404) NoEsta() else Aviso(j?.optString("error")?.ifEmpty { null } ?: "El servidor contestó $n.")
        } catch (e: java.io.IOException) { throw Aviso("No hay conexión con el servidor.") } finally { c.disconnect() }
    }
    private class NoEsta : Exception()
    private fun json(ruta: String, d: JSONObject = JSONObject(), conLlave: Boolean = true) = pedir("POST", ruta, d.toString().toByteArray(), conLlave).json
    private fun gz(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    /* ---------- la cuenta ---------- */

    fun clienteGoogle(): String = pedir("GET", "/api/hola", conLlave = false).json.let { if (it.isNull("google")) throw Aviso("Las cuentas todavía no están habilitadas en el servidor.") else it.getString("google") }
    private fun miNombre() = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"
    fun entrar(token: String) {
        val r = json("/api/entrar", JSONObject().put("token", token).put("equipo", JSONObject().put("nombre", miNombre()).put("version", version())), false)
        p.edit().clear().putString("llave", r.getString("llave")).putString("equipo", r.getString("equipo")).commit()
        // Lo de este celu sube entero: puede venir de otra cuenta, o de antes de tener una.
        callado { d -> for (t in listOf("auto", "viaje", "carga")) d.execSQL("UPDATE $t SET sucio=1"); d.execSQL("UPDATE viaje SET puntos=1 WHERE puntos=0"); d.execSQL("UPDATE viaje SET registro=1") }
        sincronizar()
    }
    private fun version() = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: ""
    fun verCuenta(): JSONObject = pedir("GET", "/api/cuenta").json.also(::anotar)
    private fun anotar(j: JSONObject) = p.edit().putBoolean("comparte", j.getBoolean("comparte")).putInt("equipos", j.getJSONArray("equipos").length()).putString("mail", j.getJSONArray("googles").optJSONObject(0)?.optString("email")).apply()
    fun vincular(token: String, juntar: Boolean): JSONObject = json("/api/vincular", JSONObject().put("token", token).put("juntar", juntar)).also { anotar(it); sincronizar() }
    fun desvincular(sub: String): JSONObject = json("/api/desvincular", JSONObject().put("sub", sub)).also(::anotar)
    fun sacarEquipo(id: String): JSONObject { json("/api/equipo/sacar", JSONObject().put("id", id)); return verCuenta() }
    fun compartir(si: Boolean): JSONObject = json("/api/compartir", JSONObject().put("si", si)).also { anotar(it); if (si) { callado { d -> d.execSQL("UPDATE viaje SET registro=1") }; sincronizar() } else Registro.olvidarApartados() }
    /** Los viajes quedan en el celu. */
    fun salir() { runCatching { p.getString("equipo", null)?.let { json("/api/equipo/sacar", JSONObject().put("id", it)) } }; olvidar() }
    fun borrarCuenta() { json("/api/borrar"); olvidar() }
    private fun olvidar() { p.edit().clear().commit(); base.borrarAjenos(); Registro.olvidarApartados(); NubeTrabajo.sacar(ctx); conflictos = emptyList(); error = null; ultima = 0 }
    val mail get() = p.getString("mail", null)
    val comparte get() = p.getBoolean("comparte", false)

    /* ---------- sincronizar ---------- */

    private var tPedida = 0L
    /** Cambió algo: en unos segundos sale, junto con lo que siga cambiando. */
    fun pronto() { if (hay) Nucleo.h.apply { NubeTrabajo.poner(ctx); removeCallbacks(luego); postDelayed(luego, 4000) } }
    private val luego = Runnable { sincronizar() }
    /** Al abrir la app o cuando suena la alarma: no más de una vez cada tanto. */
    fun cadaTanto(ms: Long) { if (hay && SystemClock.elapsedRealtime() - tPedida > ms) sincronizar() }
    fun sincronizar() {
        if (!hay) return; tPedida = SystemClock.elapsedRealtime()
        hilo.execute { runCatching(::ya).onFailure { android.util.Log.i("Nube", "No se pudo sincronizar", it); if (hay) NubeTrabajo.poner(ctx) } }
    }
    /** En el hilo de quien llama, y si falla dice por qué. */
    @Synchronized fun ya() {
        if (!hay) return; ocupada = true
        try { soltar(); cambios(); archivos(); repetidos(); rastros(); NubeTrabajo.sacar(ctx); error = null; ultima = System.currentTimeMillis(); p.edit().putLong("ultima", ultima).apply() }
        catch (e: Exception) { error = (e as? Aviso)?.message ?: "Algo salió mal: ${e.message}"; throw e } finally { ocupada = false }
    }

    /** Escribe sin que la base lo tome como un cambio de este celu. */
    private fun callado(f: (android.database.sqlite.SQLiteDatabase) -> Unit) = base.writableDatabase.run {
        beginTransaction(); try { execSQL("UPDATE sinc SET aplica=1"); f(this); execSQL("UPDATE sinc SET aplica=0"); setTransactionSuccessful() } finally { endTransaction() }
    }
    private fun filas(s: String, vararg a: String) = base.readableDatabase.rawQuery(s, a).lista { it.mapa() }

    private val AUTO = listOf("nombre", "marca", "modelo", "anio", "combustible", "tanque", "cilindrada", "preferido")
    private val VIAJE = listOf("inicio", "fin", "km", "segMov", "velMax", "litros", "litrosObd", "kmObd", "medido", "fuente", "precio", "altMin", "altMax", "subida", "bajada", "paradas", "origen", "modo", "huellas", "equipo")
    private val CARGA = listOf("t", "litros", "precio", "lleno", "odometro", "antes", "despues")
    private fun datos(m: Map<String, Any?>, l: List<String>) = JSONObject().apply { for (k in l) m[k]?.let { put(k, it) } }

    private fun mios(): JSONArray {
        val r = JSONArray(); val autos = filas("SELECT id, uid FROM auto").associate { it["id"] to it["uid"] as String }; val h = base.huellas().entries.groupBy({ it.value }) { it.key }
        fun poner(t: String, m: Map<String, Any?>, d: JSONObject) { r.put(JSONObject().put("tipo", t).put("uid", m["uid"]).put("cambiado", m["cambiado"]).put("datos", d)) }
        for (m in filas("SELECT * FROM tacho LIMIT 200")) r.put(JSONObject().put("tipo", m["tipo"]).put("uid", m["uid"]).put("cambiado", m["cambiado"]).put("borrado", true))
        for (m in filas("SELECT * FROM auto WHERE sucio=1")) poner("auto", m, datos(m, AUTO).put("huellas", JSONArray(h[m["id"]].orEmpty())))
        // Los que están en marcha todavía no. Los de los emuladores, nunca. Sin auto van los de un vehículo no identificado y los que son a pie.
        for (m in filas("SELECT * FROM viaje WHERE sucio=1 AND fin IS NOT NULL AND ifnull(simulado,0)=0 ORDER BY id LIMIT 200")) poner("viaje", m, datos(m, VIAJE).put("auto", autos[m["auto"]]).apply { if (!has("equipo")) put("equipo", miNombre()) })
        for (m in filas("SELECT * FROM carga WHERE sucio=1 LIMIT 200")) autos[m["auto"]]?.let { u -> poner("carga", m, datos(m, CARGA).put("auto", u)) }
        return r
    }

    private fun cambios() {
        var rev = p.getLong("rev", 0); var cuenta = p.getString("cuenta", null); val llegan = ArrayList<JSONObject>(); var vuelta = 0
        while (vuelta++ < 200) {
            val van = mios(); val r = pedir("POST", "/api/sincronizar", gz(JSONObject().put("desde", rev).put("cuenta", cuenta).put("version", version()).put("cambios", van).toString().toByteArray()), comprimido = true).json
            // Sólo lo que no se volvió a tocar mientras viajaba.
            callado { d -> for (i in 0 until van.length()) van.getJSONObject(i).let { x -> val a = arrayOf<Any>(x.getString("uid"), x.getLong("cambiado")); if (x.optBoolean("borrado")) d.execSQL("DELETE FROM tacho WHERE uid=? AND cambiado=?", a) else d.execSQL("UPDATE ${x.getString("tipo")} SET sucio=0 WHERE uid=? AND cambiado=?", a) } }
            r.getJSONArray("cambios").let { l -> for (i in 0 until l.length()) llegan += l.getJSONObject(i) }
            rev = r.getLong("rev"); cuenta = r.getString("cuenta")
            // Lo prendieron desde otro celu: los de éste también van.
            if (!comparte && r.getBoolean("comparte")) callado { it.execSQL("UPDATE viaje SET registro=1") }
            if (comparte && !r.getBoolean("comparte")) Registro.olvidarApartados()
            p.edit().putInt("equipos", r.getInt("equipos")).putBoolean("comparte", r.getBoolean("comparte")).apply()
            // Lo borró desde cualquiera de sus celus: también se va de éste.
            val borro = r.optLong("rastroDesde"); if (borro > p.getLong("rastroDesde", 0)) { base.borrarRastro(0, borro); base.borrarAjenos(); p.edit().putLong("rastroDesde", borro).apply() }
            anotarRastro(r.optInt("rastro") == 1)
            conflictos = r.getJSONArray("conflictos").let { l -> List(l.length()) { l.getJSONArray(it).run { getString(0) to getString(1) } } }
            if (!r.getBoolean("sigue") && mios().length() == 0) break
        }
        // Los autos primero: un viaje puede llegar antes que su auto, si al auto lo editaron después.
        val hubo = aplicar(llegan.sortedBy { listOf("auto", "viaje", "carga").indexOf(it.getString("tipo")) })
        // Recién ahora: si se cortaba en el medio, la próxima vez llegan de nuevo.
        p.edit().putLong("rev", rev).putString("cuenta", cuenta).putString("conflictos", conflictos.joinToString(" ") { "${it.first}-${it.second}" }).apply()
        val une = unirAutos(); if (une) pronto()
        if (hubo || une) Nucleo.h.post { Nucleo.releerAuto(); com.tablero.app.celu.Puente.avisarCambio() }
    }

    private fun aplicar(l: List<JSONObject>): Boolean {
        if (l.isEmpty()) return false; var hubo = false
        callado { d ->
            fun auto(u: String?) = d.rawQuery("SELECT id FROM auto WHERE uid=?", arrayOf(u ?: "")).lista { it.getLong(0) }.firstOrNull()
            for (o in l) {
                val t = o.getString("tipo"); val u = o.getString("uid"); val cambiado = o.getLong("cambiado")
                val ya = d.rawQuery("SELECT * FROM $t WHERE uid=?", arrayOf(u)).lista { it.mapa() }.firstOrNull()
                if (o.getBoolean("borrado")) {
                    if (ya != null) { d.delete(t, "uid=?", arrayOf(u)); if (t == "viaje") { d.delete("andado", "viaje=?", arrayOf(u)); Registro.borrar(ya["id"] as Long) }; hubo = true }
                    continue
                }
                // Lo que se acaba de cambiar acá, o es lo mismo que volvió.
                if (ya != null && (ya["cambiado"] as Long) >= cambiado) continue
                val x = o.getJSONObject("datos"); val v = ContentValues().apply { put("uid", u); put("cambiado", cambiado); put("sucio", 0) }
                for (k in when (t) { "auto" -> AUTO; "viaje" -> VIAJE; else -> CARGA }) when (val z = x.opt(k)) { null, JSONObject.NULL -> v.putNull(k); is Int -> v.put(k, z); is Long -> v.put(k, z); is Number -> v.put(k, z.toDouble()); else -> v.put(k, z.toString()) }
                if (t == "auto") { if (v.getAsString("nombre") == null) v.put("nombre", "Mi auto") } else if (t == "viaje" && x.isNull("auto")) v.putNull("auto") else v.put("auto", auto(x.optString("auto")) ?: continue)
                hubo = true
                if (ya != null) { if (t == "viaje") base.pasarAndado(ya, v.getAsLong("auto")); d.update(t, v, "uid=?", arrayOf(u)) }
                else {
                    if (t == "viaje") { v.put("puntos", 2); v.put("registro", 0)
                        // Sus km cuentan para el consumo entre cargas, igual que los de acá.
                        if (v.getAsLong("auto") != null) d.insert("andado", null, ContentValues().apply { put("auto", v.getAsLong("auto")); put("t", v.getAsLong("fin")); put("km", v.getAsDouble("km") ?: 0.0); put("kmObd", v.getAsDouble("kmObd") ?: 0.0); put("litrosObd", v.getAsDouble("litrosObd") ?: 0.0); put("viaje", u) }) }
                    d.insertOrThrow(t, null, v)
                }
                if (t == "auto") x.optJSONArray("huellas")?.let { h -> val id = auto(u)!!; for (i in 0 until h.length()) h.getString(i).let { k ->
                    val de = d.rawQuery("SELECT auto FROM huella WHERE clave=?", arrayOf(k)).lista { it.l("auto") }
                    // Si ya era de otro auto de acá, es el mismo auto cargado en los dos celus: se juntan en [unirAutos].
                    if (de.isEmpty()) d.execSQL("INSERT INTO huella VALUES(?, ?)", arrayOf<Any>(k, id)) else if (de[0] != null && de[0] != id && Huellas.tipo(k) != Huellas.MODELO) iguales += setOf(de[0]!!, id)
                } }
            }
        }
        return hubo
    }
    private val iguales = HashSet<Set<Long>>()

    /** El mismo auto cargado en dos celus quedaría repetido: se juntan si comparten una huella, o si se llaman igual y nada dice lo contrario. Queda el de menor `uid`, así los dos celus eligen el mismo. */
    private fun unirAutos(): Boolean {
        var hubo = false
        while (true) {
            val l = base.autos(); val h = base.huellas(); fun chasis(a: Auto) = h.filter { it.value == a.id && Huellas.tipo(it.key) == Huellas.CHASIS }.keys
            fun mismos(a: Auto, b: Auto) = setOf(a.id, b.id) in iguales || a.nombre.trim().equals(b.nombre.trim(), true) && a.combustible == b.combustible && (a.tanque == b.tanque || a.tanque == null || b.tanque == null) && (chasis(a).isEmpty() || chasis(b).isEmpty() || chasis(a).any { it in chasis(b) })
            val (a, b) = l.flatMapIndexed { i, x -> l.drop(i + 1).map { x to it } }.firstOrNull { (x, y) -> mismos(x, y) } ?: break
            val (queda, va) = if (a.uid < b.uid) a to b else b to a
            base.writableDatabase.run { beginTransaction(); try {
                execSQL("UPDATE OR IGNORE adaptador SET auto=${queda.id} WHERE auto=${va.id}"); for (t in listOf("viaje", "carga", "andado", "huella")) execSQL("UPDATE $t SET auto=${queda.id} WHERE auto=${va.id}")
                val v = ContentValues(); if (queda.tanque == null) v.put("tanque", va.tanque); if (queda.cilindrada == null) v.put("cilindrada", va.cilindrada); if (queda.marca == null) v.put("marca", va.marca); if (queda.modelo == null) v.put("modelo", va.modelo); if (queda.anio == null) v.put("anio", va.anio); if (va.preferido) v.put("preferido", 1); v.put("nombre", queda.nombre)
                update("auto", v, "id=?", arrayOf("${queda.id}")); delete("auto", "id=?", arrayOf("${va.id}")); setTransactionSuccessful() } finally { endTransaction() } }
            Nucleo.seUnieron(va.id, queda.id); hubo = true
        }
        iguales.clear(); return hubo
    }

    /** El resumen de un viaje, para el celu que no lo grabó. */
    fun bajarDetalle(uid: String): ByteArray? = if (hay) runCatching { pedir("GET", "/api/viaje/$uid/detalle").cuerpo }.getOrNull() else null
    fun subirDetalle(uid: String, z: ByteArray) { if (hay) hilo.execute { runCatching { pedir("PUT", "/api/viaje/$uid/detalle", z) } } }

    /** Los recorridos, aparte porque pesan; y el registro completo, sólo si la persona aceptó compartirlo. */
    private fun archivos() {
        for (m in filas("SELECT id, uid, puntos FROM viaje WHERE fin IS NOT NULL AND sucio=0 AND puntos>0 ORDER BY id DESC LIMIT 300")) {
            val id = m["id"] as Long; val u = m["uid"] as String
            try {
                if (m["puntos"] == 1L) pedir("PUT", "/api/viaje/$u/puntos", gz(base.puntos(id).joinToString("\n") { x -> listOf(x.t, x.lat, x.lon, x.vel, x.altura, x.nivel, x.rumbo, x.pendiente).joinToString(",") { it?.toString().orEmpty() } }.toByteArray())).also { runCatching { Detalle.guardado(ctx, id) }.getOrNull()?.let { z -> pedir("PUT", "/api/viaje/$u/detalle", z) } }
                else {
                    val ps = GZIPInputStream(pedir("GET", "/api/viaje/$u/puntos").cuerpo.inputStream()).bufferedReader().readLines().mapNotNull { l -> l.split(',').takeIf { it.size == 8 }?.let { x -> val n = { i: Int -> x[i].toDoubleOrNull() }; Punto(x[0].toLong(), n(1), n(2), n(3), n(4), n(5), n(6), n(7)) } }
                    base.writableDatabase.delete("punto", "viaje=?", arrayOf("$id")); base.guardarPuntos(id, ps); com.tablero.app.celu.Puente.avisarCambio()
                }
                callado { it.execSQL("UPDATE viaje SET puntos=0 WHERE id=$id") }
            } catch (e: NoEsta) { /* el otro celu todavía no lo subió, o ya se borró */ }
        }
        if (comparte) for (m in filas("SELECT id, uid FROM viaje WHERE fin IS NOT NULL AND sucio=0 AND registro=1 ORDER BY id DESC LIMIT 40")) {
            val id = m["id"] as Long
            try { if (Registro.tiene(id)) { val f = Registro.comprimir(ctx, id, base, "para-subir"); if (f.length() < TOPE) pedir("PUT", "/api/viaje/${m["uid"]}/registro", f.readBytes()); f.delete() }; callado { it.execSQL("UPDATE viaje SET registro=0 WHERE id=$id") } } catch (e: NoEsta) {}
        }
        if (comparte) for (d in Registro.apartados()) {
            val (inicio, motivo) = d.name.split('_', limit = 2); val z = Registro.comprimirApartado(d)
            if (z.size < TOPE) pedir("PUT", "/api/suelto/$inicio/$motivo", z); d.deleteRecursively()
        }
    }
    /**
     * Dos celus que van juntos y no se pudieron avisar (sin señal, por ejemplo) graban el mismo trayecto dos veces. Si uno de
     * los dos no sabe en qué auto iba, ése se descarta solo. Los dos celus eligen igual: miran lo mismo, y en el mismo orden.
     */
    private fun repetidos() {
        fun de(u: String) = filas("SELECT * FROM viaje WHERE uid=?", u).firstOrNull()
        for ((a, b) in conflictos) {
            val (va, queda) = listOf(de(a) ?: continue, de(b) ?: continue).sortedWith(compareBy({ it["auto"] != null }, { it["origen"] == Origen.AUTO.name || it["origen"] == Origen.OBD.name }, { (it["km"] as? Number)?.toDouble() ?: 0.0 }, { it["uid"] as String }))
            if (va["auto"] == null && Repetidos.esElMismo(base.puntos(va["id"] as Long), base.puntos(queda["id"] as Long))) { android.util.Log.i("Nube", "Repetido: queda el de ${queda["equipo"] ?: "este celu"}"); resolver(queda["uid"] as String); com.tablero.app.celu.Puente.avisarCambio() }
        }
    }
    /* ---------- el rastro ---------- */

    /** Si la persona aceptó, aparte de la cuenta, que el rastro vaya a sus otros celus. */
    val rastro get() = hay && p.getBoolean("rastro", false)
    private fun anotarRastro(si: Boolean) { if (si == p.getBoolean("rastro", false)) return; p.edit().putBoolean("rastro", si).remove("rastroSubido").remove("rastroVisto").remove("rastroSucios").apply(); if (!si) base.borrarAjenos() }
    fun ponerRastro(si: Boolean): JSONObject = json("/api/rastro", JSONObject().put("si", si)).also { anotar(it); anotarRastro(si); if (si) sincronizar() }
    /** De éste, del servidor y de los demás celus. */
    fun olvidarRastro() { if (hay) json("/api/rastro/olvidar"); base.borrarRastro(); base.borrarAjenos(); p.edit().remove("rastroSubido").remove("rastroSucios").apply() }
    /** Se cambió algo de días que quizás ya subieron. */
    fun cambioRastro(a: Long, b: Long) { if (rastro) synchronized(p) { p.edit().putStringSet("rastroSucios", p.getStringSet("rastroSucios", null).orEmpty() + (a / Rastro.DIA..b / Rastro.DIA).map { "$it" }).apply() } }
    private fun rastros() {
        if (!rastro) return; val ahora = System.currentTimeMillis(); val sucios = p.getStringSet("rastroSucios", null).orEmpty(); val desde = p.getLong("rastroSubido", 0)
        // Un día entero por vez: el de hoy se reemplaza en cada vuelta, y los de antes ya no cambian.
        for (d in (sucios.mapNotNull { it.toLongOrNull() } + base.diasConRastro(desde)).distinct().sorted()) { pedir("PUT", "/api/rastro/$d", gz(base.diaDeRastro(d).toByteArray())); if ("$d" !in sucios) p.edit().putLong("rastroSubido", maxOf(desde, minOf(ahora, (d + 1) * Rastro.DIA))).apply() }
        p.edit().putLong("rastroSubido", ahora).apply(); if (sucios.isNotEmpty()) synchronized(p) { p.edit().putStringSet("rastroSucios", p.getStringSet("rastroSucios", null).orEmpty() - sucios).apply() }
        while (true) {
            val r = json("/api/rastro/bajar", JSONObject().put("desde", p.getLong("rastroVisto", 0))); val l = r.getJSONArray("dias"); for (i in 0 until l.length()) l.getJSONObject(i).let { base.ponerAjeno(it.getString("de"), it.getLong("dia"), it.getString("nombre"), android.util.Base64.decode(it.getString("datos"), android.util.Base64.DEFAULT)) }
            if (l.length() > 0) { p.edit().putLong("rastroVisto", l.getJSONObject(l.length() - 1).getLong("subido")).apply(); com.tablero.app.celu.Puente.avisarCambio() }; if (!r.getBoolean("sigue")) break
        }
    }
    /** El servidor no acepta más: uno más grande se saltea, para que no trabe a los que siguen. */
    private const val TOPE = 11_900_000

    /** Los que perdieron al elegir entre dos viajes: antes de borrarlos, el servidor aparta su registro. */
    private fun soltar() { for (u in p.getStringSet("soltar", null).orEmpty()) { if (comparte) json("/api/soltar", JSONObject().put("viaje", u)); synchronized(this) { p.edit().putStringSet("soltar", p.getStringSet("soltar", null).orEmpty() - u).commit() } } }

    /** Dos viajes a la vez: queda [uid], y el otro se borra en todos los celus. */
    fun resolver(uid: String) {
        for ((a, b) in conflictos.filter { it.first == uid || it.second == uid }) {
            val va = if (a == uid) b else a; val m = filas("SELECT * FROM viaje WHERE uid=?", va).firstOrNull() ?: continue
            // Los km se anotaron por minuto acá, y enteros si vino de otro celu: se sacan los dos.
            base.writableDatabase.execSQL("DELETE FROM andado WHERE viaje=? OR (viaje IS NULL AND auto=? AND t>? AND t<=?)", arrayOf<Any?>(va, m["auto"], m["inicio"], (m["fin"] as Long) + 60_000))
            // Si su registro ya subió, lo aparta el servidor; si no, éste.
            if (comparte && m["registro"] == 0L) { p.edit().putStringSet("soltar", p.getStringSet("soltar", null).orEmpty() + va).commit(); Registro.borrar(m["id"] as Long) } else Registro.descartar(ctx, m["id"] as Long, base, "repetido")
            base.borrarViaje(m["id"] as Long)
        }
        conflictos = conflictos.filter { it.first != uid && it.second != uid }; sincronizar()
    }

    /* ---------- que grabe uno solo ---------- */

    /** Avisa que se está grabando y, si otro celu de la cuenta tiene que quedarse con el viaje, lo dice. Sin [v], pregunta si el otro sigue. */
    fun vivo(v: Viaje?, la: Double?, lo: Double?, dice: (manda: Boolean, otro: String?, desde: Long) -> Unit) {
        if (!hay) return
        latidos.execute {
            runCatching {
                val r = json("/api/vivo", JSONObject().apply { if (v != null) { put("viaje", "${v.id}"); put("desde", v.inicio); put("origen", (if (Nucleo.conectado) Origen.AUTO else if (Nucleo.motor) Origen.OBD else v.origen).name) }; put("lat", la); put("lon", lo) })
                dice(r.getBoolean("manda"), r.optString("otro").ifEmpty { null }, r.optLong("desde"))
            }
        }
    }
    fun dejo() { if (hay && equipos > 1) latidos.execute { runCatching { json("/api/vivo", JSONObject().put("fin", true)) } } }
}

/** Lo que no pudo salir por falta de internet: Android lo despierta apenas vuelve, aunque la app esté cerrada o se reinicie el celu. */
class NubeTrabajo : JobService() {
    override fun onStartJob(q: JobParameters): Boolean {
        Nucleo.iniciar(this); if (!Nube.hay) return false
        Thread { val falta = runCatching { Nube.ya() }.isFailure && Nube.hay; jobFinished(q, falta) }.start(); return true
    }
    override fun onStopJob(q: JobParameters) = true
    companion object {
        private fun j(c: Context) = c.getSystemService(JobScheduler::class.java)
        /** Con un minuto de margen: si la app está abierta, lo sube ella antes y esto se saca. */
        fun poner(c: Context) { runCatching { if (j(c).getPendingJob(8) == null) j(c).schedule(JobInfo.Builder(8, ComponentName(c, NubeTrabajo::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setMinimumLatency(60_000).setPersisted(true).build()) } }
        fun sacar(c: Context) { runCatching { j(c).cancel(8) } }
    }
}
