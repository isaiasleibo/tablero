package com.tablero.app

import com.tablero.app.nucleo.*
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.*

class LugaresTest {
    /** Una lectura mala suelta se descarta; una primera mala, no se lleva puesto el viaje entero. */
    @Test fun lugares() {
        val d = { a: Double, b: Double, c: Double, e: Double -> hypot(Math.toRadians(e - b) * cos(Math.toRadians((a + c) / 2)), Math.toRadians(c - a)) * 6_371_000 }; val q = Lugares.Que.entries
        val l = Lugares(d); fun ir(i: Int, la: Double, lo: Double) = l.ver(la + i * 0.0002, lo, i * 1000L)
        assertEquals(q[0], ir(0, -31.4, -64.2)); val r = (1..12).map { ir(it, -34.6, -58.4) }
        assertEquals(List(7) { q[1] }, r.take(7)); assertEquals(q[2], r[7]); assertEquals(List(4) { q[0] }, r.drop(8))
        assertEquals(q[1], ir(13, -31.4, -64.2)); assertEquals(q[0], ir(14, -34.6, -58.4))
    }

    /** Diez minutos en un lugar son una parada; un semáforo, el tránsito lento o el rato antes de salir, no. */
    @Test fun paradas() {
        val r = java.util.Random(4); var t = 0L; var la = -31.4; val l = ArrayList<com.tablero.app.datos.Punto>()
        fun p(vel: Double, lat: Double = la) { l += com.tablero.app.datos.Punto(t, lat, -64.2, vel, null, null, null, null) }
        fun andar(min: Int, kmh: Double = 50.0) = repeat(min * 60) { t += 1000; la += kmh / 3.6 / 111_195; p(kmh) }
        fun quieto(min: Int) = repeat(min * 6) { t += 10_000; p(0.0, la + r.nextGaussian() * 0.0001) }
        quieto(12); andar(5); quieto(4); andar(5); val a = t; quieto(25); val b = t; andar(5); andar(12, 6.0); andar(2); t += 15 * 60_000; andar(3); quieto(20)
        val x = Paradas.de(l); assertEquals(2, x.size); assertEquals(a.toDouble(), x[0].desde.toDouble(), 30_000.0); assertEquals(b.toDouble(), x[0].hasta.toDouble(), 30_000.0)
        assertEquals(2, Paradas.leer(Paradas.texto(x)).size); assertEquals(x[1].hasta, Paradas.leer(Paradas.texto(x))[1].hasta); assertEquals(0, Paradas.leer("").size); assertEquals(0, Paradas.de(emptyList()).size)
    }
}
