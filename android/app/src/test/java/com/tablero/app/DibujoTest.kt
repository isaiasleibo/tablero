package com.tablero.app

import android.graphics.*
import androidx.test.core.app.ApplicationProvider
import com.tablero.app.auto.*
import com.tablero.app.nucleo.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.io.File

/** Dibuja cada sección en la pantalla entera y al lado del mapa, con y sin datos. Quedan en build/muestras. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class DibujoTest {
    @Test fun muestras() {
        val c = ApplicationProvider.getApplicationContext<android.app.Application>()
        Nucleo.iniciar(c)
        val dir = File("build/muestras").apply { mkdirs() }
        for (lleno in listOf(false, true)) {
            if (lleno) mapOf(Clave.VELOCIDAD to 118.0, Clave.NIVEL to 9.0,
                Clave.AUTONOMIA to 1042.0, Clave.RUMBO to 222.0, Clave.ALTURA to 4893.0, Clave.PENDIENTE to -12.4, Clave.ODOMETRO to 238432.0).forEach { (k, v) -> Nucleo.datos.poner(k, v, Fuente.AUTO, Datos.SIEMPRE) }
            for ((w, h) in listOf(1760 to 900, 1150 to 995, 780 to 460)) for (s in Seccion.entries) {
                val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                Dibujo(c).apply { conBarra = false }.todo(Canvas(b), w, h, Rect(0, 95, w - 110, h), s, lleno)
                File(dir, "${if (lleno) "con" else "sin"}_${w}_${s.ordinal}.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }
}
