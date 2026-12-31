package com.tablero.app.nucleo

import android.content.Context
import android.os.Build
import com.tablero.app.datos.Base
import com.tablero.app.datos.Exportar
import java.io.*
import java.text.SimpleDateFormat
import java.util.*
import java.util.zip.*

/**
 * Todo lo que pasa en un viaje, para revisarlo después: cada pedido y respuesta del OBD2, todos los datos una vez
 * por segundo con su fuente, y los eventos. Queda en el celu; sale sólo si la persona lo comparte. Se puede sacar
 * con el viaje en marcha.
 */
object Registro {
    /** Con las caminatas hay muchos más por día. */
    private const val CUANTOS = 100
    private lateinit var raiz: File; private lateinit var ctx: Context
    /** Los de viajes que no quedaron guardados: esperan acá hasta subir. */
    private lateinit var sueltos: File
    private var id: Long? = null
    private var obd: Writer? = null; private var datos: Writer? = null; private var eventos: Writer? = null
    private var bajado = 0L
    private val hora = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    private val fuentes = HashMap<Clave, Fuente?>()

    fun iniciar(c: Context) { ctx = c; raiz = File(c.filesDir, "registros"); sueltos = File(c.filesDir, "sueltos") }
    /** Los datos por segundo de un viaje. */
    fun datosDe(v: Long) = File(carpeta(v), "datos.csv")
    private fun carpeta(v: Long) = File(raiz, "viaje_$v")

    @Synchronized fun abrir(v: Long, previo: String) {
        if (id == v) return
        cerrar()
        runCatching {
            val d = carpeta(v); val nuevo = !d.exists(); d.mkdirs()
            fun w(n: String) = BufferedWriter(FileWriter(File(d, n), true), 16_384)
            obd = w("obd.txt"); datos = w("datos.csv"); eventos = w("eventos.txt"); id = v; fuentes.clear()
            if (nuevo) datos!!.write("hora," + Clave.entries.joinToString(",") { it.id } + ",km,litrosObd\n")
            obd!!.write("===== ${Date()} · lo hablado antes de empezar =====\n$previo\n===== desde acá, con hora =====\n")
            // Quedan los últimos; los más viejos se van.
            raiz.listFiles()?.filter { it.isDirectory }?.sortedByDescending { it.lastModified() }?.drop(CUANTOS)?.forEach { it.deleteRecursively() }
        }
    }
    @Synchronized fun cerrar() { listOf(obd, datos, eventos).forEach { runCatching { it?.close() } }; obd = null; datos = null; eventos = null; id = null }
    @Synchronized fun borrar(v: Long) { if (id == v) cerrar(); carpeta(v).deleteRecursively(); Detalle.borrar(ctx, v) }
    /** Los viajes que todavía tienen su registro, menos el que se está grabando. */
    @Synchronized fun guardados() = raiz.list().orEmpty().mapNotNull { it.removePrefix("viaje_").toLongOrNull() }.filter { it != id }

    /**
     * El viaje no queda guardado. Si la cuenta comparte sus registros, el suyo se aparta para subirlo con el motivo; si
     * no, se borra. Va antes de sacar el viaje de la base, porque se lleva sus números y sus puntos.
     */
    @Synchronized fun descartar(c: Context, v: Long, base: Base, motivo: String) {
        val m = base.viaje(v)
        if (!Nube.comparte || m == null || !tiene(v) || (m["simulado"] as? Long ?: 0L) != 0L) return borrar(v)
        if (id == v) cerrar()
        runCatching {
            sueltos.mkdirs(); val d = File(sueltos, "${m["inicio"]}_$motivo"); d.deleteRecursively()
            File(carpeta(v), "eventos.txt").appendText("${hora.format(Date())} No quedó guardado: $motivo\n")
            File(carpeta(v), "resumen.txt").writeText(resumen(c, m)); File(carpeta(v), "puntos.csv").writeText(Exportar.csv(base.puntos(v)))
            check(carpeta(v).renameTo(d)); apartados().dropLast(CUANTOS).forEach { it.deleteRecursively() }
        }.onFailure { borrar(v) }
    }
    /** Del más viejo al más nuevo. Cada carpeta se llama «inicio_motivo». */
    @Synchronized fun apartados() = sueltos.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name }.orEmpty()
    @Synchronized fun olvidarApartados() { sueltos.deleteRecursively() }
    fun comprimirApartado(d: File) = ByteArrayOutputStream().also { o -> ZipOutputStream(o).use { z -> for (f in d.listFiles().orEmpty()) { z.putNextEntry(ZipEntry(f.name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry() } } }.toByteArray()

    @Synchronized fun lineaObd(t: String) { runCatching { obd?.write("${hora.format(Date())} $t\n") } }
    @Synchronized fun evento(t: String) { runCatching { eventos?.write("${hora.format(Date())} $t\n") } }
    /** Un error que no corta la app, una vez cada minuto como mucho: si se repite por segundo, taparía lo demás. */
    private val fallas = HashMap<String, Long>()
    fun falla(donde: String, e: Throwable) {
        val t = System.currentTimeMillis(); val k = "$donde ${e.javaClass.simpleName}"; synchronized(fallas) { if (t - (fallas[k] ?: 0) < 60_000) return; fallas[k] = t }
        evento("ERROR en $donde: ${android.util.Log.getStackTraceString(e).lines().take(12).joinToString(" | ") { it.trim() }}")
    }
    /** La app se está por caer: lo que haya, al disco ya. */
    @Synchronized fun caida(e: Throwable) { evento("SE CAYÓ LA APP: ${android.util.Log.getStackTraceString(e).lines().take(40).joinToString(" | ") { it.trim() }}"); bajar() }

    /**
     * Lo que marca la aguja del auto, anotado por la persona, al lado de lo que dice el OBD2 en ese momento. Se juntan
     * las de todos los viajes: con unas cuantas se sabe si el flotador y la aguja usan la misma escala.
     */
    @Synchronized fun aguja(octavos: Int) {
        val n = Nucleo; val f = File(raiz, "aguja.csv"); raiz.mkdirs()
        if (!f.exists()) f.writeText("cuando,aguja,crudo,filtrado,asentado,km/h,porCentralita\n")
        fun x(v: Double?) = v?.let { "%.1f".format(Locale.US, it) } ?: ""
        val l = "${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())},${octavos * 12.5},${x(n.datos.valor(Clave.NIVEL_CRUDO))},${x(n.tanque.nivel)},${x(n.tanque.firme)},${x(n.datos.valor(Clave.VELOCIDAD))},${n.obd.niveles.entries.joinToString(" ") { "${it.key}=${x(it.value)}" }}"
        f.appendText(l + "\n"); evento("AGUJA $octavos/8 · $l"); bajar()
    }

    /** Cómo está el celu, una vez por minuto. */
    fun celu(c: Context) = runCatching {
        val b = c.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED)); fun i(k: String) = b?.getIntExtra(k, -1) ?: -1
        val calor = if (Build.VERSION.SDK_INT >= 29) c.getSystemService(android.os.PowerManager::class.java).currentThermalStatus else -1; val r = Runtime.getRuntime()
        evento("Celu: batería ${i("level")} %, ${i("temperature") / 10.0} °C, ${if (i("plugged") > 0) "cargando" else "sin cargar"}, calor $calor, memoria ${(r.totalMemory() - r.freeMemory()) / 1_048_576} MB")
    }

    /** Una fila por segundo. Cuando un dato cambia de fuente, queda anotado en los eventos. */
    @Synchronized fun fila(d: Datos, km: Double, litros: Double) {
        val w = datos ?: return
        runCatching {
            w.write(hora.format(Date()))
            for (k in Clave.entries) {
                val m = d.leer(k); w.write(","); if (m != null) w.write("%.${if (k == Clave.LATITUD || k == Clave.LONGITUD) 6 else maxOf(k.decimales, 2)}f".format(Locale.US, m.valor))
                if (fuentes[k] != m?.fuente) { fuentes[k] = m?.fuente; evento("${k.nombre}: ${m?.fuente?.nombre ?: "sin datos"}") }
            }
            w.write(",%.3f,%.4f\n".format(Locale.US, km, litros))
        }
        val t = System.currentTimeMillis(); if (t - bajado > 5000) { bajado = t; bajar() }
    }
    private fun bajar() = listOf(obd, datos, eventos).forEach { runCatching { it?.flush() } }

    /** Un ZIP con todo. Sirve también para el viaje que se está grabando. */
    fun tiene(v: Long) = carpeta(v).isDirectory
    @Synchronized fun comprimir(c: Context, v: Long, base: Base, donde: String = "exportados"): File {
        bajar()
        val m = base.viaje(v) ?: error("Ese viaje ya no está")
        val dir = File(c.cacheDir, donde).apply { deleteRecursively(); mkdirs() }
        val sale = File(dir, "tablero_viaje_${SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date(m["inicio"] as Long))}.zip")
        ZipOutputStream(BufferedOutputStream(FileOutputStream(sale))).use { z ->
            fun poner(n: String, t: ByteArray) { z.putNextEntry(ZipEntry(n)); z.write(t); z.closeEntry() }
            poner("resumen.txt", resumen(c, m).toByteArray())
            poner("puntos.csv", Exportar.csv(base.puntos(v)).toByteArray())
            (m["auto"] as? Long)?.let { a -> poner("cargas.csv", ("hora,litros,pagado,lleno,odometro\n" + base.cargas(a).joinToString("\n") { "${Date(it.hora)},${it.litros},${it.precio},${it.lleno},${it.odometro}" }).toByteArray()) }
            File(raiz, "aguja.csv").takeIf { it.exists() }?.let { poner("aguja.csv", it.readBytes()) }
            val fs = carpeta(v).listFiles().orEmpty()
            for (f in fs) { z.putNextEntry(ZipEntry(f.name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry() }
            if (fs.isEmpty()) poner("LEER.txt", "Este viaje es de antes de que la app llevara el registro completo: sólo están los puntos guardados.".toByteArray())
        }
        return sale
    }

    private fun resumen(c: Context, m: Map<String, Any?>) = buildString {
        val n = Nucleo; val p = c.packageManager.getPackageInfo(c.packageName, 0)
        appendLine("Tablero ${p.versionName} · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}")
        appendLine("Sacado: ${Date()}${if (m["fin"] == null) " · EL VIAJE SIGUE EN MARCHA" else ""}")
        appendLine("\n[viaje]"); m.forEach { (k, v) -> appendLine("$k = ${if (k == "inicio" || k == "fin") (v as? Long)?.let(::Date) else v}") }
        n.auto?.let { appendLine("\n[auto]\n${it.nombre} · ${it.marca} ${it.modelo} ${it.anio} · ${it.combustible} · tanque ${it.tanque} · motor ${it.cilindrada}") }
        appendLine("\n[obd2]\n${n.obd.estado} · ${n.obd.detalle} · ${n.obd.adaptador} · ${n.obd.protocolo}\nPID: ${n.obd.soportados.sorted().joinToString(" ") { "%02X".format(it) }}")
        appendLine("Nivel por centralita: ${n.obd.niveles}")
        appendLine("\n[cálculo]\nnivel filtrado ${n.tanque.nivel} (mostrado ${n.tanque.aguja(n.tanque.nivel)}, lleno es ${n.tanque.tope}) · promedio ${n.promedio?.valor} (${n.promedio?.fuente}) · corrección del consumo ×${n.factor}")
        appendLine("\n[auto conectado]\n${n.marcaAuto} ${n.modeloAuto} ${n.anioAuto} · conectado ${n.conectado} · emulador ${n.emulador}\nAndroid Auto ${runCatching { c.packageManager.getPackageInfo("com.google.android.projection.gearhead", 0).versionName }.getOrNull()} · interfaz ${if (n.ajustes.tactil) "táctil" else "de Android Auto"}")
        appendLine("Permisos: ${com.tablero.app.auto.Permisos.estado(c).joinToString { "${it.second} ${if (it.third) "sí" else "NO"}" }}")
        appendLine("\n[actividad]\n${if (Actividad.activa) "Android avisa" else "con el sensor de movimiento"}\n${Actividad.ultimos(c)}")
        // Sin ningún lugar: sólo horas, para saber si el celu la cierra y cuánto gasta.
        val f = SimpleDateFormat("dd/MM HH:mm", Locale.US); val desde = System.currentTimeMillis() - 48 * 3600_000L
        appendLine("\n[despierta]"); n.base.vigilias(desde, Long.MAX_VALUE).takeLast(60).forEach { appendLine("${f.format(Date(it.desde))} a ${f.format(Date(it.hasta))} · ${it.por}") }
        appendLine("\n[batería]"); n.base.pila(desde).forEach { appendLine("${f.format(Date(it["t"] as Long))} ${it["nivel"]} %${if (it["carga"] == 1L) " cargando" else ""} ${it["que"]}") }
        appendLine("\n[ajustes]"); n.ajustes.p.all.filterKeys { "obdEquipo" !in it && "obdNombre" !in it }.toSortedMap().forEach { (k, v) -> appendLine("$k = $v") }
    }
}
