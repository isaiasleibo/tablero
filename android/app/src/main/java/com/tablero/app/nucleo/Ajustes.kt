package com.tablero.app.nucleo

import android.content.Context
import androidx.core.content.edit

class Ajustes(ctx: Context) {
    val p = ctx.applicationContext.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
    private fun b(k: String, d: Boolean) = p.getBoolean(k, d)
    private fun pon(k: String, v: Boolean) = p.edit { putBoolean(k, v) }

    var iniciarAuto get() = b("iniciarAuto", true); set(v) = pon("iniciarAuto", v)
    /** También sin Android Auto: al andar el motor con el OBD2, y al moverse en cualquier vehículo. */
    var iniciarObd get() = b("iniciarObd", true); set(v) = pon("iniciarObd", v)
    var iniciarMov get() = b("iniciarMov", true); set(v) = pon("iniciarMov", v)
    /** Cómo se da cuenta de que salió: con la ubicación todo el tiempo, o con lo que avisa Android (tarda más, y gasta menos). */
    var siempre get() = b("siempre", true); set(v) = pon("siempre", v)
    /** Las caminatas, las corridas y la bici. */
    var iniciarPie get() = b("iniciarPie", true); set(v) = pon("iniciarPie", v)
    /** Hasta cuándo ya se buscaron trayectos en el rastro. */
    var repasado get() = p.getLong("repasado", 0); set(v) = p.edit { putLong("repasado", v) }
    /** La persona apagó la grabación: lo que falte desde ahí es a propósito. */
    var pausada get() = b("pausada", false); set(v) = pon("pausada", v)
    /** Qué estaba haciendo la persona, y desde cuándo: si Android cierra la app, al volver se sabe. */
    var andando get() = p.getString("andando", null); set(v) = p.edit { putString("andando", v) }
    /** El aviso fijo «Esperando un viaje». Sin él, mientras espera, la app no tiene nada que la mantenga viva: la despiertan Android y la alarma. */
    var avisoEspera get() = b("avisoEspera", true); set(v) = pon("avisoEspera", v)
    /** Cuántos minutos esperar, después de desconectar Android Auto, antes de cerrar el viaje. */
    var espera get() = p.getInt("espera", 5); set(v) = p.edit { putInt("espera", v) }
    /** Cómo estaba el viaje al desconectar: si no se vuelve a conectar, termina ahí. */
    var corte get() = p.getString("corte", null); set(v) = p.edit { putString("corte", v) }
    /** El adaptador OBD2 único que había hasta la 4.1.0: al abrir la app pasa al auto en uso, y desde ahí cada auto tiene el suyo. */
    var obdEquipo get() = p.getString("obdEquipo", null); set(v) = p.edit { putString("obdEquipo", v) }
    var obdNombre get() = p.getString("obdNombre", null); set(v) = p.edit { putString("obdNombre", v) }
    var obdBle get() = b("obdBle", false); set(v) = pon("obdBle", v)
    /** Cómo avisa una carga: un modo de [com.tablero.app.Canales]. Apagada, la pregunta queda igual adentro de la app. `avisarCarga` es la llave que había hasta la 3.8.3. */
    var avisoNafta get() = p.getString("avisoNafta", null) ?: if (b("avisarCarga", true)) com.tablero.app.Canales.SILENCIO else com.tablero.app.Canales.NO; set(v) = p.edit { putString("avisoNafta", v) }
    /** Los carteles que aparecen un momento en la pantalla del auto. */
    var cartelesAuto get() = b("cartelesAuto", true); set(v) = pon("cartelesAuto", v)
    /** La carga detectada que todavía no se confirmó. */
    var recarga get() = Cargado.de(p.getString("recarga", null)); set(v) = p.edit { putString("recarga", v?.texto()) }
    /** De qué auto era. */
    var recargaAuto get() = p.getLong("recargaAuto", 0); set(v) = p.edit { putLong("recargaAuto", v) }
    fun nivelAntes(auto: String) = p.getString("antes/$auto", null)?.toDoubleOrNull()
    fun guardarAntes(auto: String, v: Double?) = p.edit { putString("antes/$auto", v?.toString()) }
    /** Cuántos segundos muestran todos los gráficos. */
    var rango get() = p.getInt("rango", 300); set(v) = p.edit { putInt("rango", v) }
    /** `auto`, `oscuro` o `claro`: sólo la app del celu; en el auto manda Android Auto. */
    var tema get() = p.getString("tema", "auto")!!; set(v) = p.edit { putString("tema", v) }
    /** Con qué interfaz se entra en el auto: la táctil, o la de Android Auto. */
    var tactil get() = b("tactil", true); set(v) = pon("tactil", v)
    var asistente get() = b("asistente", false); set(v) = pon("asistente", v)
    var autoActivo get() = p.getLong("autoActivo", 0); set(v) = p.edit { putLong("autoActivo", v) }
    var correccionAltura get() = p.getFloat("correccionAltura", 0f).toDouble(); set(v) = p.edit { putFloat("correccionAltura", v.toFloat()) }

    fun olvidarNivel(auto: String) = p.edit { for (k in listOf("nivel", "antes", "tanque", "tope")) remove("$k/$auto") }
    fun tanque(auto: String) = Tanque(p.getString("tanque/$auto", null)?.toDoubleOrNull(), p.getString("tope/$auto", null)?.toDoubleOrNull() ?: 100.0)
    fun guardarTope(auto: String, v: Double) = p.edit { putString("tope/$auto", "$v") }
    fun guardarTanque(auto: String, v: Double?) = p.edit { putString("tanque/$auto", v?.toString()) }
    fun nivel(auto: String): PorNivel {
        val s = p.getString("nivel/$auto", null)?.split(';')?.map { it.toDoubleOrNull() } ?: return PorNivel()
        return PorNivel(s.getOrNull(0), s.getOrNull(1) ?: 0.0, s.getOrNull(2))
    }
    fun guardarNivel(auto: String, n: PorNivel) = p.edit { putString("nivel/$auto", "${n.nivelInicio};${n.km};${n.nivel}") }
}
