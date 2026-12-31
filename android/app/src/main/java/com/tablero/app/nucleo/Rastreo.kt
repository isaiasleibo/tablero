package com.tablero.app.nucleo

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.*

/**
 * La ubicación todo el tiempo, aparte del GPS de [Sensores]: con ella se sabe en qué momento y desde dónde salió, sin
 * esperar a que Android avise. Junta GPS, wifi y antenas (la de Google), así que también cubre los ratos en que el GPS
 * solo se queda callado: el 31/12/2026, el S24 empezó tres viajes y en dos estuvo hasta 3 minutos sin ubicación.
 */
object Rastreo {
    /** Cada cuánto. Quieto hace rato, más espaciado: para notar que salió alcanza. */
    enum class Ritmo(val ms: Long) { NADA(0), QUIETO(15_000), ATENTO(5000), VIAJE(2000) }
    @Volatile var ritmo = Ritmo.NADA; private set
    private var google: LocationCallback? = null; private var comun: LocationListener? = null

    @SuppressLint("MissingPermission")
    fun poner(c: Context, r: Ritmo, h: Looper) {
        val va = if (Nucleo.sensores.permiso()) r else Ritmo.NADA; if (va == ritmo) return
        sacar(c); if (va == Ritmo.NADA) return
        runCatching {
            if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(c) == ConnectionResult.SUCCESS) {
                val x = object : LocationCallback() { override fun onLocationResult(l: LocationResult) { l.locations.forEach(Nucleo::rastro) } }
                LocationServices.getFusedLocationProviderClient(c).requestLocationUpdates(LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, va.ms).setMinUpdateIntervalMillis(va.ms / 2).build(), x, h); google = x
            } else {
                val x = object : LocationListener {
                    override fun onLocationChanged(l: Location) = Nucleo.rastro(l)
                    override fun onProviderEnabled(p: String) {} override fun onProviderDisabled(p: String) {}
                    @Deprecated("Para Android 9 y anteriores") override fun onStatusChanged(p: String?, s: Int, b: Bundle?) {}
                }
                c.getSystemService(LocationManager::class.java).requestLocationUpdates(LocationManager.GPS_PROVIDER, va.ms, 0f, x, h); comun = x
            }
            ritmo = va
        }.onFailure { android.util.Log.w("Rastreo", "No se pudo pedir la ubicación", it) }
    }
    private fun sacar(c: Context) {
        google?.let { runCatching { LocationServices.getFusedLocationProviderClient(c).removeLocationUpdates(it) } }; google = null
        comun?.let { runCatching { c.getSystemService(LocationManager::class.java).removeUpdates(it) } }; comun = null; ritmo = Ritmo.NADA
    }
}
