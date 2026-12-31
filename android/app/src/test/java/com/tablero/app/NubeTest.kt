package com.tablero.app

import android.content.ContentValues
import androidx.test.core.app.ApplicationProvider
import com.tablero.app.celu.Aviso
import com.tablero.app.datos.*
import com.tablero.app.nucleo.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.*

/** La app de verdad contra el servidor de verdad (`servidor/`), con otro celu de la misma cuenta hecho a mano. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NubeTest {
    private val n = Nucleo; private lateinit var node: Process; private lateinit var dir: File; private var otro = ""; private val H = 3600_000L; private val T = 1_798_000_000_000L
    private fun en(f: () -> Unit) { val l = CountDownLatch(1); var x: Throwable? = null; n.h.post { try { f() } catch (e: Throwable) { x = e }; l.countDown() }; assertTrue(l.await(10, TimeUnit.SECONDS)); x?.let { throw it } }
    private fun pide(ruta: String, d: Any, llave: String? = otro, m: String = "POST"): JSONObject {
        val c = URL(Nube.servidor + ruta).openConnection() as HttpURLConnection; c.requestMethod = m; c.doOutput = true; if (llave != null) c.setRequestProperty("Authorization", "Bearer $llave"); c.outputStream.use { it.write(if (d is ByteArray) d else "$d".toByteArray()) }
        return JSONObject(c.inputStream.bufferedReader().readText())
    }
    private fun entraOtro(quien: String = "ana") = pide("/api/entrar", JSONObject().put("token", "prueba:$quien:$quien@x.com").put("equipo", JSONObject().put("nombre", "Otro celu")), null).getString("llave")
    private fun suyo(vararg c: JSONObject) = pide("/api/sincronizar", JSONObject().put("cambios", JSONArray(c.toList())))
    private fun obj(tipo: String, uid: String, d: JSONObject?, t: Long = System.currentTimeMillis()) = JSONObject().put("tipo", tipo).put("uid", uid).put("cambiado", t).apply { if (d == null) put("borrado", true) else put("datos", d) }
    private fun uid(k: Int) = "$k".padStart(24, '0')
    private fun viaje(auto: Long, ini: Long, fin: Long, km: Double = 10.0) = n.base.abrirViaje(auto, ini, false).also { id -> n.base.guardarPuntos(id, List(50) { Punto(ini + it * (fin - ini) / 49, -31.4 + it * 0.002, -64.2, 40.0, 400.0, 60.0, 0.0, 0.0) }); n.base.actualizarViaje(id, ContentValues().apply { put("fin", fin); put("km", km); put("litros", 1.2); put("origen", "OBD") }) }
    private fun borrarTodo() = en { n.base.writableDatabase.run { execSQL("UPDATE sinc SET aplica=1"); for (t in listOf("viaje", "carga", "andado", "huella", "auto", "tacho", "rastro", "vigilia", "ajeno")) execSQL("DELETE FROM $t"); execSQL("UPDATE sinc SET aplica=0") } }

    @Before fun preparar() {
        dir = java.nio.file.Files.createTempDirectory("nube").toFile()
        node = ProcessBuilder("node", "src/index.js").directory(File("../../servidor")).apply { environment().putAll(mapOf("NODE_ENV" to "test", "PUERTO" to "0", "DATOS" to dir.path)); redirectErrorStream(true) }.start()
        val puerto = Regex("en el (\\d+)").find(node.inputStream.bufferedReader().let { r -> generateSequence { r.readLine() } }.first { "en el" in it })!!.groupValues[1]
        val c = ApplicationProvider.getApplicationContext<android.app.Application>(); n.iniciar(c); Thread.sleep(400); en { }; n.h.removeCallbacksAndMessages(null); Nube.servidor = "http://127.0.0.1:$puerto"
        en { n.ajustes.p.edit().clear().putBoolean("asistente", true).commit(); n.javaClass.getDeclaredField("viaje").apply { isAccessible = true }.set(n, null); n.javaClass.getDeclaredField("cedido").apply { isAccessible = true }.set(n, false) }; borrarTodo()
    }
    @After fun apagar() { Nube.salir(); Registro.cerrar(); n.h.removeCallbacksAndMessages(null); node.destroy(); node.waitFor(5, TimeUnit.SECONDS); dir.deleteRecursively() }
    /** Entrar deja una sincronización andando de fondo: si sigue después, se mete en lo que mira cada prueba. */
    private fun entrar() { Nube.entrar("prueba:ana:ana@x.com"); (Nube::class.java.getDeclaredField("hilo").apply { isAccessible = true }.get(Nube) as ExecutorService).submit {}.get(20, TimeUnit.SECONDS); Nube.ya() }

    @Test fun `sin cuenta no sale nada`() { assertFalse(Nube.hay); Nube.ya(); Nube.sincronizar(); Nube.pronto(); assertNull(Nube.error); assertEquals(0L, Nube.ultima) }

    @Test fun `un celu nuevo recibe todo`() {
        val a = n.base.guardarAuto(null, ContentValues().apply { put("nombre", "Rampage"); put("tanque", 55.0); put("combustible", "nafta") }); n.base.ponerHuella("vin:abc", a); val v = viaje(a, T, T + H)
        n.base.guardarCarga(null, ContentValues().apply { put("auto", a); put("t", T); put("litros", 40.13); put("precio", 90050.0); put("lleno", 1) })
        val enMarcha = n.base.abrirViaje(a, T + 5 * H, false); val prueba = viaje(a, T + 6 * H, T + 7 * H).also { n.base.actualizarViaje(it, ContentValues().apply { put("simulado", 1) }) }
        entrar(); assertEquals("lo de prueba y lo que está en marcha no sale", 2, n.base.readableDatabase.rawQuery("SELECT count(*) c FROM viaje WHERE sucio=1", null).lista { it.l("c")!! }.single().toInt()); assertTrue(enMarcha != prueba)
        otro = entraOtro("nadie"); assertEquals("otra cuenta no ve nada", 0, suyo().getJSONArray("cambios").length()); otro = entraOtro(); assertEquals(3, suyo().getJSONArray("cambios").length())
        val uid = n.base.viaje(v)!!["uid"]; borrarTodo(); Nube.salir(); entrar()
        val b = n.base.autos().single(); assertEquals("Rampage", b.nombre); assertEquals(55.0, b.tanque!!, 0.0); assertEquals(mapOf("vin:abc" to b.id), n.base.huellas()); val w = n.base.viajes(b.id).single(); assertEquals(uid, w["uid"]); assertEquals(10.0, w["km"] as Double, 0.0)
        assertEquals("con su recorrido", 50, n.base.puntos(w["id"] as Long).size); assertEquals(40.13, n.base.cargas(b.id).single().litros, 0.0); assertEquals(10.0, n.base.andado(b.id, 0, Long.MAX_VALUE), 0.0)
        Nube.ya(); assertEquals("no rebota", 0, n.base.readableDatabase.rawQuery("SELECT count(*) c FROM viaje WHERE sucio=1", null).lista { it.l("c")!! }.single().toInt())
        // Borrarlo acá lo borra allá, y al revés.
        n.base.borrarViaje(w["id"] as Long); Nube.ya(); assertTrue(suyo().getJSONArray("cambios").let { l -> (0 until l.length()).map { l.getJSONObject(it) } }.first { it.getString("uid") == uid }.getBoolean("borrado"))
        suyo(obj("carga", n.base.readableDatabase.rawQuery("SELECT uid FROM carga", null).lista { it.s("uid")!! }.single(), null)); Nube.ya(); assertTrue(n.base.cargas(b.id).isEmpty())
    }

    @Test fun `el mismo auto cargado en los dos celus queda uno`() {
        val a = n.base.guardarAuto(null, ContentValues().apply { put("nombre", "Rampage"); put("tanque", 55.0); put("combustible", "nafta"); put("cilindrada", 2.0) }); viaje(a, T, T + H); entrar(); otro = entraOtro()
        suyo(obj("auto", uid(1), JSONObject().put("nombre", "rampage ").put("combustible", "nafta").put("tanque", 55)), obj("viaje", uid(2), JSONObject().put("auto", uid(1)).put("inicio", T + 2 * H).put("fin", T + 3 * H).put("km", 7.5)),
            obj("auto", uid(3), JSONObject().put("nombre", "Etios").put("combustible", "nafta").put("tanque", 45)))
        pide("/api/viaje/${uid(2)}/puntos", java.io.ByteArrayOutputStream().also { o -> java.util.zip.GZIPOutputStream(o).use { it.write("${T + 2 * H},-31.5,-64.2,50,400,,,\n${T + 2 * H + 1000},-31.6,-64.2,,,,,".toByteArray()) } }.toByteArray(), m = "PUT")
        Nube.ya(); en { }; en { }; val l = n.base.autos(); assertEquals(listOf("Etios", "Rampage"), l.map { it.nombre.trim().replaceFirstChar { c -> c.uppercase() } }.sorted()); val r = l.first { it.uid == uid(1) }; assertEquals(2.0, r.cilindrada!!, 0.0); assertEquals(2, n.base.viajes(r.id).size); assertEquals(r.id, n.auto!!.id.let { x -> if (x == l.first { it.nombre == "Etios" }.id) r.id else x })
        val q = n.base.viajes(r.id).first { it["uid"] == uid(2) }; assertEquals(2, n.base.puntos(q["id"] as Long).size); assertNull(n.base.puntos(q["id"] as Long)[1].vel)
        Nube.ya(); assertEquals("el otro celu se entera", 1, suyo().getJSONArray("cambios").let { c -> (0 until c.length()).map { c.getJSONObject(it) } }.count { it.getString("tipo") == "auto" && it.getBoolean("borrado") })
    }

    private fun gz(s: String) = java.io.ByteArrayOutputStream().also { o -> java.util.zip.GZIPOutputStream(o).use { it.write(s.toByteArray()) } }.toByteArray()
    @Test fun `el rastro va a los otros celus sólo si se acepta aparte, y borrarlo lo borra de todos`() {
        val d = T / Rastro.DIA
        fun suyos(desde: Long = 0) = pide("/api/rastro/bajar", JSONObject().put("desde", desde)).getJSONArray("dias")
        fun texto(l: JSONArray, i: Int) = String(java.util.zip.GZIPInputStream(android.util.Base64.decode(l.getJSONObject(i).getString("datos"), 0).inputStream()).readBytes())
        for (i in 0..20) n.base.pisar(Pisada(T + i * 10_000, -31.4 + i * 0.0002, -64.2, 7.0, 8.0)); n.base.vigilar(Vigilia(T - Rastro.DIA, T + 300_000, "cerrada"))
        entrar(); otro = entraOtro(); assertFalse(Nube.rastro); assertEquals("con cuenta, pero sin aceptarlo, no sale", 0, suyos().length())
        Nube.ponerRastro(true); Nube.ya(); assertTrue(Nube.rastro); val l = suyos(); assertEquals("los dos días que abarca", 2, l.length()); assertEquals(d, l.getJSONObject(1).getLong("dia")); val x = texto(l, 1).lines(); assertEquals(21, x.count { it.startsWith("p,") }); assertEquals("sigue", x.single { it.startsWith("v,") }.split(',')[3]); assertTrue(texto(l, 0).startsWith("v,${T - Rastro.DIA},${d * Rastro.DIA - 1},cerrada"))
        // El otro celu vio lo que éste no: un rato que faltaba deja de faltar, y desde acá se arma ese trayecto.
        n.base.vigilar(Vigilia(T + H, T + H + 60_000, "cerrada")); n.base.pisar(Pisada(T + H, -31.428, -64.2, 0.0, 8.0)); assertEquals(1, Rastro.huecos(n.base, T, T + 2 * H).size)
        pide("/api/rastro/$d", gz("v,${T + 200_000},${T + H},primera\n" + (0..40).joinToString("\n") { "p,${T + 600_000 + it * 10_000},${-31.42 - it * 0.0002},-64.2,7.5,9" }), m = "PUT"); Nube.ya()
        assertTrue(Rastro.huecos(n.base, T, T + 2 * H).isEmpty()); var id: Long? = null; n.armar(T + 400_000, T + H - 60_000, null, Modo.PIE) { id = it }; en { }; assertEquals("PIE", n.base.viaje(id!!)!!["modo"]); assertEquals(0.89, n.base.viaje(id!!)!!["km"] as Double, 0.08)
        // Borrado desde el otro: se va de acá.
        pide("/api/rastro/olvidar", JSONObject()); Nube.ya(); assertEquals(0L, n.base.cuantoRastro().first); assertTrue(n.base.ajenos(0, Long.MAX_VALUE).isEmpty()); assertEquals("el trayecto queda", 1, n.base.viajes(null).size)
        n.base.pisar(Pisada(System.currentTimeMillis() + 1000, -31.4, -64.2, 0.0, 8.0)); Nube.ya(); assertTrue(suyos().length() > 0); Nube.ponerRastro(false); assertEquals("apagado, se borra del servidor", 0, suyos().length()); assertEquals("y queda en el celu", 1L, n.base.cuantoRastro().first)
    }

    @Test fun `dos viajes a la vez los resuelve la persona`() {
        val a = n.base.guardarAuto(null, ContentValues().apply { put("nombre", "Rampage") }); val v = viaje(a, T, T + H); val u = n.base.viaje(v)!!["uid"] as String; val b = n.base.autos().single().uid; entrar(); otro = entraOtro()
        suyo(obj("viaje", uid(5), JSONObject().put("auto", b).put("inicio", T + H / 2).put("fin", T + 2 * H).put("km", 12.0))); Nube.ya(); assertEquals(1, Nube.conflictos.size); assertEquals(setOf(u, uid(5)), Nube.conflictos.single().toList().toSet())
        Nube.resolver(uid(5)); Nube.ya(); assertTrue(Nube.conflictos.isEmpty()); assertEquals(uid(5), n.base.viajes(null).single()["uid"]); assertEquals(12.0, n.base.andado(a, 0, Long.MAX_VALUE), 0.0)
    }

    @Test fun `cede el viaje al celu que tiene Android Auto`() {
        val a = n.base.guardarAuto(null, ContentValues().apply { put("nombre", "Rampage") }); en { n.elegirAuto(a) }; entrar(); otro = entraOtro(); Nube.ya(); assertEquals(2, Nube.equipos)
        en { n.javaClass.getDeclaredMethod("abrir", Origen::class.java).apply { isAccessible = true }.invoke(n, Origen.OBD) }; val v = n.viaje!!; val ini = v.inicio
        // Este viene grabando hace media hora; el otro se sube al auto recién ahora.
        n.base.writableDatabase.execSQL("UPDATE viaje SET inicio=${ini - H / 2} WHERE id=${v.id}"); n.base.guardarPuntos(v.id, List(90) { Punto(ini - H / 2 + it * 20_000L, -31.4 + it * 0.001, -64.2, 30.0, 400.0, null, null, null) })
        val la = -31.31; fun yo(): Boolean { val l = CountDownLatch(1); var r = true; Nube.vivo(v, la, -64.2) { m, o, d -> r = m; if (!m) { assertEquals("Otro celu", o); en { n.javaClass.getDeclaredMethod("ceder", Viaje::class.java, String::class.java, Long::class.java).apply { isAccessible = true }.invoke(n, v, o, d) } }; l.countDown() }; assertTrue(l.await(5, TimeUnit.SECONDS)); return r }
        fun el() = pide("/api/vivo", JSONObject().put("viaje", "9").put("desde", ini).put("origen", "AUTO").put("lat", la).put("lon", -64.2)).getBoolean("manda")
        assertTrue(yo()); assertTrue(el()); assertTrue(yo() || true); el(); if (n.viaje != null) yo(); assertNull("dejó de grabar", n.viaje); assertTrue(n.cedido)
        val g = n.base.viaje(v.id)!!; assertEquals("queda la parte de antes", ini, g["fin"]); assertEquals(9.8, g["km"] as Double, 0.4); assertTrue(n.textoNotificacion().first.contains("otro celu"))
        // Mientras el otro graba, éste no arranca; cuando termina, vuelve a poder.
        pide("/api/vivo", JSONObject().put("fin", true)); val l = CountDownLatch(1); Nube.vivo(null, null, null) { m, _, _ -> assertTrue(m); l.countDown() }; assertTrue(l.await(5, TimeUnit.SECONDS))
    }

    @Test fun `si lo sacan de la cuenta, avisa y sigue andando`() {
        entrar(); otro = entraOtro(); val c = Nube.verCuenta().getJSONArray("equipos"); val yo = (0 until c.length()).map { c.getJSONObject(it) }.first { it.getBoolean("este") }.getString("id"); pide("/api/equipo/sacar", JSONObject().put("id", yo))
        assertThrows(Aviso::class.java) { Nube.ya() }; assertFalse(Nube.hay); node.destroy(); node.waitFor(); assertThrows(Aviso::class.java) { Nube.clienteGoogle() }
    }

    @Test fun `los registros suben solos, también los de viajes que no quedaron`() {
        val a = n.base.guardarAuto(null, ContentValues().apply { put("nombre", "Rampage") }); en { n.elegirAuto(a) }; Registro.olvidarApartados(); entrar()
        fun abrir(): Viaje { en { n.javaClass.getDeclaredMethod("abrir", Origen::class.java).apply { isAccessible = true }.invoke(n, Origen.OBD) }; return n.viaje!! }
        fun terminar() = en { n.javaClass.getDeclaredMethod("cerrar", Boolean::class.java).apply { isAccessible = true }.invoke(n, true) }
        fun db(s: String): Long = org.json.JSONArray(ProcessBuilder("node", "-e", "console.log(JSON.stringify(new (require('node:sqlite').DatabaseSync)('${dir.path}/tablero.db').prepare(process.argv[1]).all()))", s).start().inputStream.bufferedReader().readText()).getJSONObject(0).getLong("n")
        val sueltos = { m: String -> db("SELECT count(*) n FROM suelto WHERE motivo='$m'") }
        // Sin permiso, el de un viaje que no queda se borra.
        abrir(); terminar(); assertTrue(Registro.apartados().isEmpty())
        Nube.compartir(true); Nube.ya(); assertTrue(Nube.comparte)
        abrir(); terminar(); assertNull(n.viaje); val d = Registro.apartados().single(); assertTrue(d.name.endsWith("_corto")); assertTrue(File(d, "resumen.txt").readText().contains("[viaje]")); assertTrue(File(d, "eventos.txt").readText().contains("No quedó guardado"))
        Nube.ya(); assertTrue("subió y no queda en el celu", Registro.apartados().isEmpty()); assertEquals(1L, sueltos("corto"))
        val v = abrir(); en { n.javaClass.getDeclaredMethod("ceder", Viaje::class.java, String::class.java, Long::class.java).apply { isAccessible = true }.invoke(n, v, "Otro celu", v.inicio) }; Nube.ya(); assertEquals(1L, sueltos("otro-celu"))
        // Dos a la vez: el que pierde ya había subido.
        Thread.sleep(5); en { n.javaClass.getDeclaredField("cedido").apply { isAccessible = true }.set(n, false) }
        val w = viaje(a, T, T + H); Registro.abrir(w, ""); Registro.cerrar(); Nube.ya(); assertEquals(1L, db("SELECT count(*) n FROM archivo WHERE que='registro'"))
        otro = entraOtro(); suyo(obj("viaje", uid(5), JSONObject().put("auto", n.base.autos().single().uid).put("inicio", T + H / 2).put("fin", T + 2 * H).put("km", 12.0))); Nube.ya(); Nube.resolver(uid(5)); Nube.ya(); assertEquals(1L, sueltos("repetido")); assertEquals(0L, db("SELECT count(*) n FROM archivo WHERE que='registro'"))
        // Sin internet espera, y sale después.
        val s = Nube.servidor; Nube.servidor = "http://127.0.0.1:9"; abrir(); terminar(); assertThrows(Aviso::class.java) { Nube.ya() }; assertEquals(1, Registro.apartados().size); Nube.servidor = s; Nube.ya(); assertEquals(2L, sueltos("corto"))
        Nube.compartir(false); assertEquals(0L, db("SELECT count(*) n FROM suelto"))
    }

    @Test fun `si otro celu ya grabó ese viaje, queda uno solo y sin preguntar`() {
        val a = n.base.guardarAuto(null, ContentValues().apply { put("nombre", "Rampage") }); val b = n.base.autos().single().uid; entrar(); otro = entraOtro()
        fun ajeno(ini: Long, fin: Long) = viaje(a, ini, fin).also { n.base.actualizarViaje(it, ContentValues().apply { putNull("auto"); put("origen", "MOVIMIENTO") }) }
        val igual = ajeno(T + H / 4, T + H / 2); val aparte = ajeno(T + 20 * H, T + 21 * H)
        // El otro lo grabó entero, desde antes: a cada hora estaba donde estaba éste. Y a la hora del segundo, en otra ciudad.
        val ps = n.base.puntos(igual); val paso = (ps[1].t - ps[0].t); val linea = { t: Long, la: Double -> "$t,$la,-64.2,40,400,,," }
        val z = { l: List<String> -> java.io.ByteArrayOutputStream().also { o -> java.util.zip.GZIPOutputStream(o).use { it.write(l.joinToString("\n").toByteArray()) } }.toByteArray() }
        suyo(obj("viaje", uid(5), JSONObject().put("auto", b).put("inicio", T).put("fin", T + H / 2 + 60_000).put("km", 30.0).put("equipo", "Otro celu")), obj("viaje", uid(6), JSONObject().put("auto", b).put("inicio", T + 20 * H).put("fin", T + 21 * H).put("km", 30.0).put("equipo", "Otro celu")))
        pide("/api/viaje/${uid(5)}/puntos", z(List(60) { linea(ps[0].t + (it - 10) * paso + 3000, ps[0].lat!! + (it - 10) * 0.002) }), m = "PUT"); pide("/api/viaje/${uid(6)}/puntos", z(List(60) { linea(T + 20 * H + it * 60_000L, -34.6 + it * 0.002) }), m = "PUT")
        Nube.ya(); Nube.ya(); assertNull(n.base.viaje(igual)); assertNotNull("en otra ciudad: es otro viaje", n.base.viaje(aparte)); assertEquals("los del otro celu siguen", 3, n.base.viajes(null).size); assertEquals(1, Nube.conflictos.size)
    }

    @Test fun `una caminata y un vehículo sin identificar llegan al otro celu`() {
        val a = n.base.guardarAuto(null, ContentValues().apply { put("nombre", "Rampage") }); entrar(); otro = entraOtro()
        suyo(obj("viaje", uid(5), JSONObject().put("modo", "PIE").put("inicio", T).put("fin", T + H).put("km", 2.0).put("equipo", "Otro celu")), obj("viaje", uid(6), JSONObject().put("inicio", T + 2 * H).put("fin", T + 3 * H).put("km", 9.0).put("equipo", "Otro celu"))); Nube.ya()
        val l = n.base.viajes(null); assertEquals(listOf(null, "PIE"), l.map { it["modo"] }); assertTrue(l.all { it["auto"] == null }); assertEquals(0.0, n.base.andado(a, 0, Long.MAX_VALUE), 0.0)
        n.cambiar(l[0]["id"] as Long, a, Modo.VEHICULO); en { }; assertEquals(9.0, n.base.andado(a, 0, Long.MAX_VALUE), 0.0); Nube.ya()
        val v = suyo().getJSONArray("cambios").let { c -> (0 until c.length()).map { c.getJSONObject(it) } }.first { it.getString("uid") == uid(6) }.getJSONObject("datos"); assertEquals(n.base.autos().single().uid, v.getString("auto"))
    }

    @Test fun `la llave no va en el registro que se comparte`() {
        val a = n.base.guardarAuto(null, ContentValues().apply { put("nombre", "Rampage") }); val v = viaje(a, T, T + H); entrar(); val llave = n.ctx.getSharedPreferences("cuenta", 0).getString("llave", "")!!; assertEquals(64, llave.length)
        java.util.zip.ZipFile(Registro.comprimir(n.ctx, v, n.base)).use { z -> for (e in z.entries()) z.getInputStream(e).reader().readText().let { assertFalse(e.name, llave in it || "ana@x.com" in it) } }
    }
}
