package com.tablero.app.auto

import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import androidx.car.app.*
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.*
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.versioning.CarAppApiLevels
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.tablero.app.R
import com.tablero.app.nucleo.Clave
import com.tablero.app.nucleo.Clima
import com.tablero.app.nucleo.Nucleo
import com.tablero.app.nucleo.ReglasViaje

/** La pantalla del auto: [Dibujo] sobre todo el lugar disponible, y los botones que pone Android Auto. */
class Pantalla(c: CarContext) : Screen(c), SurfaceCallback {
    // Se dibuja en un hilo aparte: en el principal, cada toque esperaba a que terminara el dibujo.
    private val hilo = HandlerThread("dibujo", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val h = Handler(hilo.looper)
    private val candado = Any()
    @Volatile private var sup: Surface? = null
    @Volatile private var ancho = 0; @Volatile private var alto = 0
    @Volatile private var libre: Rect? = null
    @Volatile private var dpi = 240
    private var dibujo = Dibujo(c)
    @Volatile private var grababa: Boolean? = null
    /** Siempre abre en Inicio: no se recuerda la última. */
    @Volatile var seccion = 0; private set

    private val tic = object : Runnable { override fun run() { refrescar(); h.postDelayed(this, 500) } }

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) { carContext.getCarService(AppManager::class.java).setSurfaceCallback(this@Pantalla) }
            override fun onStart(owner: LifecycleOwner) { h.post(tic) }
            override fun onStop(owner: LifecycleOwner) { h.removeCallbacks(tic); h.removeCallbacks(cuadro); de = null }
            override fun onDestroy(owner: LifecycleOwner) { synchronized(candado) { sup = null }; hilo.quitSafely(); dibujo.cerrar() }
        })
    }

    private var de: Seccion? = null; private var lado = 1; private var desde = 0L
    private val cuadro = object : Runnable {
        override fun run() { pintar(); if (de != null) h.postDelayed(this, 16) }
    }

    fun ir(n: Int, a: Int = 0) {
        val nueva = (n + Seccion.entries.size) % Seccion.entries.size
        if (nueva == seccion) return
        val antes = Seccion.entries[seccion]; val hacia = if (n > seccion) 1 else -1
        seccion = nueva; parte = a
        h.removeCallbacks(cuadro)
        // Adelante de todo lo que esté en la fila: el toque se ve en el cuadro siguiente.
        h.postAtFrontOfQueue { h.removeCallbacks(deslizar); dibujo.pagina = a.toFloat(); de = antes; lado = hacia; desde = SystemClock.uptimeMillis(); cuadro.run() }
    }

    private var pregunte = 0L
    private fun refrescar() { Nucleo.preguntaAuto()?.let { v -> if (v.id != pregunte) { pregunte = v.id; carContext.mainExecutor.execute { runCatching { screenManager.push(CualAuto(carContext, v.id)) } } } }; pintar(); if (grababa != null && grababa != (Nucleo.viaje != null)) alCambiar() }
    private fun alCambiar() = carContext.mainExecutor.execute { runCatching { invalidate() }; h.post { pintar() } }

    private fun boton() = Action.Builder().apply { if (carContext.carAppApiLevel >= CarAppApiLevels.LEVEL_5) setFlags(Action.FLAG_IS_PERSISTENT) }
    private fun icono(r: Int, color: CarColor? = null) = CarIcon.Builder(IconCompat.createWithResource(carContext, r)).apply { if (color != null) setTint(color) }.build()

    /**
     * Los botones son de Android Auto y no dibujos: los toques sobre un dibujo llegan con demora, casi seguro
     * porque espera por si es un doble toque. Arriba, detener y «Más», y en los gráficos el tiempo; al costado, las cuatro secciones principales.
     */
    override fun onGetTemplate(): Template {
        val graba = Nucleo.viaje != null; grababa = graba
        val rapida = if (carContext.carAppApiLevel >= CarAppApiLevels.LEVEL_2) runCatching {
            val actual = Seccion.entries[seccion]
            fun color(si: Boolean) = if (si) ACENTO else CarColor.DEFAULT
            val arriba = ActionStrip.Builder()
            if (actual.conRango) arriba.addAction(boton().setTitle(Nucleo.textoRango()).setOnClickListener { otroRango() }.build())
            else if (actual == Seccion.CLIMA) arriba.addAction(boton().setIcon(icono(R.drawable.ic_actualizar)).setOnClickListener { Clima.ya(); pintar() }.build())
            arriba.addAction(botonGrabar(graba))
                .addAction(boton().setIcon(icono(if (actual.alCostado) R.drawable.ic_secciones else R.drawable.ic_secciones_lleno, color(!actual.alCostado))).setOnClickListener { screenManager.push(Mas(carContext, this)) }.build())
            val costado = ActionStrip.Builder()
            for (s in Seccion.entries.filter { it.alCostado }) costado.addAction(boton().setIcon(icono(if (s == actual) s.lleno else s.icono, color(s == actual))).setOnClickListener { tocarSeccion(s.ordinal) }.build())
            NavigationTemplate.Builder().setActionStrip(arriba.build()).setMapActionStrip(costado.build()).build()
        }.onFailure { Log.w("Pantalla", "Este Android Auto no acepta los botones del costado", it) }.getOrNull() else null
        dibujo.conBarra = rapida == null
        if (rapida != null) return rapida
        // Un Android Auto viejo: las flechas arriba y la barra dibujada abajo.
        return NavigationTemplate.Builder().setActionStrip(ActionStrip.Builder()
            .addAction(boton().setIcon(icono(R.drawable.ic_antes)).setOnClickListener { ir(seccion - 1) }.build())
            .addAction(boton().setIcon(icono(R.drawable.ic_despues)).setOnClickListener { ir(seccion + 1) }.build())
            .addAction(boton().setIcon(icono(R.drawable.ic_secciones)).setOnClickListener { screenManager.push(Secciones(carContext, this)) }.build())
            .addAction(botonGrabar(graba)).build()).build()
    }

    private fun botonGrabar(graba: Boolean) = boton().setIcon(icono(if (graba) R.drawable.ic_detener else R.drawable.ic_grabar, CarColor.RED))
        .setOnClickListener { if (Nucleo.viaje != null) screenManager.push(Confirmar(carContext)) else Nucleo.empezar { alCambiar() } }.build()

    /** Tocar la sección en la que ya se está: en Gráficos pasa a la otra parte, y en Altura cambia el tiempo. */
    private fun tocarSeccion(n: Int) {
        if (n != seccion) { ir(n); invalidate() }
        else if (Seccion.entries[n].conRango) otroRango()
    }
    /** El dibujo cambia ya; el texto del botón, cuando Android Auto vuelve a pedir la pantalla. */
    private fun otroRango() { Nucleo.otroRango(); h.postAtFrontOfQueue { pintar() }; invalidate() }

    @Volatile private var parte = 0
    private var parteDesde = 0L; private var parteDe = 0f
    private val deslizar = object : Runnable {
        override fun run() {
            val t = ((SystemClock.uptimeMillis() - parteDesde) / 280f).coerceIn(0f, 1f)
            dibujo.pagina = parteDe + (parte - parteDe) * (1f - (1f - t) * (1f - t) * (1f - t))
            pintar(); if (t < 1f) h.postDelayed(this, 16)
        }
    }
    private val crecer = object : Runnable { override fun run() { pintar(); if (dibujo.creciendo) h.postDelayed(this, 16) } }
    private fun pasar(n: Int) {
        val a = n.coerceIn(0, dibujo.cuantas - 1)
        if (a == parte) return
        parte = a; h.removeCallbacks(deslizar)
        h.postAtFrontOfQueue { parteDe = dibujo.pagina; parteDesde = SystemClock.uptimeMillis(); deslizar.run() }
    }

    // Deslizar sobre los gráficos. Android Auto avisa cuánto se corrió: positivo, hacia la izquierda.
    private var corrido = 0f; private var tCorrido = 0L
    /** Un deslizamiento pasa una sola parte, por más largo que sea. */
    private var paso = false
    override fun onScroll(dx: Float, dy: Float) {
        if (!Seccion.entries[seccion].conPartes) return
        val t = SystemClock.uptimeMillis(); if (t - tCorrido > 400) { corrido = 0f; paso = false }
        tCorrido = t; corrido += dx
        if (!paso && kotlin.math.abs(corrido) > 20 && kotlin.math.abs(dx) > kotlin.math.abs(dy)) { pasar(parte + if (corrido > 0) 1 else -1); paso = true }
    }
    override fun onFling(vx: Float, vy: Float) {
        if (paso && SystemClock.uptimeMillis() - tCorrido < 400) return
        if (Seccion.entries[seccion].conPartes && kotlin.math.abs(vx) > kotlin.math.abs(vy)) pasar(parte + if (vx < 0) 1 else -1)
    }

    /** Android Auto demora 300 ms cada toque por si es doble, y el doble lo manda como un acercamiento de 2: vale como un toque. */
    override fun onScale(x: Float, y: Float, f: Float) { if (f == 2f) onClick(x, y) }

    override fun onSurfaceAvailable(s: SurfaceContainer) { sup = s.surface; ancho = s.width; alto = s.height; if (s.dpi > 0) dpi = s.dpi; h.post { pintar() } }
    override fun onVisibleAreaChanged(a: Rect) { libre = Rect(a); h.post { pintar() } }
    override fun onSurfaceDestroyed(s: SurfaceContainer) { synchronized(candado) { sup = null } }
    override fun onClick(x: Float, y: Float) { if (Seccion.entries[seccion].conPartes) { val a = dibujo.enSolapa(x, y); if (a != 0) { pasar(parte + a); return } }; if (dibujo.tocoRango(x, y)) { otroRango(); return }; dibujo.tocada(x, y)?.let { ir(it) } ?: dibujo.zona(x, y)?.let(::llevar) }

    /** Una tarjeta tocada: se enciende un instante, para que se note, y lleva a su sección. */
    private fun llevar(z: Dibujo.Zona) {
        h.postAtFrontOfQueue { dibujo.brillo = z; pintar() }
        h.postDelayed({ dibujo.brillo = null; if (z.a == Seccion.GRAFICOS) { dibujo.elegir(z.parte, z.r.takeIf { seccion == z.a.ordinal }); crecer.run(); ir(z.a.ordinal) } else ir(z.a.ordinal, z.parte); carContext.mainExecutor.execute { invalidate() } }, 110)
    }

    private fun pintar() = synchronized(candado) { dibujarAhora() }
    private fun dibujarAhora() {
        val s = sup?.takeIf { it.isValid } ?: return
        if (ancho <= 0 || alto <= 0) return
        val t = ((SystemClock.uptimeMillis() - desde) / DURA).coerceIn(0f, 1f)
        if (t >= 1f) de = null
        val f = 1f - (1f - t) * (1f - t) * (1f - t) // frena al llegar
        try {
            val k = s.lockHardwareCanvas()
            try { dibujo.todo(k, ancho, alto, libre?.takeIf { !it.isEmpty } ?: Rect(0, 0, ancho, alto), Seccion.entries[seccion], carContext.isDarkMode, de, f, lado, dpi) }
            finally { s.unlockCanvasAndPost(k) }
        } catch (e: RuntimeException) { Log.w("Pantalla", "No se pudo dibujar", e) } // Android Auto puede sacar la superficie en cualquier momento
    }

    private companion object {
        const val DURA = 240f
        val ACENTO: CarColor = CarColor.createCustom(0xFF0B7F93.toInt(), 0xFF2FC4D6.toInt())
    }
}

/** «¿Terminar el viaje?», para que un toque sin querer no lo corte. */
class Confirmar(c: CarContext) : Screen(c) {
    override fun onGetTemplate(): Template {
        val v = Nucleo.viaje
        val km = String.format(java.util.Locale.US, "%.1f", v?.km ?: 0.0).replace('.', ',')
        val min = v?.let { (System.currentTimeMillis() - it.inicio) / 60_000 } ?: 0
        val corto = v != null && !ReglasViaje.seGuarda(v.km)
        val texto = if (corto) "Todavía no llega a 500 m: si lo terminás ahora, no se guarda." else "Llevás $km km en $min minutos."
        return MessageTemplate.Builder(texto).setTitle("¿Terminar el viaje?").setHeaderAction(Action.BACK)
            .addAction(Action.Builder().setTitle("Terminar").setBackgroundColor(CarColor.RED).setOnClickListener { Nucleo.detener(); screenManager.pop() }.build())
            .addAction(Action.Builder().setTitle("Seguir").setOnClickListener { screenManager.pop() }.build())
            .build()
    }
}

/** Hasta terminar el asistente del celu no se puede usar en el auto. Cuando se termina, entra sola. */
class Configurar(c: CarContext, private val abrir: () -> Screen) : Screen(c) {
    private val h = Handler(android.os.Looper.getMainLooper())
    private val mirar = object : Runnable {
        override fun run() { if (Nucleo.ajustes.asistente) { screenManager.push(abrir()); screenManager.remove(this@Configurar) } else h.postDelayed(this, 1000) }
    }
    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { h.post(mirar) }
            override fun onStop(owner: LifecycleOwner) { h.removeCallbacks(mirar) }
        })
    }
    override fun onGetTemplate(): Template = MessageTemplate.Builder("Continuá la configuración en el celular. Abrí Tablero ahí y, cuando termines, seguís acá.")
        .setTitle("Falta configurar Tablero").setHeaderAction(Action.APP_ICON)
        .setIcon(CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_celu)).setTint(CarColor.createCustom(0xFF0B7F93.toInt(), 0xFF2EC4D6.toInt())).build()).build()
}

/** «Más»: la lista de Android Auto con lo que no tiene botón propio, y un resumen de cada una. */
class Mas(c: CarContext, private val de: Pantalla) : Screen(c) {
    override fun onGetTemplate(): Template {
        val l = ItemList.Builder()
        for (s in Seccion.entries.filter { !it.alCostado }) l.addItem(Row.Builder().setTitle(s.nombre).addText(resumen(s))
            .setImage(CarIcon.Builder(IconCompat.createWithResource(carContext, s.icono)).setTint(CarColor.createCustom(0xFF0B7F93.toInt(), 0xFF2EC4D6.toInt())).build(), Row.IMAGE_TYPE_ICON)
            .setBrowsable(true).setOnClickListener { de.ir(s.ordinal); screenManager.popToRoot(); de.invalidate() }.build())
        return ListTemplate.Builder().setTitle("Más").setHeaderAction(Action.BACK).setSingleList(l.build()).build()
    }
}

/** «¿En qué auto vas?», con la lista de Android Auto. */
class CualAuto(c: CarContext, private val v: Long) : Screen(c) {
    override fun onGetTemplate(): Template {
        val l = ItemList.Builder(); for (a in Nucleo.opciones().take(5)) l.addItem(Row.Builder().setTitle(a.nombre).setOnClickListener { Nucleo.confirmarViaje(v, true, a.id); screenManager.pop() }.build())
        return ListTemplate.Builder().setTitle("¿En qué auto vas?").setHeaderAction(Action.BACK).setSingleList(l.build()).build()
    }
}

/** Todas las secciones juntas, para saltar a una. Si entran menos de ocho, el resto va en otra página. */
class Secciones(c: CarContext, private val de: Pantalla, private val desde: Int = 0) : Screen(c) {
    override fun onGetTemplate(): Template {
        val max = if (carContext.carAppApiLevel >= 2) carContext.getCarService(ConstraintManager::class.java).getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_GRID) else 6
        val todas = Seccion.entries.drop(desde)
        val van = if (todas.size > max) todas.take(max - 1) else todas
        val l = ItemList.Builder()
        for (s in van) l.addItem(GridItem.Builder().setTitle(s.nombre)
            .setImage(CarIcon.Builder(IconCompat.createWithResource(carContext, s.icono)).setTint(CarColor.DEFAULT).build(), GridItem.IMAGE_TYPE_ICON)
            .setOnClickListener { de.ir(s.ordinal); screenManager.popToRoot(); de.invalidate() }.build())
        if (van.size < todas.size) l.addItem(GridItem.Builder().setTitle("Más")
            .setImage(CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_despues)).setTint(CarColor.DEFAULT).build(), GridItem.IMAGE_TYPE_ICON)
            .setOnClickListener { screenManager.push(Secciones(carContext, de, desde + van.size)) }.build())
        return GridTemplate.Builder().setTitle("Secciones").setHeaderAction(Action.BACK).setSingleList(l.build()).build()
    }
}

private fun n(v: Double?, d: Int = 0) = if (v == null) "--" else String.format(java.util.Locale.US, "%.${d}f", v).replace('.', ',')
/** Lo que dice «Más» de cada sección. */
fun resumen(s: Seccion): String = when (s) {
    Seccion.VIAJE -> Nucleo.viaje?.let { v -> "${n(v.km, 1)} km · ${n(v.takeIf { it.segMov > 5 }?.let { it.km / it.segMov * 3600 })} km/h de promedio" } ?: "Sin grabar"
    Seccion.GRAFICOS -> "Velocidad, altura, pendiente y combustible"
    Seccion.CONSUMO -> Nucleo.promedio?.let { "${n(it.valor, 1)} L/100 km de promedio" } ?: "Todavía no hay promedio"
    Seccion.MOTOR -> { val t = Nucleo.datos.valor(Clave.TEMP_MOTOR); if (!Nucleo.hayObd) "Sin OBD2: elegí el adaptador en el celu" else if (t == null) "OBD2 ${Nucleo.obd.estado.texto.lowercase()}" else "${n(t)} °C · " + when { t >= 110 -> "Temperatura alta"; t < 70 -> "Todavía frío"; else -> "Temperatura normal" } }
    Seccion.CLIMA -> Clima.actual()?.let { t -> "${n(t.temp)}° · " + (t.lluviaDesde(System.currentTimeMillis())?.let { "${it.cielo?.nombre} más tarde" } ?: t.cielo?.nombre.orEmpty()) } ?: "Sin clima todavía"
    else -> if (Nucleo.hayObd) "OBD2 ${Nucleo.obd.estado.texto.lowercase()}" else "Sin OBD2"
}
