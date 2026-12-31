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
    private var hora = 1_800_000_000_000L
    private fun pasan(s: Int) = repeat(s) {
        ShadowSystemClock.advanceBy(Duration.ofSeconds(1)); hora += 1000; lat += gps / 3.6 / 111_195
        en { n.datos.poner(Clave.VELOCIDAD, gps, Fuente.GPS, 5000); n.datos.poner(Clave.LATITUD, lat, Fuente.GPS, 5000); n.datos.poner(Clave.LONGITUD, -64.2, Fuente.GPS, 5000)
            if (rpm == null) n.datos.borrar(Fuente.OBD) else { if (rpm!! > 300) marcha++; n.datos.poner(Clave.RPM, rpm, Fuente.OBD, 3000); n.datos.poner(Clave.TIEMPO_MOTOR, marcha, Fuente.OBD, 45_000) }
            paso.invoke(n) }
    }

    @Before fun preparar() {
        val c = ApplicationProvider.getApplicationContext<android.app.Application>(); n.iniciar(c); Thread.sleep(400); en { }; n.h.removeCallbacksAndMessages(null); n.pared = { hora }
        en { n.ajustes.p.edit().clear().putBoolean("asistente", true).putString("obdEquipo", "wifi").commit(); if (n.viaje != null) poner("viaje", null); n.base.writableDatabase.execSQL("DELETE FROM viaje")
            for ((k, v) in listOf("hueleObd" to 0L, "hueleGps" to 0L, "tOlio" to 0L, "andKm" to 0.0, "tMotor" to 0L, "tFrenado" to 0L, "callado" to 0L, "motor" to false, "paradoAMano" to false, "terminoSolo" to false, "dudas" to emptyList<Any>())) poner(k, v); (leer("vistas") as MutableSet<*>).clear(); n.base.writableDatabase.execSQL("DELETE FROM auto"); n.base.writableDatabase.execSQL("DELETE FROM huella")
            n.elegirAuto(n.base.guardarAuto(null, ContentValues().apply { put("nombre", "Rampage"); put("tanque", 55.0) })) }
        gps = 0.0; rpm = null; marcha = 0.0
    }
    @After fun apagar() = en { Registro.cerrar(); n.obd.parar(); poner("viaje", null); n.pared = System::currentTimeMillis; n.h.removeCallbacksAndMessages(null) }

    @Test fun `con el OBD2 empieza al arrancar, sigue tras cargar nafta y termina al apagar`() {
        pasan(30); assertNull(n.viaje); rpm = 175.0; pasan(20); assertNull("en contacto, sin arrancar", n.viaje)
        rpm = 850.0; pasan(3); val v = n.viaje!!; assertEquals(Origen.OBD, v.origen); assertEquals(0, v.duda)
        gps = 50.0; pasan(120); gps = 0.0; rpm = null; pasan(20); assertNotNull("apagado: cuenta los minutos", v.corte); pasan(100); assertSame(v, n.viaje)
        marcha = 0.0; rpm = 850.0; pasan(3); assertNull("volvió a arrancar", v.corte); assertSame(v, n.viaje); gps = 60.0; pasan(60); assertTrue(v.km > 2)
        gps = 0.0; rpm = null; pasan(330); assertNull(n.viaje); val g = n.base.viajes(null).single(); assertEquals("OBD", g["origen"]); assertEquals(0L, g["duda"])
    }

    @Test fun `si se corta el OBD2 andando, el viaje no se corta`() {
        rpm = 1500.0; gps = 60.0; pasan(60); val v = n.viaje!!; rpm = null; pasan(400); assertSame("sigue andando", v, n.viaje); gps = 0.0; pasan(500); assertNull(n.viaje); assertEquals(1, n.base.viajes(null).size)
    }

    @Test fun `frenado a mano no vuelve a empezar hasta arrancar de nuevo`() {
        rpm = 1500.0; gps = 60.0; pasan(60); assertNotNull(n.viaje); val l = CountDownLatch(1); n.detener { l.countDown() }; l.await(5, TimeUnit.SECONDS); assertNull(n.viaje)
        pasan(60); assertNull(n.viaje); rpm = null; pasan(20); pasan(600); marcha = 0.0; rpm = 900.0; pasan(3); assertNotNull(n.viaje)
    }

    @Test fun `andando a velocidad de auto pregunta, y termina al dejar de andar`() {
        gps = 5.0; pasan(60); assertNull("caminando", n.viaje); gps = 40.0; pasan(4); gps = 3.0; pasan(10); assertNull("un pico del GPS", n.viaje)
        gps = 45.0; pasan(12); val v = n.viaje!!; assertEquals(Origen.MOVIMIENTO, v.origen); assertEquals(1, v.duda); pasan(300); gps = 0.0; pasan(240); assertSame("un embotellamiento", v, n.viaje); gps = 45.0; pasan(60); val km = v.km
        gps = 5.0; pasan(ESPERA); assertNull("se bajó y camina", n.viaje); assertEquals("sin contestar no figura entre los viajes", 0, n.base.viajes(null).size)
        val d = n.dudas.single(); assertEquals("lo que caminó no cuenta", km, d["km"] as Double, 0.1); val a = n.auto!!.id; assertEquals(0.0, n.base.andado(a, 0, Long.MAX_VALUE), 0.01)
        n.confirmarViaje(d["id"] as Long, true); en { }; assertEquals(1, n.base.viajes(null).size); assertTrue(n.dudas.isEmpty()); assertEquals(km, n.base.andado(a, 0, Long.MAX_VALUE), 0.1)
    }
    private val ESPERA = (ReglasViaje.SIN_ANDAR / 1000).toInt() + 5

    @Test fun `si dice que no, se borra y no insiste`() {
        gps = 45.0; pasan(12); val v = n.viaje!!; n.confirmarViaje(v.id, false); en { }; assertNull(n.viaje); assertNull(n.base.viaje(v.id)); pasan(600); assertNull("sigue en el colectivo", n.viaje); assertTrue(n.dudas.isEmpty())
    }

    @Test fun `si aparece el OBD2 en un viaje con duda, era el auto`() { gps = 45.0; pasan(12); assertEquals(1, n.viaje!!.duda); rpm = 1500.0; pasan(3); assertEquals(0, n.viaje!!.duda); assertEquals(0L, n.base.viaje(n.viaje!!.id)!!["duda"]) }

    @Test fun `el GPS se prende un rato por una señal, y se apaga solo`() {
        oler("movimiento"); assertTrue(leer("hueleGps") as Long > 0); assertTrue(leer("hueleObd") as Long > 0); pasan(50); assertEquals(0L, leer("hueleGps")); pasan(110); assertEquals(0L, leer("hueleObd"))
        oler("movimiento"); assertEquals("recién miró: espera", 0L, leer("hueleGps")); pasan(60); oler("movimiento"); assertTrue(leer("hueleGps") as Long > 0)
        en { n.ajustes.iniciarMov = false; n.ajustes.obdEquipo = null }; pasan(200); oler("Bluetooth del auto"); assertEquals(0L, leer("hueleGps")); gps = 60.0; pasan(30); assertNull("apagado en Ajustes", n.viaje)
    }

    private fun hace(q: Actividad.Que, entra: Boolean = true, ms: Long = 0) { n.actividad(q, entra, ms); en { } }
    /** En la compu no están los servicios de Google: se hace de cuenta que ya aceptaron. */
    private fun avisa(si: Boolean) { for ((c, v) in listOf("activa" to si, "pedida" to if (si) android.os.SystemClock.elapsedRealtime() else 0L)) Actividad::class.java.getDeclaredField(c).apply { isAccessible = true }.set(Actividad, v) }

    @Test fun `Android avisa que va en un vehículo, y recién ahí se prende el GPS`() {
        avisa(true); try {
            // Caminar no prende nada. En el vehículo sí, y empieza aunque vaya despacio, por una calle con tránsito.
            hace(Actividad.Que.A_PIE); assertEquals(0L, leer("hueleGps")); gps = 5.0; pasan(120); assertNull(n.viaje)
            hace(Actividad.Que.VEHICULO, ms = 60_000); assertTrue(leer("hueleGps") as Long > 0); assertTrue(n.conServicio()); gps = 18.0; pasan(6); val v = n.viaje!!; assertEquals(Origen.MOVIMIENTO, v.origen); assertEquals("pregunta igual", 1, v.duda)
            gps = 50.0; pasan(200); gps = 0.0; hace(Actividad.Que.QUIETO); pasan(280); assertSame("una parada corta, con el ajuste en 5 minutos", v, n.viaje); gps = 50.0; pasan(60); val km = v.km
            // Se baja y camina: cierra a los dos minutos, y lo que caminó no cuenta.
            gps = 4.0; pasan(20); hace(Actividad.Que.VEHICULO, false); pasan(30); hace(Actividad.Que.A_PIE, ms = 20_000); pasan(60); assertSame(v, n.viaje); pasan(20); assertNull(n.viaje); assertEquals(km, n.dudas.single()["km"] as Double, 0.1)
            // Un aviso viejo, que llegó tarde, no prende el GPS.
            pasan(200); hace(Actividad.Que.VEHICULO, ms = 20 * 60_000L); assertEquals(0L, leer("hueleGps"))
        } finally { avisa(false); hace(Actividad.Que.A_PIE) }
    }

    @Test fun `quieto en el auto apaga el GPS, y baja del colectivo a su auto`() {
        avisa(true); try {
            hace(Actividad.Que.VEHICULO); assertTrue(leer("hueleGps") as Long > 0); gps = 0.0; pasan(160); assertEquals("nadie se movió", 0L, leer("hueleGps"))
            en { n.alarma() }; assertTrue("sigue en el vehículo: mira de nuevo", leer("hueleGps") as Long > 0 || leer("tOlio") as Long > 0); gps = 40.0; pasan(10); val v = n.viaje!!; n.confirmarViaje(v.id, false); en { }; assertNull(n.viaje); pasan(300); assertNull("sigue en el colectivo", n.viaje)
            gps = 4.0; hace(Actividad.Que.A_PIE); pasan(200); hace(Actividad.Que.VEHICULO); gps = 40.0; pasan(10); assertNotNull("ahora puede ser el suyo", n.viaje)
        } finally { avisa(false); hace(Actividad.Que.A_PIE) }
    }

    @Test fun `con los avisos de actividad no queda nada pidiendo la ubicación`() {
        val lm = org.robolectric.Shadows.shadowOf(n.ctx.getSystemService(android.location.LocationManager::class.java)); org.robolectric.Shadows.shadowOf(n.ctx as android.app.Application).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION)
        val ol = Olfato(n.ctx, n.h) {}; fun oyen() = lm.getLegacyLocationRequests(android.location.LocationManager.PASSIVE_PROVIDER).size
        en { ol.prestar(false) }; val antes = oyen(); try { en { ol.prestar(true) }; assertEquals("sin los avisos, escucha", antes + 1, oyen()); avisa(true); en { ol.prestar(true) }; assertEquals(antes, oyen()); avisa(false); en { ol.prestar(true) }; assertEquals(antes + 1, oyen()); en { ol.prestar(false) }; assertEquals(antes, oyen()) } finally { avisa(false); en { ol.prestar(false) } }
    }

    @Test fun `las preguntas no saltan en pantalla, y son una sola para todos los viajes`() {
        val m = n.ctx.getSystemService(android.app.NotificationManager::class.java); m.cancelAll()
        fun hay() = m.activeNotifications.filter { it.id != 1 }
        fun titulo() = hay().single().notification.extras.getCharSequence("android.title").toString()
        gps = 45.0; pasan(120); assertEquals(1, n.viaje!!.duda); assertTrue("andando no avisa", hay().isEmpty()); gps = 5.0; pasan(ESPERA); assertNull(n.viaje); assertEquals("¿Viajaste en tu auto?", titulo())
        gps = 45.0; pasan(120); assertNotNull(n.viaje); gps = 5.0; pasan(ESPERA); assertEquals(2, n.dudas.size); assertEquals("2 viajes sin contestar", titulo())
        n.confirmarViaje(n.dudas[0]["id"] as Long, true); en { }; assertEquals("¿Viajaste en tu auto?", titulo()); m.cancelAll(); val otra = n.dudas.single()["id"] as Long; en { poner("dudas", n.dudas); com.tablero.app.AvisoViaje.alDia(n.ctx, n.dudas) }; assertTrue("si la deslizó, no vuelve", hay().isEmpty())
        n.confirmarViaje(otra, true); en { }; assertTrue(hay().isEmpty()); AvisoCarga.mostrar(n.ctx, Cargado(20.0, 80.0, 33.0, hora)); for (c in m.notificationChannels) assertTrue("${c.id} no puede saltar", c.importance <= android.app.NotificationManager.IMPORTANCE_LOW); m.cancelAll()
    }

    @Test fun `cada aviso llega como se eligió, y apagado queda la pregunta en la app`() {
        val m = n.ctx.getSystemService(android.app.NotificationManager::class.java); m.cancelAll()
        fun hay() = m.activeNotifications.filter { it.id != 1 }
        fun viajar() { gps = 45.0; pasan(120); gps = 5.0; pasan(ESPERA); assertNull(n.viaje) }
        n.ajustes.avisoViajes = Canales.NO; viajar(); assertTrue(hay().isEmpty()); assertEquals("está en la app", 1, n.dudas.size)
        n.ajustes.avisoViajes = Canales.SONIDO; viajar(); val c = m.getNotificationChannel(hay().single().notification.channelId); assertEquals("suena, sin saltar", android.app.NotificationManager.IMPORTANCE_DEFAULT, c.importance)
        n.ajustes.avisoViajes = Canales.SILENCIO; viajar(); assertEquals(android.app.NotificationManager.IMPORTANCE_LOW, m.getNotificationChannel(hay().single().notification.channelId).importance); m.cancelAll()
        n.ajustes.p.edit().putBoolean("avisarCarga", false).commit(); assertEquals("la llave de antes se respeta", Canales.NO, n.ajustes.avisoNafta); AvisoCarga.mostrar(n.ctx, Cargado(20.0, 80.0, 33.0, hora)); assertTrue(hay().isEmpty())
        n.ajustes.avisoNafta = Canales.SILENCIO; AvisoCarga.mostrar(n.ctx, Cargado(20.0, 80.0, 33.0, hora)); assertEquals(1, hay().size); m.cancelAll()
    }

    @Test fun `el aviso de espera se puede ocultar, y grabando se ve siempre`() {
        assertTrue(n.conServicio()); n.ajustes.avisoEspera = false; assertFalse(n.conServicio()); assertTrue("la alarma sigue", n.hacenFalta()); gps = 45.0; pasan(12); assertNotNull(n.viaje); assertTrue(n.conServicio())
        assertEquals(8 * 60_000L, ReglasViaje.sinAndar(false, true, 2)); assertEquals(60_000L, ReglasViaje.sinAndar(true, true, 1)); assertEquals(600_000L, ReglasViaje.sinAndar(true, false, 10))
    }

    private fun otro(nombre: String, marca: String? = null, modelo: String? = null) = n.base.guardarAuto(null, ContentValues().apply { put("nombre", nombre); put("marca", marca); put("modelo", modelo); put("tanque", 45.0) })
    private fun ver(t: String, x: String) { n.ver(t, x); en { } }
    private fun salir() { gps = 50.0; rpm = 1500.0; pasan(60) }
    private fun llegar() { gps = 0.0; rpm = null; pasan(330); assertNull(n.viaje) }

    @Test fun `un viaje pasa a otro auto con sus km y su consumo`() {
        val a = n.auto!!.id; val b = otro("Etios"); ver(Huellas.CHASIS, "C1"); en { n.base.ponerHuella(Huellas.de(Huellas.CHASIS, "C1")!!, a) }; salir(); llegar(); val v = n.base.viajes(a).single(); val km = v["km"] as Double; assertTrue(n.base.viajes(b).isEmpty()); assertEquals(km, n.base.andado(a, 0, Long.MAX_VALUE), 0.05)
        n.cambiarAuto(v["id"] as Long, b); en { }; assertTrue(n.base.viajes(a).isEmpty()); assertEquals(1, n.base.viajes(b).size); assertEquals(1, n.base.viajes(null).size); assertEquals(0.0, n.base.andado(a, 0, Long.MAX_VALUE), 0.05); assertEquals(km, n.base.andado(b, 0, Long.MAX_VALUE), 0.05)
        assertEquals("sigue en uso el mismo", a, n.auto!!.id); en { n.ajustes.guardarTanque("$b", 40.0) }; assertEquals(40.0, n.ultimoNivel(b)!!.first, 0.01); assertNull("sin viajes no se sabe cuándo", n.ultimoNivel(a))
    }

    @Test fun `con un solo auto nunca pregunta`() { ver(Huellas.CHASIS, "CHASIS1"); salir(); assertEquals(0, n.viaje!!.duda); llegar(); assertEquals(1, n.base.huellas().size); assertTrue(n.dudas.isEmpty()) }

    @Test fun `con dos autos pregunta una vez, y después los reconoce`() {
        val rampage = n.auto!!.id; val etios = otro("Etios"); ver(Huellas.CHASIS, "CHASIS-R"); salir(); val v = n.viaje!!; assertEquals(Viaje.CUAL, v.duda); assertEquals(v.id, n.preguntaAuto()!!.id)
        llegar(); assertEquals("sin contestar, pendiente", 1, n.dudas.size); assertEquals(0, n.base.viajes(null).size); assertEquals(0.0, n.base.andado(rampage, 0, Long.MAX_VALUE) + n.base.andado(etios, 0, Long.MAX_VALUE), 0.001)
        n.confirmarViaje(v.id, true, etios); en { }; assertEquals(1, n.base.viajes(etios).size); assertEquals(0, n.base.viajes(rampage).size); assertTrue(n.base.andado(etios, 0, Long.MAX_VALUE) > 0.5); assertTrue(n.dudas.isEmpty())
        // La segunda vez, por el chasis; y con otro chasis, no lo confunde: vuelve a preguntar.
        en { n.elegirAuto(rampage) }; ver(Huellas.CHASIS, "CHASIS-R"); salir(); assertEquals(0, n.viaje!!.duda); assertEquals(etios, n.viaje!!.auto); llegar()
        ver(Huellas.CHASIS, "CHASIS-OTRO"); salir(); assertEquals(Viaje.CUAL, n.viaje!!.duda); n.confirmarViaje(n.viaje!!.id, true, rampage); en { }; assertEquals(rampage, n.viaje!!.auto); assertNull(n.preguntaAuto()); llegar(); assertEquals(2, n.base.huellas().size)
    }

    @Test fun `Android Auto dice el modelo, y dos iguales no se confunden`() {
        en { n.base.guardarAuto(n.auto!!.id, ContentValues().apply { put("marca", "Ram"); put("modelo", "Rampage") }) }; val a = n.auto!!.id; val b = otro("Etios", "Toyota", "Etios")
        n.datosDelAuto("Toyota", "Etios", 2015); en { }; en { }; assertEquals("lo elige solo", b, n.auto!!.id); salir(); assertEquals(b, n.viaje!!.auto); assertEquals(0, n.viaje!!.duda); llegar()
        // Compra otro igual: el modelo solo ya no alcanza, pero el chasis sí.
        val c = otro("Etios nuevo", "Toyota", "Etios"); en { n.base.ponerHuella(Huellas.de(Huellas.MODELO, "Toyota|Etios|2015")!!, null); n.modeloAuto = null; n.marcaAuto = null }
        ver(Huellas.MODELO, "Toyota|Etios|2015"); ver(Huellas.CHASIS, "NUEVO"); salir(); assertEquals(Viaje.CUAL, n.viaje!!.duda); n.confirmarViaje(n.viaje!!.id, true, c); en { }; llegar()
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
