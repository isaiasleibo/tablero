package com.tablero.app.nucleo

import android.annotation.SuppressLint
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.*
import android.hardware.*
import android.location.*
import android.os.*

/**
 * Se da cuenta de que quizás empezó un viaje, sin tener el GPS ni el Bluetooth trabajando todo el día. Espera señales que
 * no gastan: el sensor de movimiento del celu (que avisa aunque esté dormido), que se conecte el Bluetooth del auto, que
 * se enchufe a cargar, o que otra app vea que nos movemos. Recién con una, [Nucleo] mira un rato el OBD2 y la velocidad.
 */
class Olfato(private val ctx: Context, private val h: Handler, private val huele: (String) -> Unit) {
    private val sm = ctx.getSystemService(SensorManager::class.java); private val lm = ctx.getSystemService(LocationManager::class.java)
    private val sensor: Sensor? = sm.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION)
    val conSensor get() = sensor != null
    private var atento = false; private var armado = false

    // Avisa una sola vez y se apaga: se vuelve a armar cuando hace falta.
    private val alMoverse = object : TriggerEventListener() { override fun onTrigger(e: TriggerEvent?) { h.post { armado = false; if (atento) { huele("movimiento"); h.postDelayed({ armar() }, REARMA) } } } }
    private fun armar() { if (atento && !armado && sensor != null) armado = sm.requestTriggerSensor(alMoverse, sensor) }

    private val alPasar = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_POWER_CONNECTED) { h.post { huele("cargador") }; return }
            @Suppress("DEPRECATION") val d = i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
            // Sólo un auto: unos auriculares o un reloj se conectan a cada rato.
            val clase = runCatching { d?.bluetoothClass?.deviceClass }.getOrNull()
            if (clase == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO || clase == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE) { Nucleo.ver(Huellas.BLUETOOTH, d?.address); h.post { huele("Bluetooth del auto") } }
        }
    }
    /** Las ubicaciones que piden otras apps, como la de mapas: escucharlas no gasta nada. */
    private val dePaso = object : LocationListener {
        override fun onLocationChanged(l: Location) { if (l.hasSpeed() && l.speed > 6) huele("otra app") }
        override fun onProviderEnabled(p: String) {} override fun onProviderDisabled(p: String) {}
        @Deprecated("Para Android 9 y anteriores") override fun onStatusChanged(p: String?, s: Int, b: Bundle?) {}
    }

    @SuppressLint("MissingPermission")
    fun prestar(si: Boolean) {
        if (si == atento) { if (si) armar(); return }
        atento = si
        if (si) {
            armar()
            runCatching { ctx.registerReceiver(alPasar, IntentFilter(BluetoothDevice.ACTION_ACL_CONNECTED).apply { addAction(Intent.ACTION_POWER_CONNECTED) }, null, h) }
            runCatching { lm.requestLocationUpdates(LocationManager.PASSIVE_PROVIDER, 20_000, 200f, dePaso, h.looper) }
        } else {
            sensor?.let { sm.cancelTriggerSensor(alMoverse, it) }; armado = false
            runCatching { ctx.unregisterReceiver(alPasar) }; runCatching { lm.removeUpdates(dePaso) }
        }
    }
    companion object { const val REARMA = 60_000L }
}
