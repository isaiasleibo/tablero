package com.tablero.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.tablero.app.auto.*
import com.tablero.app.datos.Auto
import com.tablero.app.nucleo.*
import com.tablero.app.obd.EstadoObd
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.time.Duration

/** La interfaz táctil, tocada de verdad. Deja las imágenes en `build/tactil`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "night-hdpi")
class TactilTest {
    private fun poner(o: Any, campo: String, v: Any?) = o.javaClass.getDeclaredField(campo).apply { isAccessible = true }.set(o, v)
    private fun leer(o: Any, campo: String) = o.javaClass.getDeclaredField(campo).apply { isAccessible = true }.get(o)

    @Test fun `todo responde al toque`() {
        val c = ApplicationProvider.getApplicationContext<android.app.Application>(); Nucleo.iniciar(c); val n = Nucleo
        Thread.sleep(800); n.h.removeCallbacksAndMessages(null); n.obd.parar(); Thread.sleep(200); n.h.removeCallbacksAndMessages(null)
        n.ajustes.obdEquipo = "00:00"; poner(n, "auto", Auto(1, "Rampage", "Ram", "Rampage", 2024, null, "nafta", 55.0, 2.0)); poner(n.obd, "estado", EstadoObd.CONECTADO)
        mapOf(Clave.VELOCIDAD to 78.0, Clave.RPM to 1840.0, Clave.TEMP_MOTOR to 91.0, Clave.NIVEL to 63.0, Clave.NIVEL_CRUDO to 71.0, Clave.CARGA to 41.0, Clave.VOLTAJE to 14.1, Clave.MAP to 122.0, Clave.ALTURA to 438.0, Clave.RUMBO to 312.0).forEach { (k, v) -> n.datos.poner(k, v, Fuente.OBD, Datos.SIEMPRE) }
        poner(Clima, "ultimo", Tiempo(android.os.SystemClock.elapsedRealtime(), 31.1, 32.3, Cielo.LLUVIA, true, 16.0, null, 50, emptyList(), emptyList(), "Open-Meteo"))
        val dir = File("build/tactil").apply { deleteRecursively(); mkdirs() }
        for ((w, h, dpi) in listOf(Triple(1166, 670, 240), Triple(1180, 1000, 240), Triple(800, 400, 160))) {
            val v = VistaTactil(c.createConfigurationContext(android.content.res.Configuration(c.resources.configuration).apply { densityDpi = dpi })); v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h)
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            fun cuadro(nombre: String? = null) { ShadowSystemClock.advanceBy(Duration.ofMillis(400)); v.draw(Canvas(b)); if (nombre != null) File(dir, "${w}_$nombre.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            fun ev(a: Int, x: Float, y: Float) { ShadowSystemClock.advanceBy(Duration.ofMillis(12)); val t = android.os.SystemClock.uptimeMillis(); MotionEvent.obtain(t, t, a, x, y, 0).let { v.dispatchTouchEvent(it); it.recycle() } }
            val d = leer(v, "dibujo") as Dibujo; fun sec() = leer(v, "seccion") as Seccion
            fun tocar(id: String) { cuadro(); val r = d.toques.first { it.second == id }.first; assertTrue("$id chico", r.width() >= dpi / 4 && r.height() >= dpi / 4); ev(MotionEvent.ACTION_DOWN, r.centerX(), r.centerY()); ev(MotionEvent.ACTION_UP, r.centerX(), r.centerY()); cuadro() }
            // Sin terminar la configuración no se puede usar.
            n.ajustes.asistente = false; cuadro("falta"); n.ajustes.asistente = true; poner(n, "viaje", null)
            cuadro("inicio"); assertEquals(Seccion.TABLERO, sec())
            for (s in listOf(Seccion.ALTIMETRO, Seccion.BRUJULA, Seccion.VIAJE)) { tocar("s${s.ordinal}"); assertEquals(s, sec()) }
            // Las tarjetas también llevan: el velocímetro a los gráficos, y cada dato a lo suyo.
            tocar("s0"); val z = leer(d, "zonas") as List<*>; assertEquals(setOf(Seccion.CLIMA, Seccion.GRAFICOS, Seccion.ALTIMETRO, Seccion.BRUJULA, Seccion.CONSUMO), z.map { (it as Dibujo.Zona).a }.toSet())
            for (q in z.map { it as Dibujo.Zona }) {
                tocar("s0"); ev(MotionEvent.ACTION_DOWN, q.r.centerX(), q.r.centerY()); assertSame(q.a, d.brillo!!.a); if (q.a == Seccion.CONSUMO) v.draw(Canvas(b)).also { File(dir, "${w}_apretada.png").outputStream().use { o -> b.compress(Bitmap.CompressFormat.PNG, 100, o) } }
                ev(MotionEvent.ACTION_UP, q.r.centerX(), q.r.centerY()); assertEquals(q.a, sec()); assertNull(d.brillo)
            }
            cuadro(); val fuel = d.zona(w * 0.2f, h * 0.7f); assertEquals(Seccion.GRAFICOS, fuel?.a); assertEquals(3, fuel?.parte)   // la nafta, a su gráfico
            tocar("s${Seccion.VIAJE.ordinal}")
            tocar("mas"); cuadro("mas"); tocar("volver"); assertEquals(Seccion.VIAJE, sec())
            tocar("mas"); tocar("s${Seccion.GRAFICOS.ordinal}"); assertEquals(Seccion.GRAFICOS, sec()); cuadro("graficos")
            // El clima tiene su botón de actualizar, y al tocarlo pide de nuevo.
            tocar("mas"); tocar("s${Seccion.CLIMA.ordinal}"); poner(Clima, "pedido", 99L); cuadro("clima"); tocar("clima"); assertEquals(0L, leer(Clima, "pedido")); val hay = leer(Clima, "ultimo"); poner(Clima, "ultimo", null); cuadro("clima_sin"); assertNotNull(Clima.porQue()); poner(Clima, "ultimo", hay); tocar("mas"); tocar("s${Seccion.GRAFICOS.ordinal}")
            val antes = n.ajustes.rango; tocar("rango"); assertNotEquals(antes, n.ajustes.rango)
            // Los de abajo pasan a ser el principal, uno por uno; y el principal lleva a su sección.
            fun zonas(): List<Dibujo.Zona> { return (leer(d, "zonas") as List<*>).map { it as Dibujo.Zona } }
            fun toque(z: Dibujo.Zona) { ev(MotionEvent.ACTION_DOWN, z.r.centerX(), z.r.centerY()); ev(MotionEvent.ACTION_UP, z.r.centerX(), z.r.centerY()) }
            for ((i, q) in Nucleo.GRAFICABLES.withIndex()) { cuadro(); zonas().firstOrNull { it.a == Seccion.GRAFICOS && it.parte == i }?.let { z -> toque(z); ShadowSystemClock.advanceBy(Duration.ofMillis(60)); v.draw(Canvas(b)); File(dir, "${w}_crece$i.png").outputStream().use { o -> b.compress(Bitmap.CompressFormat.PNG, 100, o) } }; cuadro("graficos$i"); assertEquals(q, d.principal); assertEquals(Seccion.GRAFICOS, sec()); assertEquals(3, zonas().count { it.a == Seccion.GRAFICOS }) }
            toque(zonas().first { it.a != Seccion.GRAFICOS }); assertEquals(Seccion.CONSUMO, sec()); tocar("mas"); tocar("s${Seccion.GRAFICOS.ordinal}"); toque(zonas().first { it.a == Seccion.GRAFICOS && it.parte == 1 }); cuadro(); toque(zonas().first { it.a != Seccion.GRAFICOS }); assertEquals(Seccion.ALTIMETRO, sec())
            // Un deslizamiento corto ya pasa de parte, antes de levantar el dedo, y uno largo pasa una sola vez.
            tocar("mas"); tocar("s${Seccion.MOTOR.ordinal}"); cuadro(); val poco = dpi * 0.12f; ev(MotionEvent.ACTION_DOWN, w * 0.5f, h * 0.5f); ev(MotionEvent.ACTION_MOVE, w * 0.5f - poco, h * 0.5f); cuadro(); assertEquals(1f, d.pagina, 0.001f)
            ev(MotionEvent.ACTION_MOVE, w * 0.1f, h * 0.5f); ev(MotionEvent.ACTION_UP, w * 0.1f, h * 0.5f); cuadro(); assertEquals(1f, d.pagina, 0.001f); assertEquals(Seccion.MOTOR, sec())
            ev(MotionEvent.ACTION_DOWN, w * 0.5f, h * 0.5f); ev(MotionEvent.ACTION_MOVE, w * 0.5f + poco, h * 0.5f); ev(MotionEvent.ACTION_UP, w * 0.5f + poco, h * 0.5f); cuadro(); assertEquals(0f, d.pagina, 0.001f)
            // «Más» y sus secciones, a mitad de camino; y al llegar, todo se puede tocar.
            fun medio(n: String, ms: Long) { ShadowSystemClock.advanceBy(Duration.ofMillis(ms)); v.draw(Canvas(b)); File(dir, "${w}_$n.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            fun toco(id: String) { val r = d.toques.first { it.second == id }.first; ev(MotionEvent.ACTION_DOWN, r.centerX(), r.centerY()); ev(MotionEvent.ACTION_UP, r.centerX(), r.centerY()) }
            cuadro(); toco("mas"); medio("anima_mas", 130); cuadro(); cuadro(); toco("s${Seccion.CONSUMO.ordinal}"); medio("anima_abre", 110); medio("anima_abre2", 130); cuadro(); cuadro(); assertEquals(Seccion.CONSUMO, sec()); assertTrue(d.toques.any { it.second == "grabar" })
            tocar("mas"); toco("volver"); medio("anima_vuelve", 80); cuadro(); assertTrue(d.toques.any { it.second == "grabar" }); assertEquals(1f, d.entra, 0.001f)
            n.avisar("No se guardó: hiciste menos de 500\u00a0m"); Thread.sleep(350); medio("aviso", 10); poner(n, "aviso", null); tocar("s${Seccion.GRAFICOS.ordinal}".takeIf { x -> d.toques.any { it.second == x } } ?: "mas"); if (d.toques.any { it.second == "volver" }) tocar("s${Seccion.GRAFICOS.ordinal}")
            // Apoyar en un botón y salir afuera no lo aprieta.
            val r = d.toques.first { it.second == "s0" }.first; ev(MotionEvent.ACTION_DOWN, r.centerX(), r.centerY()); ev(MotionEvent.ACTION_MOVE, 40f, h * 0.9f); ev(MotionEvent.ACTION_UP, 40f, h * 0.9f); assertEquals(Seccion.GRAFICOS, sec())
            poner(n, "viaje", Viaje(1, System.currentTimeMillis() - 1_394_000, 1, false).apply { km = 18.4; velMax = 112.0 })
            tocar("grabar"); cuadro("terminar"); tocar("no"); assertNotNull(n.viaje); assertTrue(v.volver()); cuadro(); assertEquals(Seccion.TABLERO, sec()); cuadro("grabando"); assertFalse(v.volver())
            v.cerrar()
        }
    }
}
