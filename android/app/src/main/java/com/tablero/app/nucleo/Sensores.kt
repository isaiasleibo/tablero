package com.tablero.app.nucleo

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.*
import android.location.*
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.SystemClock
import kotlin.math.abs

/** El GPS, el barómetro y la brújula del celu. Se prende sólo cuando alguien los mira o se está grabando. */
class Sensores(private val ctx: Context, private val datos: Datos, private val h: Handler, private val altimetro: Altimetro) : LocationListener, SensorEventListener {
    private val lm = ctx.getSystemService(LocationManager::class.java)
    private val sm = ctx.getSystemService(SensorManager::class.java)
    val barometro: Sensor? = sm.getDefaultSensor(Sensor.TYPE_PRESSURE)
    private val giro: Sensor? = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private var prendido = false
    private var geoide: Double? = null
    private var conversor: Any? = null
    private var declinacion = 0f
    var celu: Location? = null; private set
    var auto: Location? = null; private set
    private var autoT = 0L
    /** Hacia dónde iba la última vez que se movió. Un auto quieto no gira: parado vale más que la brújula del celu. */
    @Volatile var ultimoRumbo: Double? = null
    @Volatile var alturaDelAuto = false; private set
    private fun usarAuto(si: Boolean) { if (si != alturaDelAuto) { alturaDelAuto = si; Nucleo.saltoDeLugar() } }

    private val nmea = OnNmeaMessageListener { m, _ ->
        // GGA trae cuánto está el nivel del mar por encima del elipsoide. Hace falta en Android 13 y anteriores.
        if (m.length > 6 && m.startsWith("GGA", 3)) m.split(',').getOrNull(11)?.toDoubleOrNull()?.let { geoide = it }
    }

    /** La última ubicación que tuvo el celu, de cualquier app, si es de la última hora: para el clima alcanza, y adentro de una casa el GPS puede no enganchar. */
    @SuppressLint("MissingPermission")
    fun ultima(): Location? = if (!permiso()) null else runCatching { lm.allProviders.mapNotNull { lm.getLastKnownLocation(it) }.filter { SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < 3600_000_000_000L }.maxByOrNull { it.elapsedRealtimeNanos } }.getOrNull()

    fun permiso() = ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun prender(si: Boolean) {
        val quiero = si && permiso()
        if (quiero == prendido) { if (si && !quiero) sensores(true); return }
        prendido = quiero
        if (quiero) {
            runCatching {
                if (LocationManager.GPS_PROVIDER in lm.allProviders) lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0f, this, h.looper)
                lm.addNmeaListener(nmea, h)
            }.onFailure { prendido = false }
        } else {
            lm.removeUpdates(this); lm.removeNmeaListener(nmea)
            datos.borrar(Fuente.GPS)
        }
        sensores(si)
    }
    private var conSensores = false
    private fun sensores(si: Boolean) {
        if (si == conSensores) return
        conSensores = si
        if (si) {
            barometro?.let { sm.registerListener(this, it, 200_000, h) }
            giro?.let { sm.registerListener(this, it, 200_000, h) }
        } else { sm.unregisterListener(this); datos.borrar(Fuente.CELU) }
    }

    private var tGps = 0L
    override fun onLocationChanged(l: Location) { tGps = SystemClock.elapsedRealtime(); recibir(l) }
    /** La de [Rastreo], sólo mientras el GPS no dice nada. */
    fun respaldo(l: Location) { if (prendido && SystemClock.elapsedRealtime() - tGps > 4000 && l.hasAccuracy() && l.accuracy <= 50) recibir(l) }
    private fun recibir(l: Location) {
        celu = l
        val d = 5000L
        datos.poner(Clave.LATITUD, l.latitude, Fuente.GPS, d)
        datos.poner(Clave.LONGITUD, l.longitude, Fuente.GPS, d)
        if (l.hasAccuracy()) datos.poner(Clave.PRECISION, l.accuracy.toDouble(), Fuente.GPS, d)
        // Quieto, el GPS inventa una velocidad chica.
        val v = if (l.hasSpeed()) l.speed * 3.6 else null
        datos.poner(Clave.VELOCIDAD, v?.let { if (it < 2) 0.0 else it }, Fuente.GPS, d)
        if (l.hasBearing() && (v ?: 0.0) > 5) { ultimoRumbo = l.bearing.toDouble(); datos.poner(Clave.RUMBO, ultimoRumbo, Fuente.GPS, d) }
        declinacion = GeomagneticField(l.latitude.toFloat(), l.longitude.toFloat(), l.altitude.toFloat(), System.currentTimeMillis()).declination
        // El celu y el auto pueden no estar en el mismo lugar (con un emulador, por ejemplo): manda el auto.
        val a = auto
        if (Nucleo.autoRecien && a == null) return
        if (a != null && SystemClock.elapsedRealtime() - autoT < 4000 && a.hasAltitude() && a.distanceTo(l) > 300) return
        nivelDelMar(l)?.let {
            if (a == null || a.distanceTo(l) > 300) usarAuto(false)
            altimetro.gps(it, if (l.hasVerticalAccuracy()) l.verticalAccuracyMeters.toDouble() else null, SystemClock.elapsedRealtime()) }
    }

    /** El GPS mide contra un elipsoide: en Argentina da unos 15 a 30 m de más respecto del nivel del mar. */
    private fun nivelDelMar(l: Location): Double? {
        if (!l.hasAltitude()) return null
        if (Build.VERSION.SDK_INT >= 34) {
            if (!l.hasMslAltitude()) runCatching {
                val c = conversor as? android.location.altitude.AltitudeConverter ?: android.location.altitude.AltitudeConverter().also { conversor = it }
                c.addMslAltitudeToLocation(ctx, l)
            }
            if (l.hasMslAltitude()) return l.mslAltitudeMeters
        }
        return geoide?.let { l.altitude - it }
    }

    /** La ubicación que comparte el auto. */
    fun desdeAuto(l: Location) {
        auto = l; autoT = SystemClock.elapsedRealtime()
        Nucleo.oirAuto()
        val d = 5000L
        datos.poner(Clave.LATITUD, l.latitude, Fuente.AUTO, d)
        datos.poner(Clave.LONGITUD, l.longitude, Fuente.AUTO, d)
        datos.poner(Clave.PRECISION, if (l.hasAccuracy()) l.accuracy.toDouble() else null, Fuente.AUTO, d)
        val c = celu
        val cerca = c != null && SystemClock.elapsedRealtime() - c.elapsedRealtimeNanos / 1_000_000 < 5000 && c.distanceTo(l) < 300
        if (l.hasAltitude() && !cerca) { if (c != null && c.distanceTo(l) > 300) usarAuto(true); altimetro.gps(l.altitude, if (l.hasAccuracy()) l.accuracy * 1.5 else null, autoT) }
        if (l.hasBearing() && (datos.valor(Clave.VELOCIDAD) ?: 0.0) > 5) {
            ultimoRumbo = l.bearing.toDouble()
            if (datos.leer(Clave.RUMBO, Fuente.GPS) == null) datos.poner(Clave.RUMBO, ultimoRumbo, Fuente.GPS, d)
        }
    }

    private val r = FloatArray(9); private val r2 = FloatArray(9); private val o = FloatArray(3)
    override fun onSensorChanged(e: SensorEvent) {
        val t = SystemClock.elapsedRealtime()
        if (e.sensor.type == Sensor.TYPE_PRESSURE) {
            datos.poner(Clave.PRESION_CELU, e.values[0].toDouble(), Fuente.CELU, 3000)
            altimetro.presion(e.values[0].toDouble(), t)
            return
        }
        SensorManager.getRotationMatrixFromVector(r, e.values.copyOf(minOf(4, e.values.size)))
        // Acostado, el rumbo es hacia donde apunta el borde de arriba; parado en el soporte, hacia donde mira la cámara.
        val parado = abs(r[8]) < 0.7f
        if (parado) SensorManager.remapCoordinateSystem(r, SensorManager.AXIS_X, SensorManager.AXIS_Z, r2) else r.copyInto(r2)
        SensorManager.getOrientation(r2, o)
        val g = (Math.toDegrees(o[0].toDouble()) + declinacion + 720) % 360
        // Quieto, hay celus que avisan recién a los 5 segundos: con menos, el rumbo aparecía y se iba.
        datos.poner(Clave.RUMBO, g, Fuente.CELU, 10_000)
    }
    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    override fun onProviderEnabled(p: String) {}
    override fun onProviderDisabled(p: String) { datos.borrar(Fuente.GPS) }
    @Deprecated("Para Android 9 y anteriores") override fun onStatusChanged(p: String?, s: Int, b: Bundle?) {}
}
