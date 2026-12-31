package com.tablero.app.nucleo

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.*

/**
 * Qué está haciendo la persona, según Android: si va en un vehículo, camina o está quieta. Lo deduce el celu con sus
 * sensores de bajo consumo, sin la ubicación, y despierta a Tablero sólo cuando cambia, aunque esté cerrado. Suele tardar
 * entre uno y tres minutos. Sin el permiso, o sin los servicios de Google, queda el sensor de movimiento de [Olfato].
 */
object Actividad {
    enum class Que(val nombre: String) { VEHICULO("En un vehículo"), A_PIE("A pie"), BICI("En bici"), QUIETO("Quieto") }
    /** Android ya está avisando: no hace falta el sensor de movimiento, que salta con cada caminata. */
    @Volatile var activa = false; private set
    private var pedida = 0L; private var quiere = false

    fun permiso(c: Context) = Build.VERSION.SDK_INT < 29 || c.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED
    fun puede(c: Context) = permiso(c) && runCatching { GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(c) == ConnectionResult.SUCCESS }.getOrDefault(false)

    // Tiene que poder cambiarse: Google le escribe adentro qué pasó.
    private fun aviso(c: Context) = PendingIntent.getBroadcast(c, 9, Intent(c, AvisoActividad::class.java), PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
    private val CAMBIOS = listOf(DetectedActivity.IN_VEHICLE to true, DetectedActivity.IN_VEHICLE to false, DetectedActivity.WALKING to true, DetectedActivity.RUNNING to true, DetectedActivity.ON_BICYCLE to true, DetectedActivity.STILL to true)
        .map { (q, entra) -> ActivityTransition.Builder().setActivityType(q).setActivityTransition(if (entra) ActivityTransition.ACTIVITY_TRANSITION_ENTER else ActivityTransition.ACTIVITY_TRANSITION_EXIT).build() }

    /** Lo llama [Nucleo.acomodar] a cada rato. Se vuelve a pedir una vez por día: al reiniciar el celu, o al actualizarse Google, se pierde. */
    @SuppressLint("MissingPermission")
    fun poner(c: Context, si: Boolean) {
        val t = SystemClock.elapsedRealtime(); if (!si) { if (quiere) { quiere = false; pedida = 0; activa = false; runCatching { ActivityRecognition.getClient(c).removeActivityTransitionUpdates(aviso(c)) } }; return }
        quiere = true; if (pedida > 0 && t - pedida < if (activa) 24 * 3600_000L else 10 * 60_000L) return
        if (!puede(c)) { activa = false; return }
        pedida = t
        runCatching {
            ActivityRecognition.getClient(c).requestActivityTransitionUpdates(ActivityTransitionRequest(CAMBIOS), aviso(c))
                .addOnSuccessListener { if (quiere && !activa) { activa = true; anotar(c, "Android avisa los cambios"); Nucleo.acomodar() } }
                .addOnFailureListener { Log.w("Actividad", "Android no avisa los cambios", it); activa = false; anotar(c, "No se pudo: ${it.message}"); Nucleo.acomodar() }
        }.onFailure { Log.w("Actividad", "No se pudo pedir", it); activa = false }
    }

    /** Los últimos avisos, para el registro: dicen si detectó el viaje, y cuánto tardó. */
    @Synchronized fun anotar(c: Context, t: String) { val p = c.getSharedPreferences("actividad", Context.MODE_PRIVATE); val l = (p.getString("ultimos", "")!!.lines().filter { it.isNotEmpty() } + "${java.text.SimpleDateFormat("dd/MM HH:mm:ss", java.util.Locale.US).format(java.util.Date())} $t").takeLast(40); p.edit().putString("ultimos", l.joinToString("\n")).apply(); Registro.evento("Actividad: $t") }
    fun ultimos(c: Context) = c.getSharedPreferences("actividad", Context.MODE_PRIVATE).getString("ultimos", "")!!
}

/** Android avisa que cambió lo que hace la persona. Levanta la app si estaba cerrada. */
class AvisoActividad : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val r = ActivityTransitionResult.extractResult(i) ?: return; Nucleo.iniciar(c)
        for (e in r.transitionEvents) {
            val q = when (e.activityType) { DetectedActivity.IN_VEHICLE -> Actividad.Que.VEHICULO; DetectedActivity.WALKING, DetectedActivity.RUNNING -> Actividad.Que.A_PIE; DetectedActivity.ON_BICYCLE -> Actividad.Que.BICI; DetectedActivity.STILL -> Actividad.Que.QUIETO; else -> continue }
            val entra = e.transitionType == ActivityTransition.ACTIVITY_TRANSITION_ENTER; val hace = ((SystemClock.elapsedRealtimeNanos() - e.elapsedRealTimeNanos) / 1_000_000).coerceAtLeast(0)
            Actividad.anotar(c, "${q.nombre}${if (entra) "" else ", terminó"}, hace ${hace / 1000} s"); Nucleo.actividad(q, entra, hace)
        }
    }
}

/** Se conectó el Bluetooth de un auto: la señal más rápida, y no gasta nada. También con la app cerrada. */
class AutoCerca : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != BluetoothDevice.ACTION_ACL_CONNECTED) return
        @Suppress("DEPRECATION") val d = i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
        // Sólo un auto: unos auriculares o un reloj se conectan a cada rato.
        @SuppressLint("MissingPermission") val clase = runCatching { d?.bluetoothClass?.deviceClass }.getOrNull()
        if (clase != BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO && clase != BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE) return
        Nucleo.iniciar(c); Nucleo.ver(Huellas.BLUETOOTH, d?.address); Nucleo.senal("Bluetooth del auto")
    }
}
