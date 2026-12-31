package com.tablero.app.celu

import android.annotation.SuppressLint
import android.appwidget.AppWidgetManager
import android.content.*
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import com.getcapacitor.*
import com.getcapacitor.annotation.CapacitorPlugin
import com.tablero.app.*
import com.tablero.app.auto.Permisos
import com.tablero.app.datos.*
import com.tablero.app.nucleo.*
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

/** Un error para mostrar tal cual. */
class Aviso(m: String) : Exception(m)

/** El puente entre la interfaz del celu (`src/`) y [Nucleo]. No calcula nada: sólo cuenta y pide. */
@CapacitorPlugin(name = "Tablero")
class Puente : Plugin() {
    private val n = Nucleo
    // Capacitor atiende todo en un solo hilo: lo que tarda va aparte.
    private val aparte = Executors.newSingleThreadExecutor()
    private var enEspera: PluginCall? = null; private var pedido = "" to 0L
    private lateinit var pedir: ActivityResultLauncher<Array<String>>
    private val buscador by lazy { Buscador(context) }
    private val cambio: () -> Unit = { notifyListeners("cambio", JSObject()) }

    override fun load() {
        cambios += cambio
        pedir = activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            n.acomodar()
            // Si Android ya no muestra el cartel (se negó dos veces), contesta al instante: se abren los ajustes de la app.
            val (id, t) = pedido; if (id.isNotEmpty() && !Permisos.tiene(context, id) && System.currentTimeMillis() - t < 400) runCatching { abrirApp() }
            enEspera?.resolve(permisosJson()); enEspera = null
        }
    }
    override fun handleOnDestroy() { cambios -= cambio; buscador.parar(); aparte.shutdown(); super.handleOnDestroy() }

    private fun js(vararg p: Pair<String, Any?>) = JSObject().apply { p.forEach { (k, v) -> put(k, v ?: JSONObject.NULL) } }
    private fun js(m: Map<String, Any?>) = js(*m.toList().toTypedArray())
    private fun lista(l: Iterable<Any?>) = JSArray().apply { l.forEach { put(it ?: JSONObject.NULL) } }
    private fun js(c: Consumo?) = c?.let { js("valor" to it.valor, "fuente" to it.fuente, "medido" to it.medido) }
    private fun js(a: Auto) = js("id" to a.id, "nombre" to a.nombre, "marca" to a.marca, "modelo" to a.modelo, "anio" to a.anio, "combustible" to a.combustible, "tanque" to a.tanque, "cilindrada" to a.cilindrada, "preferido" to a.preferido, "obd" to n.adaptadores.firstOrNull { it.auto == a.id }?.let { it.nombre ?: "Adaptador" })
    private fun PluginCall.larga(k: String): Long? = if (data.isNull(k)) null else data.optLong(k, -1).takeIf { it >= 0 }
    private fun PluginCall.num(k: String): Double? = if (data.isNull(k)) null else data.optDouble(k).takeIf { !it.isNaN() }
    private fun PluginCall.texto(k: String): String? = if (data.isNull(k)) null else data.optString(k).trim().ifEmpty { null }
    private fun PluginCall.ids(): List<Long> = data.getJSONArray("ids").let { a -> List(a.length()) { a.getLong(it) } }
    private fun PluginCall.probar(f: () -> Any?) { try { val r = f(); if (r is JSObject) resolve(r) else if (r != Despues) resolve() } catch (e: Exception) { reject((e as? Aviso)?.message ?: "Algo salió mal: ${e.message}", e) } }
    /** Lo contesta otro, más tarde. */
    private object Despues
    private fun fondo(c: PluginCall, f: () -> Any?) = aparte.execute { c.probar(f) }
    private fun nucleo(c: PluginCall, f: () -> Any?) = n.h.post { c.probar(f) }
    private fun sinViaje() { if (n.viaje != null) throw Aviso("Primero terminá el viaje que se está grabando.") }

    /** Lo que no cambia mientras la app está abierta. */
    @PluginMethod fun arranque(c: PluginCall) {
        listo = true; Version.mirar(context)
        c.resolve(js("claves" to lista(Clave.entries.map { js("id" to it.id, "nombre" to it.nombre, "unidad" to it.unidad, "decimales" to it.decimales) }), "ventana" to (activity is VentanaCarga), "marca" to textoMarca(), "ajustes" to ajustesJson()))
    }

    /** Todo lo que se ve en un instante. El recorrido va sólo si creció desde el último pedido (`viaje` y `puntos`). */
    @PluginMethod fun estado(c: PluginCall) = c.probar {
        val datos = JSObject(); for (k in Clave.entries) n.datos.leer(k)?.let { datos.put(k.id, js("v" to it.valor, "f" to it.fuente.name)) }
        val ds = n.viaje?.desnivel ?: n.desnivelVivo; Version.mirar(context)
        js("datos" to datos, "hora" to System.currentTimeMillis(), "conectado" to n.conectado, "marca" to n.marcaAuto, "modelo" to n.modeloAuto, "anio" to n.anioAuto, "combustible" to n.combustibleAuto, "auto" to n.auto?.let(::js), "simulado" to n.simulado,
            "rango" to n.ajustes.rango, "correccion" to n.ajustes.correccionAltura,
            "obd" to js("estado" to n.obd.estado.name, "texto" to n.obd.estado.texto, "detalle" to n.obd.detalle, "protocolo" to n.obd.protocolo, "soportados" to n.obd.soportados.size, "equipo" to if (n.emulador && n.hayObd) "Simulado" else n.adaptador?.let { it.nombre ?: "Adaptador" }),
            "instantaneo" to js(n.instantaneo), "promedio" to js(n.promedio), "precioLitro" to n.precioLitro,
            "viaje" to n.viaje?.let { v -> val t = v.traza
                js("id" to v.id, "inicio" to v.inicio, "km" to v.km, "segMov" to v.segMov, "velMax" to v.velMax, "consumo" to js(n.consumoViaje(v)), "origen" to v.origen.name, "modo" to v.modo.clave, "auto" to v.auto, "cierraEn" to n.faltaParaCerrar(), "puntos" to t.size,
                    "traza" to if (c.larga("viaje") == v.id && c.larga("puntos") == t.size.toLong()) null else lista(t.map { lista(it.toList()) })) },
            "desnivel" to if (ds.min == null) JSObject() else js("min" to ds.min, "max" to ds.max, "subida" to ds.subida, "bajada" to ds.bajada),
            "recarga" to n.ajustes.recarga?.let { js("litros" to it.litros, "antes" to it.antes, "despues" to it.despues, "hora" to it.hora, "lleno" to it.lleno, "auto" to n.ajustes.recargaAuto.takeIf { x -> x > 0 }) },
            "clima" to Clima.actual()?.let { t -> js("leido" to t.leido, "temp" to t.temp, "sensacion" to t.sensacion, "icono" to t.icono, "cielo" to t.cielo?.nombre, "viento" to t.viento, "rafagas" to t.rafagas, "humedad" to t.humedad, "fuente" to t.fuente, "lluvia" to t.lluviaDesde(System.currentTimeMillis())?.let { js("t" to it.t, "cielo" to it.cielo?.nombre) },
                "horas" to lista(t.horas.map { js("t" to it.t, "temp" to it.temp, "lluvia" to it.lluvia, "icono" to it.icono) }), "dias" to lista(t.dias.map { js("t" to it.t, "max" to it.max, "min" to it.min, "lluvia" to it.lluvia, "icono" to it.cielo?.icono, "cielo" to it.cielo?.nombre) })) },
            "climaEs" to js("pidiendo" to Clima.pidiendo, "porque" to Clima.porQue(), "hora" to Clima.hora.takeIf { it > 0 }),
            "nube" to js("hay" to Nube.hay, "mail" to Nube.mail, "ultima" to Nube.ultima, "error" to Nube.error, "ocupada" to Nube.ocupada, "conflictos" to Nube.conflictos.size, "cedido" to n.cedido),
            "version" to js("actual" to Version.actual(context), "callada" to Version.callada(context), "nueva" to Version.nueva(context)?.let { js("numero" to it.numero, "url" to it.url, "notas" to it.notas) }),
            "aviso" to n.aviso?.let { js("hora" to it.first, "texto" to it.second) })
    }
    @PluginMethod fun serie(c: PluginCall) = c.probar { js("serie" to lista(n.serie(Clave.porId.getValue(c.getString("clave")!!)))) }
    /** Todos los datos que la app conoce, con el valor de cada fuente. */
    @PluginMethod fun diagnostico(c: PluginCall) = c.probar { js("datos" to lista(Clave.entries.map { k -> js("id" to k.id, "fuentes" to lista(n.datos.fuentes(k).map { js("nombre" to it.fuente.nombre, "v" to it.valor) })) })) }

    /* ---------- viajes ---------- */

    private val CAMPOS = listOf("id", "inicio", "fin", "km", "segMov", "velMax", "litros", "precio", "medido", "fuente", "altMin", "altMax", "subida", "bajada", "simulado", "modo")
    private fun viajeJs(m: Map<String, Any?>, autos: Map<Long, String> = n.base.autos().associate { it.id to it.nombre }) = js(CAMPOS.associateWith { if (it == "fin") m[it] ?: m["inicio"] else m[it] } + ("paradas" to lista(n.base.paradas(m).map { js("desde" to it.desde, "hasta" to it.hasta, "lat" to it.lat, "lon" to it.lon) })) + ("auto" to m["auto"]) + ("autoNombre" to autos[m["auto"]]))
    @PluginMethod fun empezar(c: PluginCall) { n.empezar { c.resolve() } }
    @PluginMethod fun detener(c: PluginCall) { n.detener { c.resolve(js("guardado" to it)) } }
    /** Los de un auto, o los de todos. Los que se pisan con otro esperan a que la persona elija. */
    @PluginMethod fun viajes(c: PluginCall) = fondo(c) { val no = Nube.conflictos.flatMapTo(HashSet()) { listOf(it.first, it.second) }; val de = n.base.autos().associate { it.id to it.nombre }; js("viajes" to lista(n.base.viajes(c.larga("auto")).filter { it["uid"] !in no }.map { viajeJs(it, de) })) }
    /** El dibujo de cada viaje, para las listas: [lat, lon]. */
    @PluginMethod fun trazos(c: PluginCall) = fondo(c) { js("trazos" to lista(c.ids().map { id -> lista(n.base.recorrido(id, 160).map { lista(it.toList()) }) })) }
    /** Los viajes de un día, del primero al último: [hora, lat, lon, velocidad, altura]. Entre todos, no más de `tope` puntos; el archivo exportado los lleva todos. */
    @PluginMethod fun dia(c: PluginCall) = fondo(c) {
        val l = c.ids().mapNotNull { n.base.viaje(it) }.sortedBy { it["inicio"] as Long }.map { it to n.base.puntos(it["id"] as Long) }; val tope = c.getInt("tope", 1000)!!
        val cada = (l.sumOf { it.second.size } + tope - 1) / tope
        js("viajes" to lista(l.map { (v, ps) -> js("viaje" to viajeJs(v), "puntos" to lista(ps.filterIndexed { i, _ -> cada <= 1 || i % cada == 0 || i == ps.size - 1 }.map { lista(listOf(it.t, it.lat, it.lon, it.vel, it.altura)) })) }))
    }
    private fun lugar(p: Pisada?) = p?.let { lista(listOf(it.lat, it.lon)) }
    /** De qué ratos no hay datos, y por qué. */
    @PluginMethod fun huecos(c: PluginCall) = fondo(c) { js("huecos" to lista(Rastro.huecos(n.base, c.larga("desde")!!, minOf(c.larga("hasta")!!, System.currentTimeMillis())).map { js("desde" to it.desde, "hasta" to it.hasta, "por" to it.por, "metros" to it.metros, "de" to lugar(it.de), "a" to lugar(it.a)) })) }
    /** Lo que se movió entre dos trayectos, según el rastro. */
    @PluginMethod fun rato(c: PluginCall) = fondo(c) { val (_, m, marcas) = Rastro.mejor(n.base, c.larga("desde")!!, c.larga("hasta")!!); js("marcas" to marcas, "metros" to Rastro.largo(m), "desde" to m.firstOrNull()?.t, "hasta" to m.lastOrNull()?.t, "puntos" to lista(m.map { lista(listOf(it.lat, it.lon)) })) }
    @PluginMethod fun armar(c: PluginCall) = n.armar(c.larga("desde")!!, c.larga("hasta")!!, c.larga("auto"), Modo.de(c.texto("modo"))) { id -> if (id == null) c.reject("El rastro de ese rato no alcanza para armar un trayecto.") else c.resolve(js("id" to id)) }.let { }
    @PluginMethod fun rastro(c: PluginCall) = fondo(c) { val (k, d) = n.base.cuantoRastro(); js("marcas" to k, "desde" to d, "sincroniza" to Nube.rastro) }
    @PluginMethod fun borrarRastro(c: PluginCall) = aparte.execute { cuenta(c) { if (Nube.rastro) Nube.olvidarRastro() else n.base.borrarRastro(); null } }
    /** Todo lo demás de un viaje. En su propio hilo: puede tener que pedirlo al servidor. */
    @PluginMethod fun detalle(c: PluginCall) { val id = c.larga("id")!!; Thread { c.probar { JSObject.fromJSONObject(Detalle.de(context, id) ?: JSONObject()) } }.start() }
    @PluginMethod fun borrarViaje(c: PluginCall) = fondo(c) { val id = c.larga("id")!!; n.base.borrarViaje(id); Registro.borrar(id); Nube.pronto() }
    private fun compartir(f: File, tipo: String) = activity.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(tipo).putExtra(Intent.EXTRA_STREAM, FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
    @PluginMethod fun exportar(c: PluginCall) = fondo(c) {
        val id = c.larga("id")!!; val f = c.getString("formato")!!; require(f == "gpx" || f == "csv")
        val v = n.base.viaje(id) ?: throw Aviso("Ese viaje ya no está"); val cuando = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date(v["inicio"] as Long)); val ps = n.base.puntos(id)
        val dir = File(context.cacheDir, "exportados").apply { deleteRecursively(); mkdirs() }
        compartir(File(dir, "viaje_$cuando.$f").apply { writeText(if (f == "gpx") Exportar.gpx("Viaje $cuando", ps) else Exportar.csv(ps)) }, if (f == "gpx") "application/gpx+xml" else "text/csv")
    }
    /** Todo lo que se registró de un viaje, también si sigue en marcha. */
    @PluginMethod fun compartirRegistroViaje(c: PluginCall) = fondo(c) { compartir(Registro.comprimir(context, c.larga("id")!!, n.base), "application/zip") }
    /** Mientras se repite un viaje, la pantalla no se apaga. */
    @PluginMethod fun despierta(c: PluginCall) { val si = c.getBoolean("si", false)!!; activity.runOnUiThread { activity.window.run { if (si) addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) } }; c.resolve() }

    /* ---------- autos y cargas ---------- */

    @PluginMethod fun autos(c: PluginCall) = fondo(c) {
        val h = n.base.huellas().entries.groupBy({ it.value }) { Huellas.tipo(it.key) }
        js("autos" to lista(n.opciones().sortedBy { it.id }.map { a -> js(a).put("reconoce", lista(Huellas.ORDEN.filter { it in h[a.id].orEmpty() }.map { Huellas.NOMBRES.getValue(it) }.distinct())) }))
    }
    /** Cómo fue de verdad un viaje: en otro auto, en uno que no es suyo (sin `auto`), a pie o en bici. */
    @PluginMethod fun cambiarViaje(c: PluginCall) = fondo(c) { val a = c.larga("auto"); if (a != null && n.base.autos().none { it.id == a }) throw Aviso("Ese auto ya no está."); n.cambiar(c.larga("id")!!, a, Modo.de(c.texto("modo"))); nucleo(c) { }; Despues }
    @PluginMethod fun preferirAuto(c: PluginCall) = fondo(c) { n.base.preferir(c.larga("id")); Nube.pronto() }
    /** Vender el auto y poner el adaptador en otro: que deje de reconocerlo. */
    @PluginMethod fun olvidarAuto(c: PluginCall) = fondo(c) { n.base.olvidarHuellas(c.larga("id")!!) }
    @PluginMethod fun guardarAuto(c: PluginCall) = fondo(c) {
        val id = c.larga("id")
        val nuevo = n.base.guardarAuto(id, ContentValues().apply {
            put("nombre", c.texto("nombre") ?: c.texto("modelo") ?: "Mi auto"); put("marca", c.texto("marca")); put("modelo", c.texto("modelo")); put("anio", c.num("anio")?.toInt()); put("combustible", c.texto("combustible"))
            put("tanque", c.num("tanque")?.takeIf { it > 0 }); put("cilindrada", c.num("cilindrada")?.takeIf { it in 0.5..9.0 })
        })
        nucleo(c) { if (id == null) n.elegirAuto(nuevo) else n.releerAuto(); Nube.pronto() }; Despues
    }
    @PluginMethod fun elegirAuto(c: PluginCall) = nucleo(c) { sinViaje(); n.elegirAuto(c.larga("id")!!) }
    @PluginMethod fun borrarAuto(c: PluginCall) = nucleo(c) { sinViaje(); n.base.borrarAuto(c.larga("id")!!); n.releerAuto(); Nube.pronto() }

    @PluginMethod fun cargas(c: PluginCall) = fondo(c) {
        val a = c.larga("auto")?.let { id -> n.base.autos().firstOrNull { it.id == id } } ?: n.auto; val cs = a?.let { n.base.cargas(it.id) } ?: emptyList(); val tr = if (a == null) emptyList() else Cargas.tramos(cs) { d, h -> n.base.andado(a.id, d, h) }
        js("cargas" to lista(cs.map { js("id" to it.id, "hora" to it.hora, "litros" to it.litros, "precio" to it.precio, "lleno" to it.lleno, "odometro" to it.odometro) }), "tramos" to js(tr.associate { "${it.hasta.id}" to it.l100 }), "promedio" to js(Cargas.promedio(tr)), "auto" to a?.let(::js), "enUso" to (a != null && a.id == n.auto?.id), "estimado" to js(a?.let { n.promedioDe(it.id) }), "ultimo" to a?.let { n.ultimoNivel(it.id) }?.let { js("nivel" to it.first, "hora" to it.second) })
    }
    @PluginMethod fun guardarCarga(c: PluginCall) = fondo(c) {
        val id0 = c.larga("auto"); val a = n.base.autos().firstOrNull { it.id == id0 } ?: n.auto ?: throw Aviso("Primero cargá los datos del auto."); val litros = c.num("litros")?.takeIf { it > 0 && it < 500 } ?: throw Aviso("Revisá los litros."); val id = c.larga("id")
        n.base.guardarCarga(id, ContentValues().apply { if (id == null || id0 != null) put("auto", a.id); put("t", c.larga("hora") ?: System.currentTimeMillis()); put("litros", litros); put("precio", c.num("precio")?.takeIf { it > 0 }); put("lleno", if (c.getBoolean("lleno", false)!!) 1 else 0); put("odometro", c.num("odometro")?.takeIf { it > 0 }) })
        nucleo(c) { if (id == null && (n.ajustes.recargaAuto == a.id || n.ajustes.recargaAuto == 0L)) n.descartarRecarga(); n.recalcularCargas(); avisarCambio() }; Despues
    }
    @PluginMethod fun borrarCarga(c: PluginCall) = fondo(c) { n.base.borrarCarga(c.larga("id")!!); nucleo(c) { n.recalcularCargas(); avisarCambio() }; Despues }
    @PluginMethod fun noCargue(c: PluginCall) = c.probar { n.descartarRecarga() }
    @PluginMethod fun aguja(c: PluginCall) = fondo(c) { Registro.aguja(c.getInt("octavos")!!.coerceIn(0, 8)) }
    @PluginMethod fun ponerWidget(c: PluginCall) = c.probar {
        val m = context.getSystemService(AppWidgetManager::class.java)
        if (!m.isRequestPinAppWidgetSupported || !m.requestPinAppWidget(ComponentName(context, WidgetCarga::class.java), null, null)) throw Aviso("Agregalo a mano: mantené apretada la pantalla de inicio, Widgets, Tablero.")
    }
    /** Enfocar un campo sin que la persona lo toque no abre el teclado: hay que pedirlo. */
    @PluginMethod fun teclado(c: PluginCall) { activity.runOnUiThread { bridge.webView.requestFocus(); context.getSystemService(android.view.inputmethod.InputMethodManager::class.java).showSoftInput(bridge.webView, 0) }; c.resolve() }
    @PluginMethod fun cerrarVentana(c: PluginCall) { c.texto("texto")?.let { t -> activity.runOnUiThread { Toast.makeText(context.applicationContext, t, Toast.LENGTH_SHORT).show() } }; c.resolve(); activity.finish() }

    /* ---------- la cuenta ---------- */

    /** Pide a Google una cuenta de las del celu. Lo que vuelve lo firma Google: el servidor comprueba esa firma. */
    private fun conGoogle(c: PluginCall, f: (String) -> Any?) = aparte.execute {
        try {
            val op = com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption.Builder(Nube.clienteGoogle()).build()
            androidx.credentials.CredentialManager.create(context).getCredentialAsync(activity, androidx.credentials.GetCredentialRequest.Builder().addCredentialOption(op).build(), null, aparte, object : androidx.credentials.CredentialManagerCallback<androidx.credentials.GetCredentialResponse, androidx.credentials.exceptions.GetCredentialException> {
                override fun onResult(r: androidx.credentials.GetCredentialResponse) = cuenta(c) { f(com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.createFrom(r.credential.data).idToken) }
                override fun onError(e: androidx.credentials.exceptions.GetCredentialException) {
                    android.util.Log.w("Puente", "Google: ${e.type}", e)
                    if (e is androidx.credentials.exceptions.GetCredentialCancellationException) c.resolve(js("cancelo" to true)) else c.reject("Google no dejó entrar. Fijate que el celu tenga una cuenta y los servicios de Google al día.")
                }
            })
        } catch (e: Exception) { c.reject((e as? Aviso)?.message ?: "Algo salió mal: ${e.message}") }
    }
    /** Si el servidor pide confirmar antes de juntar dos cuentas, se le pasa la pregunta a la pantalla. */
    private var paraJuntar: String? = null
    private fun cuenta(c: PluginCall, f: () -> Any?) = c.probar { try { (f() as? JSONObject)?.let { JSObject.fromJSONObject(it) } } catch (e: Nube.Juntar) { js("juntar" to e.message) } }
    @PluginMethod fun entrar(c: PluginCall) = conGoogle(c) { Nube.entrar(it); Nube.verCuenta() }
    @PluginMethod fun vincular(c: PluginCall) = conGoogle(c) { paraJuntar = it; Nube.vincular(it, false) }
    @PluginMethod fun juntar(c: PluginCall) = aparte.execute { cuenta(c) { Nube.vincular(paraJuntar ?: throw Aviso("Probá de nuevo."), true) } }
    @PluginMethod fun verCuenta(c: PluginCall) = aparte.execute { cuenta(c) { Nube.verCuenta() } }
    @PluginMethod fun desvincular(c: PluginCall) = aparte.execute { cuenta(c) { Nube.desvincular(c.getString("sub")!!) } }
    @PluginMethod fun sacarEquipo(c: PluginCall) = aparte.execute { cuenta(c) { Nube.sacarEquipo(c.getString("id")!!) } }
    @PluginMethod fun sincronizarRastro(c: PluginCall) = aparte.execute { cuenta(c) { Nube.ponerRastro(c.getBoolean("si")!!) } }
    @PluginMethod fun compartirDatos(c: PluginCall) = aparte.execute { cuenta(c) { Nube.compartir(c.getBoolean("si")!!) } }
    @PluginMethod fun sincronizar(c: PluginCall) = aparte.execute { cuenta(c) { Nube.ya(); null } }
    @PluginMethod fun salir(c: PluginCall) = aparte.execute { cuenta(c) { Nube.salir(); null } }
    @PluginMethod fun borrarCuenta(c: PluginCall) = aparte.execute { cuenta(c) { Nube.borrarCuenta(); null } }
    @PluginMethod fun conflictos(c: PluginCall) = fondo(c) {
        fun uno(u: String) = n.base.readableDatabase.rawQuery("SELECT * FROM viaje WHERE uid=?", arrayOf(u)).lista { it.mapa() }.firstOrNull()?.let { m -> viajeJs(m).put("uid", u).put("equipo", m["equipo"] ?: "Este celu").put("origen", m["origen"] ?: JSONObject.NULL) }
        js("pares" to lista(Nube.conflictos.mapNotNull { (a, b) -> val x = uno(a); val y = uno(b); if (x == null || y == null) null else lista(listOf(x, y)) }))
    }
    @PluginMethod fun resolverConflicto(c: PluginCall) = fondo(c) { Nube.resolver(c.getString("uid")!!); n.h.post { n.recalcularCargas() }; Unit }

    /* ---------- ajustes ---------- */

    private fun ajustesJson() = n.ajustes.let { js("siempre" to it.siempre, "iniciarAuto" to it.iniciarAuto, "iniciarObd" to it.iniciarObd, "iniciarMov" to it.iniciarMov, "iniciarPie" to it.iniciarPie, "avisoEspera" to it.avisoEspera, "espera" to it.espera, "avisoNafta" to it.avisoNafta, "cartelesAuto" to it.cartelesAuto, "tema" to it.tema, "asistente" to it.asistente, "tactil" to it.tactil, "rango" to it.rango) }
    @PluginMethod fun ajustes(c: PluginCall) = c.resolve(ajustesJson())
    @PluginMethod fun actualizarClima(c: PluginCall) = c.probar { Clima.ya() }
    @PluginMethod fun buscarVersion(c: PluginCall) = fondo(c) { try { Version.ya(context) } catch (e: Exception) { throw Aviso("No se pudo preguntar. Fijate si hay internet.") }; js("hay" to (Version.nueva(context) != null)) }
    @PluginMethod fun callarVersion(c: PluginCall) = c.probar { Version.callar(context) }
    private fun modo(c: PluginCall) = c.getString("valor")?.takeIf { it in com.tablero.app.Canales.MODOS } ?: throw Aviso("Ajuste desconocido")
    @PluginMethod fun ponerAjuste(c: PluginCall) = c.probar {
        val a = n.ajustes; fun si() = c.getBoolean("valor")!!
        when (c.getString("cual")) {
            "siempre" -> a.siempre = si(); "iniciarAuto" -> a.iniciarAuto = si(); "iniciarObd" -> a.iniciarObd = si(); "iniciarMov" -> a.iniciarMov = si(); "iniciarPie" -> a.iniciarPie = si(); "avisoEspera" -> a.avisoEspera = si(); "cartelesAuto" -> a.cartelesAuto = si(); "asistente" -> a.asistente = si(); "tactil" -> com.tablero.app.auto.ServicioTactil.prender(context, si())
            // Al apagarla, se va también la que esté a la vista.
            "avisoNafta" -> { a.avisoNafta = modo(c); if (a.avisoNafta == com.tablero.app.Canales.NO) com.tablero.app.AvisoCarga.sacar(context) }
            "espera" -> a.espera = c.getInt("valor")!!.coerceIn(1, 60); "rango" -> a.rango = c.getInt("valor")!!.takeIf { it in Nucleo.RANGOS } ?: 300; "tema" -> a.tema = c.getString("valor")!!
            else -> throw Aviso("Ajuste desconocido")
        }
        n.acomodar(); ajustesJson()
    }
    @PluginMethod fun corregirAltura(c: PluginCall) { n.corregirAltura(c.num("altura")) { if (it) c.resolve() else c.reject("Todavía no hay altura para corregir. Esperá la señal del GPS.") } }

    /* ---------- permisos y pantallas de Android ---------- */

    private fun permisosJson() = js("permisos" to lista(Permisos.estado(context).map { js("id" to it.first, "nombre" to it.second, "si" to it.third) }))
    @PluginMethod fun permisos(c: PluginCall) = c.resolve(permisosJson())
    @SuppressLint("BatteryLife")
    @PluginMethod fun pedirPermiso(c: PluginCall) = c.probar {
        val id = c.getString("id")!!; val p = Permisos.de(id)
        if (id == "inicio") { abrirMarca(); return@probar permisosJson() }
        if (id == "bateria") activity.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")))
        if (p.isEmpty() || Permisos.tiene(context, id)) return@probar permisosJson()
        enEspera?.resolve(permisosJson()); enEspera = c; pedido = id to System.currentTimeMillis(); activity.runOnUiThread { pedir.launch(p) }; Despues
    }
    private fun abrirApp() = activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
    /** Las pantallas de Android, y las propias de cada marca, que son las que cierran las apps de fondo. */
    @PluginMethod fun abrirAjuste(c: PluginCall) = c.probar {
        when (c.getString("cual")) {
            "bluetooth" -> activity.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            "avisos" -> activity.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
            "marca" -> abrirMarca()
            else -> abrirApp()
        }; null
    }
    private fun abrirMarca() {
                for ((p, x) in listOf(
                    "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity", "com.samsung.android.lool" to "com.samsung.android.sm.ui.battery.BatteryActivity",
                    "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity", "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
                    "com.oplus.safecenter" to "com.oplus.safecenter.permission.startup.StartupAppListActivity", "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
                )) if (runCatching { activity.startActivity(Intent().setComponent(ComponentName(p, x))) }.isSuccess) return
                abrirApp()
    }
    private fun textoMarca() = when (Build.MANUFACTURER.lowercase()) {
        "xiaomi", "redmi", "poco" -> "En «Inicio automático» activá Tablero. Después, en la información de la app: Batería, «Sin restricciones». Y en Recientes, mantené apretada Tablero y tocá el candado."
        "huawei", "honor" -> "En «Inicio de aplicaciones», poné Tablero en manual y activá las tres opciones."
        "samsung" -> "En Batería, «Límites de uso en segundo plano», agregá Tablero a «Apps que nunca se suspenden»."
        else -> "En la información de la app, dejá la batería sin restricciones."
    }

    /* ---------- OBD2 ---------- */

    @PluginMethod fun equipos(c: PluginCall) = c.probar {
        if (c.getBoolean("buscar", false)!!) buscador.buscar()
        js("falta" to buscador.falta(), "buscando" to buscador.buscando, "equipos" to lista(buscador.equipos().map { js("nombre" to it.nombre, "mac" to it.mac, "cerca" to it.cerca, "parece" to it.parece, "autos" to lista(it.deAutos)) }))
    }
    @PluginMethod fun pararBusqueda(c: PluginCall) = c.probar { buscador.parar() }
    @PluginMethod fun elegirEquipo(c: PluginCall) = c.probar { val mac = c.getString("mac")!!; buscador.elegir(if (mac == "wifi") null else buscador.equipos().firstOrNull { it.mac == mac } ?: throw Aviso("Ese equipo ya no está."), c.larga("auto")); nucleo(c) { }; Despues }
    @PluginMethod fun dejarObd(c: PluginCall) = c.probar { n.sacarAdaptador(c.larga("auto")); nucleo(c) { }; Despues }
    @PluginMethod fun reintentar(c: PluginCall) = c.probar { n.obd.reintentar() }
    @PluginMethod fun registroObd(c: PluginCall) = c.probar { js("texto" to n.obd.registro()) }
    @PluginMethod fun compartirRegistro(c: PluginCall) = c.probar { activity.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, n.obd.registro()), null)) }

    companion object {
        /** La interfaz ya arrancó: se puede sacar la pantalla de inicio. */
        @Volatile var listo = false
        private val cambios = CopyOnWriteArraySet<() -> Unit>()
        /** Algo guardado cambió por fuera de la pantalla que se ve: la ventana del widget, con la app abierta atrás. */
        fun avisarCambio() { cambios.forEach { it() }; Nube.pronto() }
    }
}
