package com.tablero.app.obd

import android.os.SystemClock
import com.tablero.app.nucleo.Clave
import com.tablero.app.nucleo.Datos
import com.tablero.app.nucleo.Fuente
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Un ELM327 de mentira adentro de la app, para los emuladores. El motor sale de la velocidad que manda el
 * emulador, así todo coincide sin cables ni `adb`. Es un 2.0 turbo naftero de unos 1900 kg.
 */
class Simulador(private val datos: Datos, private val enchufado: () -> Boolean) : Enlace {
    private var t = SystemClock.elapsedRealtime(); private val inicio = t
    private var v = 0.0; private var acel = 0.0
    private var rpm = 780.0; private var kw = 0.0; private var lh = 1.1; private var map = 34.0
    private var agua = 62.0; private var aceite = 48.0

    private fun paso() {
        val ahora = SystemClock.elapsedRealtime(); val dt = (ahora - t) / 1000.0
        if (dt < 0.2) return
        t = ahora
        val nueva = (datos.leer(Clave.VELOCIDAD, Fuente.AUTO)?.valor ?: 0.0) / 3.6
        // El emulador manda una velocidad por segundo: sin suavizar, la aceleración iría a saltos.
        acel += ((nueva - v) / dt - acel) * min(1.0, dt); v = nueva
        val pend = (datos.valor(Clave.PENDIENTE) ?: 0.0) / 100
        val f = 1900 * acel + 1900 * 9.81 * (pend + if (v > 0.1) 0.012 else 0.0) + 0.5 * 1.2 * 1.15 * v * v
        kw = f * v / 1000 / 0.85
        val corte = kw < -1 && v > 6
        lh = if (corte) 0.0 else 1.1 + max(0.0, kw) * 3600 / (32200 * 0.30)
        val kmh = v * 3.6
        val r = if (kmh < 6) 780 + Random.nextDouble(-12.0, 12.0) + kmh * 60
            else max(1050.0, listOf(118.0, 72.0, 48.0, 36.0, 28.0, 23.0, 19.5, 17.0).map { it * kmh }.firstOrNull { it < 2300 + max(0.0, kw) * 28 } ?: (kmh * 17))
        rpm += (r - rpm) * min(1.0, dt * 1.5)
        map = if (corte) 24.0 else (30 + max(0.0, kw) * 1350 / max(rpm, 700.0)).coerceIn(24.0, 230.0)
        agua += (91 - agua) * min(1.0, dt / 150); aceite += (96 - aceite) * min(1.0, dt / 260)
    }

    private fun hex(x: Double, bytes: Int) = "%0${bytes * 2}X".format(Math.round(x).coerceIn(0L, (1L shl (8 * bytes)) - 1))
    private val pids: Map<Int, () -> String> = mapOf(
        0x03 to { hex(512.0, 2) }, 0x04 to { hex(min(100.0, 18 + max(0.0, kw) * 1.1) * 2.55, 1) }, 0x05 to { hex(agua + 40, 1) }, 0x06 to { hex(129.0, 1) }, 0x07 to { hex(131.0, 1) },
        0x0B to { hex(map, 1) }, 0x0C to { hex(rpm * 4, 2) }, 0x0D to { hex(v * 3.6, 1) }, 0x0E to { hex(156.0, 1) }, 0x0F to { hex(72.0, 1) },
        0x10 to { hex((if (lh > 0) lh * 14.1 * 745 / 3600 else 3.0) * 100, 2) }, 0x11 to { hex(min(100.0, 14 + max(0.0, kw)) * 2.55, 1) },
        0x1F to { hex((t - inicio) / 1000.0, 2) }, 0x21 to { hex(0.0, 2) }, 0x23 to { hex(9000.0, 2) }, 0x31 to { hex(6120.0, 2) }, 0x33 to { hex(100.0, 1) }, 0x3C to { hex(4700.0, 2) },
        0x42 to { hex(14100 + Random.nextDouble(-60.0, 60.0), 2) }, 0x44 to { hex((if (lh == 0.0) 1.99 else 1.0) * 32768, 2) }, 0x46 to { hex(67.0, 1) }, 0x51 to { hex(1.0, 1) }, 0x5C to { hex(aceite + 40, 1) },
    )
    private fun mascara(base: Int): String {
        var m = 0L
        for (p in pids.keys) if (p > base && p <= base + 32) m = m or (1L shl (32 - (p - base)))
        if (pids.keys.any { it > base + 32 }) m = m or 1L
        return "%08X".format(m)
    }

    override fun pedir(comando: String, espera: Long): String {
        if (!enchufado()) throw IOException("Se desenchufó el adaptador simulado")
        Thread.sleep(20) // lo que tarda uno de verdad
        paso()
        return when {
            comando == "ATZ" -> "ELM327 v1.5"
            comando == "ATDP" -> "AUTO, ISO 15765-4 (CAN 11/500)"
            comando == "0902" -> "014\r0:49020153494D\r1:554C41444F5441\r2:424C45524F3031"
            comando.startsWith("AT") -> "OK"
            else -> { val p = comando.substring(2).toInt(16); if (p % 32 == 0) "41%02X".format(p) + mascara(p) else pids[p]?.let { "41%02X".format(p) + it() } ?: "NO DATA" }
        }
    }
    override fun close() {}
}
