@file:Suppress("MISSING_DEPENDENCY_CLASS", "MISSING_DEPENDENCY_SUPERCLASS")
package com.tablero.app.auto

import android.content.Context
import android.location.Location
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.support.car.Car
import android.support.car.CarConnectionCallback
import android.support.car.CarInfoManager
import android.support.car.hardware.CarSensorManager
import android.util.Log
import com.tablero.app.nucleo.Clave
import com.tablero.app.nucleo.Fuente
import com.tablero.app.nucleo.Nucleo

/**
 * Lo que se sabe del auto con la interfaz táctil. Anda con Tablero cerrado: alcanza con que esté Android Auto. Pero a
 * esta puerta Android Auto le da poco: qué auto es y la brújula. La velocidad, la ubicación, el combustible y el
 * odómetro son sólo para [ServicioAuto] (probado pidiendo los 32 sensores): acá salen del OBD2 y del GPS del celu.
 */
object Sentidos {
    private val h = Handler(Looper.getMainLooper())
    private var car: Car? = null
    private var antes: Location? = null; private var vel = 0.0

    fun prender(c: Context) = h.post {
        if (car != null) return@post
        runCatching { car = Car.createCar(c.applicationContext, oyente, h).also { it.connect() } }.onFailure { Log.w("Sentidos", "Sin los datos del auto", it); car = null }
    }
    fun apagar() = h.post { car?.let { x -> car = null; runCatching { x.disconnect() } }; antes = null; vel = 0.0 }

    private val oyente = object : CarConnectionCallback() {
        override fun onConnected(x: Car) {
            com.tablero.app.nucleo.Registro.evento("Conectado con los sensores del auto")
            runCatching { x.getCarManager(CarInfoManager::class.java).let { runCatching { Nucleo.ver(com.tablero.app.nucleo.Huellas.RADIO, it.vehicleId) }; Nucleo.datosDelAuto(it.manufacturer, it.model, it.modelYear?.trim()?.toIntOrNull()) } }.onFailure { Log.w("Sentidos", "No dijo qué auto es", it) }
            runCatching { com.tablero.app.nucleo.Registro.evento("Sensores que ofrece: ${x.getCarManager(CarSensorManager::class.java).supportedSensors.toList()}") }
            runCatching { x.getCarManager(CarSensorManager::class.java).addListener(brujula, CarSensorManager.SENSOR_TYPE_COMPASS, CarSensorManager.SENSOR_RATE_NORMAL) }.onFailure { Log.w("Sentidos", "Sin brújula", it) }
        }
        override fun onDisconnected(x: Car) { com.tablero.app.nucleo.Registro.evento("Los sensores del auto se desconectaron"); apagar(); Nucleo.seFueElAuto() }
    }
    private val brujula = CarSensorManager.OnSensorChangedListener { _, e ->
        val v = e.floatValues ?: return@OnSensorChangedListener; val r = v.getOrNull(0)?.takeIf { it.isFinite() }?.toDouble() ?: return@OnSensorChangedListener
        Nucleo.datos.poner(Clave.RUMBO, (r + 360) % 360, Fuente.AUTO, 10_000)
        val la = v.getOrNull(1); val lo = v.getOrNull(2)
        if (Nucleo.emulador && la != null && lo != null && la.isFinite() && lo.isFinite()) deEmulador(r, la.toDouble(), lo.toDouble())
    }

    /**
     * Los emuladores de la PC mandan el viaje simulado por la brújula, lo único que pasa: el lugar en la inclinación y el
     * giro, y en los decimales del rumbo, si hay OBD2 (,25). En un auto de verdad esto no se mira.
     */
    private fun deEmulador(r: Double, la: Double, lo: Double) {
        Nucleo.tarjetaPeaje((r - Math.floor(r)) in 0.15..0.35)
        val l = Location("auto").apply { latitude = la; longitude = lo; accuracy = 4f; bearing = r.toFloat(); time = System.currentTimeMillis(); elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos() }
        antes?.let { a ->
            // Llega uno por segundo, con algo de temblor: se cuenta en segundos enteros.
            val s = Math.round((l.elapsedRealtimeNanos - a.elapsedRealtimeNanos) / 1e9).coerceAtLeast(1); val v = a.distanceTo(l) / s
            vel = if (v > 70) 0.0 else if (v < 0.3) 0.0 else vel + (v - vel) * 0.6
        }
        antes = l; l.speed = vel.toFloat(); Nucleo.datos.poner(Clave.VELOCIDAD, vel * 3.6, Fuente.AUTO, 30_000)
        Nucleo.h.post { Nucleo.sensores.desdeAuto(l) }
    }
}
