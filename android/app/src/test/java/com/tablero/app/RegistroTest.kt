package com.tablero.app

import androidx.test.core.app.ApplicationProvider
import com.tablero.app.nucleo.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RegistroTest {
    @Test fun `se puede sacar con el viaje en marcha`() {
        val c = ApplicationProvider.getApplicationContext<android.app.Application>(); Nucleo.iniciar(c); Thread.sleep(500); Registro.cerrar(); java.io.File(Nucleo.ctx.filesDir, "registros").deleteRecursively()
        val a = Nucleo.base.guardarAuto(null, android.content.ContentValues().apply { put("nombre", "Rampage") }); val v = Nucleo.base.abrirViaje(a, System.currentTimeMillis(), false)
        Registro.abrir(v, "0100 → 4100BE3EA813"); Registro.lineaObd("012F → 18DAF11003412F20 (40 ms)"); Registro.evento("OBD2 conectado")
        val d = Datos { 0 }.apply { poner(Clave.NIVEL_CRUDO, 65.1, Fuente.OBD, Datos.SIEMPRE) }; repeat(3) { Registro.fila(d, 1.5, 0.12) }
        ZipFile(Registro.comprimir(c, v, Nucleo.base)).use { z ->
            fun t(n: String) = z.getInputStream(z.getEntry(n)).reader().readText()
            assertTrue(t("resumen.txt").contains("EL VIAJE SIGUE EN MARCHA")); assertTrue(t("obd.txt").contains("4100BE3EA813")); assertTrue(t("obd.txt").contains("412F20")); assertTrue(t("eventos.txt").contains("sin filtrar: OBD2"))
            val f = t("datos.csv").trim().lines(); assertEquals(4, f.size); assertEquals(f[0].split(",").size, f[1].split(",").size); assertEquals("65.10", f[1].split(",")[f[0].split(",").indexOf("nivelCrudo")])
        }
        // La aguja, los errores y el estado del celu; un error repetido se anota una sola vez.
        Nucleo.datos.poner(Clave.NIVEL_CRUDO, 65.1, Fuente.OBD, Datos.SIEMPRE); Registro.aguja(7); repeat(3) { Registro.falla("la prueba", IllegalStateException("uy")) }; Registro.celu(c)
        ZipFile(Registro.comprimir(c, v, Nucleo.base)).use { z ->
            fun t(n: String) = z.getInputStream(z.getEntry(n)).reader().readText()
            assertTrue(t("aguja.csv"), t("aguja.csv").contains(",87.5,65.1,")); val e = t("eventos.txt"); assertTrue(e, e.contains("AGUJA 7/8") && e.contains("Celu: batería")); assertEquals(1, e.lines().count { "ERROR en la prueba" in it && "uy" in it })
            assertTrue(t("resumen.txt"), t("resumen.txt").contains("interfaz táctil") && t("resumen.txt").contains("Permisos:"))
        }
        // Sigue escribiendo después de compartir, y al borrar el viaje se va.
        Registro.fila(d, 1.6, 0.13); assertEquals(5, ZipFile(Registro.comprimir(c, v, Nucleo.base)).use { z -> z.getInputStream(z.getEntry("datos.csv")).reader().readText().trim().lines().size })
        Registro.borrar(v); assertNull(ZipFile(Registro.comprimir(c, v, Nucleo.base)).use { it.getEntry("obd.txt") })
    }

    @Test fun `el detalle de un viaje`() {
        val c = ApplicationProvider.getApplicationContext<android.app.Application>().let { Nucleo.iniciar(it); Thread.sleep(500); Nucleo.ctx }; val b = Nucleo.base
        // Cruza la medianoche: 0 a 100 en 10 s, cinco minutos a 100, frenada en 4 s y un minuto parado.
        val ini = java.util.Calendar.getInstance().apply { set(2026, 11, 28, 23, 58, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis; val f = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US)
        val cols = "hora," + Clave.entries.joinToString(",") { it.id } + ",km,litrosObd"; var km = 0.0; var li = 0.0
        val l = List(375) { s -> val v = when { s < 10 -> s * 10.0; s < 310 -> 100.0; s < 314 -> 100.0 - (s - 310) * 25; else -> 0.0 }; km += v / 3600; val lh = if (s in 310..313) 0.0 else if (v == 0.0) 0.9 else 8.0; li += lh / 3600
            val d = mapOf("vel" to v, "rpm" to if (v == 0.0) 800.0 else 2000.0, "caudal" to lh, "par" to 50.0, "parRef" to 400.0, "tempMotor" to minOf(90.0, 20.0 + s), "lat" to -31.4)
            f.format(java.util.Date(ini + s * 1000L)) + "," + Clave.entries.joinToString(",") { k -> d[k.id]?.toString() ?: "" } + ",$km,$li" }
        val filas = Detalle.leer((listOf(cols) + l + "23:5").asSequence(), ini, ini + 374_000); assertEquals(375, filas.size); assertEquals(ini + 374_000, filas.last().t)
        assertEquals("lo de después de terminar no va", 101, Detalle.leer((listOf(cols) + l).asSequence(), ini, ini + 100_000).size)
        val r = Detalle.calcular(filas, true); val d = r.getJSONObject("datos"); assertFalse("no dice dónde estuvo", d.has("lat")); assertFalse(d.has("turbo")); assertEquals(100.0, d.getJSONObject("vel").getDouble("max"), 0.0)
        assertEquals(200.0, d.getJSONObject("nm").getDouble("max"), 0.0); assertEquals(57.0, d.getJSONObject("cv").getDouble("max"), 1.0); assertEquals(93, d.getJSONObject("vel").getJSONArray("s").length())
        val m = r.getJSONObject("manejo"); assertEquals(10.0, m.getDouble("a100"), 0.1); assertEquals(6.0, m.getDouble("a60"), 0.1); assertEquals(1, m.getInt("frenadas")); assertEquals(25.0, m.getDouble("frenada"), 0.0); assertEquals(1, m.getInt("arrancadas")); assertEquals(61_000.0, m.getLong("ralenti").toDouble(), 1500.0); assertEquals(0.015, m.getDouble("ralentiL"), 0.002); assertEquals(4000.0, m.getLong("corte").toDouble(), 1001.0); assertEquals(60_000L, m.getLong("calento"))
        val t = r.getJSONArray("tramos"); assertEquals(9, t.length()); assertEquals(8.0, t.getJSONObject(3).getDouble("l100"), 0.4); assertEquals(filas.last().km!!, t.getJSONObject(8).getDouble("a"), 0.06)
        // Guardado: sobrevive al registro, y se va con el viaje. Sin nada de eso, sale de los puntos.
        val a = b.guardarAuto(null, android.content.ContentValues().apply { put("nombre", "Rampage") }); val v = b.abrirViaje(a, ini, false); b.actualizarViaje(v, android.content.ContentValues().apply { put("fin", ini + 374_000); put("km", km) }); Registro.datosDe(v).apply { parentFile!!.mkdirs(); writeText((listOf(cols) + l).joinToString("\n")) }
        // Otra prueba pudo dejar el resumen de un viaje con el mismo número.
        Detalle.borrar(c, v); Detalle.ponerAlDia(c); Registro.datosDe(v).delete(); assertTrue(Detalle.de(c, v)!!.getJSONObject("datos").has("cv")); assertTrue(Detalle.guardado(c, v)!!.size < 12_000); Registro.borrar(v)
        b.guardarPuntos(v, List(60) { com.tablero.app.datos.Punto(ini + it * 5000L, -31.4, -64.2, 40.0, 400.0 + it, null, null, 0.0) }); val p = Detalle.de(c, v)!!; assertFalse(p.getBoolean("completo")); assertEquals(459.0, p.getJSONObject("datos").getJSONObject("altura").getDouble("max"), 0.0); assertTrue(p.getJSONArray("tramos").length() > 2)
        assertEquals(0, Detalle.calcular(emptyList(), false).optJSONObject("datos")?.length() ?: 0)
        b.borrarViaje(v)
    }

    @Test fun `corrige el viaje en que no vio la carga`() {
        val c = ApplicationProvider.getApplicationContext<android.app.Application>(); val b = com.tablero.app.datos.Base(c); val aj = Ajustes(c)
        val zona = java.util.TimeZone.getDefault(); java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("America/Argentina/Buenos_Aires"))
        try {
            val cv = { f: android.content.ContentValues.() -> Unit -> android.content.ContentValues().apply(f) }
            val a = b.guardarAuto(null, cv { put("nombre", "Rampage"); put("tanque", 55.0) }); val auto = b.autos().first { it.id == a }; val i = Arreglo.VIAJE_CON_CARGA + 400
            val v = b.abrirViaje(a, i, false); b.actualizarViaje(v, cv { put("fin", i + 2_300_000); put("km", 17.9); put("litros", 1.85) })
            fun p(s: Long, n: Double?) = com.tablero.app.datos.Punto(i + s * 1000, -34.0, -58.0, 30.0, 10.0, n, 0.0, 0.0)
            b.guardarPuntos(v, listOf(p(600, 27.6), p(1100, null), p(1300, 33.0), p(2200, 80.0)))
            val otro = b.abrirViaje(a, i - 86_400_000, false); b.actualizarViaje(otro, cv { put("fin", i - 80_000_000) }); b.guardarPuntos(otro, listOf(p(-86_000, 50.0)))
            aj.guardarAntes("$a", 25.78); aj.guardarTanque("$a", 89.66)
            val f = java.io.File(javaClass.getResource("/carga-en-viaje.csv")!!.toURI())
            val x = Arreglo.delViajeConCarga(b, auto, aj, "$a") { f }!!
            assertEquals(39.0, x.litros, 2.0); assertTrue(x.lleno); assertTrue(x.hora in i + 900_000..i + 1_200_000)
            val n = b.puntos(v).map { it.nivel }; assertEquals(30.0, n[0]!!, 1.5); assertNull(n[1]); assertTrue(n[2]!! > 97 && n[3]!! > 97)
            assertEquals(50.0, b.puntos(otro).single().nivel!!, 0.0); assertEquals(1.85, b.viaje(v)!!["litros"] as Double, 0.0)
            assertEquals(92.94, aj.tanque("$a").tope, 0.01); assertTrue(aj.nivelAntes("$a")!! > 95)
            // Si ya anotó la carga, no se vuelve a preguntar.
            b.guardarCarga(null, cv { put("auto", a); put("t", i + 1_100_000); put("litros", 38.0); put("lleno", 1) })
            assertNull(Arreglo.delViajeConCarga(b, auto, aj, "$a") { f })
        } finally { java.util.TimeZone.setDefault(zona) }
    }

    @Test fun `el viaje real, segundo a segundo, avisa la carga`() {
        val c = ApplicationProvider.getApplicationContext<android.app.Application>(); Nucleo.iniciar(c); Thread.sleep(500)
        fun en(f: () -> Unit) { val l = java.util.concurrent.CountDownLatch(1); var x: Throwable? = null; Nucleo.h.post { try { f() } catch (e: Throwable) { x = e }; l.countDown() }; assertTrue(l.await(10, java.util.concurrent.TimeUnit.SECONDS)); x?.let { throw it } }
        en { }; Nucleo.h.removeCallbacksAndMessages(null)   // sin el paso propio: acá lo da la prueba
        val a = Nucleo.base.guardarAuto(null, android.content.ContentValues().apply { put("nombre", "R2"); put("tanque", 55.0) }); en { Nucleo.elegirAuto(a) }
        val paso = Nucleo::class.java.getDeclaredMethod("paso").apply { isAccessible = true }
        val fs = Arreglo.leer(java.io.File(javaClass.getResource("/carga-en-viaje.csv")!!.toURI()), Arreglo.VIAJE_CON_CARGA, java.time.ZoneId.of("America/Argentina/Buenos_Aires"))
        var aviso = -1L; var lleno = -1L; val vuelve = fs.zipWithNext().first { (x, y) -> x.crudo == null && y.crudo != null && y.t - fs[0].t > 900_000 }.second.t
        for (f in fs) {
            android.os.SystemClock.setCurrentTimeMillis(android.os.SystemClock.uptimeMillis() + 1000)
            if (f.crudo == null) Nucleo.datos.borrar(Fuente.OBD) else { Nucleo.datos.poner(Clave.NIVEL_CRUDO, f.crudo, Fuente.OBD, 45_000); Nucleo.datos.poner(Clave.VELOCIDAD, f.vel, Fuente.OBD, 3000) }
            en { paso.invoke(Nucleo) }
            if (lleno < 0 && f.t >= vuelve && (Nucleo.datos.valor(Clave.NIVEL) ?: 0.0) > 90) lleno = (f.t - vuelve) / 1000
            if (aviso < 0 && Nucleo.ajustes.recarga != null) aviso = (f.t - vuelve) / 1000
        }
        println("VIVO lleno a los $lleno s, aviso a los $aviso s, ${Nucleo.ajustes.recarga?.texto()} tope ${Nucleo.tanque.tope}")
        assertTrue("$lleno", lleno in 0..10); assertTrue("$aviso", aviso in 0..30); assertEquals(92.94, Nucleo.tanque.tope, 0.01); assertTrue(Nucleo.datos.valor(Clave.NIVEL) == null)
        assertTrue(Nucleo.tanque.aguja(Nucleo.tanque.nivel)!! > 96)
    }

    @Test fun `con el auto apagado no cuelga al adaptador`() {
        fun corrida(volt: String, preferida: Int): List<String> {
            val pedidos = java.util.Collections.synchronizedList(ArrayList<String>())
            val o = com.tablero.app.obd.Obd(Datos { 0 }, { true }, { object : com.tablero.app.obd.Enlace {
                override fun pedir(comando: String, espera: Long): String { pedidos += comando; return when { comando == "ATZ" -> "ELM327 v2.1"; comando == "ATRV" -> volt; comando.startsWith("AT") -> "OK"; else -> "NO DATA" } }
                override fun close() {}
            } }, { _, _ -> }); o.preferida = preferida; o.arrancar(); Thread.sleep(2000); o.parar(); return pedidos.toList()
        }
        assertEquals(1, corrida("12.3", 0).count { it == "0100" }); assertFalse("ATSP0" in corrida("12.3", 0))
        assertTrue("ATSP0" in corrida("14.1", 0)); assertTrue("ATSP0" in corrida("12.3", -1))
    }

    @Test fun `la base de la 2_8_3 se actualiza sin perder nada`() {
        val c = ApplicationProvider.getApplicationContext<android.app.Application>(); val f = c.getDatabasePath("tablero.db"); android.database.sqlite.SQLiteDatabase.deleteDatabase(f); f.parentFile!!.mkdirs()
        // Tal como la creaba la versión 1.
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(f, null).use { d -> javaClass.getResource("/base-2.8.3.sql")!!.readText().split(";").filter { it.isNotBlank() }.forEach(d::execSQL); d.version = 1
            d.execSQL("INSERT INTO auto(id,nombre,tanque) VALUES(1,'Rampage',55)"); d.execSQL("INSERT INTO viaje(id,auto,inicio,fin,km,litros) VALUES(11,1,1000,5000000,17.9,1.85)"); for (i in 0..300) d.execSQL("INSERT INTO punto(viaje,t,lat,lon,vel) VALUES(11,${1000 + i * 10_000L},${-31.4 + if (i in 50..200) 0.05 else i * 0.001},-64.2,${if (i in 50..200) 0 else 40})")
            d.execSQL("INSERT INTO carga(auto,t,litros,precio,lleno) VALUES(1,2000,40.13,90050,1)") }
        val b = com.tablero.app.datos.Base(c); val v = b.viajes(1).single(); assertEquals(17.9, v["km"] as Double, 0.0); assertEquals(301, b.puntos(11).size); assertEquals(40.13, b.cargas(1).single().litros, 0.0); assertEquals(8, b.readableDatabase.version); assertEquals(24, (v["uid"] as String).length); assertEquals(1L, v["sucio"]); assertEquals(1, b.autos().size); assertNull(b.viajes(1).single()["modo"])
        assertNull(v["paradas"]); assertEquals(1, b.paradas(v).size); assertEquals(1, b.paradas(b.viaje(11)!!).size); assertTrue((b.viaje(11)!!["paradas"] as String).isNotEmpty()); b.close(); android.database.sqlite.SQLiteDatabase.deleteDatabase(f)
    }

    @Test fun `los viajes sin contestar de la 3_9_0 quedan como no identificados`() {
        val c = ApplicationProvider.getApplicationContext<android.app.Application>(); val f = c.getDatabasePath("tablero.db"); android.database.sqlite.SQLiteDatabase.deleteDatabase(f); f.parentFile!!.mkdirs()
        com.tablero.app.datos.Base(c).use { b -> val d = b.writableDatabase; d.execSQL("INSERT INTO auto(id,nombre) VALUES(1,'Rampage')"); d.execSQL("INSERT INTO viaje(id,auto,inicio,fin,km,litros,duda) VALUES(1,1,1000,2000,5,1,0),(2,1,3000,4000,7,1,1),(3,1,5000,6000,8,1,2)"); d.execSQL("UPDATE viaje SET sucio=0"); d.execSQL("ALTER TABLE viaje DROP COLUMN modo"); for (x in listOf("adaptador", "rastro", "vigilia", "pila", "ajeno")) d.execSQL("DROP TABLE $x"); d.version = 4 }
        com.tablero.app.datos.Base(c).use { b -> val l = b.viajes(null); assertEquals(listOf(3L, 2L, 1L), l.map { it["id"] }); assertEquals(listOf(null, null, 1L), l.map { it["auto"] }); assertEquals(listOf(null, null, 1.0), l.map { it["litros"] }); assertEquals("los cambiados se sincronizan", listOf(1L, 1L, 0L), l.map { it["sucio"] }) }
        android.database.sqlite.SQLiteDatabase.deleteDatabase(f)
    }
}
