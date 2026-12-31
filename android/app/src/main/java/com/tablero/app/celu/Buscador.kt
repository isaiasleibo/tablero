package com.tablero.app.celu

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.*
import androidx.core.content.ContextCompat
import com.tablero.app.auto.Permisos
import com.tablero.app.nucleo.Nucleo
import java.util.concurrent.ConcurrentHashMap

class Equipo(val nombre: String, val mac: String, val ble: Boolean, val vinculado: Boolean, val cerca: Boolean) {
    val parece get() = OBD.containsMatchIn(nombre)
    /** De qué auto es: null, de ninguno. */
    val deAutos get() = Nucleo.adaptadores.filter { it.mac == mac }.map { it.auto }
    private companion object { val OBD = Regex("obd|elm|v-?link|vgate|icar|carista|veepeak|scan", RegexOption.IGNORE_CASE) }
}

/** Busca adaptadores por los dos Bluetooth durante 12 segundos. */
@SuppressLint("MissingPermission")
class Buscador(c: Context) {
    private val ctx = c.applicationContext
    private val ad: BluetoothAdapter? = ctx.getSystemService(BluetoothManager::class.java)?.adapter
    private val vistos = ConcurrentHashMap<String, Equipo>()
    @Volatile var buscando = false; private set
    private val fin = Runnable { parar() }

    /** Qué falta para poder buscar: `permiso`, `apagado`, `no hay`, o nada. */
    fun falta() = when { ad == null -> "no hay"; !Permisos.tiene(ctx, "bluetooth") -> "permiso"; !ad.isEnabled -> "apagado"; else -> null }

    private fun sumar(d: BluetoothDevice, vinculado: Boolean, ble: Boolean, nombre: String? = null) {
        val x = nombre ?: d.name ?: return
        val viejo = vistos[d.address]
        // Con los dos Bluetooth se prefiere el clásico: es el que usan casi todos los ELM327.
        vistos[d.address] = Equipo(x, d.address, if (viejo != null) viejo.ble && ble else ble, viejo?.vinculado == true || vinculado, viejo?.cerca == true || !vinculado)
    }
    private val alVer = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            @Suppress("DEPRECATION") val d = i.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
            sumar(d, false, false, i.getStringExtra(BluetoothDevice.EXTRA_NAME))
        }
    }
    private val alVerBle = object : ScanCallback() {
        override fun onScanResult(t: Int, r: ScanResult) { sumar(r.device, false, r.device.type == BluetoothDevice.DEVICE_TYPE_LE, r.scanRecord?.deviceName) }
    }

    fun buscar() {
        if (buscando || falta() != null) return
        buscando = true
        vistos.clear() // «Cerca» vale para esta búsqueda, no para una de hace rato.
        ContextCompat.registerReceiver(ctx, alVer, IntentFilter(BluetoothDevice.ACTION_FOUND), ContextCompat.RECEIVER_EXPORTED)
        runCatching { ad!!.startDiscovery(); ad.bluetoothLeScanner?.startScan(alVerBle) }
        Nucleo.h.postDelayed(fin, 12_000)
    }
    fun parar() {
        if (!buscando) return
        buscando = false; Nucleo.h.removeCallbacks(fin)
        runCatching { ctx.unregisterReceiver(alVer) }; runCatching { ad?.cancelDiscovery(); ad?.bluetoothLeScanner?.stopScan(alVerBle) }
    }
    fun equipos(): List<Equipo> {
        if (falta() != null) return emptyList()
        ad!!.bondedDevices.forEach { sumar(it, true, it.type == BluetoothDevice.DEVICE_TYPE_LE) }
        return vistos.values.sortedWith(compareBy({ !it.parece }, { !it.cerca }, { it.nombre.lowercase() }))
    }
    fun elegir(e: Equipo?, auto: Long?) {
        parar()
        Nucleo.ponerAdaptador(auto, e?.mac ?: "wifi", e?.nombre ?: "Adaptador Wi-Fi", e?.ble ?: false)
    }
}
