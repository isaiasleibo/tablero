package com.tablero.app

import android.content.ContentValues
import androidx.test.core.app.ApplicationProvider
import com.tablero.app.nucleo.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.util.concurrent.*

/** Cuándo empieza y cuándo termina un viaje sin tocar nada, segundo a segundo y sin Android Auto. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class InicioSoloTest {
    private val n = Nucleo; private var gps = 0.0; private var rpm: Double? = null; private var marcha = 0.0; private var lat = -31.4
    private fun en(f: () -> Unit) { val l = CountDownLatch(1); var x: Throwable? = null; n.h.post { try { f() } catch (e: Throwable) { x = e }; l.countDown() }; assertTrue(l.await(10, TimeUnit.SECONDS)); x?.let { throw it } }
    private val paso = Nucleo::class.java.getDeclaredMethod("paso").apply { isAccessible = true }
    private fun leer(c: String) = Nucleo::class.java.getDeclaredField(c).apply { isAccessible = true }.get(n)
    private fun poner(c: String, v: Any?) = Nucleo::class.java.getDeclaredField(c).apply { isAccessible = true }.set(n, v)
    private fun oler(por: String) = en { Nucleo::class.java.getDeclaredMethod("oler", String::class.java).apply { isAccessible = true }.invoke(n, por) }
    /** Android Auto se conecta o se va. */
    private fun conecta(si: Boolean) = en { val f: () -> Unit = { poner("proyectando", si) }; Nucleo::class.java.getDeclaredMethod("cambioConexion", kotlin.jvm.functions.Function0::class.java).apply { isAccessible = true }.invoke(n, f) }
    private var hora = 1_800_000_000_000L
    private fun pasan(s: Int) = repeat(s) {
        ShadowSystemClock.advanceBy(Duration.ofSeconds(1)); hora += 1000; lat += gps / 3.6 / 111_195
        en { n.datos.poner(Clave.VELOCIDAD, kotlin.math.abs(gps), Fuente.GPS, 5000); n.datos.poner(Clave.LATITUD, lat, Fuente.GPS, 5000); n.datos.poner(Clave.LONGITUD, -64.2, Fuente.GPS, 5000)
            if (rpm == null) n.datos.borrar(Fuente.OBD) else { if (rpm!! > 300) marcha++; n.datos.poner(Clave.RPM, rpm, Fuente.OBD, 3000); n.datos.poner(Clave.TIEMPO_MOTOR, marcha, Fuente.OBD, 45_000) }
            paso.invoke(n) }
    }

    @Before fun preparar() {
        val c = ApplicationProvider.getApplicationContext<android.app.Application>(); n.iniciar(c); Thread.sleep(400); en { }; n.h.removeCallbacksAndMessages(null); n.pared = { hora }
        en { n.ajustes.p.edit().clear().putBoolean("asistente", true).putString("obdEquipo", "wifi").commit(); if (n.viaje != null) poner("viaje", null); for (x in listOf("viaje", "rastro", "vigilia", "pila", "ajeno")) n.base.writableDatabase.execSQL("DELETE FROM $x")
            for ((k, v) in listOf("hueleObd" to 0L, "hueleGps" to 0L, "tOlio" to 0L, "andKm" to 0.0, "tMotor" to 0L, "tFrenado" to 0L, "tFrenadoPie" to 0L, "huelePie" to 0L, "tOlioPie" to 0L, "tVista" to 0L, "descanso" to Nucleo.DESCANSO, "andando" to null, "reposo" to null, "tReposo" to 0L, "atento" to 0L, "sordo" to 0L, "pausa" to 60_000L, "sale" to false, "salida" to ArrayList<Any>(), "previos" to ArrayList<Any>(), "camino" to ArrayDeque<Any>(), "sondaLibre" to true, "tPie" to 0L, "enVehiculo" to false, "proyectando" to false, "pendientes" to ArrayList<Any>(), "pisada" to null, "despierta" to null, "anotada" to 0L, "tPila" to 0L, "tLatir" to 0L, "sueltoDesde" to 0L, "motor" to false, "paradoAMano" to false, "terminoSolo" to false)) poner(k, v); (leer("vistas") as MutableSet<*>).clear(); n.base.writableDatabase.execSQL("DELETE FROM auto"); n.base.writableDatabase.execSQL("DELETE FROM huella")
            n.elegirAuto(n.base.guardarAuto(null, ContentValues().apply { put("nombre", "Rampage"); put("tanque", 55.0) })) }
        gps = 0.0; rpm = null; marcha = 0.0; for (f in Fuente.entries) n.datos.borrar(f)
    }
    @After fun apagar() = en { Registro.cerrar(); n.obd.parar(); poner("viaje", null); n.pared = System::currentTimeMillis; n.h.removeCallbacksAndMessages(null) }

    @Test fun `con el OBD2 empieza al arrancar, sigue tras cargar nafta y termina al apagar`() {
        pasan(30); assertNull(n.viaje); rpm = 175.0; pasan(20); assertNull("en contacto, sin arrancar", n.viaje)
        rpm = 850.0; pasan(3); val v = n.viaje!!; assertEquals(Origen.OBD, v.origen); assertEquals(n.auto!!.id, v.auto)
        gps = 50.0; pasan(120); gps = 0.0; rpm = null; pasan(20); assertNotNull("apagado: cuenta los minutos", v.corte); pasan(100); assertSame(v, n.viaje)
        marcha = 0.0; rpm = 850.0; pasan(3); assertNull("volvió a arrancar", v.corte); assertSame(v, n.viaje); gps = 60.0; pasan(60); assertTrue(v.km > 2)
        gps = 0.0; rpm = null; pasan(330); assertNull(n.viaje); val g = n.base.viajes(null).single(); assertEquals("OBD", g["origen"]); assertEquals(n.auto!!.id, g["auto"])
    }

    @Test fun `si se corta el OBD2 andando, el viaje no se corta`() {
        rpm = 1500.0; gps = 60.0; pasan(60); val v = n.viaje!!; rpm = null; pasan(400); assertSame("sigue andando", v, n.viaje); gps = 0.0; pasan(500); assertNull(n.viaje); assertEquals(1, n.base.viajes(null).size)
    }

    @Test fun `frenado a mano no vuelve a empezar hasta arrancar de nuevo`() {
        rpm = 1500.0; gps = 60.0; pasan(60); assertNotNull(n.viaje); val l = CountDownLatch(1); n.detener { l.countDown() }; l.await(5, TimeUnit.SECONDS); assertNull(n.viaje)
        pasan(60); assertNull(n.viaje); rpm = null; pasan(20); pasan(600); marcha = 0.0; rpm = 900.0; pasan(3); assertNotNull(n.viaje)
    }

    @Test fun `en un vehículo que no se conoce graba igual, sin preguntar ni avisar`() {
        val m = n.ctx.getSystemService(android.app.NotificationManager::class.java); m.cancelAll()
        gps = 5.0; pasan(60); assertNull("caminando", n.viaje); gps = 40.0; pasan(4); gps = 3.0; pasan(10); assertNull("un pico del GPS", n.viaje)
        gps = 45.0; pasan(12); val v = n.viaje!!; assertEquals(Origen.MOVIMIENTO, v.origen); assertNull("no supone que es el suyo", v.auto); pasan(300); gps = 0.0; pasan(240); assertSame("un embotellamiento", v, n.viaje); gps = 45.0; pasan(60); val km = v.km
        assertNull("no inventa un consumo", n.consumoViaje(v)); gps = 5.0; pasan(ESPERA); assertEquals("se bajó y camina", Modo.PIE, n.viaje!!.modo); en { poner("viaje", null); n.base.writableDatabase.execSQL("DELETE FROM viaje WHERE fin IS NULL") }; assertTrue(m.activeNotifications.none { it.id != 1 })
        val g = n.base.viajes(null).single(); assertEquals("lo que caminó no cuenta", km, g["km"] as Double, 0.1); assertNull(g["auto"]); assertNull(g["litros"]); assertNull(g["modo"]); val a = n.auto!!.id; assertEquals(0.0, n.base.andado(a, 0, Long.MAX_VALUE), 0.01)
        n.cambiar(g["id"] as Long, a, Modo.VEHICULO); en { }; assertEquals(1, n.base.viajes(a).size); assertEquals(km, n.base.andado(a, 0, Long.MAX_VALUE), 0.1)
        n.cambiar(g["id"] as Long, null, Modo.PIE); en { }; assertEquals("PIE", n.base.viajes(null).single()["modo"]); assertEquals(0.0, n.base.andado(a, 0, Long.MAX_VALUE), 0.01)
    }
    private val ESPERA = (ReglasViaje.SIN_ANDAR / 1000).toInt() + 5

    @Test fun `si aparece el OBD2 en un viaje sin identificar, era el auto`() { gps = 45.0; pasan(12); assertNull(n.viaje!!.auto); rpm = 1500.0; pasan(3); assertEquals(n.auto!!.id, n.viaje!!.auto); assertEquals(n.auto!!.id, n.base.viaje(n.viaje!!.id)!!["auto"]); pasan(100); val km = n.viaje!!.km; llegar(); assertEquals(km, n.base.andado(n.auto!!.id, 0, Long.MAX_VALUE), 0.05) }

    /** Camina a 5 km/h con buen GPS. */
    private fun camina(s: Int, v: Double = 5.0) { gps = v; repeat(s) { en { n.datos.poner(Clave.PRECISION, 8.0, Fuente.GPS, 5000) }; pasan(1) } }

    @Test fun `una caminata se graba sola, desde donde salió y hasta donde llegó`() {
        avisa(true); try {
            hace(Actividad.Que.A_PIE); camina(50); assertEquals("un minuto caminando", 0L, leer("huelePie")); camina(20); assertTrue(leer("huelePie") as Long > 0); assertTrue(n.conServicio()); assertNull(n.viaje)
            camina(120); val v = n.viaje!!; assertEquals(Modo.PIE, v.modo); assertNull(v.auto); assertTrue("cuenta desde que salió: ${v.km}", v.km > 0.12); assertEquals("Grabando la caminata", n.textoNotificacion().first)
            camina(600); val km = v.km; assertEquals(720 * 5.0 / 3600, km, 0.12); hace(Actividad.Que.QUIETO); camina(240, 0.0); assertSame("una parada corta", v, n.viaje); camina(200); assertTrue(v.km > km + 0.2); val total = v.km; camina(310, 0.0); assertNull(n.viaje)
            val g = n.base.viajes(null).single(); assertEquals("PIE", g["modo"]); assertNull(g["auto"]); assertNull(g["litros"]); assertEquals("termina donde llegó, sin los minutos quietos", 310_000.0, (hora - (g["fin"] as Long)).toDouble(), 15_000.0); assertEquals(total, g["km"] as Double, 0.03); assertEquals(0.0, n.base.andado(n.auto!!.id, 0, Long.MAX_VALUE), 0.001)
        } finally { avisa(false); hace(Actividad.Que.QUIETO) }
    }

    @Test fun `por la casa no graba, y cada vez mira menos`() {
        avisa(true); try {
            hace(Actividad.Que.A_PIE); pasan(62); assertTrue(leer("huelePie") as Long > 0); gps = 0.0; pasan(80); assertEquals("sin un lugar bueno está adentro", 0L, leer("huelePie")); assertEquals(2 * Nucleo.DESCANSO, leer("descanso")); pasan(200); assertEquals("descansa", 0L, leer("huelePie")); assertNull(n.viaje)
            en { n.ajustes.iniciarPie = false }; pasan(600); assertEquals("apagado en Ajustes", 0L, leer("huelePie")); hace(Actividad.Que.VEHICULO); gps = 40.0; pasan(10); assertNotNull("los vehículos siguen", n.viaje)
        } finally { avisa(false); hace(Actividad.Que.QUIETO) }
    }

    @Test fun `camina, se sube al auto, se baja y sigue a pie`() {
        avisa(true); try {
            hace(Actividad.Que.A_PIE); camina(600); assertEquals(Modo.PIE, n.viaje!!.modo); ver(Huellas.BLUETOOTH, "AA:BB")
            gps = 50.0; pasan(12); val v = n.viaje!!; assertTrue("por la velocidad, antes de que avise Android", v.vehiculo); hace(Actividad.Que.VEHICULO, ms = 5000); assertSame(v, n.viaje); pasan(300); assertNull("ese Bluetooth no es de nadie", v.auto)
            hace(Actividad.Que.A_PIE); camina(400); val l = n.base.viajes(null); assertEquals(2, l.size); val w = n.viaje!!; assertEquals("la caminata siguiente ya empezó", Modo.PIE, w.modo); assertTrue("y desde que se bajó: ${w.km}", w.km > 0.45)
            camina(310, 0.0); assertEquals(listOf("PIE", null, "PIE"), n.base.viajes(null).map { it["modo"] })
            // Al decir cuál era, lo aprende: la próxima vez se reconoce por el Bluetooth.
            n.cambiar(n.base.viajes(null)[1]["id"] as Long, n.auto!!.id, Modo.VEHICULO); en { }; hace(Actividad.Que.QUIETO); ver(Huellas.BLUETOOTH, "AA:BB"); hace(Actividad.Que.VEHICULO); gps = 40.0; pasan(10); assertEquals(n.auto!!.id, n.viaje!!.auto)
        } finally { avisa(false); hace(Actividad.Que.QUIETO) }
    }

    /** Pasa el tiempo con la ubicación todo el tiempo: una cada 5 segundos, y el GPS de cada segundo. */
    private fun vigila(s: Int, v: Double, precision: Double = 8.0) { gps = v; repeat(s) { i ->
        en { n.datos.poner(Clave.PRECISION, precision, Fuente.GPS, 5000) }; pasan(1)
        if (i % 5 == 0) en { n.rastro(android.location.Location("x").apply { latitude = lat; longitude = -64.2; accuracy = precision.toFloat(); speed = (kotlin.math.abs(v) / 3.6).toFloat(); elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos(); time = hora }) }
    } }

    @Test fun `con la ubicación todo el tiempo, el viaje empieza donde y cuando salió`() {
        vigila(600, 0.0); assertNull(n.viaje); assertEquals("quieto, el GPS de cada segundo está apagado", 0L, leer("hueleGps")); val sale = hora; val la = lat
        vigila(45, 40.0); val v = n.viaje!!; assertTrue(v.vehiculo); assertNull(v.auto); assertEquals("desde que salió", sale.toDouble(), v.inicio.toDouble(), 6000.0); vigila(200, 50.0); val km = (lat - la) * 111.195; assertEquals(km, v.km, 0.12)
        assertEquals("el recorrido, desde la puerta", la, n.base.puntos(v.id).first { it.lat != null }.lat!!, 0.0003); assertEquals(1, n.base.readableDatabase.rawQuery("SELECT count(*) FROM viaje", null).use { it.moveToFirst(); it.getInt(0) })
    }

    @Test fun `del auto a una playa a 80 metros y la vuelta, sin que Android avise a tiempo`() {
        vigila(60, 0.0); vigila(120, 50.0); assertTrue(n.viaje!!.vehiculo); vigila(15, 8.0); val auto = lat
        // Estaciona, tarda un minuto en bajarse y camina hasta la playa. Android sigue diciendo que va en un vehículo.
        hace(Actividad.Que.VEHICULO); vigila(60, 0.0); val km = n.viaje!!.km; vigila(90, 3.5); vigila(ESPERA, 0.0); vigila(400, 0.0); assertNull(n.viaje)
        var l = n.base.viajes(null).sortedBy { it["inicio"] as Long }; assertEquals(listOf(null, "PIE"), l.map { it["modo"] }); assertEquals("el viaje llega hasta donde estacionó", km, l[0]["km"] as Double, 0.03); assertEquals(0.0875, l[1]["km"] as Double, 0.02)
        // Media hora después vuelve, se sube y a los 40 segundos arranca.
        hace(Actividad.Que.QUIETO); vigila(1500, 0.0); val playa = hora; vigila(90, -3.5); assertEquals(auto, lat, 0.00001); vigila(40, 0.0); val sube = hora; vigila(40, 40.0)
        val v = n.viaje!!; assertTrue(v.vehiculo); assertEquals("empieza al subirse", sube.toDouble(), v.inicio.toDouble(), 8000.0); assertEquals(Paradas.metros(auto, -64.2, lat, -64.2) / 1000, v.km, 0.03)
        l = n.base.viajes(null).sortedBy { it["inicio"] as Long }; assertEquals(listOf(null, "PIE", "PIE"), l.map { it["modo"] }); assertEquals(0.07, l[2]["km"] as Double, 0.025); assertEquals(playa.toDouble(), (l[2]["inicio"] as Long).toDouble(), 30_000.0); assertTrue((l[2]["fin"] as Long) <= v.inicio)
    }

    /** El 31/12 el Redmi tuvo el GPS prendido 8 horas, y los trayectos eran menos de 3. */
    @Test fun `quieto se apaga el GPS, y vuelve cuando el celu nota que se mueve`() {
        val s = org.robolectric.Shadows.shadowOf(n.ctx as android.app.Application); s.grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION); en { n.acomodar() }; en { }
        fun ritmo() = Rastreo.ritmo
        fun sacude() { en { Nucleo::class.java.getDeclaredMethod("atender").apply { isAccessible = true }.invoke(n) }; en { } }
        try {
            assertEquals("sin sensor ni avisos de Android no hay otra que mirar", Rastreo.Ritmo.CIEGO, ritmo()); avisa(true); en { n.acomodar() }; en { }; assertEquals(Rastreo.Ritmo.QUIETO, ritmo()); en { Rastreo.conGps() }
            vigila(3600, 0.0, 25.0); en { assertEquals("una hora quieto, sin GPS", 0L, Rastreo.conGps()) }
            sacude(); assertEquals(Rastreo.Ritmo.ATENTO, ritmo()); vigila(130, 0.0); assertEquals("era en la casa", Rastreo.Ritmo.QUIETO, ritmo()); en { assertEquals(120_000.0, Rastreo.conGps().toDouble(), 8000.0) }
            assertTrue("descansa antes de volver a escuchar", leer("sordo") as Long > android.os.SystemClock.elapsedRealtime())
            vigila(600, 0.0); val la = lat; val sale = hora; sacude(); vigila(100, 40.0); val v = n.viaje!!; assertTrue(v.vehiculo); assertEquals("empieza donde estaba", la, n.base.puntos(v.id).first { it.lat != null }.lat!!, 0.0003); assertEquals(sale.toDouble(), v.inicio.toDouble(), 8000.0); assertEquals(Rastreo.Ritmo.VIAJE, ritmo())
            vigila(ESPERA, 0.0); assertNull(n.viaje); assertEquals("recién llegó", Rastreo.Ritmo.ATENTO, ritmo()); vigila(400, 0.0); assertEquals(Rastreo.Ritmo.QUIETO, ritmo())
        } finally { avisa(false); s.denyPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION); en { n.acomodar() }; en { } }
    }

    private fun alarma() { en { n.alarma() }; en { } }
    @Test fun `el rastro queda siempre, y de ahí sale el trayecto que no se notó`() {
        alarma(); vigila(700, 0.0); val quieto = n.base.rastro(0, Long.MAX_VALUE).size; assertTrue("quieto, una marca cada 5 minutos: $quieto", quieto in 2..4)
        // 135 metros: en el momento no alcanza para decir que salió.
        vigila(97, 5.0); assertNull(n.viaje); vigila(120, 0.0); alarma(); assertEquals("todavía puede seguir", 0, n.base.viajes(null).size); vigila(500, 0.0); alarma()
        val v = n.base.viajes(null).single(); assertEquals("PIE", v["modo"]); assertEquals(0.12, v["km"] as Double, 0.03); assertNull(v["auto"]); assertEquals(97_000.0, ((v["fin"] as Long) - (v["inicio"] as Long)).toDouble(), 25_000.0); assertTrue(n.base.puntos(v["id"] as Long).size >= 6)
        n.base.borrarViaje(v["id"] as Long); vigila(700, 0.0); alarma(); assertEquals("la persona lo borró: no vuelve", 0, n.base.viajes(null).size)
        // Ir y venir por la casa, con los saltos del wifi, no es ir a ningún lado.
        val la = lat; for (k in 1..12) { lat = la + if (k % 2 == 0) 0.0012 else 0.0; vigila(60, 0.0, 30.0) }; lat = la; vigila(700, 0.0); alarma(); assertEquals(0, n.base.viajes(null).size)
    }

    @Test fun `lo que se descarta por corto no se pierde, y la persona puede armarlo`() {
        alarma(); vigila(400, 0.0); val a = hora; vigila(30, 45.0); vigila(700, 0.0); assertNull(n.viaje); assertEquals("menos de 500 m", 0, n.base.viajes(null).size); alarma(); assertEquals(0, n.base.viajes(null).size)
        var id: Long? = null; n.armar(a - 60_000, hora, n.auto!!.id, Modo.VEHICULO) { id = it }; en { }; en { }; val v = n.base.viaje(id!!)!!; assertEquals(n.auto!!.id, v["auto"]); assertEquals(0.375, v["km"] as Double, 0.05); assertEquals(v["km"] as Double, n.base.andado(n.auto!!.id, 0, Long.MAX_VALUE), 0.01)
        id = 5; n.armar(hora - 300_000, hora, null, Modo.PIE) { id = it }; en { }; assertNull("ahí no se movió", id)
    }

    /** Android cierra la app, y vuelve después de ese rato en otro lado. */
    private fun cierran(min: Int, metros: Double) { en { poner("viaje", null); poner("despierta", null); poner("reposo", null) }; ShadowSystemClock.advanceBy(Duration.ofMinutes(min.toLong())); hora += min * 60_000L; lat += metros / 111_195; en { Nucleo::class.java.getDeclaredMethod("latir").apply { isAccessible = true }.invoke(n) } }
    @Test fun `los ratos sin datos se dicen, y lo que grabó otro celu no falta`() {
        val ini = hora; vigila(400, 0.0); assertTrue(Rastro.huecos(n.base, ini, hora).isEmpty()); val a = hora; cierran(11, 3500.0); vigila(120, 0.0)
        val h = Rastro.huecos(n.base, ini, hora).single(); assertEquals("cerrada", h.por); assertEquals(3500.0, h.metros!!, 60.0); assertEquals(a.toDouble(), h.desde.toDouble(), 35_000.0); assertEquals(660_000.0, (h.hasta - h.desde).toDouble(), 40_000.0)
        cierran(5, 10.0); vigila(120, 0.0); assertEquals("cinco minutos en el mismo lugar no importan", 1, Rastro.huecos(n.base, ini, hora).size); cierran(45, 0.0); vigila(60, 0.0); assertEquals("un rato largo, sí", 2, Rastro.huecos(n.base, ini, hora).size)
        val id = n.base.abrirViaje(null, a, false); n.base.actualizarViaje(id, ContentValues().apply { put("fin", a + 640_000) }); assertEquals("eso lo grabó el otro celu", 1, Rastro.huecos(n.base, ini, hora).size)
        en { n.ajustes.asistente = false; Nucleo::class.java.getDeclaredMethod("latir").apply { isAccessible = true }.invoke(n) }; ShadowSystemClock.advanceBy(Duration.ofMinutes(60)); hora += 3600_000; en { n.ajustes.asistente = true }; vigila(60, 0.0); assertEquals("pausada", Rastro.huecos(n.base, ini, hora).last().por)
        assertTrue(n.base.pila(0).all { (it["que"] as String).startsWith("espera") })
    }

    @Test fun `con Android Auto también se guarda lo que caminó hasta el auto, y dar vueltas al lado no es caminar`() {
        vigila(400, 0.0); vigila(100, 4.0); vigila(10, 0.0); conecta(true); pasan(3); val v = n.viaje!!; assertEquals(Origen.AUTO, v.origen); val g = n.base.viajes(null).single(); assertEquals("PIE", g["modo"]); assertEquals(0.1, g["km"] as Double, 0.03)
        gps = 50.0; pasan(100); gps = 0.0; pasan(5); conecta(false); repeat(6) { vigila(20, 3.0); vigila(20, -3.0) }; vigila(400, 0.0); assertNull(n.viaje); assertEquals("bajó las valijas", 2, n.base.viajes(null).size)
        // Un semáforo al salir no recorta el viaje: antes también iba en el auto.
        val la = lat; vigila(20, 30.0); vigila(25, 0.0); vigila(60, 40.0); assertEquals((lat - la) * 111.195, n.viaje!!.km, 0.06); assertEquals(2, n.base.viajes(null).size); conecta(false)
    }

    @Test fun `sin que Android avise nada, distingue caminar de ir despacio en un vehículo, y se corrige`() {
        vigila(300, 0.0); val la = lat; vigila(180, 5.0); val v = n.viaje!!; assertEquals(Modo.PIE, v.modo); vigila(300, 5.0); assertEquals((lat - la) * 111.195, v.km, 0.06); vigila(320, 0.0); assertNull(n.viaje); assertEquals("PIE", n.base.viajes(null).single()["modo"])
        // A 15 km/h todo el viaje, como el del 31/12.
        vigila(300, 0.0); val lb = lat; vigila(120, 15.0); val w = n.viaje!!; assertEquals(Modo.VEHICULO, w.modo); hace(Actividad.Que.BICI); assertSame(w, n.viaje); assertEquals("era la bici", Modo.BICI, w.modo); vigila(120, 15.0); assertEquals((lat - lb) * 111.195, w.km, 0.08); assertEquals("BICI", n.base.viaje(w.id)!!["modo"])
    }

    @Test fun `los saltos del wifi adentro de una casa no son salir`() {
        vigila(300, 0.0, 30.0); val la = lat
        for (k in 1..20) { lat = la + (if (k % 2 == 0) 0.0008 else 0.0); vigila(5, 0.0, 40.0); lat = la; vigila(30, 0.0, 40.0) }; assertNull(n.viaje); assertEquals(0, n.base.viajes(null).size)
        en { n.ajustes.siempre = false }; vigila(60, 5.0); assertNull("apagado en Ajustes", leer("reposo").takeIf { leer("huelePie") as Long > 0 })
    }

    @Test fun `si el GPS se calla, sigue con la otra ubicación`() {
        // Con la app a la vista: si no, el GPS se vuelve a apagar solo entre una ubicación y la otra.
        en { n.mirar("prueba", true); n.sensores.prender(false) }; org.robolectric.Shadows.shadowOf(n.ctx as android.app.Application).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION); en { n.sensores.prender(true); n.datos.borrar(Fuente.GPS) }
        ShadowSystemClock.advanceBy(Duration.ofSeconds(10)); fun llega(p: Float) = en { n.rastro(android.location.Location("x").apply { latitude = -31.5; longitude = -64.2; accuracy = p; speed = 5f; elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos() }) }
        llega(400f); assertNull("muy imprecisa", n.datos.valor(Clave.LATITUD)); llega(12f); assertEquals(-31.5, n.datos.valor(Clave.LATITUD)!!, 0.0); assertEquals(18.0, n.datos.valor(Clave.VELOCIDAD)!!, 0.1); en { n.mirar("prueba", false); n.sensores.prender(false) }
    }

    @Test fun `con un solo auto, Android Auto en uno prestado no se anota como propio`() {
        val a = n.auto!!.id; en { n.base.ponerHuella(Huellas.de(Huellas.MODELO, "Ram|Rampage")!!, a) }; ver(Huellas.MODELO, "Ram|Rampage"); salir(); assertEquals(a, n.viaje!!.auto); llegar(); val km = n.base.andado(a, 0, Long.MAX_VALUE)
        salir(); assertEquals(a, n.viaje!!.auto); ver(Huellas.MODELO, "Fiat|Cronos"); assertNull(n.viaje!!.auto); pasan(60); llegar(); assertEquals(km, n.base.andado(a, 0, Long.MAX_VALUE), 0.05); assertEquals(1, n.base.viajes(a).size); assertEquals(2, n.base.viajes(null).size)
    }

    @Test fun `el GPS se prende un rato por una señal, y se apaga solo`() {
        oler("movimiento"); assertTrue(leer("hueleGps") as Long > 0); assertTrue(leer("hueleObd") as Long > 0); pasan(50); assertEquals(0L, leer("hueleGps")); pasan(110); assertEquals(0L, leer("hueleObd"))
        oler("movimiento"); assertEquals("recién miró: espera", 0L, leer("hueleGps")); pasan(60); oler("movimiento"); assertTrue(leer("hueleGps") as Long > 0)
        en { n.ajustes.iniciarMov = false; n.sacarAdaptador(null) }; en { }; pasan(200); oler("Bluetooth del auto"); assertEquals(0L, leer("hueleGps")); gps = 60.0; pasan(30); assertNull("apagado en Ajustes", n.viaje)
    }

    private fun hace(q: Actividad.Que, entra: Boolean = true, ms: Long = 0) { n.actividad(q, entra, ms); en { } }
    /** En la compu no están los servicios de Google: se hace de cuenta que ya aceptaron. */
    private fun avisa(si: Boolean) { for ((c, v) in listOf("activa" to si, "pedida" to if (si) android.os.SystemClock.elapsedRealtime() else 0L)) Actividad::class.java.getDeclaredField(c).apply { isAccessible = true }.set(Actividad, v) }

    @Test fun `Android avisa que va en un vehículo, y recién ahí se prende el GPS`() {
        avisa(true); try {
            // Caminar no prende nada. En el vehículo sí, y empieza aunque vaya despacio, por una calle con tránsito.
            hace(Actividad.Que.A_PIE); assertEquals(0L, leer("hueleGps")); gps = 5.0; pasan(120); assertNull(n.viaje)
            hace(Actividad.Que.VEHICULO, ms = 60_000); assertTrue(leer("hueleGps") as Long > 0); assertTrue(n.conServicio()); gps = 18.0; pasan(6); val v = n.viaje!!; assertEquals(Origen.MOVIMIENTO, v.origen); assertNull(v.auto)
            gps = 50.0; pasan(200); gps = 0.0; hace(Actividad.Que.QUIETO); pasan(280); assertSame("una parada corta, con el ajuste en 5 minutos", v, n.viaje); gps = 50.0; pasan(60); val km = v.km
            // Se baja y camina: cierra a los dos minutos, y lo que caminó no cuenta.
            gps = 4.0; pasan(20); hace(Actividad.Que.VEHICULO, false); pasan(30); hace(Actividad.Que.A_PIE, ms = 20_000); pasan(60); assertSame(v, n.viaje); pasan(20); assertEquals("y sigue a pie", Modo.PIE, n.viaje!!.modo); gps = 0.0; pasan(310); assertNull(n.viaje); en { n.base.writableDatabase.execSQL("DELETE FROM viaje WHERE modo='PIE'") }; assertEquals(km, n.base.viajes(null).single()["km"] as Double, 0.1)
            // Un aviso viejo, que llegó tarde, no prende el GPS.
            pasan(200); hace(Actividad.Que.VEHICULO, ms = 20 * 60_000L); assertEquals(0L, leer("hueleGps"))
        } finally { avisa(false); hace(Actividad.Que.A_PIE) }
    }

    @Test fun `quieto en el auto apaga el GPS, y sigue mirando`() {
        avisa(true); try {
            hace(Actividad.Que.VEHICULO); assertTrue(leer("hueleGps") as Long > 0); gps = 0.0; pasan(160); assertEquals("nadie se movió", 0L, leer("hueleGps"))
            en { n.alarma() }; assertTrue("sigue en el vehículo: mira de nuevo", leer("hueleGps") as Long > 0 || leer("tOlio") as Long > 0); gps = 40.0; pasan(10); assertNotNull(n.viaje)
        } finally { avisa(false); hace(Actividad.Que.A_PIE) }
    }

    @Test fun `con los avisos de actividad no queda nada pidiendo la ubicación`() {
        val lm = org.robolectric.Shadows.shadowOf(n.ctx.getSystemService(android.location.LocationManager::class.java)); org.robolectric.Shadows.shadowOf(n.ctx as android.app.Application).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION)
        val ol = Olfato(n.ctx, n.h) {}; fun oyen() = lm.getLegacyLocationRequests(android.location.LocationManager.PASSIVE_PROVIDER).size
        en { ol.prestar(false) }; val antes = oyen(); try { en { ol.prestar(true) }; assertEquals("sin los avisos, escucha", antes + 1, oyen()); avisa(true); en { ol.prestar(true) }; assertEquals(antes, oyen()); avisa(false); en { ol.prestar(true) }; assertEquals(antes + 1, oyen()); en { ol.prestar(false) }; assertEquals(antes, oyen()) } finally { avisa(false); en { ol.prestar(false) } }
    }

    @Test fun `el aviso de la carga llega como se eligió, y no salta en pantalla`() {
        val m = n.ctx.getSystemService(android.app.NotificationManager::class.java); m.cancelAll(); fun hay() = m.activeNotifications.filter { it.id != 1 }
        m.createNotificationChannel(android.app.NotificationChannel("pendientes", "Viajes sin contestar", 2)); Canales.sacarViejos(n.ctx); assertNull("ya no se pregunta", m.getNotificationChannel("pendientes"))
        n.ajustes.p.edit().putBoolean("avisarCarga", false).commit(); assertEquals("la llave de antes se respeta", Canales.NO, n.ajustes.avisoNafta); AvisoCarga.mostrar(n.ctx, Cargado(20.0, 80.0, 33.0, hora)); assertTrue(hay().isEmpty())
        for ((modo, x) in listOf(Canales.SONIDO to android.app.NotificationManager.IMPORTANCE_DEFAULT, Canales.SILENCIO to android.app.NotificationManager.IMPORTANCE_LOW)) { n.ajustes.avisoNafta = modo; AvisoCarga.mostrar(n.ctx, Cargado(20.0, 80.0, 33.0, hora)); assertEquals(x, m.getNotificationChannel(hay().single().notification.channelId).importance) }; m.cancelAll()
    }

    @Test fun `el aviso de espera se puede ocultar, y grabando se ve siempre`() {
        assertTrue(n.conServicio()); n.ajustes.avisoEspera = false; assertTrue("con la ubicación todo el tiempo, Android obliga", n.conServicio()); n.ajustes.siempre = false; assertFalse(n.conServicio()); assertTrue("la alarma sigue", n.hacenFalta()); gps = 45.0; pasan(12); assertNotNull(n.viaje); assertTrue(n.conServicio())
        assertEquals(8 * 60_000L, ReglasViaje.sinAndar(false, true, 2)); assertEquals(60_000L, ReglasViaje.sinAndar(true, true, 1)); assertEquals(600_000L, ReglasViaje.sinAndar(true, false, 10))
    }

    private fun otro(nombre: String, marca: String? = null, modelo: String? = null) = n.base.guardarAuto(null, ContentValues().apply { put("nombre", nombre); put("marca", marca); put("modelo", modelo); put("tanque", 45.0) })
    private fun ver(t: String, x: String) { n.ver(t, x); en { } }
    private fun salir() { gps = 50.0; rpm = 1500.0; pasan(60) }
    private fun llegar() { gps = 0.0; rpm = null; pasan(330); assertNull(n.viaje) }

    @Test fun `un viaje pasa a otro auto con sus km y su consumo`() {
        val a = n.auto!!.id; val b = otro("Etios"); ver(Huellas.CHASIS, "C1"); en { n.base.ponerHuella(Huellas.de(Huellas.CHASIS, "C1")!!, a) }; salir(); llegar(); val v = n.base.viajes(a).single(); val km = v["km"] as Double; assertTrue(n.base.viajes(b).isEmpty()); assertEquals(km, n.base.andado(a, 0, Long.MAX_VALUE), 0.05)
        n.cambiar(v["id"] as Long, b, Modo.VEHICULO); en { }; assertTrue(n.base.viajes(a).isEmpty()); assertEquals(1, n.base.viajes(b).size); assertEquals(1, n.base.viajes(null).size); assertEquals(0.0, n.base.andado(a, 0, Long.MAX_VALUE), 0.05); assertEquals(km, n.base.andado(b, 0, Long.MAX_VALUE), 0.05)
        assertEquals("sigue en uso el mismo", a, n.auto!!.id); en { n.ajustes.guardarTanque("$b", 40.0) }; assertEquals(40.0, n.ultimoNivel(b)!!.first, 0.01); assertNull("sin viajes no se sabe cuándo", n.ultimoNivel(a))
    }

    @Test fun `con un solo auto y el OBD2, es ése`() { ver(Huellas.CHASIS, "CHASIS1"); salir(); assertEquals(n.auto!!.id, n.viaje!!.auto); llegar(); assertEquals(1, n.base.huellas().size) }

    @Suppress("UNCHECKED_CAST") private fun prueba() = (Nucleo::class.java.getDeclaredMethod("candidatos").apply { isAccessible = true }.invoke(n) as List<com.tablero.app.datos.Adaptador>).map { it.mac }
    @Test fun `cada auto con su OBD2, y el que contesta dice en cuál va`() {
        val a = n.auto!!.id; assertEquals("el que había pasa al auto en uso", listOf("wifi"), n.adaptadores.map { it.mac }); assertNull(n.ajustes.obdEquipo); val b = otro("Etios")
        n.ponerAdaptador(a, "AA:01", "OBDII", false); n.ponerAdaptador(b, "BB:02", "Vgate", true); en { }; en { }; assertEquals(listOf("AA:01", "BB:02"), prueba()); assertEquals("OBDII", n.adaptador!!.nombre)
        // Sin saber en cuál va, se prueban los dos. Contesta el del Etios: es ése, y ya no se busca el otro.
        gps = 45.0; pasan(12); val v = n.viaje!!; assertNull(v.auto); assertEquals(2, prueba().size); ver(Huellas.ADAPTADOR, "BB:02"); assertEquals(b, v.auto); assertEquals(b, n.auto!!.id); assertEquals(listOf("BB:02"), prueba()); assertEquals("Vgate", n.adaptador!!.nombre); pasan(60); gps = 0.0; pasan(ESPERA); assertNull(n.viaje); assertEquals(1, n.base.viajes(b).size)
        // Si el adaptador se pasó a otro auto, manda el chasis.
        en { n.base.ponerHuella(Huellas.de(Huellas.CHASIS, "CH-E")!!, b) }; ver(Huellas.CHASIS, "CH-NUEVO"); ver(Huellas.ADAPTADOR, "BB:02"); gps = 45.0; pasan(12); assertNull("no es el Etios", n.viaje!!.auto); gps = 0.0; pasan(ESPERA)
        // El mismo en los dos no alcanza para decidir. Y al sacarlo de uno, vuelve a alcanzar.
        n.ponerAdaptador(a, "BB:02", "Vgate", true); en { }; assertEquals(1, prueba().size); ver(Huellas.ADAPTADOR, "BB:02"); gps = 45.0; pasan(12); assertNull(n.viaje!!.auto); n.sacarAdaptador(a); en { }; assertEquals(b, n.base.huellas()[Huellas.de(Huellas.ADAPTADOR, "BB:02")]); en { n.base.borrarAuto(b) }; assertTrue(n.base.adaptadores().isEmpty())
    }

    @Test fun `con dos autos no supone, y con decirle uno aprende`() {
        val rampage = n.auto!!.id; val etios = otro("Etios"); ver(Huellas.CHASIS, "CHASIS-R"); salir(); assertNull(n.viaje!!.auto)
        llegar(); val v = n.base.viajes(null).single(); assertNull(v["auto"]); assertEquals(0.0, n.base.andado(rampage, 0, Long.MAX_VALUE) + n.base.andado(etios, 0, Long.MAX_VALUE), 0.001)
        n.cambiar(v["id"] as Long, etios, Modo.VEHICULO); en { }; assertEquals(1, n.base.viajes(etios).size); assertEquals(0, n.base.viajes(rampage).size); assertTrue(n.base.andado(etios, 0, Long.MAX_VALUE) > 0.5)
        // La segunda vez, por el chasis; y con otro chasis, no lo confunde.
        en { n.elegirAuto(rampage) }; ver(Huellas.CHASIS, "CHASIS-R"); salir(); assertEquals(etios, n.viaje!!.auto); llegar()
        ver(Huellas.CHASIS, "CHASIS-OTRO"); salir(); assertNull(n.viaje!!.auto); llegar(); n.cambiar(n.base.viajes(null)[0]["id"] as Long, rampage, Modo.VEHICULO); en { }; assertEquals(2, n.base.huellas().size)
    }

    @Test fun `Android Auto dice el modelo, y dos iguales no se confunden`() {
        en { n.base.guardarAuto(n.auto!!.id, ContentValues().apply { put("marca", "Ram"); put("modelo", "Rampage") }) }; val a = n.auto!!.id; val b = otro("Etios", "Toyota", "Etios")
        n.datosDelAuto("Toyota", "Etios", 2015); en { }; en { }; assertEquals("lo elige solo", b, n.auto!!.id); salir(); assertEquals(b, n.viaje!!.auto); llegar()
        // Compra otro igual: el modelo solo ya no alcanza, pero el chasis sí.
        val c = otro("Etios nuevo", "Toyota", "Etios"); en { n.base.ponerHuella(Huellas.de(Huellas.MODELO, "Toyota|Etios|2015")!!, null); n.modeloAuto = null; n.marcaAuto = null }
        ver(Huellas.MODELO, "Toyota|Etios|2015"); ver(Huellas.CHASIS, "NUEVO"); salir(); assertNull(n.viaje!!.auto); llegar(); n.cambiar(n.base.viajes(null)[0]["id"] as Long, c, Modo.VEHICULO); en { }
        en { n.elegirAuto(a) }; ver(Huellas.MODELO, "Toyota|Etios|2015"); ver(Huellas.CHASIS, "NUEVO"); assertEquals(c, n.auto!!.id)
    }

    @Test fun `la base anota sola lo que cambió, y no lo que llega de afuera`() {
        val b = n.base; val d = b.writableDatabase; fun sucio(t: String, id: Long) = d.rawQuery("SELECT sucio, cambiado, uid FROM $t WHERE id=$id", null).use { it.moveToFirst(); Triple(it.getInt(0), it.getLong(1), it.getString(2)) }
        val a = otro("Uno"); assertEquals(1, sucio("auto", a).first); d.execSQL("UPDATE auto SET sucio=0 WHERE id=$a"); assertEquals("bajar la marca no la levanta", 0, sucio("auto", a).first)
        val t = sucio("auto", a).second; b.guardarAuto(a, ContentValues().apply { put("tanque", 60.0) }); assertEquals(1, sucio("auto", a).first); assertTrue(sucio("auto", a).second > t); d.execSQL("UPDATE auto SET sucio=0 WHERE id=$a"); b.ponerHuella("vin:x", a); assertEquals(1, sucio("auto", a).first)
        d.execSQL("UPDATE auto SET sucio=0 WHERE id=$a"); d.execSQL("UPDATE sinc SET aplica=1"); d.execSQL("UPDATE auto SET nombre='De otro celu' WHERE id=$a"); assertEquals(0, sucio("auto", a).first); d.execSQL("UPDATE sinc SET aplica=0")
        val u = sucio("auto", a).third; b.borrarAuto(a); assertEquals(1, d.rawQuery("SELECT count(*) FROM tacho WHERE tipo='auto' AND uid='$u'", null).use { it.moveToFirst(); it.getInt(0) })
    }
}
