@file:Suppress("MISSING_DEPENDENCY_CLASS", "MISSING_DEPENDENCY_SUPERCLASS")
package com.tablero.app.auto

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.google.android.apps.auto.sdk.CarActivity
import com.google.android.apps.auto.sdk.CarActivityService
import com.tablero.app.nucleo.Nucleo
import com.tablero.app.nucleo.ReglasViaje
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * La otra forma de estar en Android Auto: en vez de pedirle una pantalla armada, la app recibe una propia y los
 * toques le llegan directo, sin los 300 ms de espera. Es lo que usan Fermata Auto y AA Torque, con la librería de
 * Google para proyectar (`libs/aauto.aar`), que no es pública. Es la que viene prendida; si en algún auto no aparece, se
 * apaga en Ajustes y vuelve la otra (`ServicioAuto`). Nunca se ven las dos.
 */
class ServicioTactil : CarActivityService() {
    override fun getCarActivity(): Class<out CarActivity> = PantallaTactil::class.java

    companion object {
        fun prender(c: Context, si: Boolean) {
            Nucleo.ajustes.tactil = si
            fun poner(k: Class<*>, x: Boolean) = ComponentName(c, k).let { n -> val e = if (x) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED; if (c.packageManager.getComponentEnabledSetting(n) != e) c.packageManager.setComponentEnabledSetting(n, e, PackageManager.DONT_KILL_APP) }
            // Primero la que entra: así nunca quedan las dos apagadas.
            if (si) { poner(ServicioTactil::class.java, true); poner(ServicioAuto::class.java, false) } else { poner(ServicioAuto::class.java, true); poner(ServicioTactil::class.java, false) }
            if (!si) Sentidos.apagar() else if (Nucleo.conectado) Sentidos.prender(c)
        }
        /** Hasta la 2.7.4 se podían ver las dos, o ninguna de las nuevas: se empareja con lo elegido, una sola vez. */
        fun acomodar(c: Context) { val p = Nucleo.ajustes.p; if (!p.getBoolean("unaSola", false)) { runCatching { prender(c, Nucleo.ajustes.tactil) }; p.edit().putBoolean("unaSola", true).apply() } }
    }
}

class PantallaTactil : CarActivity() {
    private var vista: VistaTactil? = null
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Nucleo.iniciar(applicationContext)
        setIgnoreConfigChanges(-1)
        // La barra y el menú de la librería taparían el diseño. Si la versión del auto no los tiene, no pasa nada.
        runCatching { carUiController.statusBarController.hideAppHeader() }; runCatching { carUiController.menuController.hideMenuButton() }
        vista = VistaTactil(this).also { setContentView(it) }
    }
    override fun onStart() { super.onStart(); com.tablero.app.nucleo.Registro.evento("Tablero abierto en el auto, interfaz táctil"); Nucleo.mirar("tactil ${hashCode()}", true); vista?.andar(true) }
    override fun onStop() { vista?.andar(false); com.tablero.app.nucleo.Registro.evento("Tablero cerrado en el auto"); Nucleo.mirar("tactil ${hashCode()}", false); super.onStop() }
    override fun onDestroy() { vista?.cerrar(); vista = null; super.onDestroy() }
    override fun onBackPressed() { if (vista?.volver() != true) super.onBackPressed() }
    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); vista?.invalidate() }
}

/** El mismo dibujo de siempre, con botones propios. Cada toque se ve en el cuadro siguiente. */
@SuppressLint("ViewConstructor")
class VistaTactil(c: Context) : View(c) {
    private enum class Capa { NADA, MAS, TERMINAR, AUTO }
    /** El viaje en que la persona dejó la pregunta para después: no se le insiste. */
    private var despues = 0L
    private val dibujo = Dibujo(c.applicationContext).apply { conBarra = false }
    private var seccion = Seccion.TABLERO; private var apretado: String? = null
    // La capa de arriba, la que se está yendo, y desde cuándo.
    private var capa = Capa.NADA; private var capaVieja = Capa.NADA; private var tCapa = 0L
    /** La fila de «Más» que se abrió, mientras crece. */
    private var fila: android.graphics.RectF? = null
    private fun poner(x: Capa) { if (x != capa) { capaVieja = capa; capa = x; tCapa = SystemClock.uptimeMillis() } }
    private val oscuro get() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private val dpi get() = resources.configuration.densityDpi.takeIf { it > 0 } ?: 240

    private var andando = false
    private val tic = object : Runnable { override fun run() { invalidate(); if (andando) postDelayed(this, 500) } }
    private val alAvisar: (String) -> Unit = { postInvalidate() }
    fun andar(si: Boolean) { andando = si; removeCallbacks(tic); if (si) { desde = SystemClock.uptimeMillis(); Nucleo.alAvisar += alAvisar; post(tic) } else Nucleo.alAvisar -= alAvisar }
    fun cerrar() { andar(false); dibujo.cerrar() }

    /* ---------- dibujar ---------- */

    private var de: Seccion? = null; private var lado = 1; private var desde = 0L
    // Pasar de parte: el dedo la lleva, y al soltarla termina sola.
    private var meta = 0f; private var inicio = 0f; private var tMeta = 0L; private var suelta = false

    // Qué tan rápido dibuja, para el registro: un resumen por minuto.
    private var cuadros = 0; private var peor = 0L; private var suma = 0L; private var tarde = 0; private var tResumen = 0L
    override fun onDraw(k: Canvas) {
        val a = System.nanoTime(); try { dibujar(k) } catch (e: RuntimeException) { com.tablero.app.nucleo.Registro.falla("dibujar ${seccion.nombre}", e) }
        val d = (System.nanoTime() - a) / 1000; cuadros++; suma += d; if (d > peor) peor = d; if (d > 16_000) tarde++
        val t = SystemClock.uptimeMillis(); if (t - tResumen > 60_000) { if (tResumen > 0) com.tablero.app.nucleo.Registro.evento("Dibujo: $cuadros cuadros, ${suma / cuadros / 1000.0} ms de promedio, el peor ${peor / 1000.0}, tarde $tarde; pantalla $width x $height a $dpi, en ${seccion.nombre}"); tResumen = t; cuadros = 0; peor = 0; suma = 0; tarde = 0 }
    }
    private fun dibujar(k: Canvas) {
        val t = SystemClock.uptimeMillis()
        if (!Nucleo.ajustes.asistente) return dibujo.cartel(k, width, height, oscuro, dpi, "Falta configurar Tablero", "Continuá la configuración en el celular. Cuando termines, seguís acá.", null, null, null)
        if (suelta) {
            val f = ((t - tMeta) / 220f).coerceIn(0f, 1f); dibujo.pagina = inicio + (meta - inicio) * (1 - (1 - f) * (1 - f) * (1 - f))
            if (f < 1f) postInvalidateOnAnimation() else suelta = false
        }
        var sigue = false
        val g = ((t - tCapa) / if (capa == Capa.NADA) 200f else 420f).coerceIn(0f, 1f); if (g >= 1f) capaVieja = Capa.NADA else sigue = true
        val fi = fila; val abre = ((t - desde) / 340f).coerceIn(0f, 1f); if (fi != null && abre >= 1f) fila = null
        when {
            fi != null && abre < 1f -> { sigue = true; dibujo.mas(k, width, height, oscuro, dpi, null, toca = false); dibujo.abrirse(k, width, height, fi, abre, oscuro) { laSeccion(k, t) } }
            capa != Capa.MAS || g < 0.5f -> if (laSeccion(k, t)) sigue = true
        }
        if (capa == Capa.MAS) dibujo.mas(k, width, height, oscuro, dpi, apretado, g)
        else if (capaVieja == Capa.MAS && fi == null) dibujo.mas(k, width, height, oscuro, dpi, null, 1 - g, false)
        if (capa == Capa.TERMINAR || capaVieja == Capa.TERMINAR) {
            val v = Nucleo.viaje
            if (v == null) { if (capa == Capa.TERMINAR) poner(Capa.NADA) }
            else { val min = (System.currentTimeMillis() - v.inicio) / 60_000; val va = capa == Capa.TERMINAR
                dibujo.cartel(k, width, height, oscuro, dpi, "¿Terminar el viaje?", if (!ReglasViaje.seGuarda(v.km)) "Todavía no llega a 500 m: si lo terminás ahora, no se guarda." else "Llevás ${dibujo.num(v.km, 1)} km en $min minutos.", "Terminar", "Seguir", apretado, if (va) g * 1.6f else 1 - g, va) }
        }
        // «¿En qué auto vas?», si tiene varios y éste no se identificó. Contestada en otro lado, se va sola.
        val duda = Nucleo.preguntaAuto()
        if (duda != null && capa == Capa.NADA && duda.id != despues) poner(Capa.AUTO) else if (duda == null && capa == Capa.AUTO) poner(Capa.NADA)
        if (capa == Capa.AUTO || capaVieja == Capa.AUTO) { val va = capa == Capa.AUTO; dibujo.elegir(k, width, height, oscuro, dpi, "¿En qué auto vas?", "Lo pregunto una sola vez: después lo reconozco", autos().map { "auto${it.id}" to it.nombre } + ("despues" to "Después"), apretado, if (va) g * 1.6f else 1 - g, va) }
        Nucleo.aviso?.takeIf { Nucleo.ajustes.cartelesAuto }?.let { (hora, x) -> val e = System.currentTimeMillis() - hora; if (e in 0..4500) { dibujo.aviso(k, width, dpi, oscuro, x, if (e < 4200) e / 300f else (4500 - e) / 300f); if (e < 300 || e > 4200) sigue = true else postInvalidateDelayed(4200 - e) } }
        if (sigue) postInvalidateOnAnimation()
    }
    // Leerlos en cada cuadro trabaría el dibujo.
    private var losAutos: List<com.tablero.app.datos.Auto> = emptyList(); private var tAutos = 0L
    private fun autos(): List<com.tablero.app.datos.Auto> { val t = SystemClock.uptimeMillis(); if (losAutos.isEmpty() || t - tAutos > 5000) { losAutos = Nucleo.opciones().take(3); tAutos = t }; return losAutos }

    /** La sección con sus botones. Devuelve si todavía se está moviendo. */
    private fun laSeccion(k: Canvas, t: Long): Boolean {
        val f = ((t - desde) / 260f).coerceIn(0f, 1f); val viene = de; dibujo.entra = ((t - desde - 60) / 620f).coerceIn(0f, 1f).let { 1 - (1 - it) * (1 - it) * (1 - it) }
        if (viene != null && f < 1f) dibujo.todo(k, width, height, Rect(0, 0, width, height), seccion, oscuro, viene, 1 - (1 - f) * (1 - f) * (1 - f), lado, dpi)
        else { de = null; dibujo.todo(k, width, height, Rect(0, 0, width, height), seccion, oscuro, dpi = dpi) }
        dibujo.botones(k, width, height, seccion, oscuro, dpi, apretado)
        return dibujo.entra < 1f || dibujo.creciendo
    }

    /* ---------- tocar ---------- */

    private var x0 = 0f; private var y0 = 0f; private var pasada = false
    /** Con correr el dedo esto ya pasa de parte, sin esperar a que se levante: unos 3 mm. */
    private val umbral get() = max(ViewConfiguration.get(context).scaledTouchSlop.toFloat(), 14f * dpi / 160)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = e.x; y0 = e.y; pasada = false
                apretado = dibujo.toques.firstOrNull { it.first.contains(e.x, e.y) }?.second
                // Las tarjetas también son botones: se encienden al apoyar el dedo.
                if (apretado == null && capa == Capa.NADA && dibujo.enSolapa(e.x, e.y) == 0) dibujo.brillo = dibujo.zona(e.x, e.y)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (!pasada && capa == Capa.NADA && seccion.conPartes && dibujo.cuantas > 1 && abs(e.x - x0) > umbral && abs(e.x - x0) > abs(e.y - y0)) {
                    pasada = true; apretado = null; dibujo.brillo = null; ir((if (suelta) meta else dibujo.pagina).roundToInt() + if (e.x < x0) 1 else -1)
                }
                if (pasada) return true
                if (apretado != null && dibujo.toques.none { it.second == apretado && it.first.contains(e.x, e.y) }) { apretado = null; invalidate() }
                if (dibujo.brillo?.r?.contains(e.x, e.y) == false) { dibujo.brillo = null; invalidate() }
            }
            MotionEvent.ACTION_UP -> {
                val id = apretado; apretado = null; val z = dibujo.brillo; dibujo.brillo = null
                if (pasada) Unit
                else if (id != null) tocar(id)
                else if (z != null) { if (z.a == Seccion.GRAFICOS) dibujo.elegir(z.parte, z.r.takeIf { seccion == Seccion.GRAFICOS }); pasar(z.a, if (z.a == Seccion.GRAFICOS) 0 else z.parte) }
                else if (capa == Capa.NADA && seccion.conPartes) dibujo.enSolapa(e.x, e.y).let { if (it != 0) ir(dibujo.pagina.roundToInt() + it) }
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { apretado = null; dibujo.brillo = null; invalidate() }
        }
        return true
    }
    private fun ir(n: Int) { inicio = dibujo.pagina; meta = n.coerceIn(0, dibujo.cuantas - 1).toFloat(); tMeta = SystemClock.uptimeMillis(); suelta = true; invalidate() }

    private fun tocar(id: String) {
        when (id) {
            "mas" -> poner(Capa.MAS)
            "volver", "no" -> poner(Capa.NADA)
            "grabar" -> if (Nucleo.viaje != null) poner(Capa.TERMINAR) else Nucleo.empezar { postInvalidate() }
            "si" -> { poner(Capa.NADA); Nucleo.detener { postInvalidate() } }
            "rango" -> Nucleo.otroRango()
            "clima" -> com.tablero.app.nucleo.Clima.ya()
            "despues" -> { despues = Nucleo.viaje?.id ?: 0; poner(Capa.NADA) }
            else -> if (id.startsWith("auto")) { Nucleo.viaje?.let { v -> Nucleo.confirmarViaje(v.id, true, id.drop(4).toLong()) }; despues = Nucleo.viaje?.id ?: 0; poner(Capa.NADA) } else Seccion.entries.getOrNull(id.drop(1).toIntOrNull() ?: -1)?.let { pasar(it, 0) }
        }
        invalidate()
    }
    private fun pasar(s: Seccion, parte: Int) {
        com.tablero.app.nucleo.Registro.evento("Toque: ${s.nombre}")
        if (s != seccion) { val deMas = capa == Capa.MAS; de = if (deMas) null else seccion; fila = if (deMas) dibujo.toques.firstOrNull { it.second == "s${s.ordinal}" }?.first else null; lado = if (s.ordinal > seccion.ordinal) 1 else -1; desde = SystemClock.uptimeMillis(); seccion = s; suelta = false; dibujo.pagina = parte.toFloat() }
        poner(Capa.NADA); invalidate()
    }
    fun volver(): Boolean { if (capa != Capa.NADA) { if (capa == Capa.AUTO) despues = Nucleo.viaje?.id ?: 0; poner(Capa.NADA); invalidate(); return true }; if (seccion != Seccion.TABLERO) { tocar("s0"); return true }; return false }
}
