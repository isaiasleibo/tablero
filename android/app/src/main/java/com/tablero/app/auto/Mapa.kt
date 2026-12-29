package com.tablero.app.auto

import android.content.Context
import android.graphics.*
import android.util.LruCache
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.*

/**
 * El mapa de Android Auto: cuadraditos de OpenStreetMap dibujados a mano, porque ahí no hay ningún control de
 * mapas. Los que ya se bajaron quedan un mes en el celu. Sin internet se ve el recorrido solo.
 */
class Mapa(ctx: Context) {
    private val carpeta = File(ctx.applicationContext.cacheDir, "mapa").apply { mkdirs() }
    private val memoria = object : LruCache<String, Bitmap>(24 * 1024) { override fun sizeOf(k: String, b: Bitmap) = b.byteCount / 1024 }
    private val pedidos = ConcurrentHashMap<String, Long>()
    private val bajar = Executors.newFixedThreadPool(2) { r -> Thread(r, "mapa").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    private val p = Paint(Paint.FILTER_BITMAP_FLAG)
    private val origen = Rect(); private val destino = RectF()

    // De noche se da vuelta la luz pero no el color: el agua sigue azul y los parques, verdes.
    private val noche = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(-1f, 0f, 0f, 0f, 255f, 0f, -1f, 0f, 0f, 255f, 0f, 0f, -1f, 0f, 255f, 0f, 0f, 0f, 1f, 0f)).apply {
        postConcat(ColorMatrix(floatArrayOf(-0.574f, 1.43f, 0.144f, 0f, 0f, 0.426f, 0.43f, 0.144f, 0f, 0f, 0.426f, 1.43f, -0.856f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)))
        postConcat(ColorMatrix().apply { setSaturation(0.55f) })
        postConcat(ColorMatrix(floatArrayOf(0.8f, 0f, 0f, 0f, 22f, 0f, 0.8f, 0f, 0f, 23f, 0f, 0f, 0.8f, 0f, 27f, 0f, 0f, 0f, 1f, 0f)))
    })
    private val dia = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0.7f) })

    /** Dónde cae cada punto en la pantalla, para dibujar el recorrido encima. */
    class Vista(private val x0: Double, private val y0: Double, private val lado: Double, private val r: RectF) {
        fun x(lon: Double) = (r.centerX() + (mx(lon) - x0) * lado).toFloat()
        fun y(lat: Double) = (r.centerY() + (my(lat) - y0) * lado).toFloat()
    }

    /** Dibuja el mapa donde entren todos los `puntos` (lat, lon), con `margen` alrededor. */
    fun dibujar(k: Canvas, r: RectF, puntos: List<DoubleArray>, margen: Float, oscuro: Boolean): Vista {
        val xs = puntos.map { mx(it[1]) }; val ys = puntos.map { my(it[0]) }
        val dx = max(xs.max() - xs.min(), 1e-9); val dy = max(ys.max() - ys.min(), 1e-9)
        // `lado` es cuánto mide el mundo entero en la pantalla. El tope evita acercarse de más al arrancar.
        val lado = min(min((r.width() - 2 * margen) / dx, (r.height() - 2 * margen) / dy), 256 * 2.0.pow(17.0))
        val x0 = (xs.max() + xs.min()) / 2; val y0 = (ys.max() + ys.min()) / 2
        // Un nivel menos del que tocaría: los nombres de las calles quedan más grandes y se leen en el auto.
        val z = floor(log2(lado / 256) - 0.6).toInt().coerceIn(2, 18)
        val n = 1 shl z; val t = lado / n
        val izq = x0 * n - r.width() / 2 / t; val arr = y0 * n - r.height() / 2 / t
        p.colorFilter = if (oscuro) noche else dia
        for (ty in floor(arr).toInt()..floor(arr + r.height() / t).toInt()) {
            if (ty < 0 || ty >= n) continue
            for (tx in floor(izq).toInt()..floor(izq + r.width() / t).toInt()) {
                destino.set((r.left + (tx - izq) * t).toFloat(), (r.top + (ty - arr) * t).toFloat(), (r.left + (tx + 1 - izq) * t).toFloat() + 0.6f, (r.top + (ty + 1 - arr) * t).toFloat() + 0.6f)
                cuadro(k, z, Math.floorMod(tx, n), ty)
            }
        }
        p.colorFilter = null
        return Vista(x0, y0, lado, r)
    }

    /** Si falta, se pide y mientras tanto se usa un pedazo agrandado de uno más lejano. */
    private fun cuadro(k: Canvas, z: Int, x: Int, y: Int) {
        for (sube in 0..4) {
            val zz = z - sube; if (zz < 0) return
            val b = memoria.get("$zz/${x shr sube}/${y shr sube}")
            if (b == null) { if (sube == 0) pedir(z, x, y); continue }
            val l = b.width shr sube; val m = (1 shl sube) - 1
            origen.set((x and m) * l, (y and m) * l, (x and m) * l + l, (y and m) * l + l)
            k.drawBitmap(b, origen, destino, p); return
        }
    }

    private fun pedir(z: Int, x: Int, y: Int) {
        val c = "$z/$x/$y"; val ahora = System.currentTimeMillis()
        // Si falló, se prueba de nuevo a los 20 segundos y no en cada cuadro.
        if (ahora - (pedidos[c] ?: 0) < 20_000) return
        pedidos[c] = ahora
        bajar.execute {
            val f = File(carpeta, "$z-$x-$y.png")
            runCatching {
                if (!f.exists() || ahora - f.lastModified() > 30L * 86400_000) runCatching { traer(c, f) }.onFailure { if (!f.exists()) throw it }
                BitmapFactory.decodeFile(f.path)?.let { memoria.put(c, it) } ?: f.delete()
            }
            if (pedidos.size > 2000) pedidos.clear()
        }
    }

    private fun traer(c: String, f: File) {
        val u = URL("https://tile.openstreetmap.org/$c.png").openConnection() as HttpURLConnection
        try {
            // OpenStreetMap pide que cada app diga cuál es.
            u.setRequestProperty("User-Agent", "Tablero/1.4 (Android; com.tablero.app)"); u.connectTimeout = 6000; u.readTimeout = 8000
            if (u.responseCode != 200) throw java.io.IOException("Mapa: ${u.responseCode}")
            val t = File(carpeta, f.name + ".tmp"); u.inputStream.use { i -> t.outputStream().use { i.copyTo(it) } }; t.renameTo(f)
        } finally { u.disconnect() }
    }

    fun cerrar() { bajar.shutdownNow() }

    companion object {
        private fun mx(lon: Double) = (lon + 180) / 360
        private fun my(lat: Double): Double { val s = sin(Math.toRadians(lat.coerceIn(-85.0, 85.0))); return 0.5 - ln((1 + s) / (1 - s)) / (4 * PI) }
    }
}
