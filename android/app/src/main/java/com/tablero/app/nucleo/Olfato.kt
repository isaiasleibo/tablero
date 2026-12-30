package com.tablero.app.nucleo

import android.annotation.SuppressLint
import android.content.*
import android.hardware.*
import android.location.*
import android.os.*

/**
 * Se da cuenta de que quizás empezó un viaje, sin tener el GPS ni el Bluetooth trabajando todo el día. Espera señales que
 * no gastan: que Android diga que se va en un vehículo ([Actividad]), que se conecte el Bluetooth del auto ([AutoCerca]), que
 * se enchufe a cargar, o que otra app vea que nos movemos. El sensor de movimiento queda para los celus donde Android no
 * avisa: salta con cada caminata, y cada vez se prendía el GPS. Recién con una, [Nucleo] mira un rato el OBD2 y la velocidad.
 */
class Olfato(private val ctx: Context, private val h: Handler, private val huele: (String) -> Unit) {
    private val sm = ctx.getSystemService(SensorManager::class.java); private val lm = ctx.getSystemService(LocationManager::class.java)
    private val sensor: Sensor? = sm.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION)
    val conSensor get() = sensor != null
    private var atento = false; private var armado = false

    // Avisa una sola vez y se apaga: se vuelve a armar cuando hace falta.
    private val alMoverse = object : TriggerEventListener() { override fun onTrigger(e: TriggerEvent?) { h.post { armado = false; if (atento) { huele("movimiento"); h.postDelayed({ armar() }, REARMA) } } } }
    private fun armar() { if (Actividad.activa) { if (armado) { sensor?.let { sm.cancelTriggerSensor(alMoverse, it) }; armado = false } } else if (atento && !armado && sensor != null) armado = sm.requestTriggerSensor(alMoverse, sensor) }

    private val alPasar = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { h.post { huele("cargador") } }
    }
    /** Las ubicaciones que piden otras apps, como la de mapas: escucharlas no gasta. Ver [pasar]. */
    private val dePaso = object : LocationListener {
        override fun onLocationChanged(l: Location) { if (l.hasSpeed() && l.speed > 6) huele("otra app") }
        override fun onProviderEnabled(p: String) {} override fun onProviderDisabled(p: String) {}
        @Deprecated("Para Android 9 y anteriores") override fun onStatusChanged(p: String?, s: Int, b: Bundle?) {}
    }

    @SuppressLint("MissingPermission")
    fun prestar(si: Boolean) {
        if (si == atento) { if (si) { armar(); pasar() }; return }
        atento = si
        if (si) {
            armar()
            runCatching { ctx.registerReceiver(alPasar, IntentFilter(Intent.ACTION_POWER_CONNECTED), null, h) }
            pasar()
        } else {
            sensor?.let { sm.cancelTriggerSensor(alMoverse, it) }; armado = false
            runCatching { ctx.unregisterReceiver(alPasar) }; if (oyendo) { oyendo = false; runCatching { lm.removeUpdates(dePaso) } }
        }
    }
    private var oyendo = false
    /** Sólo donde Android no avisa la actividad: escuchar no gasta, pero puede contar como uso y dejar prendido el punto de la ubicación. */
    @SuppressLint("MissingPermission")
    private fun pasar() {
        val si = !Actividad.activa; if (si == oyendo) return
        runCatching { if (si) lm.requestLocationUpdates(LocationManager.PASSIVE_PROVIDER, 20_000, 200f, dePaso, h.looper) else lm.removeUpdates(dePaso); oyendo = si }
    }
    companion object { const val REARMA = 60_000L }
}
