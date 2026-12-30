package com.tablero.app.auto

import android.content.Context
import android.os.SystemClock
import android.graphics.*
import com.tablero.app.R
import com.tablero.app.nucleo.*
import com.tablero.app.obd.EstadoObd
import com.tablero.app.obd.Pids
import kotlin.math.*

enum class Seccion(val nombre: String, val icono: Int) {
    TABLERO("Inicio", R.drawable.ic_casa), ALTIMETRO("Altura", R.drawable.ic_altimetro), BRUJULA("Brújula", R.drawable.ic_brujula), VIAJE("Viaje", R.drawable.ic_viaje),
    GRAFICOS("Gráficos", R.drawable.ic_graficos), CONSUMO("Consumo", R.drawable.ic_consumo), MOTOR("Motor", R.drawable.ic_motor), ESTADO("Estado", R.drawable.ic_estado), CLIMA("Clima", R.drawable.ic_solnube);

    /** Las que tienen botón propio; las otras están en «Más». */
    val alCostado get() = ordinal < 4

    /** Relleno, para cuando es la que se está viendo. Sólo lo tienen las del costado. */
    val lleno get() = when (this) { TABLERO -> R.drawable.ic_casa_lleno; ALTIMETRO -> R.drawable.ic_altimetro_lleno; BRUJULA -> R.drawable.ic_brujula_lleno; VIAJE -> R.drawable.ic_viaje_lleno; else -> icono }

    /** Tiene gráficos con tiempo ajustable. */
    val conRango get() = this == GRAFICOS || this == ALTIMETRO
    /** Lleva un botón más arriba: el tiempo de los gráficos, o actualizar el clima. */
    val conBoton get() = conRango || this == CLIMA
    /** Tiene dos partes que se pasan deslizando. */
    val conPartes get() = this == MOTOR
}

/** Los colores del auto. El turquesa y los de cada dato combinan con `src/estilos.css`. */
class Paleta(val oscuro: Boolean) {
    private fun c(o: Long, cl: Long, si: Boolean) = (if (si) o else cl).toInt()
    val fondo = c(0xFF141519, 0xFFEFF1F5, oscuro); val tarjeta = c(0xFF212227, 0xFFFFFFFF, oscuro); val relleno = c(0xFF2A2C33, 0xFFE1E5EB, oscuro)
    val linea = c(0xFF3A3C44, 0xFFDFE4EA, oscuro)
    val texto = c(0xFFEEF1F6, 0xFF10141A, oscuro); val texto2 = c(0xFFAEB5C4, 0xFF3D4550, oscuro); val tenue = c(0xFF969DAB, 0xFF656E7B, oscuro)
    val acento = c(0xFF2EC4D6, 0xFF0B7F93, oscuro); val rojo = c(0xFFFF6B62, 0xFFC62828, oscuro); val verde = c(0xFF3FCB66, 0xFF13924F, oscuro)
    val naranja = c(0xFFFFB03B, 0xFFA86400, oscuro); val violeta = c(0xFFA896FF, 0xFF6350D8, oscuro); val azul = c(0xFF4AA3FF, 0xFF1769C9, oscuro)
    val pastilla = c(0xFF1B3A40, 0xFFD3EAEE, oscuro); val apagado = c(0xFF5A5E6A, 0xFFB4BCC8, oscuro)
    val pista = c(0xFF33353C, 0xFFE1E5EB, oscuro); val zonaRoja = c(0xFF7A3A38, 0xFFF0B8B4, oscuro); val marca = c(0xFF8A909E, 0xFF8A93A0, oscuro); val sin = c(0xFF6B707D, 0xFF9AA3AF, oscuro)
}

/** Dibuja cualquier sección en cualquier tamaño: pantalla entera, o al lado del mapa. */
class Dibujo(private val ctx: Context) {
    private val inter = HashMap<Int, Typeface>()
    private fun inter(peso: Int) = inter.getOrPut(peso) {
        runCatching { Typeface.Builder(ctx.assets, "inter.ttf").setFontVariationSettings("'wght' $peso").build() }.getOrNull() ?: Typeface.DEFAULT
    }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG); private val tx = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private var c = Paleta(true)
    private var u = 1f
    private lateinit var k: Canvas
    private val d get() = Nucleo.datos
    @Volatile private var pestanas: List<RectF> = emptyList()
    private val iconos = HashMap<Int, android.graphics.drawable.Drawable?>()
    private val mapa = Mapa(ctx)
    /** Si hace falta dibujar la barra de secciones, porque no van como botones de Android Auto. */
    @Volatile var conBarra = true
    fun cerrar() = mapa.cerrar()
    /** Cuánto lleva entrando la sección, de 0 a 1: los arcos y las barras se llenan y las curvas se dibujan. Sólo la táctil lo mueve. */
    var entra = 1f
    // Preguntar los permisos cuesta: con cada tanto alcanza.
    private var faltan: List<Pair<String, String>> = emptyList(); private var tFaltan = 0L

    fun tocada(x: Float, y: Float): Int? = pestanas.indexOfFirst { it.contains(x, y) }.takeIf { it >= 0 }

    /* ---------- piezas ---------- */

    private fun letra(color: Int, tam: Float, peso: Int = 400, al: Paint.Align = Paint.Align.LEFT) {
        tx.typeface = inter(peso); tx.fontFeatureSettings = "tnum"
        tx.color = color; tx.textSize = tam * u; tx.textAlign = al; tx.letterSpacing = if (tam > 60) -0.035f else 0f
    }
    /** Achica la letra hasta que entre. */
    private fun texto(t: String, x: Float, y: Float, max: Float = Float.MAX_VALUE) {
        val w = tx.measureText(t); val s = tx.textSize
        if (w > max) tx.textSize = s * max / w
        k.drawText(t, x, y, tx); tx.textSize = s
    }
    private fun caja(r: RectF, color: Int = c.tarjeta, radio: Float = 28f) { p.style = Paint.Style.FILL; p.color = color; k.drawRoundRect(r, radio * u, radio * u, p) }
    private fun suave(color: Int, a: Int = 0x2E) = (color and 0xFFFFFF) or (a shl 24)

    fun num(v: Double?, dec: Int = 0): String {
        if (v == null) return "--"
        val s = String.format(java.util.Locale.US, "%.${dec}f", v)
        val z = if (s.trimStart('-').all { it == '0' || it == '.' }) s.trimStart('-') else s
        val (e, f) = z.split('.').let { it[0] to it.getOrNull(1) }
        val miles = if (e.length > 4) e.reversed().chunked(3).joinToString(".").reversed() else e
        return (if (f == null) miles else "$miles,$f").replace('-', '−')
    }
    private fun de(q: Clave) = num(d.valor(q), q.decimales)

    /** Dónde apoya la letra en un renglón de alto `alto` que empieza en `y`, igual que en el diseño. */
    private fun base(y: Float, alto: Float, tam: Float) = (y + (alto - 1.21f * tam) / 2 + 0.969f * tam) * u

    /** Un número con su unidad al lado, apoyados en el mismo renglón. Devuelve el ancho que ocupó. `x` es la izquierda, o la derecha si va alineado ahí. */
    private fun dato(x: Float, y: Float, valor: String, unidad: String, tam: Float, tamU: Float, hueco: Float, color: Int = c.texto, max: Float = Float.MAX_VALUE, derecha: Boolean = false): Float {
        letra(c.texto2, tamU, 600); val an = if (unidad.isEmpty()) 0f else tx.measureText(unidad) + hueco * u
        letra(if (valor == "--") c.tenue else color, tam, 700); val w = min(tx.measureText(valor), max - an)
        val x0 = if (derecha) x - w - an else x
        texto(valor, x0, y, max - an)
        if (unidad.isNotEmpty()) { letra(c.texto2, tamU, 600); texto(unidad, x0 + w + hueco * u, y) }
        return w + an
    }
    private fun rotulo(t: String, x: Float, y: Float, tam: Float, color: Int = c.texto2, max: Float = Float.MAX_VALUE, derecha: Boolean = false) {
        letra(color, tam, 600, if (derecha) Paint.Align.RIGHT else Paint.Align.LEFT); texto(t, x, y, max)
    }
    private fun barra(r: RectF, f: Double, color: Int, rojoDesde: Double? = null) {
        val o = r.height() / 2 / u
        caja(r, c.linea, o)
        if (rojoDesde != null) { k.save(); k.clipRect(r.left + r.width() * rojoDesde.toFloat(), r.top, r.right, r.bottom); caja(r, c.zonaRoja, o); k.restore() }
        if (f > 0) caja(RectF(r.left, r.top, r.left + max(r.height(), r.width() * f.coerceAtMost(1.0).toFloat() * entra), r.bottom), color, o)
    }
    private fun columnas(r: RectF, n: Int, margen: Float, f: (Int, Float, Float) -> Unit) {
        val w = (r.width() - (2 * margen + 16 * (n - 1)) * u) / n
        for (i in 0 until n) f(i, r.left + margen * u + i * (w + 16 * u), w)
    }

    /** Una curva. Donde faltó el dato queda el hueco: no se une con una línea inventada. */
    private fun curva(r: RectF, s: List<Double?>, n: Int, color: Int, desde: Double, hasta: Double, relleno: Boolean = true) {
        if (s.isEmpty() || hasta <= desde) return
        val dx = r.width() / (n - 1); val x0 = r.right - (s.size - 1) * dx
        fun y(v: Double) = r.bottom - ((v - desde) / (hasta - desde)).coerceIn(0.0, 1.0).toFloat() * r.height()
        if (entra < 1f) { k.save(); k.clipRect(r.left - 8 * u, r.top - 20 * u, r.left + r.width() * entra, r.bottom + 20 * u) }
        var i = 0
        while (i < s.size) {
            if (s[i] == null) { i++; continue }
            val ini = i; val cam = Path()
            while (i < s.size && s[i] != null) { val x = x0 + i * dx; if (i == ini) cam.moveTo(x, y(s[i]!!)) else cam.lineTo(x, y(s[i]!!)); i++ }
            if (relleno) {
                val f = Path(cam); f.lineTo(x0 + (i - 1) * dx, r.bottom); f.lineTo(x0 + ini * dx, r.bottom); f.close()
                p.style = Paint.Style.FILL; p.color = suave(color, 0x29); k.drawPath(f, p)
            }
            p.style = Paint.Style.STROKE; p.strokeWidth = 7f * u; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND; p.color = color
            k.drawPath(cam, p); p.style = Paint.Style.FILL
        }
        if (entra < 1f) k.restore()
    }

    /** Tres marcas redondas que abarquen lo medido: 0, 60, 120; o 400, 430, 460. */
    private fun escala(q: Clave, v: List<Double>): Pair<Double, Double> = when (q) {
        Clave.NIVEL -> 0.0 to 100.0
        Clave.VELOCIDAD -> 0.0 to (listOf(60.0, 120.0, 180.0, 240.0).firstOrNull { it >= (v.maxOrNull() ?: 0.0) } ?: 300.0)
        Clave.PENDIENTE -> { val m = v.maxOfOrNull { abs(it) } ?: 0.0; val t = listOf(5.0, 10.0, 20.0, 30.0).firstOrNull { it >= m } ?: 40.0; -t to t }
        else -> {
            val lo = floor((v.minOrNull() ?: 0.0) / 10) * 10; val mx = v.maxOrNull() ?: 0.0
            // Una zona llana no se dibuja como una montaña.
            lo to lo + 2 * (listOf(10, 20, 30, 40, 50, 100, 150, 200, 300, 500, 1000).filter { q != Clave.ALTURA || it >= 30 }.firstOrNull { lo + 2 * it >= mx } ?: 2000)
        }
    }

    /** Un gráfico a todo el ancho. Las medidas son las del rediseño, en una pantalla de 1180 × 1000. */
    private val destinos = mapOf(Clave.VELOCIDAD to Seccion.TABLERO, Clave.ALTURA to Seccion.ALTIMETRO, Clave.PENDIENTE to Seccion.ALTIMETRO, Clave.NIVEL to Seccion.CONSUMO)
    private val dibujos = mapOf(Clave.VELOCIDAD to R.drawable.ic_tablero, Clave.ALTURA to R.drawable.ic_altimetro, Clave.PENDIENTE to R.drawable.ic_pendiente, Clave.NIVEL to R.drawable.ic_consumo)
    private val NOMBRES = mapOf(Clave.VELOCIDAD to "Velocidad", Clave.ALTURA to "Altura", Clave.PENDIENTE to "Pendiente", Clave.NIVEL to "Combustible"); private val CRECE = 300L

    private val colores get() = mapOf(Clave.VELOCIDAD to c.acento, Clave.ALTURA to c.verde, Clave.PENDIENTE to c.naranja, Clave.NIVEL to c.violeta)

    /** El gráfico grande; los demás van abajo, en fila. */
    @Volatile var principal = Clave.VELOCIDAD; private set
    private var tPrincipal = 0L; private var salio: RectF? = null
    /** El que se eligió crece desde su lugar en la fila. */
    val creciendo get() = SystemClock.uptimeMillis() - tPrincipal < CRECE
    /** Se tocó una tarjeta de Gráficos, o una de otra sección que lleva a uno: `n` es su orden en [Nucleo.GRAFICABLES]. */
    fun elegir(n: Int, desde: RectF?) { val q = Nucleo.GRAFICABLES.getOrNull(n) ?: return; if (q == principal) return; principal = q; salio = desde?.let(::RectF); tPrincipal = if (desde == null) 0L else SystemClock.uptimeMillis() }

    private fun graficos(r: RectF, ancha: Boolean) {
        val otros = Nucleo.GRAFICABLES.filter { it != principal }; val h = r.height() * if (ancha) 0.33f else 0.27f; val w = (r.width() - g * (otros.size - 1)) / otros.size
        otros.forEachIndexed { i, q -> val z = RectF(r.left + i * (w + g), r.bottom - h, r.left + i * (w + g) + w, r.bottom); graficoChico(z, q); lleva(z, Seccion.GRAFICOS, Nucleo.GRAFICABLES.indexOf(q)) }
        val a = RectF(r.left, r.top, r.right, r.bottom - h - g); val f = suave((SystemClock.uptimeMillis() - tPrincipal) / CRECE.toFloat()); val o = salio
        if (o != null && f < 1f) a.set(o.left + (a.left - o.left) * f, o.top + (a.top - o.top) * f, o.right + (a.right - o.right) * f, o.bottom + (a.bottom - o.bottom) * f)
        caja(a); destinos[principal]?.let { lleva(a, it) }
        val color = colores.getValue(principal); val v = d.valor(principal); val chico = a.height() < 200 * u
        icono(dibujos.getValue(principal), a.left + 66 * u, a.top + 66 * u, 76 * u, color)
        if (a.width() > 700 * u) rotulo(NOMBRES.getValue(principal), a.left + 124 * u, a.top + 81 * u, 44f, max = a.width() * 0.4f)
        dato(a.right - 32 * u, a.top + 100 * u, num(v, principal.decimales), principal.unidad, 104f, 44f, 10f, color, a.width() * 0.55f, derecha = true)
        if (!chico) ejes(RectF(a.left + 22 * u, a.top + 128 * u, a.right - 30 * u, a.bottom - 16 * u), principal, color, 40f)
    }
    /** Uno de la fila: su ícono, el número y la curva de fondo, sin marcas. */
    private fun graficoChico(r: RectF, q: Clave) {
        caja(r); val color = colores.getValue(q); val v = d.valor(q); val s = Nucleo.serie(q); val (lo, hi) = escala(q, s.filterNotNull())
        curva(RectF(r.left + 22 * u, r.top + 104 * u, r.right - 22 * u, r.bottom - 18 * u), s, s.size, suave(color, 0xB0), lo, hi)
        icono(dibujos.getValue(q), r.left + 50 * u, r.top + 54 * u, 58 * u, color); dato(r.right - 22 * u, r.top + 76 * u, num(v, q.decimales), q.unidad, 72f, 34f, 7f, if (v == null) c.tenue else c.texto, r.width() - 110 * u, derecha = true)
    }

    /** La curva con sus tres marcas al costado. */
    private fun ejes(r: RectF, q: Clave, color: Int, tam: Float = 36f) {
        val z = RectF(r.left + tam * 2.75f * u, r.top + 16 * u, r.right, r.bottom - 16 * u)
        if (z.height() < 20 * u) return
        val s = Nucleo.serie(q); val (lo, hi) = escala(q, s.filterNotNull())
        for (i in 0..2) {
            val y = z.top + z.height() * i / 2
            p.color = c.linea; p.strokeWidth = 2f * u; k.drawLine(z.left, y, z.right, y, p)
            letra(c.texto2, tam, 600, Paint.Align.RIGHT); texto(num(hi - (hi - lo) * i / 2), r.left + tam * 2.4f * u, y + tam * 0.35f * u, tam * 2.45f * u)
        }
        curva(z, s, s.size, color, lo, hi)
    }

    /* ---------- lo que se puede tocar del dibujo ---------- */

    /** Una tarjeta que lleva a otra sección, y a qué parte si tiene varias. */
    class Zona(val r: RectF, val a: Seccion, val parte: Int)
    @Volatile private var zonas: List<Zona> = emptyList(); private var zonasNuevas = ArrayList<Zona>()
    fun zona(x: Float, y: Float): Zona? = zonas.firstOrNull { it.r.contains(x, y) }
    /** La que se está apretando: se dibuja encendida. */
    @Volatile var brillo: Zona? = null
    private fun lleva(r: RectF, a: Seccion, parte: Int = 0) { zonasNuevas += Zona(RectF(r), a, parte) }
    private fun encender() { val z = brillo ?: return; caja(z.r, 0x30FFFFFF); p.style = Paint.Style.STROKE; p.strokeWidth = 5 * u; p.color = c.acento; k.drawRoundRect(z.r, 28 * u, 28 * u, p); p.style = Paint.Style.FILL }

    /* ---------- los botones y las capas de la interfaz táctil ---------- */

    /** Lo que se puede tocar en el último cuadro, de arriba para abajo. */
    @Volatile var toques: List<Pair<RectF, String>> = emptyList(); private set
    private fun icono(r: Int, x: Float, y: Float, tam: Float, color: Int) = iconos.getOrPut(r) { ctx.getDrawable(r)?.mutate() }?.run { setTint(color); setBounds((x - tam / 2).toInt(), (y - tam / 2).toInt(), (x + tam / 2).toInt(), (y + tam / 2).toInt()); draw(k) }

    /** Los mismos botones que pone Android Auto, en el mismo lugar pero con aire contra el borde, y con el activo marcado. */
    fun botones(canvas: Canvas, w: Int, a: Int, s: Seccion, oscuro: Boolean, dpi: Int, apretado: String?) {
        k = canvas; c = Paleta(oscuro); val e = dpi / 240f; u = e; val l = ArrayList<Pair<RectF, String>>()
        fun redondo(x: Float, y: Float, id: String, r: Int, activo: Boolean, color: Int = if (activo) c.acento else c.texto) {
            val ap = id == apretado
            p.style = Paint.Style.FILL; p.color = if (activo || ap) c.acento else c.linea; k.drawCircle(x, y, 47 * e, p); p.color = if (activo || ap) c.pastilla else c.tarjeta; k.drawCircle(x, y, 44 * e, p)
            icono(r, x, y, 46 * e, color); l += RectF(x - 56 * e, y - 56 * e, x + 56 * e, y + 56 * e) to id
        }
        val x = w - 68 * e; val y = 60 * e
        redondo(x, y, "mas", if (s.alCostado) R.drawable.ic_secciones else R.drawable.ic_secciones_lleno, !s.alCostado)
        val graba = Nucleo.viaje != null; redondo(x - 112 * e, y, "grabar", if (graba) R.drawable.ic_detener else R.drawable.ic_grabar, false, c.rojo)
        if (s.conRango) {
            val t = Nucleo.textoRango(); val q = RectF(x - 330 * e, y - 47 * e, x - 170 * e, y + 47 * e)
            caja(q, if (apretado == "rango") c.acento else c.linea, 47f); q.inset(3 * e, 3 * e); caja(q, if (apretado == "rango") c.pastilla else c.tarjeta, 44f)
            letra(c.texto, 36f, 600, Paint.Align.CENTER); texto(t, q.centerX(), q.centerY() + 13 * e, q.width() - 20 * e); q.inset(-9 * e, -9 * e); l += q to "rango"
        }
        if (s == Seccion.CLIMA) redondo(x - 224 * e, y, "clima", R.drawable.ic_actualizar, Clima.pidiendo)
        val lados = Seccion.entries.filter { it.alCostado }; val paso = min(114 * e, (a - 130 * e) / lados.size)
        lados.forEachIndexed { i, q -> redondo(x, a - 68 * e - (lados.lastIndex - i) * paso, "s${q.ordinal}", if (q == s) q.lleno else q.icono, q == s) }
        toques = l
    }

    private fun suave(x: Float) = x.coerceIn(0f, 1f).let { 1 - (1 - it) * (1 - it) * (1 - it) }

    /**
     * «Más», encima de todo: las secciones sin botón propio, con su resumen. Con [f] menor que 1 está entrando (o saliendo):
     * el fondo tapa lo de atrás y las filas suben una por una. [toca] en falso: se está yendo, y ya no se puede tocar.
     */
    fun mas(canvas: Canvas, w: Int, a: Int, oscuro: Boolean, dpi: Int, apretado: String?, f: Float = 1f, toca: Boolean = true) {
        k = canvas; c = Paleta(oscuro); u = min(dpi / 240f, min(w / 1000f, a / 860f)); val l = ArrayList<Pair<RectF, String>>()
        k.drawColor((c.fondo and 0xFFFFFF) or ((255 * suave(f * 2.2f)).toInt() shl 24))
        fun fila(n: Int, r: RectF, dibujar: () -> Unit) {
            val q = if (f >= 1f) 1f else suave((f - n * 0.11f) / 0.5f); if (q <= 0f) return
            if (q >= 1f) return dibujar()
            val s = k.saveLayerAlpha(r.left - 4, r.top - 4, r.right + 4, r.bottom + 90 * u, (255 * q).toInt()); k.translate(0f, (1 - q) * 80 * u); dibujar(); k.restoreToCount(s)
        }
        val y0 = 132 * u
        fila(0, RectF(0f, 0f, w.toFloat(), y0)) {
            val cab = RectF(20 * u, 14 * u, 120 * u, 114 * u); if (apretado == "volver") caja(cab, c.relleno, 50f)
            icono(R.drawable.ic_atras, cab.centerX(), cab.centerY(), 56 * u, c.texto); letra(c.texto, 52f, 700); texto("Más", 146 * u, cab.centerY() + 19 * u)
        }
        val van = Seccion.entries.filter { !it.alCostado }; val h = (a - y0 - 26 * u - g * (van.size - 1)) / van.size
        van.forEachIndexed { i, s ->
            val r = RectF(26 * u, y0 + i * (h + g), w - 26 * u, y0 + i * (h + g) + h); l += r to "s${s.ordinal}"
            fila(i + 1, r) {
                caja(r, if (apretado == "s${s.ordinal}") c.relleno else c.tarjeta)
                icono(s.icono, r.left + 78 * u, r.centerY(), 68 * u, c.acento); rotulo(s.nombre, r.left + 150 * u, r.centerY() - 8 * u, 46f, c.texto, r.width() - 240 * u); rotulo(resumen(s), r.left + 150 * u, r.centerY() + 44 * u, 34f, max = r.width() - 240 * u)
                icono(R.drawable.ic_despues, r.right - 52 * u, r.centerY(), 44 * u, c.texto2)
            }
        }
        if (toca) toques = l + (RectF(0f, 0f, w.toFloat(), y0 - 4 * u) to "volver")
    }

    /** La fila tocada en «Más» crece hasta ocupar la pantalla, y adentro aparece la sección. */
    fun abrirse(canvas: Canvas, w: Int, a: Int, fila: RectF, f: Float, oscuro: Boolean, seccion: () -> Unit) {
        val q = suave(f); val r = RectF(fila.left * (1 - q), fila.top * (1 - q), fila.right + (w - fila.right) * q, fila.bottom + (a - fila.bottom) * q); val radio = 28 * u * (1 - q)
        k = canvas; c = Paleta(oscuro); val s = k.save(); k.clipPath(Path().apply { addRoundRect(r, radio, radio, Path.Direction.CW) }); k.drawColor(c.tarjeta)
        val n = k.saveLayerAlpha(null, (255 * suave(f * 1.5f - 0.15f)).toInt()); seccion(); canvas.restoreToCount(n); canvas.restoreToCount(s)
    }

    /** Lo que avisa la app: baja desde arriba. [f] va de 0, afuera, a 1. */
    fun aviso(canvas: Canvas, w: Int, dpi: Int, oscuro: Boolean, t: String, f: Float) {
        k = canvas; c = Paleta(oscuro); u = dpi / 240f; letra(c.texto, 40f, 600, Paint.Align.CENTER); val an = min(tx.measureText(t) + 80 * u, w - 60 * u); val y = -110 * u + 128 * u * suave(f)
        val r = RectF((w - an) / 2, y, (w + an) / 2, y + 92 * u); r.inset(-3 * u, -3 * u); caja(r, c.linea, 49f); r.inset(3 * u, 3 * u); caja(r, c.relleno, 46f); letra(c.texto, 40f, 600, Paint.Align.CENTER); texto(t, r.centerX(), r.centerY() + 14 * u, an - 56 * u)
    }

    /** Una pregunta, o un cartel si no hay botones. */
    fun cartel(canvas: Canvas, w: Int, a: Int, oscuro: Boolean, dpi: Int, titulo: String, detalle: String, si: String?, no: String?, apretado: String?, f: Float = 1f, toca: Boolean = true) {
        k = canvas; c = Paleta(oscuro); u = min(dpi / 240f, min(w / 1000f, a / 700f))
        val q = suave(f); if (si != null) k.drawColor((0xB0 * q).toInt() shl 24) else k.drawColor(c.fondo)
        // Entra agrandándose apenas, desde el centro.
        val n = if (q < 1f) k.saveLayerAlpha(null, (255 * q).toInt()).also { k.scale(0.9f + 0.1f * q, 0.9f + 0.1f * q, w / 2f, a / 2f) } else -1
        val an = min(w - 60 * u, 900 * u); val r = RectF((w - an) / 2, a / 2f - (if (si != null) 210 else 150) * u, (w + an) / 2, a / 2f + (if (si != null) 210 else 150) * u); caja(r, c.tarjeta, 40f)
        letra(c.texto, 58f, 700, Paint.Align.CENTER); texto(titulo, r.centerX(), r.top + 108 * u, an - 80 * u)
        // En dos renglones si hace falta.
        letra(c.texto2, 38f, 600, Paint.Align.CENTER); val ls = ArrayList<String>(); for (x in detalle.split(' ')) if (ls.isNotEmpty() && tx.measureText(ls.last() + " " + x) < an - 100 * u) ls[ls.lastIndex] += " $x" else ls += x
        ls.take(3).forEachIndexed { i, x -> texto(x, r.centerX(), r.top + (178 + i * 50) * u, an - 80 * u) }
        val l = ArrayList<Pair<RectF, String>>()
        if (si != null && no != null) for ((i, b) in listOf(no to "no", si to "si").withIndex()) {
            val m = (an - 120 * u) / 2; val q = RectF(r.left + 48 * u + i * (m + 24 * u), r.bottom - 134 * u, r.left + 48 * u + i * (m + 24 * u) + m, r.bottom - 38 * u)
            caja(q, if (apretado == b.second) c.apagado else if (i == 1) c.zonaRoja else c.relleno, 48f); letra(if (i == 1 && !oscuro) c.rojo else c.texto, 42f, 700, Paint.Align.CENTER); texto(b.first, q.centerX(), q.centerY() + 15 * u, m - 30 * u); l += q to b.second
        }
        if (n >= 0) k.restoreToCount(n)
        if (toca) toques = l
    }

    /** Elegir una entre pocas, con botones enormes, uno abajo del otro; el último, para dejarlo para después. */
    fun elegir(canvas: Canvas, w: Int, a: Int, oscuro: Boolean, dpi: Int, titulo: String, detalle: String, l: List<Pair<String, String>>, apretado: String?, f: Float = 1f, toca: Boolean = true) {
        k = canvas; c = Paleta(oscuro); u = min(dpi / 240f, min(w / 1000f, a / (330f + 118f * l.size))); val q = suave(f); k.drawColor((0xB0 * q).toInt() shl 24)
        val n = if (q < 1f) k.saveLayerAlpha(null, (255 * q).toInt()).also { k.scale(0.9f + 0.1f * q, 0.9f + 0.1f * q, w / 2f, a / 2f) } else -1
        val an = min(w - 60 * u, 860 * u); val al = (210 + 118 * l.size) * u; val r = RectF((w - an) / 2, (a - al) / 2, (w + an) / 2, (a + al) / 2); caja(r, c.tarjeta, 40f)
        letra(c.texto, 58f, 700, Paint.Align.CENTER); texto(titulo, r.centerX(), r.top + 88 * u, an - 80 * u); letra(c.texto2, 36f, 600, Paint.Align.CENTER); texto(detalle, r.centerX(), r.top + 146 * u, an - 80 * u)
        val t = l.mapIndexed { i, (id, nombre) ->
            val b = RectF(r.left + 44 * u, r.top + (178 + i * 118) * u, r.right - 44 * u, r.top + (178 + i * 118 + 102) * u); val chico = id == "despues"
            if (!chico || apretado == id) caja(b, if (apretado == id) c.apagado else c.relleno, 51f); letra(if (chico) c.texto2 else c.texto, if (chico) 40f else 48f, 700, Paint.Align.CENTER); texto(nombre, b.centerX(), b.centerY() + 17 * u, b.width() - 60 * u); b to id
        }
        if (n >= 0) k.restoreToCount(n); if (toca) toques = t
    }

    /* ---------- el marco ---------- */

    /**
     * Con `de`, está pasando de esa sección a `s`: `f` va de 0 a 1 y `lado` es hacia dónde se corre. La que sale
     * se va apagando y la que entra viene del otro lado, como en el celu.
     */
    fun todo(canvas: Canvas, w: Int, a: Int, libre: Rect, s: Seccion, oscuro: Boolean, de: Seccion? = null, f: Float = 1f, lado: Int = 1, dpi: Int = 240) {
        k = canvas; c = Paleta(oscuro)
        k.drawColor(c.fondo)
        if (libre.width() < 60 || libre.height() < 60) return
        // El lugar de los botones de Android Auto se deja siempre, aunque diga que está libre: dos arriba y cuatro al costado.
        val e = dpi / 240f
        val techo = max(libre.top.toFloat(), 106 * e); val borde = min(libre.right.toFloat(), w - 122 * e)
        val chico = min(w / 1180f, a / 1000f)
        val z = RectF(libre.left + 26 * chico, techo + 16 * chico, borde - 16 * chico, libre.bottom - 26 * chico)
        if (conBarra) z.bottom -= 100 * chico
        val ancha = z.width() > z.height() * 1.5f
        fun arriba(x: Seccion) = RectF(libre.left + 32 * chico, 0f, w - (238 + if (x.conRango && !conBarra) 180 else if (x == Seccion.CLIMA && !conBarra) 112 else 0) * e, techo)
        rangoNuevo = null; pistaNueva = null; zonasNuevas = ArrayList()
        u = chico; if (conBarra) pestanas(RectF(z.left, z.bottom + 16 * u, z.right, z.bottom + 100 * u), s, de, f) else pestanas = emptyList()
        if (de == null || f >= 1f) { u = e; titulo(arriba(s), s); cronometro(arriba(s), s); seccion(z, s, ancha); encender(); rango = rangoNuevo; pista = pistaNueva; zonas = zonasNuevas; return }
        val corre = z.width() * 0.16f
        capa(libre, z, -lado * corre * f, (1f - f * 2.4f).coerceIn(0f, 1f)) { val x = entra; entra = 1f; u = e; titulo(arriba(de), de); seccion(z, de, ancha); entra = x }
        capa(libre, z, lado * corre * (1f - f), (0.25f + f).coerceAtMost(1f)) { rangoNuevo = null; pistaNueva = null; zonasNuevas = ArrayList(); u = e; titulo(arriba(s), s); seccion(z, s, ancha) }
        u = e; cronometro(arriba(s), s)
        rango = rangoNuevo; pista = pistaNueva; zonas = zonasNuevas
    }

    /** Dibuja corrido y transparente, sin pisar la barra de abajo. */
    private fun capa(libre: Rect, z: RectF, dx: Float, alfa: Float, dibujar: () -> Unit) {
        if (alfa <= 0.01f) return
        k.save(); k.clipRect(libre.left.toFloat(), libre.top.toFloat(), libre.right.toFloat(), z.bottom + 9 * u)
        val n = k.saveLayerAlpha(null, (alfa * 255).toInt())
        k.translate(dx, 0f); dibujar()
        k.restoreToCount(n); k.restore()
    }

    private fun seccion(z: RectF, s: Seccion, ancha: Boolean) {
        // Las medidas son las del diseño: 1016 × 850 al lado del mapa, y 1716 × 850 en pantalla completa.
        u = if (ancha) min(z.width() / 1080f, z.height() / 560f) else min(z.width() / 1016f, z.height() / 850f)
        contenido(z, s, ancha)
    }
    private fun contenido(z: RectF, s: Seccion, ancha: Boolean) = if (ancha) when (s) {
        Seccion.TABLERO -> tableroAncho(z); Seccion.ALTIMETRO -> alturaAncha(z); Seccion.BRUJULA -> brujulaAncha(z); Seccion.VIAJE -> viajeAncho(z)
        Seccion.GRAFICOS -> graficos(z, true); Seccion.CONSUMO -> consumoAncho(z); Seccion.MOTOR -> motor(z, true); Seccion.ESTADO -> estado(z); Seccion.CLIMA -> clima(z, true)
    } else when (s) {
        Seccion.TABLERO -> tablero(z); Seccion.GRAFICOS -> graficos(z, false); Seccion.BRUJULA -> rosa(z.also { caja(it) })
        Seccion.ALTIMETRO -> altimetro(z); Seccion.VIAJE -> viaje(z); Seccion.CONSUMO -> consumo(z)
        Seccion.MOTOR -> motor(z, false); Seccion.ESTADO -> estado(z); Seccion.CLIMA -> clima(z, false)
    }

    /** El botón del tiempo de los gráficos, si está a la vista. */
    @Volatile private var rango: RectF? = null; private var rangoNuevo: RectF? = null
    fun tocoRango(x: Float, y: Float) = rango?.contains(x, y) == true

    /** El título y, sin los botones de Android Auto, el tiempo de los gráficos; en el mismo renglón que los botones. */
    private fun titulo(r: RectF, s: Seccion) {
        val y = if (r.height() > 110 * u) r.bottom - 53 * u else r.centerY()
        var x = r.left
        letra(c.texto, 50f, 700); tx.letterSpacing = -0.02f; texto(s.nombre, x, y + 18 * u); x += tx.measureText(s.nombre) + 34 * u
        // El tiempo es un botón de Android Auto; dibujado, sólo donde no se puede.
        if (s.conRango && conBarra) {
            val t = Nucleo.textoRango()
            letra(c.acento, 36f, 600); val w = tx.measureText(t)
            val q = RectF(x, y - 33 * u, x + w + 96 * u, y + 33 * u)
            caja(q, c.pastilla, 33f); texto(t, q.left + 26 * u, y + 13 * u)
            val fx = q.right - 41 * u
            p.style = Paint.Style.STROKE; p.strokeWidth = 2.6f * u; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND; p.color = c.acento
            for (n in listOf(-1, 1)) k.drawPath(Path().apply { moveTo(fx - 6.5f * u, y + n * 4 * u); lineTo(fx, y + n * 10.5f * u); lineTo(fx + 6.5f * u, y + n * 4 * u) }, p)
            p.style = Paint.Style.FILL
            rangoNuevo = RectF(q.left - 16 * u, q.top - 22 * u, q.right + 16 * u, q.bottom + 14 * u)
        }
    }
    /**
     * El reloj del viaje y los km. Van siempre en el mismo lugar, después del título más largo, y fuera de la animación:
     * si se corrieran con la sección, en cada cambio parecería que el reloj se borra y vuelve. Lo que no entra, no va.
     */
    private fun cronometro(r: RectF, s: Seccion) {
        val v = Nucleo.viaje ?: return
        val y = if (r.height() > 110 * u) r.bottom - 53 * u else r.centerY()
        letra(c.texto, 50f, 700); tx.letterSpacing = -0.02f; var x = r.left + Seccion.entries.maxOf { tx.measureText(it.nombre) } + 34 * u
        rangoNuevo?.let { if (s.conRango) x = max(x, it.right + 14 * u) }
        val t = reloj(System.currentTimeMillis() - v.inicio)
        letra(c.rojo, 50f, 700); if (x + 40 * u + tx.measureText(t) > r.right) return
        p.color = c.rojo; k.drawCircle(x + 13 * u, y, 13 * u, p); texto(t, x + 40 * u, y + 18 * u); x += 40 * u + tx.measureText(t) + 34 * u
        val km = num(v.km, 1) + " km"
        letra(c.texto, 50f, 600); if (x + tx.measureText(km) <= r.right) texto(km, x, y + 18 * u)
    }

    private fun pestanas(r: RectF, s: Seccion, de: Seccion?, f: Float) {
        caja(r, c.tarjeta, 99f)
        val w = (r.width() - 12 * u) / Seccion.entries.size
        // La pastilla viaja de una a la otra.
        val en = (de ?: s).ordinal + (s.ordinal - (de ?: s).ordinal) * f
        caja(RectF(r.left + 6 * u + en * w, r.top + 6 * u, r.left + 6 * u + (en + 1) * w, r.bottom - 6 * u), suave(c.acento, 0x33), 99f)
        pestanas = Seccion.entries.map { x ->
            val q = RectF(r.left + 6 * u + x.ordinal * w, r.top + 6 * u, r.left + 6 * u + (x.ordinal + 1) * w, r.bottom - 6 * u)
            iconos.getOrPut(x.icono) { ctx.getDrawable(x.icono)?.mutate() }?.let { i ->
                val l = (21 * u).toInt(); i.setTint(if (x == s) c.acento else c.tenue)
                i.setBounds(q.centerX().toInt() - l, q.centerY().toInt() - l, q.centerX().toInt() + l, q.centerY().toInt() + l); i.draw(k)
            }
            RectF(q.left, r.top - 14 * u, q.right, r.bottom + 14 * u)
        }
    }

    private fun reloj(ms: Long): String { val s = ms / 1000; return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60) }

    /* ---------- las secciones ---------- */

    private val g get() = 16 * u
    private fun colorPendiente(v: Double?) = when { v == null -> c.texto2; v > 0.5 -> c.naranja; v < -0.5 -> c.azul; else -> c.texto2 }
    private fun textoPendiente(v: Double?) = when { v == null -> "Pendiente --"; v > 0.5 -> "Sube ${num(v, 1)} %"; v < -0.5 -> "Baja ${num(-v, 1)} %"; else -> "Llano" }

    /** Cómo está el OBD2 si no anda, con su color; null si está conectado. Que falte elegirlo también se dice. */
    private fun faltaObd(): Pair<String, Int>? = when {
        !Nucleo.hayObd -> "Sin OBD2" to c.naranja
        Nucleo.obd.estado == EstadoObd.CONECTADO -> null
        Nucleo.obd.estado == EstadoObd.CONECTANDO -> "OBD2 conectando" to c.naranja
        else -> "OBD2 desconectado" to c.rojo
    }

    /** El velocímetro en su tarjeta. Tocarlo lleva a su gráfico. */
    private fun velocimetro(a: RectF) {
        caja(a)
        val v = d.valor(Clave.VELOCIDAD)
        val e = min(a.width() * 0.94f / 616, a.height() * 0.93f / 484) // un punto del dibujo de 616 × 484
        val x0 = a.centerX() - 308 * e; val y0 = a.centerY() - 242 * e
        // El clima, adentro del arco y arriba del número: en la esquina lo tocaba. Va en la escala del arco, así no se pisan en ningún tamaño.
        Clima.actual()?.let { t ->
            letra(c.texto, 64 * e / u, 700); val s = "${num(t.temp)}°"; val w = tx.measureText(s); val an = 66 * e + 14 * e + w; val x = a.centerX() - an / 2; val y = y0 + 101 * e
            lleva(RectF(x - 40 * e, y - 54 * e, x + an + 40 * e, y + 50 * e), Seccion.CLIMA)
            icono(DIBUJOS.getValue(t.icono), x + 33 * e, y, 66 * e, tinte(t.icono)); letra(c.texto, 64 * e / u, 700); texto(s, x + 80 * e, y + 23 * e)
        }
        lleva(a, Seccion.GRAFICOS)
        val o = RectF(x0 + 33 * e, y0 + 33 * e, x0 + 583 * e, y0 + 583 * e)
        p.style = Paint.Style.STROKE; p.strokeWidth = 34 * e; p.strokeCap = Paint.Cap.ROUND
        p.color = c.pista; k.drawArc(o, 150f, 240f, false, p)
        if (v != null && v > 0.5) { p.color = c.acento; k.drawArc(o, 150f, (240 * (v / 200).coerceAtMost(1.0)).toFloat() * entra, false, p) }
        p.style = Paint.Style.FILL
        letra(if (v == null) c.tenue else c.texto, 290 * e / u, 700, Paint.Align.CENTER); texto(num(v), a.centerX(), y0 + 372 * e, 490 * e)
        letra(c.texto2, 58 * e / u, 600, Paint.Align.CENTER); texto("km/h", a.centerX(), y0 + 456 * e)
        faltaObd()?.let { (_, col) ->
            // Corto, para no llegar al arco. El detalle está en Estado.
            val t = if (Nucleo.hayObd && Nucleo.obd.estado == EstadoObd.CONECTANDO) "Buscando OBD2" else "Sin OBD2"
            letra(col, 32f, 600); val w = tx.measureText(t); val q = RectF(a.left + 20 * u, a.top + 20 * u, a.left + 78 * u + w, a.top + 72 * u)
            caja(q, suave(col, 0x30), 26f); p.color = col; k.drawCircle(q.left + 26 * u, q.centerY(), 8 * u, p)
            letra(col, 32f, 600); texto(t, q.left + 42 * u, q.centerY() + 11 * u)
        }
    }
    private fun flecha(x: Float, y: Float, tam: Float, g: Double) { k.save(); k.rotate(g.toFloat(), x, y); icono(R.drawable.ic_flecha, x, y, tam, c.acento); k.restore() }
    private fun tanque(r: RectF) { val n = d.valor(Clave.NIVEL); barra(r, (n ?: 0.0) / 100, if (d.valor(Clave.RESERVA) == 1.0 || (n ?: 99.0) < 12) c.naranja else c.violeta) }

    /**
     * Pensado para leerse de lejos en una pantalla chica: ícono y número, sin rótulos. Lo que falta se ve tocando.
     */
    private fun tableroAncho(r: RectF) {
        velocimetro(RectF(r.left, r.top, r.right - 426 * u, r.bottom))
        val h = (r.height() - 2 * g) / 3
        for (i in 0..2) {
            val q = RectF(r.right - 410 * u, r.top + i * (h + g), r.right, r.top + i * (h + g) + h); caja(q); val x = q.left + 68 * u; val xt = q.left + 130 * u; val an = q.right - 22 * u - xt; val cy = q.centerY()
            when (i) {
                0 -> { lleva(q, Seccion.ALTIMETRO); icono(R.drawable.ic_altimetro, x, cy, 92 * u, colorPendiente(d.valor(Clave.PENDIENTE))); dato(xt, cy + 43 * u, de(Clave.ALTURA), "m", 120f, 48f, 10f, max = an) }
                1 -> { val n = d.valor(Clave.RUMBO); lleva(q, Seccion.BRUJULA); if (n != null) flecha(x, cy, 104 * u, n) else icono(R.drawable.ic_brujula, x, cy, 92 * u, c.tenue); dato(xt, cy + 47 * u, if (n == null) "--" else cardinal(n), "", 132f, 48f, 0f, max = an) }
                2 -> { lleva(q, Seccion.CONSUMO); icono(R.drawable.ic_consumo, x, cy - 14 * u, 88 * u, c.violeta); dato(xt, cy + 26 * u, de(Clave.AUTONOMIA), "km", 116f, 48f, 10f, max = an); tanque(RectF(q.left + 26 * u, q.bottom - 38 * u, q.right - 26 * u, q.bottom - 18 * u)) }
            }
        }
    }

    private fun tablero(r: RectF) {
        velocimetro(RectF(r.left, r.top, r.right, r.bottom - 306 * u))
        val w = (r.width() - 2 * g) / 3
        for (i in 0..2) {
            val q = RectF(r.left + i * (w + g), r.bottom - 290 * u, r.left + i * (w + g) + w, r.bottom); caja(q); val x = q.left + 72 * u; val y = q.top + 68 * u; val xt = q.left + 26 * u; val an = q.width() - 48 * u; val yt = q.bottom - 62 * u
            when (i) {
                0 -> { lleva(q, Seccion.ALTIMETRO); icono(R.drawable.ic_altimetro, x, y, 84 * u, colorPendiente(d.valor(Clave.PENDIENTE))); dato(xt, yt, de(Clave.ALTURA), "m", 126f, 48f, 10f, max = an) }
                1 -> { val n = d.valor(Clave.RUMBO); lleva(q, Seccion.BRUJULA); if (n != null) flecha(x, y, 88 * u, n) else icono(R.drawable.ic_brujula, x, y, 84 * u, c.tenue); dato(xt, yt, if (n == null) "--" else cardinal(n), "", 134f, 48f, 0f, max = an) }
                2 -> { lleva(q, Seccion.CONSUMO); icono(R.drawable.ic_consumo, x, y, 80 * u, c.violeta); dato(xt, yt, de(Clave.AUTONOMIA), "km", 126f, 48f, 10f, max = an); tanque(RectF(xt, q.bottom - 40 * u, q.right - 26 * u, q.bottom - 20 * u)) }
            }
        }
    }

    /** En qué parte se está, desde 0; con decimales mientras se desliza. Por ahora, sólo Motor. */
    @Volatile var pagina = 0f
    /** Cuántas partes tiene lo que se está viendo. */
    @Volatile var cuantas = 1; private set
    @Volatile private var pista: RectF? = null
    private var pistaNueva: RectF? = null
    /** Si se tocó una solapa: 1 la de la derecha, -1 la de la izquierda, 0 ninguna. */
    fun enSolapa(x: Float, y: Float): Int {
        val t = pista ?: return 0
        if (y !in t.top..t.bottom) return 0
        val n = pagina.roundToInt()
        return if (n < cuantas - 1 && x in t.right - 84 * u..t.right + 10 * u) 1 else if (n > 0 && x in t.left - 20 * u..t.left + 84 * u) -1 else 0
    }

    private fun partes(r: RectF, todas: List<(RectF) -> Unit>) {
        val t = RectF(r.left, r.top, r.right, r.bottom - 40 * u); pistaNueva = t
        val n = todas.size; cuantas = n
        val pos = pagina.coerceIn(0f, n - 1f); val aca = pos.roundToInt()
        k.save(); k.clipRect(t)
        todas.forEachIndexed { i, dibujar ->
            val corre = (i - pos) * t.width()
            // Deja lugar para la solapa de cada lado que tenga otra parte.
            if (abs(i - pos) < 1f) dibujar(RectF(t.left + corre + (if (i > 0) 60 else 0) * u, t.top, t.right + corre - (if (i < n - 1) 60 else 0) * u, t.bottom))
        }
        k.restore()
        if (aca < n - 1) solapa(t, true)
        if (aca > 0) solapa(t, false)
        // Los puntos: el largo es la parte en la que se está.
        var x = r.centerX() - (n * 16 + 40 + (n - 1) * 14) / 2f * u; val y = r.bottom - 12 * u
        for (i in 0 until n) { val a = 16 + 40 * (1f - abs(i - pos)).coerceAtLeast(0f); caja(RectF(x, y - 8 * u, x + a * u, y + 8 * u), if (i == aca) c.acento else c.apagado, 8f); x += (a + 14) * u }
    }
    private fun solapa(t: RectF, der: Boolean) {
        val s = if (der) RectF(t.right - 44 * u, t.top, t.right, t.bottom) else RectF(t.left, t.top, t.left + 44 * u, t.bottom)
        val o = 28 * u; p.color = c.relleno
        k.drawPath(Path().apply { addRoundRect(s, if (der) floatArrayOf(o, o, 0f, 0f, 0f, 0f, o, o) else floatArrayOf(0f, 0f, o, o, o, o, 0f, 0f), Path.Direction.CW) }, p)
        val l = if (der) 1 else -1
        p.style = Paint.Style.STROKE; p.strokeWidth = 3.7f * u; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND; p.color = c.acento
        k.drawPath(Path().apply { moveTo(s.centerX() - l * 6.5f * u, s.centerY() - 13 * u); lineTo(s.centerX() + l * 6.5f * u, s.centerY()); lineTo(s.centerX() - l * 6.5f * u, s.centerY() + 13 * u) }, p)
        p.style = Paint.Style.FILL
    }

    private val DIBUJOS = mapOf("sol" to R.drawable.ic_sol, "luna" to R.drawable.ic_luna, "nube" to R.drawable.ic_nube, "solnube" to R.drawable.ic_solnube, "lunanube" to R.drawable.ic_lunanube, "lluvia" to R.drawable.ic_lluvia, "tormenta" to R.drawable.ic_tormenta, "nieve" to R.drawable.ic_nieve, "niebla" to R.drawable.ic_niebla)
    private fun tinte(i: String) = when (i) { "sol", "solnube" -> c.naranja; "lluvia", "tormenta", "nieve" -> c.azul; else -> c.texto2 }
    private val soloHora = java.text.SimpleDateFormat("H", java.util.Locale.US)
    private val horaClima = java.text.SimpleDateFormat("H:mm", java.util.Locale.US)

    /** Cómo está ahora, bien grande, y abajo las próximas horas. */
    private fun clima(r: RectF, ancha: Boolean) {
        val t = Clima.actual(); val b = r.bottom - r.height() * if (ancha) 0.42f else 0.36f; val a = RectF(r.left, r.top, r.right, b - g); caja(a)
        if (t == null) { icono(R.drawable.ic_nube, a.centerX(), a.centerY() - 40 * u, 120 * u, c.tenue); letra(c.texto2, 44f, 600, Paint.Align.CENTER); texto(Clima.porQue() ?: "Buscando el clima…", a.centerX(), a.centerY() + 80 * u, a.width() - 60 * u) }
        else {
            val cy = a.centerY() - 24 * u; icono(DIBUJOS.getValue(t.icono), a.left + 130 * u, cy, 180 * u, tinte(t.icono))
            letra(c.texto, 220f, 700); val s = "${num(t.temp)}°"; val w = tx.measureText(s); texto(s, a.left + 250 * u, cy + 78 * u)
            val x = a.left + 250 * u + w + 36 * u; val m = a.right - 24 * u - x; val llueve = t.lluviaDesde(System.currentTimeMillis())
            val l = listOf(t.cielo?.nombre.orEmpty() to c.texto, (llueve?.let { "${it.cielo?.nombre} a las ${soloHora.format(it.t)}" } ?: t.dias.firstOrNull()?.let { "Máx. ${num(it.max)}°, mín. ${num(it.min)}°" }).orEmpty() to if (llueve != null) c.azul else c.texto2,
                (t.rafagas?.takeIf { it >= 40 }?.let { "Ráfagas de ${num(it)} km/h" } ?: t.viento?.let { "Viento ${num(it)} km/h" }).orEmpty() to if ((t.rafagas ?: 0.0) >= 50) c.naranja else c.texto2)
            l.forEachIndexed { i, (n, col) -> rotulo(n, x, cy + (i - 1) * 72 * u + 16 * u, if (i == 0) 52f else 44f, col, m) }
        }
        // Cuándo se actualizó, o por qué no se pudo.
        if (t != null) { letra(c.texto2, 34f, 600, Paint.Align.CENTER); texto(Clima.porQue()?.let { if (Clima.pidiendo) "Actualizando…" else it } ?: "Actualizado a las ${horaClima.format(Clima.hora)}", a.centerX(), a.bottom - 26 * u, a.width() - 60 * u) }
        val ahora = System.currentTimeMillis(); val hs = t?.horas?.filter { it.t > ahora }?.let { l -> if (ancha) l.take(6) else l.take(5) } ?: emptyList(); val n = if (ancha) 6 else 5; val w = (r.width() - g * (n - 1)) / n
        for (i in 0 until n) {
            val q = RectF(r.left + i * (w + g), b, r.left + i * (w + g) + w, r.bottom); caja(q); val h = hs.getOrNull(i) ?: continue; val moja = (h.lluvia ?: 0) >= 30
            letra(c.texto2, 40f, 600, Paint.Align.CENTER); texto("${soloHora.format(h.t)} h", q.centerX(), q.top + 52 * u); h.icono?.let { icono(DIBUJOS.getValue(it), q.centerX(), q.top + q.height() * 0.40f, 60 * u, tinte(it)) }
            letra(c.texto, 56f, 700, Paint.Align.CENTER); texto("${num(h.temp)}°", q.centerX() + 6 * u, q.bottom - (if (moja) 54 else 36) * u); if (moja) { letra(c.azul, 34f, 600, Paint.Align.CENTER); texto("${h.lluvia} %", q.centerX(), q.bottom - 18 * u) }
        }
    }

    private val puntos = listOf("N", "NE", "E", "SE", "S", "SO", "O", "NO")
    private val largos = listOf("Norte", "Noreste", "Este", "Sudeste", "Sur", "Sudoeste", "Oeste", "Noroeste")
    private fun cardinal(g: Double?, largo: Boolean = false) = if (g == null) "" else (if (largo) largos else puntos)[((g + 22.5) / 45).toInt() % 8]

    /** La rosa, del tamaño que entre. */
    private fun rosa(a: RectF) {
        val n = d.valor(Clave.RUMBO); val e = min(a.width(), a.height()) / 850 // un punto del dibujo de 850 × 850
        val cx = a.centerX(); val y0 = a.centerY() - 425 * e; val cy = y0 + 440 * e
        p.strokeCap = Paint.Cap.ROUND
        for (i in 0 until 72) {
            val mayor = i % 18 == 0; val medio = i % 6 == 0
            p.color = if (n == null) c.pista else if (i == 0) c.rojo else if (mayor) c.texto else c.marca; p.strokeWidth = (if (mayor) 8 else if (medio) 6 else 3) * e
            k.save(); k.rotate(i * 5f - (n ?: 0.0).toFloat(), cx, cy); k.drawLine(cx, cy - 372 * e, cx, cy - (if (mayor) 334 else if (medio) 342 else 356) * e, p); k.restore()
        }
        for (i in 0 until 8) {
            // Las letras giran con la rosa pero quedan derechas.
            val q = Math.toRadians(i * 45.0 - (n ?: 0.0)); val tam = if (i % 2 == 0) 92f else 58f
            letra(if (n == null) c.tenue else if (i == 0) c.rojo else if (i % 2 == 0) c.texto else c.texto2, tam * e / u, 700, Paint.Align.CENTER); tx.letterSpacing = 0f
            k.drawText(puntos[i], cx + (278 * sin(q)).toFloat() * e, cy - (278 * cos(q)).toFloat() * e + tam * 0.36f * e, tx)
        }
        p.color = if (n == null) c.tenue else c.acento
        k.drawPath(Path().apply { moveTo(cx, y0 + 64 * e); lineTo(cx - 30 * e, y0 + 12 * e); quadTo(cx, y0 + 28 * e, cx + 30 * e, y0 + 12 * e); close() }, p)
        letra(if (n == null) c.tenue else c.texto, 190 * e / u, 700, Paint.Align.CENTER); texto(if (n == null) "--" else num(n) + "°", cx, y0 + 474 * e, 440 * e)
        letra(if (n == null) c.texto2 else c.acento, 78 * e / u, 600, Paint.Align.CENTER); texto(if (n == null) "Arrancá para verlo" else cardinal(n, true), cx, y0 + 570 * e, 440 * e)
    }

    /** Un dato que llena su tarjeta: ícono arriba, número abajo. */
    private fun grande(q: RectF, ic: Int, valor: String, unidad: String, color: Int = c.texto2) {
        caja(q); icono(ic, q.left + 72 * u, q.top + 74 * u, 88 * u, color); dato(q.left + 30 * u, q.bottom - 40 * u, valor, unidad, 148f, 50f, 12f, max = q.width() - 56 * u)
    }

    private fun brujulaAncha(r: RectF) {
        val a = RectF(r.left, r.top, r.right - 426 * u, r.bottom); caja(a); rosa(a); val h = (r.height() - g) / 2
        val x = RectF(r.right - 410 * u, r.top, r.right, r.top + h); val y = RectF(x.left, r.bottom - h, r.right, r.bottom)
        grande(x, R.drawable.ic_tablero, de(Clave.VELOCIDAD), "km/h"); grande(y, R.drawable.ic_altimetro, de(Clave.ALTURA), "m", colorPendiente(d.valor(Clave.PENDIENTE))); lleva(x, Seccion.GRAFICOS); lleva(y, Seccion.ALTIMETRO)
    }

    private fun alturaAncha(r: RectF) {
        val ds = Nucleo.viaje?.desnivel ?: Nucleo.desnivelVivo; val pen = d.valor(Clave.PENDIENTE); val tira = RectF(r.left, r.bottom - 126 * u, r.right, r.bottom); val fin = tira.top - g
        val a = RectF(r.left, r.top, r.left + 440 * u, r.top + (fin - r.top - g) * 0.52f); val b = RectF(a.left, a.bottom + g, a.right, fin); val q = RectF(a.right + g, r.top, r.right, fin); caja(a); caja(b); caja(q)
        icono(R.drawable.ic_altimetro, a.left + 70 * u, a.centerY(), 92 * u, c.verde); dato(a.left + 134 * u, a.centerY() + 51 * u, de(Clave.ALTURA), "m", 142f, 52f, 10f, max = a.width() - 156 * u)
        val col = colorPendiente(pen).let { if (it == c.texto2) c.texto else it }
        // La cuesta, dibujada: sube o baja según la pendiente.
        val x = b.left + 70 * u; val sube = ((pen ?: 0.0) * 5).coerceIn(-34.0, 34.0).toFloat() * u
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = 14 * u; p.color = if (pen == null) c.tenue else col; k.drawLine(x - 40 * u, b.centerY() + sube, x + 40 * u, b.centerY() - sube, p); p.style = Paint.Style.FILL
        dato(b.left + 134 * u, b.centerY() + 43 * u, if (pen == null) "--" else num(abs(pen), 1), "%", 120f, 52f, 10f, col, b.width() - 156 * u)
        ejes(RectF(q.left + 20 * u, q.top + 20 * u, q.right - 28 * u, q.bottom - 20 * u), Clave.ALTURA, c.verde, 42f); lleva(q, Seccion.GRAFICOS, 1)
        caja(tira); val hay = ds.min != null
        val l = listOf(Triple("Mín", num(ds.min), c.texto), Triple("Máx", num(ds.max), c.texto), Triple("Subió", if (hay) num(ds.subida) else "--", c.naranja), Triple("Bajó", if (hay) num(ds.bajada) else "--", c.azul))
        columnas(tira, 4, 28f) { i, x0, w -> val (n, v, cl) = l[i]; letra(c.texto2, 40f, 600); val an = tx.measureText(n) + 14 * u; rotulo(n, x0, tira.centerY() + 26 * u, 40f); dato(x0 + an, tira.centerY() + 26 * u, v, "", 76f, 0f, 0f, cl, w - an) }
    }

    private fun altimetro(r: RectF) {
        val ds = Nucleo.viaje?.desnivel ?: Nucleo.desnivelVivo; val pen = d.valor(Clave.PENDIENTE)
        val stats = RectF(r.left, r.bottom - 170 * u, r.right, r.bottom); val fin = stats.top - g
        fun altura(q: RectF) { rotulo("Sobre el nivel del mar", q.left + 32 * u, q.top + base(28f, 50f, 42f), 42f, max = q.width() * 0.62f); dato(q.left + 32 * u, q.top + base(q.height() / u - 28 - 220, 220f, 220f), de(Clave.ALTURA), "m", 220f, 72f, 18f, max = q.width() * 0.6f) }
        fun pendiente(q: RectF) {
            val x = q.right - 32 * u; val hu = q.height() / u; val col = colorPendiente(pen)
            rotulo("Pendiente", x, q.top + base(28f, 50f, 42f), 42f, derecha = true)
            // El camino, contra una línea de puntos horizontal.
            val y = q.top + (78 + (hu - 106 - 50 - 60 - 104) / 2) * u; val x1 = x - 250 * u; val sube = (pen ?: 0.0) >= 0
            val piso = y + (if (sube) 54 else 6) * u; val alto = (abs(pen ?: 0.0) * 14).coerceAtMost(48.0).toFloat() * u
            p.strokeCap = Paint.Cap.ROUND; p.color = c.apagado; p.strokeWidth = 5 * u; for (i in 0..15) k.drawPoint(x1 + (4 + i * 16.1f) * u, piso, p)
            if (pen != null) { p.color = if (col == c.texto2) c.texto else col; p.strokeWidth = 9 * u; k.drawLine(x1 + 4 * u, piso, x1 + 246 * u, if (sube) piso - alto else piso + alto, p) }
            dato(x, q.top + base(hu - 28 - 104, 104f, 104f), if (pen == null) "--" else (if (pen > 0.05) "+" else "") + num(pen, 1), "%", 104f, 56f, 14f, if (col == c.texto2) c.texto else col, max = 360 * u, derecha = true)
        }
        val a = RectF(r.left, r.top, r.right, r.top + 330 * u); val q = RectF(r.left, a.bottom + g, r.right, fin)
        caja(a); caja(q); altura(a); pendiente(a)
        ejes(RectF(q.left + 32 * u, q.top + 26 * u, q.right - 32 * u, q.bottom - 26 * u), Clave.ALTURA, c.verde)
        lleva(q, Seccion.GRAFICOS)
        val hay = ds.min != null
        cuatro(stats, 76f, listOf("Mínima", "Máxima", "Subida", "Bajada"), listOf(num(ds.min), num(ds.max), if (hay) num(ds.subida) else "--", if (hay) num(ds.bajada) else "--"), listOf("m", "m", "m", "m"), listOf(c.texto, c.texto, c.naranja, c.azul))
    }

    /** Cuatro datos en una sola tarjeta. */
    private fun cuatro(r: RectF, tam: Float, nombres: List<String>, valores: List<String>, unidades: List<String>, colores: List<Int>) {
        caja(r); val y = (r.height() / u - 43 - 12 - tam) / 2
        columnas(r, 4, 32f) { i, x, w -> rotulo(nombres[i], x, r.top + base(y, 43f, 36f), 36f, max = w); dato(x, r.top + base(y + 55, tam, tam), valores[i], unidades[i], tam, 34f, 8f, colores[i], w) }
    }

    private fun viaje(r: RectF) {
        val v = Nucleo.viaje
        cuatro(RectF(r.left, r.top, r.right, r.top + 215 * u), 70f, listOf("Distancia", "Tiempo", "Promedio", "Máxima"),
            listOf(num(v?.km, 1), v?.let { reloj(System.currentTimeMillis() - it.inicio) } ?: "--", num(v?.takeIf { it.segMov > 5 }?.let { it.km / it.segMov * 3600 }), num(v?.velMax)), listOf("km", "", "km/h", "km/h"), List(4) { c.texto })
        mapaEn(RectF(r.left, r.top + 231 * u, r.right, r.bottom))
    }

    private fun viajeAncho(r: RectF) {
        mapaEn(RectF(r.left, r.top, r.right - 376 * u, r.bottom))
        // El tiempo y los km ya están arriba, en grande.
        val v = Nucleo.viaje; val h = (r.height() - g) / 2
        for (i in 0..1) {
            val q = RectF(r.right - 360 * u, r.top + i * (h + g), r.right, r.top + i * (h + g) + h); caja(q); rotulo(if (i == 0) "Promedio" else "Máxima", q.left + 30 * u, q.top + 66 * u, 46f)
            dato(q.left + 30 * u, q.bottom - 74 * u, if (i == 0) num(v?.takeIf { it.segMov > 5 }?.let { it.km / it.segMov * 3600 }) else num(v?.velMax), "", 146f, 0f, 0f, max = q.width() - 56 * u); rotulo("km/h", q.left + 32 * u, q.bottom - 26 * u, 40f)
        }
    }

    private fun mapaEn(b: RectF) {
        val v = Nucleo.viaje; caja(b)
        val t = v?.traza ?: emptyList()
        val aca = d.valor(Clave.LATITUD)?.let { la -> d.valor(Clave.LONGITUD)?.let { lo -> doubleArrayOf(la, lo) } }
        val todo = if (t.isEmpty()) listOfNotNull(aca) else t
        if (todo.isEmpty()) {
            letra(c.texto2, 42f, 600, Paint.Align.CENTER); texto("Esperando la ubicación", b.centerX(), b.centerY() + 10 * u, b.width() - 50 * u); return
        }
        k.save(); k.clipPath(Path().apply { addRoundRect(b, 28 * u, 28 * u, Path.Direction.CW) })
        val vista = mapa.dibujar(k, b, todo, 64 * u, c.oscuro)
        if (t.size > 1) {
            val cam = Path().apply { t.forEachIndexed { i, q -> if (i == 0) moveTo(vista.x(q[1]), vista.y(q[0])) else lineTo(vista.x(q[1]), vista.y(q[0])) } }
            p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
            // Un borde del color del fondo, para que el recorrido se despegue de las calles.
            p.strokeWidth = 22 * u; p.color = c.fondo; k.drawPath(cam, p); p.strokeWidth = 14 * u; p.color = c.acento; k.drawPath(cam, p); p.style = Paint.Style.FILL
            p.color = c.fondo; k.drawCircle(vista.x(t[0][1]), vista.y(t[0][0]), 15 * u, p); p.color = c.verde; k.drawCircle(vista.x(t[0][1]), vista.y(t[0][0]), 11 * u, p)
        }
        val q = aca?.takeIf { v == null || t.isEmpty() || cerca(it, t.last()) } ?: todo.last(); val x = vista.x(q[1]); val y = vista.y(q[0])
        p.color = Color.WHITE; k.drawCircle(x, y, 26 * u, p); p.color = c.acento; k.drawCircle(x, y, 18 * u, p)
        letra(c.texto2, 24f, 600); val cr = "© OpenStreetMap"; val w = tx.measureText(cr)
        p.color = c.fondo; k.drawPath(Path().apply { addRoundRect(RectF(b.right - w - 40 * u, b.bottom - 45 * u, b.right, b.bottom), floatArrayOf(16 * u, 16 * u, 0f, 0f, 0f, 0f, 0f, 0f), Path.Direction.CW) }, p)
        texto(cr, b.right - w - 20 * u, b.bottom - 14 * u)
        k.restore()
    }
    private fun cerca(a: DoubleArray, b: DoubleArray) = abs(a[0] - b[0]) < 0.01 && abs(a[1] - b[1]) < 0.01

    private fun consumoAncho(r: RectF) {
        val x = r.left + (r.width() - g) * 0.58f; val m = 32 * u; val a = RectF(r.left, r.top, x, r.top + (r.height() - g) * 0.56f); val b = RectF(r.left, a.bottom + g, x, r.bottom); caja(a); caja(b); lleva(b, Seccion.GRAFICOS, 3)
        val pr = Nucleo.promedio; rotulo("Promedio", a.left + m, a.top + 70 * u, 48f)
        if (pr != null) { val t = if (pr.medido) "Medido" else "Estimado"; val col = if (pr.medido) c.verde else c.naranja; letra(col, 38f, 600); val w = tx.measureText(t) + 48 * u; caja(RectF(a.right - m - w, a.top + 24 * u, a.right - m, a.top + 86 * u), suave(col, 0x38), 31f); letra(col, 38f, 600); texto(t, a.right - m - w + 24 * u, a.top + 69 * u) }
        dato(a.left + m, a.bottom - 38 * u, num(pr?.valor, 1), "L/100 km", 196f, 50f, 14f, max = a.width() - 2 * m)
        icono(R.drawable.ic_consumo, b.left + 66 * u, b.top + 76 * u, 78 * u, c.violeta); dato(b.left + 116 * u, b.top + 110 * u, num(d.valor(Clave.NIVEL)), "%", 94f, 42f, 6f, max = b.width() * 0.32f)
        dato(b.right - m, b.top + 110 * u, de(Clave.AUTONOMIA), "km", 94f, 42f, 8f, max = b.width() * 0.42f, derecha = true); tanque(RectF(b.left + m, b.bottom - 56 * u, b.right - m, b.bottom - 28 * u))
        val l = d.valor(Clave.CONSUMO_L100); val lh = d.valor(Clave.CONSUMO_LH); val cv = Nucleo.viaje?.let { Nucleo.consumoViaje(it) }; val plata = cv?.let { y -> Nucleo.precioLitro?.times(y.valor) }; val h = (r.height() - g) / 2
        for (i in 0..1) {
            val q = RectF(x + g, r.top + i * (h + g), r.right, r.top + i * (h + g) + h); caja(q); rotulo(if (i == 0) "Ahora" else "Gastaste", q.left + m, q.top + 70 * u, 48f)
            if (i == 0) dato(q.left + m, q.bottom - 50 * u, num(l ?: lh, 1), if (l == null && lh != null) "L/h" else "L/100", 146f, 46f, 10f, max = q.width() - 2 * m)
            else { rotulo(num(cv?.valor, 1) + " L", q.right - m, q.top + 70 * u, 44f, derecha = true); dato(q.left + m, q.bottom - 54 * u, if (plata == null) "--" else "$ " + "%,d".format(java.util.Locale.US, plata.roundToLong()).replace(',', '.'), "", 124f, 0f, 0f, max = q.width() - 2 * m) }
        }
    }

    private fun consumo(r: RectF) {
        val abajo = RectF(r.left, r.bottom - 230 * u, r.right, r.bottom); val medio = RectF(r.left, abajo.top - 216 * u, r.right, abajo.top - g); val a = RectF(r.left, r.top, r.right, medio.top - g)
        caja(a); caja(medio); lleva(medio, Seccion.GRAFICOS, 3); val m = 36 * u
        val pr = Nucleo.promedio; val vj = Nucleo.viaje; val cv = vj?.let { Nucleo.consumoViaje(it) }
        // Siempre dice de dónde sale y si es medido o estimado.
        val porque = when { pr == null -> if (Nucleo.auto?.tanque == null) "Cargá el tanque en el celu" else "Todavía no hay promedio"; pr.fuente.startsWith("Este viaje") -> "Promedio de este viaje"; else -> pr.fuente }
        val chapa = if (pr == null) 0f else {
            val t = if (pr.medido) "Medido" else "Estimado"; val col = if (pr.medido) c.verde else c.naranja; letra(col, 36f, 600); val w = tx.measureText(t) + 48 * u
            caja(RectF(a.right - m - w, a.top + 25 * u, a.right - m, a.top + 85 * u), suave(col, 0x38), 30f); letra(col, 36f, 600); texto(t, a.right - m - w + 24 * u, a.top + 68 * u); w
        }
        rotulo(porque, a.left + m, a.top + base(30f, 50f, 42f), 42f, max = a.width() - 2 * m - chapa - 20 * u)
        dato(a.left + m, a.top + base(a.height() / u - 30 - 220, 220f, 220f), num(pr?.valor, 1), "L/100 km", 220f, 64f, 16f, max = a.width() - 2 * m)
        val n = d.valor(Clave.NIVEL); val y = medio.top + base(28f, 84f, 84f)
        dato(medio.left + m, y, num(n), "%", 84f, 42f, 10f)
        letra(c.texto2, 42f, 600); val ak = tx.measureText("km") + 10 * u; letra(c.texto, 84f, 700); val an = tx.measureText(de(Clave.AUTONOMIA)) + ak
        dato(medio.right - m, y, de(Clave.AUTONOMIA), "km", 84f, 42f, 10f, derecha = true); rotulo("Alcanza para", medio.right - m - an - 24 * u, medio.top + base(28f + 19, 46f, 38f), 38f, derecha = true)
        barra(RectF(medio.left + m, medio.bottom - 52 * u, medio.right - m, medio.bottom - 28 * u), (n ?: 0.0) / 100, if ((n ?: 99.0) < 12) c.naranja else c.violeta)
        val w = (r.width() - g) / 2
        for (i in 0..1) {
            val q = RectF(r.left + i * (w + g), abajo.top, r.left + i * (w + g) + w, abajo.bottom); caja(q); val yt = q.top + base(28f, 48f, 40f); val yv = q.top + base(98f, 104f, 104f); val an2 = q.width() - 2 * m
            if (i == 0) {
                rotulo("Ahora", q.left + m, yt, 40f); val l = d.valor(Clave.CONSUMO_L100)
                dato(q.left + m, yv, num(l ?: d.valor(Clave.CONSUMO_LH), 1), if (l == null && d.valor(Clave.CONSUMO_LH) != null) "L/h" else "L/100 km", 104f, 40f, 10f, max = an2)
            } else {
                rotulo("Gastaste", q.left + m, yt, 40f, max = an2 * 0.52f); rotulo(num(cv?.valor, 2) + " L", q.right - m, yt, 40f, max = an2 * 0.42f, derecha = true)
                val plata = cv?.let { x -> Nucleo.precioLitro?.times(x.valor) }
                dato(q.left + m, yv, if (plata == null) "--" else "$ " + "%,d".format(java.util.Locale.US, plata.roundToLong()).replace(',', '.'), "", 104f, 40f, 0f, max = an2)
            }
        }
    }

    private class Aguja(val clave: Clave, val nombre: String, val lo: Double, val hi: Double, val rojo: Double?, val nota: String)
    private val agujas = listOf(Aguja(Clave.TEMP_MOTOR, "Refrigerante", 40.0, 130.0, 110.0, "Rojo desde 110 °C"), Aguja(Clave.RPM, "RPM", 0.0, 7000.0, 5800.0, "Rojo desde 5.800"),
        Aguja(Clave.VOLTAJE, "Voltaje", 11.0, 15.0, null, "Lo mide el adaptador"), Aguja(Clave.CARGA, "Carga del motor", 0.0, 100.0, null, "Lo que le pedís"))
    private val cortos = mapOf(Clave.TEMP_MOTOR to "Refrigerante", Clave.MAP to "Admisión", Clave.TEMP_ADMISION to "Aire admisión", Clave.AVANCE to "Avance", Clave.AJUSTE_CORTO to "Mezcla, corto", Clave.AJUSTE_LARGO to "Mezcla, largo", Clave.TIEMPO_MOTOR to "En marcha",
        Clave.CONSUMO_LH to "Consumo", Clave.TURBO to "Turbo", Clave.TEMP_AFUERA to "Afuera", Clave.BAROMETRO to "Ambiente", Clave.CARGA_ABS to "Carga abs.", Clave.CARGA to "Carga", Clave.PEDAL to "Pedal", Clave.MAF to "Aire", Clave.NIVEL_CRUDO to "Flotador", Clave.CAUDAL to "Nafta", Clave.CAUDAL_MASA to "Inyectado",
        Clave.LAMBDA to "Lambda", Clave.PRESION_RIEL to "Inyección", Clave.PAR to "Par", Clave.PAR_MAXIMO to "Par máximo", Clave.ETANOL to "Etanol", Clave.KM_BORRADO to "Borrado", Clave.KM_FALLA to "Con falla")
    /** En la lista van sin decimales: no dicen nada y achican el nombre. */
    private val enteros = setOf(Clave.BAROMETRO, Clave.MAF, Clave.AVANCE)
    private val ordenMotor = listOf(Clave.RPM, Clave.TEMP_MOTOR, Clave.CARGA, Clave.ACELERADOR, Clave.MAP, Clave.TEMP_ADMISION, Clave.AVANCE, Clave.VOLTAJE, Clave.AJUSTE_CORTO, Clave.AJUSTE_LARGO, Clave.TIEMPO_MOTOR, Clave.CONSUMO_LH)

    /** Lo que el auto contestó alguna vez en esta conexión: así las pestañas no aparecen y desaparecen. */
    private val contestados = LinkedHashSet<Clave>()
    private val listaMotor = (ordenMotor + Clave.NIVEL + Clave.NIVEL_CRUDO + Pids.lista.map { it.clave } + Clave.TURBO).distinct().filter { it != Clave.ESTADO_MEZCLA && it != Clave.VELOCIDAD }

    private fun motor(r: RectF, ancha: Boolean) {
        if (Nucleo.obd.estado != EstadoObd.CONECTADO) {
            contestados.clear()
            caja(r); letra(c.texto, 64f, 700, Paint.Align.CENTER); texto(faltaObd()?.first ?: "", r.centerX(), r.centerY() - 14 * u, r.width() * 0.9f)
            letra(c.texto2, 40f, 600, Paint.Align.CENTER); texto(if (!Nucleo.hayObd) "Elegí el adaptador en el celu" else Nucleo.obd.detalle, r.centerX(), r.centerY() + 54 * u, r.width() * 0.92f); return
        }
        for (q in listaMotor) if (d.valor(q) != null) contestados += q
        // Doce por pestaña, u ocho en la pantalla baja, siempre en el mismo orden; todas las que hagan falta.
        val listas = listaMotor.filter { it in contestados }.chunked(if (ancha) 8 else 12)
        partes(r, listOf<(RectF) -> Unit>({ z ->
            val w = (z.width() - g) / 2; val h = (z.height() - g) / 2; val hu = h / u
            agujas.forEachIndexed { i, a ->
                val q = RectF(z.left + i % 2 * (w + g), z.top + i / 2 * (h + g), z.left + i % 2 * (w + g) + w, z.top + i / 2 * (h + g) + h); caja(q)
                val x = q.left + 36 * u; val an = q.width() - 72 * u; val v = d.valor(a.clave); val pasado = v != null && a.rojo != null && v >= a.rojo
                if (ancha) {
                    rotulo(a.nombre, x, q.top + 58 * u, 44f, max = an); dato(x, q.bottom - 72 * u, num(v, a.clave.decimales), if (a.clave == Clave.RPM) "" else a.clave.unidad, 124f, 48f, 12f, if (pasado) c.rojo else c.texto, an)
                    barra(RectF(x, q.bottom - 46 * u, x + an, q.bottom - 22 * u), ((v ?: a.lo) - a.lo) / (a.hi - a.lo), if (pasado) c.rojo else c.acento, a.rojo?.let { (it - a.lo) / (a.hi - a.lo) }); return@forEachIndexed
                }
                rotulo(a.nombre, x, q.top + base(32f, 50f, 42f), 42f, max = an)
                dato(x, q.top + base(82 + (hu - 82 - 150 - 81 - 32) / 2, 150f, 150f), num(v, a.clave.decimales), if (a.clave == Clave.RPM) "" else a.clave.unidad, 150f, 48f, 12f, if (pasado) c.rojo else c.texto, an)
                val y = q.bottom - 113 * u
                barra(RectF(x, y, x + an, y + 20 * u), ((v ?: a.lo) - a.lo) / (a.hi - a.lo), if (pasado) c.rojo else c.acento, a.rojo?.let { (it - a.lo) / (a.hi - a.lo) })
                rotulo(a.nota, x, q.top + base(hu - 32 - 41, 41f, 34f), 34f, max = an)
            }
        }) + listas.map { lista -> { z: RectF ->
            caja(z)
            val w = (z.width() - (72 + 56) * u) / 2; val h = (z.height() - 12 * u) / (if (ancha) 4 else 6); val gr = if (ancha) 1.35f else 1f
            lista.forEachIndexed { i, q ->
                val x = z.left + 36 * u + i % 2 * (w + 56 * u); val y = z.top + 6 * u + i / 2 * h
                if (i > 1) { p.color = c.pista; k.drawRect(x, y, x + w, y + 2 * u, p) }
                val v = d.valor(q); val reloj = q == Clave.TIEMPO_MOTOR
                val ocupa = dato(x + w, y + h / 2 + 21 * gr * u, if (reloj && v != null) reloj((v * 1000).toLong()) else num(v, if (q in enteros) 0 else q.decimales), if (reloj) "" else q.unidad, 60f * gr, 32f * gr, 8f, max = w * 0.6f, derecha = true)
                // El nombre usa lo que deja el número, siempre con aire en el medio.
                rotulo(cortos[q] ?: q.nombre, x, y + h / 2 + 13 * gr * u, 36f * gr, max = w - ocupa - 26 * u)
            }
        } })
    }

    private fun estado(r: RectF) {
        if (System.currentTimeMillis() - tFaltan > 3000) { faltan = Permisos.faltan(ctx); tFaltan = System.currentTimeMillis() }
        val obd = faltaObd(); val gps = d.leer(Clave.LATITUD) != null
        val problema = when { faltan.isNotEmpty() -> "Falta: ${faltan.first().second}" + if (faltan.size > 1) " y ${faltan.size - 1} más" else ""; obd != null -> obd.first; !gps -> "Sin señal de GPS"; else -> null }
        val baja = r.height() < 700 * u; val a = RectF(r.left, r.top, r.right, r.top + (if (baja) 104 else 150) * u); caja(a)
        val ix = a.left + 72 * u; val e = 3 * u; p.style = Paint.Style.STROKE; p.strokeWidth = 2 * e; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND; p.color = if (problema == null) c.verde else c.naranja
        k.drawCircle(ix, a.centerY(), 9 * e, p)
        if (problema == null) k.drawPath(Path().apply { moveTo(ix - 4 * e, a.centerY() + 0.3f * e); lineTo(ix - 1.2f * e, a.centerY() + 3 * e); lineTo(ix + 4 * e, a.centerY() - 2.5f * e) }, p)
        else { k.drawLine(ix, a.centerY() - 4.5f * e, ix, a.centerY() + 0.8f * e, p); k.drawPoint(ix, a.centerY() + 4.5f * e, p) }
        p.style = Paint.Style.FILL
        rotulo(problema ?: "Todo en orden", a.left + 136 * u, a.centerY() + 19 * u, 54f, c.texto, a.width() - 172 * u)
        val w = (r.width() - g) / 2
        fun lista(q: RectF, titulo: String, l: List<Triple<String, String, Int>>) {
            caja(q); val x = q.left + 32 * u; val x1 = q.right - 32 * u
            if (!baja) rotulo(titulo, x, q.top + base(28f, 43f, 36f), 36f, max = q.width() - 64 * u)
            val y0 = q.top + (if (baja) 8 else 71) * u; val h = (q.bottom - 10 * u - y0) / l.size
            l.forEachIndexed { i, (n, v, col) ->
                val y = y0 + i * h; if (i > 0) { p.color = c.pista; k.drawRect(x, y, x1, y + 2 * u, p) }
                val m = y + h / 2; p.color = col; k.drawCircle(x + 10 * u, m, 10 * u, p)
                letra(c.texto2, 34f, 600); val av = min(tx.measureText(v), q.width() * 0.45f); rotulo(v, x1, m + 12 * u, 34f, max = q.width() * 0.45f, derecha = true)
                rotulo(n, x + 38 * u, m + 14 * u, 38f, c.texto, x1 - x - 54 * u - av)
            }
        }
        lista(RectF(r.left, a.bottom + g, r.left + w, r.bottom), "Conexiones", buildList {
            add(Triple("OBD2", if (Nucleo.hayObd) Nucleo.obd.estado.texto else "Sin elegir", obd?.second ?: c.verde))
            add(Triple("GPS", if (gps) "Con señal" else "Sin señal", if (gps) c.verde else c.naranja))
            add(Triple("Permisos", if (faltan.isEmpty()) "Todos" else "Faltan ${faltan.size}", if (faltan.isEmpty()) c.verde else c.naranja))
            val baro = Nucleo.sensores.barometro != null; add(Triple("Barómetro", if (baro) "Sí" else "No tiene", if (baro) c.verde else c.sin))
        })
        lista(RectF(r.right - w, a.bottom + g, r.right, r.bottom), "De dónde sale cada dato", listOf(Clave.VELOCIDAD to "Velocidad", Clave.LATITUD to "Ubicación", Clave.NIVEL to "Combustible", Clave.AUTONOMIA to "Autonomía", Clave.RUMBO to "Rumbo", Clave.ODOMETRO to "Odómetro").map { (q, n) ->
            val m = d.leer(q)
            Triple(n, when (m?.fuente) { null -> "No hay"; Fuente.AUTO -> "Auto"; Fuente.OBD -> "OBD2"; Fuente.GPS -> "GPS"; Fuente.CELU -> "Celu"; Fuente.CALCULO -> "Calculada" }, if (m == null) c.sin else c.verde)
        })
    }
}
