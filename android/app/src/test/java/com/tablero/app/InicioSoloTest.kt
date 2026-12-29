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
            for ((k, v) in listOf("hueleObd" to 0L, "hueleGps" to 0L, "tOlio" to 0L, "andKm" to 0.0, "tMotor" to 0L, "tFrenado" to 0L, "callado" to 0L, "motor" to false, "paradoAMano" to false, "terminoSolo" to false, "dudas" to emptyList<Any>())) poner(k, v)
            n.elegirAuto(n.base.guardarAuto(null, ContentValues().apply { put("nombre", "Rampage"); put("tanque", 55.0) })) }
        gps = 0.0; rpm = null; marcha = 0.0
    }
    @After fun apagar() = en { n.obd.parar(); poner("viaje", null); n.pared = System::currentTimeMillis; n.h.removeCallbacksAndMessages(null) }

    @Test fun `con el OBD2 empieza al arrancar, sigue tras cargar nafta y termina al apagar`() {
        pasan(30); assertNull(n.viaje); rpm = 175.0; pasan(20); assertNull("en contacto, sin arrancar", n.viaje)
        rpm = 850.0; pasan(3); val v = n.viaje!!; assertEquals(Origen.OBD, v.origen); assertFalse(v.duda)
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
        gps = 45.0; pasan(12); val v = n.viaje!!; assertEquals(Origen.MOVIMIENTO, v.origen); assertTrue(v.duda); pasan(300); gps = 0.0; pasan(240); assertSame("un embotellamiento", v, n.viaje); gps = 45.0; pasan(60); val km = v.km
        gps = 5.0; pasan(ESPERA); assertNull("se bajó y camina", n.viaje); assertEquals("sin contestar no figura entre los viajes", 0, n.base.viajes(null).size)
        val d = n.dudas.single(); assertEquals("lo que caminó no cuenta", km, d["km"] as Double, 0.1); val a = n.auto!!.id; assertEquals(0.0, n.base.andado(a, 0, Long.MAX_VALUE), 0.01)
        n.confirmarViaje(d["id"] as Long, true); en { }; assertEquals(1, n.base.viajes(null).size); assertTrue(n.dudas.isEmpty()); assertEquals(km, n.base.andado(a, 0, Long.MAX_VALUE), 0.1)
    }
    private val ESPERA = (ReglasViaje.SIN_ANDAR / 1000).toInt() + 5

    @Test fun `si dice que no, se borra y no insiste`() {
        gps = 45.0; pasan(12); val v = n.viaje!!; n.confirmarViaje(v.id, false); en { }; assertNull(n.viaje); assertNull(n.base.viaje(v.id)); pasan(600); assertNull("sigue en el colectivo", n.viaje); assertTrue(n.dudas.isEmpty())
    }

    @Test fun `si aparece el OBD2 en un viaje con duda, era el auto`() { gps = 45.0; pasan(12); assertTrue(n.viaje!!.duda); rpm = 1500.0; pasan(3); assertFalse(n.viaje!!.duda); assertEquals(0L, n.base.viaje(n.viaje!!.id)!!["duda"]) }

    @Test fun `el GPS se prende un rato por una señal, y se apaga solo`() {
        oler("movimiento"); assertTrue(leer("hueleGps") as Long > 0); assertTrue(leer("hueleObd") as Long > 0); pasan(50); assertEquals(0L, leer("hueleGps")); pasan(110); assertEquals(0L, leer("hueleObd"))
        oler("movimiento"); assertEquals("recién miró: espera", 0L, leer("hueleGps")); pasan(60); oler("movimiento"); assertTrue(leer("hueleGps") as Long > 0)
        en { n.ajustes.iniciarMov = false; n.ajustes.obdEquipo = null }; pasan(200); oler("Bluetooth del auto"); assertEquals(0L, leer("hueleGps")); gps = 60.0; pasan(30); assertNull("apagado en Ajustes", n.viaje)
    }
}
