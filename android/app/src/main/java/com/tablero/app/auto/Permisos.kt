package com.tablero.app.auto

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager

/** Los permisos que pide la app, en el orden del asistente. */
object Permisos {
    fun de(id: String): Array<String> = when (id) {
        "avisos" -> if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.POST_NOTIFICATIONS) else emptyArray()
        "ubicacion" -> arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        "siempre" -> if (Build.VERSION.SDK_INT >= 29) arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION) else emptyArray()
        "bluetooth" -> if (Build.VERSION.SDK_INT >= 31) arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN) else emptyArray()
        "actividad" -> if (Build.VERSION.SDK_INT >= 29) arrayOf(Manifest.permission.ACTIVITY_RECOGNITION) else emptyArray()
        "auto" -> LectorAuto.PERMISOS
        else -> emptyArray()
    }
    private val nombres = listOf("avisos" to "Notificaciones", "ubicacion" to "Ubicación", "siempre" to "Ubicación siempre", "actividad" to "Actividad física", "bluetooth" to "Bluetooth", "auto" to "Datos del auto", "bateria" to "Batería libre")

    fun tiene(c: Context, id: String): Boolean =
        if (id == "bateria") c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)
        else de(id).filter { it != Manifest.permission.ACCESS_COARSE_LOCATION }.all { c.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    fun estado(c: Context) = nombres.map { Triple(it.first, it.second, tiene(c, it.first)) }
    fun faltan(c: Context) = nombres.filter { !tiene(c, it.first) }
}
