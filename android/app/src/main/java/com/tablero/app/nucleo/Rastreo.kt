package com.tablero.app.nucleo

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.*
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.*

/**
 * La ubicación todo el tiempo, aparte del GPS de [Sensores]: con ella se sabe en qué momento y desde dónde salió, sin
 * esperar a que Android avise. Junta GPS, wifi y antenas (la de Google), así que también cubre los ratos en que el GPS
 * solo se queda callado: el 31/12/2026, el S24 empezó tres viajes y en dos estuvo hasta 3 minutos sin ubicación.
 */
object Rastreo {
    /**
     * Cada cuánto, y si es con GPS. Quieto alcanza con el wifi y las antenas: el GPS se prende recién cuando [Meneo] nota
     * que se mueve. El 31/12/2026 el Redmi lo tuvo prendido 8 horas, y los trayectos eran menos de 3. CIEGO es para el celu que
     * no tiene cómo avisar que se mueve: ahí hay que mirar siempre.
     */
    enum class Ritmo(val ms: Long, val fina: Boolean) { NADA(0, false), QUIETO(60_000, false), CIEGO(15_000, true), ATENTO(5000, true), VIAJE(2000, true) }
    @Volatile var ritmo = Ritmo.NADA; private set
    private var google: LocationCallback? = null; private var comun: LocationListener? = null

    @SuppressLint("MissingPermission")
    fun poner(c: Context, r: Ritmo, h: Looper) {
        val va = if (Nucleo.sensores.permiso()) r else Ritmo.NADA; if (va == ritmo) return
        sacar(c); if (va == Ritmo.NADA) return
        runCatching {
            if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(c) == ConnectionResult.SUCCESS) {
                val x = object : LocationCallback() { override fun onLocationResult(l: LocationResult) { l.locations.forEach(Nucleo::rastro) } }
                LocationServices.getFusedLocationProviderClient(c).requestLocationUpdates(LocationRequest.Builder(if (va.fina) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY, va.ms).setMinUpdateIntervalMillis(va.ms / 2).build(), x, h); google = x
            } else {
                val x = object : LocationListener {
                    override fun onLocationChanged(l: Location) = Nucleo.rastro(l)
                    override fun onProviderEnabled(p: String) {} override fun onProviderDisabled(p: String) {}
                    @Deprecated("Para Android 9 y anteriores") override fun onStatusChanged(p: String?, s: Int, b: Bundle?) {}
                }
                val lm = c.getSystemService(LocationManager::class.java)
                lm.requestLocationUpdates(if (!va.fina && LocationManager.NETWORK_PROVIDER in lm.allProviders) LocationManager.NETWORK_PROVIDER else LocationManager.GPS_PROVIDER, va.ms, 0f, x, h); comun = x
            }
            ritmo = va; if (va.fina) tFina = SystemClock.elapsedRealtime()
        }.onFailure { android.util.Log.w("Rastreo", "No se pudo pedir la ubicación", it) }
    }
    private fun sacar(c: Context) {
        google?.let { runCatching { LocationServices.getFusedLocationProviderClient(c).removeLocationUpdates(it) } }; google = null
        comun?.let { runCatching { c.getSystemService(LocationManager::class.java).removeUpdates(it) } }; comun = null; contar(); ritmo = Ritmo.NADA
    }
    private var tFina = 0L; private var fina = 0L
    private fun contar() { val t = SystemClock.elapsedRealtime(); if (ritmo.fina) fina += t - tFina; tFina = t }
    /** Cuánto pidió el GPS desde la última vez que se preguntó, para el registro de batería. */
    fun conGps(): Long { contar(); return fina.also { fina = 0 } }
}

/**
 * El sensor de movimiento del celu: avisa una sola vez, cuando quien lo lleva empieza a desplazarse, y esperando no gasta
 * casi nada. Mientras está quieto reemplaza al GPS.
 */
class Meneo(c: Context, private val h: Handler, private val avisa: () -> Unit) {
    private val sm = c.getSystemService(SensorManager::class.java); private val sensor: Sensor? = sm.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION)
    val hay get() = sensor != null
    var armado = false; private set
    private val oye = object : TriggerEventListener() { override fun onTrigger(e: TriggerEvent?) { h.post { if (armado) { armado = false; avisa() } } } }
    fun poner(si: Boolean) { if (si == armado || sensor == null) return; armado = if (si) sm.requestTriggerSensor(oye, sensor) else { sm.cancelTriggerSensor(oye, sensor); false } }
}
