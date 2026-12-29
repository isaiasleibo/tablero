package com.tablero.app

import android.graphics.*
import androidx.test.core.app.ApplicationProvider
import com.tablero.app.auto.*
import com.tablero.app.datos.Auto
import com.tablero.app.nucleo.*
import com.tablero.app.obd.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.File
import kotlin.math.sin

/** Las secciones del auto con un viaje de ejemplo, para mostrarlas. Los botones redondos los pone Android Auto: acá van imitados. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class CapturasTest {
    private fun poner(o: Any, campo: String, v: Any?) = o.javaClass.getDeclaredField(campo).apply { isAccessible = true }.set(o, v)
    private fun leer(o: Any, campo: String) = o.javaClass.getDeclaredField(campo).apply { isAccessible = true }.get(o)

    @Test fun capturas() {
        val c = ApplicationProvider.getApplicationContext<android.app.Application>()
        Nucleo.iniciar(c)
        val n = Nucleo; val dir = File("build/capturas").apply { deleteRecursively(); mkdirs() }
        n.ajustes.obdEquipo = "00:00"; n.ajustes.rango = 600
        // Que no busque un adaptador de verdad ni recalcule: los datos son los de acá.
        // La primera imagen se abre en este hilo: si la abre el del mapa, Robolectric se cierra.
        java.io.File.createTempFile("uno", ".png").let { f -> f.outputStream().use { Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }; android.graphics.BitmapFactory.decodeFile(f.path); f.delete() }
        Thread.sleep(1200); n.h.removeCallbacksAndMessages(null); n.obd.parar(); Thread.sleep(300); n.h.removeCallbacksAndMessages(null)
        org.robolectric.Shadows.shadowOf(c).grantPermissions(*listOf("avisos", "ubicacion", "siempre", "bluetooth", "auto").flatMap { Permisos.de(it).toList() }.toTypedArray())
        org.robolectric.Shadows.shadowOf(c.getSystemService(android.os.PowerManager::class.java)).setIgnoringBatteryOptimizations(c.packageName, true)
        poner(n, "auto", Auto(1, "Rampage", "Ram", "Rampage", 2024, null, "nafta", 55.0, 2.0))
        poner(n.obd, "estado", EstadoObd.CONECTADO)
        mapOf(Clave.VELOCIDAD to 78.0, Clave.LATITUD to 0.0).forEach { (k, v) -> n.datos.poner(k, v, Fuente.AUTO, Datos.SIEMPRE) }
        mapOf(Clave.RPM to 1840.0, Clave.TEMP_MOTOR to 91.0, Clave.TURBO to 0.32, Clave.TEMP_ADMISION to 34.0, Clave.CARGA to 41.0, Clave.VOLTAJE to 14.1, Clave.NIVEL to 63.0, Clave.MAP to 122.0, Clave.ACELERADOR to 24.0, Clave.AVANCE to 18.5)
            .forEach { (k, v) -> n.datos.poner(k, v, Fuente.OBD, Datos.SIEMPRE) }
        mapOf(Clave.CONSUMO_LH to 7.4, Clave.CONSUMO_L100 to 9.5, Clave.AUTONOMIA to 337.0, Clave.PENDIENTE to 2.4).forEach { (k, v) -> n.datos.poner(k, v, Fuente.CALCULO, Datos.SIEMPRE) }
        mapOf(Clave.RUMBO to 312.0, Clave.ALTURA to 438.0).forEach { (k, v) -> n.datos.poner(k, v, Fuente.GPS, Datos.SIEMPRE) }
        val pts = Regex("""\[(-?\d+\.\d+), ?(-?\d+\.\d+)\]""").findAll(File("../../emuladores/ruta.json").readText()).map { doubleArrayOf(it.groupValues[2].toDouble(), it.groupValues[1].toDouble()) }.toList().take(200)
        n.datos.poner(Clave.LATITUD, pts.last()[0], Fuente.AUTO, Datos.SIEMPRE); n.datos.poner(Clave.LATITUD, pts.last()[0], Fuente.GPS, Datos.SIEMPRE); n.datos.poner(Clave.LONGITUD, pts.last()[1], Fuente.AUTO, Datos.SIEMPRE)
        val v = Viaje(1, System.currentTimeMillis() - 1_394_000, 1, false).apply { km = 18.4; segMov = 1190.0; velMax = 112.0; kmObd = 18.4; litrosObd = 1.89; traza = pts; desnivel.restaurar(402.0, 451.0, 86.0, 50.0) }
        poner(n, "viaje", v); poner(n, "promedio", Consumo(10.3, "Este viaje, con el OBD2", false)); poner(n, "instantaneo", Consumo(7.4, "OBD2, presión de admisión", false)); poner(n, "precioLitro", 1890.0); poner(n, "fuenteObd", "OBD2, presión de admisión")
        @Suppress("UNCHECKED_CAST") val s = leer(n, "series") as Map<Clave, ArrayDeque<Double?>>
        for (i in 0 until 900) {
            s[Clave.VELOCIDAD]!!.addLast((62 + 34 * sin(i / 47.0) + 14 * sin(i / 13.0)).coerceAtLeast(0.0)); s[Clave.ALTURA]!!.addLast(425 + 22 * sin(i / 160.0) + 4 * sin(i / 40.0))
            s[Clave.PENDIENTE]!!.addLast(3.2 * sin(i / 60.0) + sin(i / 17.0)); s[Clave.NIVEL]!!.addLast(66 - i / 300.0)
        }
        poner(n, "tomadas", 900L)
        val h0 = System.currentTimeMillis() / 3600_000 * 3600_000; val cs = listOf(Cielo.ALGO, Cielo.NUBLADO, Cielo.LLUVIA, Cielo.TORMENTA, Cielo.ALGO, Cielo.DESPEJADO, Cielo.DESPEJADO)
        poner(Clima, "ultimo", Tiempo(android.os.SystemClock.elapsedRealtime(), 31.1, 32.3, Cielo.ALGO, true, 16.0, 44.0, 50, cs.mapIndexed { i, x -> Hora(h0 + (i + 1) * 3600_000L, 31.0 - i, 10 + i * 20 % 90, x, i < 4) }, listOf(Dia(h0, 32.4, 21.6, 31, Cielo.TORMENTA)), "Open-Meteo"))
        // Los tamaños: al lado del mapa como en el rediseño, pantalla entera, y una pantalla chica.
        for ((w, h, esc) in listOf(Triple(1180, 1000, 1f), Triple(1166, 670, 1f), Triple(1780, 900, 1f), Triple(800, 640, 0.66f))) for (oscuro in listOf(true, false)) for (x in Seccion.entries) for (pag in 0..1) {
            if (pag == 1 && !x.conPartes) continue
            if (!oscuro && (w != 1180 || x.ordinal > 1 && x != Seccion.GRAFICOS)) continue
            val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val k = Canvas(b); val d = Dibujo(c).apply { conBarra = false; pagina = pag.toFloat() }
            fun dibujar() = d.todo(k, w, h, Rect(0, 0, w, h), x, oscuro, dpi = (240 * esc).toInt())
            dibujar(); if (x == Seccion.VIAJE) { Thread.sleep(3500); dibujar(); Thread.sleep(300); dibujar() }
            val p = Paint(Paint.ANTI_ALIAS_FLAG); val pal = Paleta(oscuro)
            fun boton(cx: Float, cy: Float, r: Int, act: Boolean, rojo: Boolean = false) {
                p.color = if (act) pal.acento else pal.linea; k.drawCircle(cx, cy, 47f * esc, p); p.color = if (act) pal.pastilla else pal.tarjeta; k.drawCircle(cx, cy, 44f * esc, p)
                val l = 23 * esc; c.getDrawable(r)!!.mutate().apply { setTint(if (rojo) pal.rojo else if (act) pal.acento else pal.texto); setBounds((cx - l).toInt(), (cy - l).toInt(), (cx + l).toInt(), (cy + l).toInt()); draw(k) }
            }
            if (x.conRango) { val r = w - 227 * esc; val q = android.graphics.RectF(r - 160 * esc, 8 * esc, r, 102 * esc); p.color = pal.linea; k.drawRoundRect(q, 47 * esc, 47 * esc, p); q.inset(3 * esc, 3 * esc); p.color = pal.tarjeta; k.drawRoundRect(q, 44 * esc, 44 * esc, p); p.color = pal.texto; p.textSize = 38 * esc; p.textAlign = Paint.Align.CENTER; k.drawText(n.textoRango(), q.centerX(), q.centerY() + 13 * esc, p) }
            boton(w - 172 * esc, 55 * esc, R.drawable.ic_detener, false, true); boton(w - 60 * esc, 55 * esc, if (x.alCostado) R.drawable.ic_secciones else R.drawable.ic_secciones_lleno, !x.alCostado)
            Seccion.entries.filter { it.alCostado }.forEachIndexed { i, s -> boton(w - 60 * esc, h - (60 + (3 - i) * 112) * esc, if (s == x) s.lleno else s.icono, s == x) }
            File(dir, "${w}_${if (oscuro) "n" else "d"}_${x.ordinal}$pag.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        // La lista de Motor con los valores más largos de cada dato: nada se tiene que tocar.
        val largos = mapOf(Clave.ODOMETRO to 118433.0, Clave.BAROMETRO to 101.3, Clave.KM_BORRADO to 16120.0, Clave.KM_FALLA to 16120.0, Clave.CARGA_ABS to 100.0, Clave.CAUDAL to 24.55, Clave.CAUDAL_MASA to 12.55, Clave.MAF to 124.5, Clave.TEMP_CATALIZADOR to 812.0, Clave.PRESION_RIEL to 2000.0, Clave.PAR_MAXIMO to 400.0, Clave.TEMP_AFUERA to -12.0,
            Clave.RPM to 6500.0, Clave.TEMP_MOTOR to 118.0, Clave.CARGA to 100.0, Clave.ACELERADOR to 100.0, Clave.MAP to 230.0, Clave.TEMP_ADMISION to 104.0, Clave.AVANCE to -14.5, Clave.VOLTAJE to 14.8, Clave.AJUSTE_CORTO to -12.5, Clave.AJUSTE_LARGO to -12.5, Clave.TIEMPO_MOTOR to 12345.0, Clave.CONSUMO_LH to 24.5)
        n.datos.borrar(Fuente.OBD); n.datos.borrar(Fuente.CALCULO); largos.forEach { (q, x) -> n.datos.poner(q, x, Fuente.OBD, Datos.SIEMPRE) }
        for (k in 0..1) {
            val b = Bitmap.createBitmap(1180, 1000, Bitmap.Config.ARGB_8888); Dibujo(c).apply { conBarra = false; pagina = k + 1f }.todo(Canvas(b), 1180, 1000, Rect(0, 0, 1180, 1000), Seccion.MOTOR, true, dpi = 240)
            File(dir, "largos_$k.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        // Sin OBD2: tiene que avisarlo en Inicio y en Estado, sin tapar nada.
        poner(n.obd, "estado", EstadoObd.DESCONECTADO)
        for ((i, x) in listOf(Triple(1180, 1000, Seccion.TABLERO), Triple(1780, 900, Seccion.TABLERO), Triple(1180, 1000, Seccion.ESTADO)).withIndex()) {
            if (i == 2) n.ajustes.obdEquipo = null
            val b = Bitmap.createBitmap(x.first, x.second, Bitmap.Config.ARGB_8888); Dibujo(c).apply { conBarra = false }.todo(Canvas(b), x.first, x.second, Rect(0, 0, x.first, x.second), x.third, true, dpi = 240)
            File(dir, "sinobd_$i.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
