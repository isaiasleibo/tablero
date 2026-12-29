package com.tablero.app.obd

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import android.os.Build
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Por dónde se habla con el adaptador. `pedir` manda un comando y espera hasta el `>` del ELM327. */
interface Enlace : Closeable {
    fun pedir(comando: String, espera: Long): String
}

private abstract class PorFlujo {
    abstract val entra: InputStream
    abstract val sale: OutputStream
    fun pedir(comando: String, espera: Long): String {
        // Lo que haya quedado de una respuesta tardía no es de este pedido.
        while (entra.available() > 0) entra.read()
        sale.write((comando + "\r").toByteArray(Charsets.US_ASCII)); sale.flush()
        val s = StringBuilder()
        val fin = System.nanoTime() + espera * 1_000_000
        while (System.nanoTime() < fin) {
            if (entra.available() == 0) { Thread.sleep(4); continue }
            val c = entra.read()
            if (c < 0) throw IOException("Se cortó la conexión")
            if (c == '>'.code) return s.toString()
            if (c != 0) s.append(c.toChar())
        }
        // Lo que haya llegado a medias dice en qué se quedó.
        val a = s.toString().replace('\r', ' ').replace('\n', ' ').trim()
        throw IOException("El adaptador no contesta" + if (a.isEmpty()) "" else " (llegó: $a)")
    }
}

/** Adaptador Wi-Fi: hay que salir por esa red a propósito, porque como no tiene internet Android prefiere los datos móviles. */
class EnlaceWifi(ctx: Context) : Enlace {
    private val s: Socket
    init {
        val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java)
        @Suppress("DEPRECATION") val red = cm.allNetworks.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true }
            ?: throw IOException("El celu no está conectado al Wi-Fi del adaptador")
        s = red.socketFactory.createSocket()
        try { s.tcpNoDelay = true; s.connect(InetSocketAddress("192.168.0.10", 35000), 4000) } catch (e: IOException) { s.close(); throw IOException("No responde el adaptador Wi-Fi") }
    }
    private val f = object : PorFlujo() { override val entra = s.getInputStream(); override val sale = s.getOutputStream() }
    override fun pedir(comando: String, espera: Long) = f.pedir(comando, espera)
    override fun close() = s.close()
}

/**
 * Bluetooth clásico. Los clones son caprichosos: unos piden vínculo, otros no lo aceptan, y otros no dicen en qué
 * canal escuchan. Se prueban las tres formas, cada una con su límite: `connect` puede quedarse esperando para siempre.
 */
@SuppressLint("MissingPermission")
class EnlaceClasico(equipo: BluetoothDevice, cuenta: (String) -> Unit) : Enlace {
    private val s: BluetoothSocket
    private val f: PorFlujo
    init {
        val spp = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        val formas = listOf<Pair<String, () -> BluetoothSocket>>(
            "segura" to { equipo.createRfcommSocketToServiceRecord(spp) },
            "sin vínculo" to { equipo.createInsecureRfcommSocketToServiceRecord(spp) },
            "canal 1" to { equipo.javaClass.getMethod("createInsecureRfcommSocket", Int::class.javaPrimitiveType).invoke(equipo, 1) as BluetoothSocket },
        )
        var ok: BluetoothSocket? = null
        for ((k, x) in formas.withIndex()) {
            cuenta("Probando la conexión ${k + 1} de ${formas.size} (${x.first})")
            val t = System.nanoTime()
            try {
                val z = x.second()
                val corte = Thread { try { Thread.sleep(12_000); runCatching { z.close() } } catch (_: InterruptedException) {} }.apply { isDaemon = true; start() }
                try { z.connect(); ok = z } catch (e: Exception) { runCatching { z.close() }; throw e } finally { corte.interrupt() }
                cuenta("Bluetooth abierto (${x.first})"); break
            } catch (e: Exception) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                cuenta("No se pudo (${x.first}): ${(e.cause ?: e).message} en ${(System.nanoTime() - t) / 1_000_000} ms")
                Thread.sleep(700)
            }
        }
        s = ok ?: throw IOException("El adaptador no acepta la conexión. Desenchufalo, volvé a enchufarlo y probá de nuevo")
        f = object : PorFlujo() { override val entra = s.inputStream; override val sale = s.outputStream }
    }
    override fun pedir(comando: String, espera: Long) = f.pedir(comando, espera)
    override fun close() = s.close()
}

/** Adaptadores Bluetooth de bajo consumo: cada marca usa su servicio, así que se busca el que avisa y el que escribe. */
@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
class EnlaceBle(ctx: Context, equipo: BluetoothDevice) : Enlace {
    private val llega = LinkedBlockingQueue<Byte>()
    private val listo = CountDownLatch(1)
    private val escrito = LinkedBlockingQueue<Int>()
    @Volatile private var cortado = false
    @Volatile private var escribe: BluetoothGattCharacteristic? = null
    @Volatile private var paquete = 20
    private val gatt: BluetoothGatt

    init {
        gatt = equipo.connectGatt(ctx, false, object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, st: Int, nuevo: Int) {
                if (nuevo == BluetoothProfile.STATE_CONNECTED) { if (!g.requestMtu(185)) g.discoverServices() }
                else { cortado = true; listo.countDown() }
            }
            override fun onMtuChanged(g: BluetoothGatt, mtu: Int, st: Int) { if (st == 0) paquete = mtu - 3; g.discoverServices() }
            override fun onServicesDiscovered(g: BluetoothGatt, st: Int) {
                val conocidos = listOf("fff0", "ffe0", "18f0", "e7810a71")
                val servicios = g.services.sortedBy { s -> conocidos.indexOfFirst { it in s.uuid.toString() }.let { if (it < 0) 99 else it } }
                for (s in servicios) {
                    val avisa = s.characteristics.firstOrNull { it.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0 } ?: continue
                    val w = s.characteristics.filter { it.properties and (BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0 }
                    val e = w.firstOrNull { it != avisa } ?: w.firstOrNull() ?: continue
                    // Los servicios generales de Bluetooth no son el puerto serie.
                    if (s.uuid.toString().startsWith("0000180") || s.uuid.toString().startsWith("00001801")) continue
                    escribe = e
                    g.setCharacteristicNotification(avisa, true)
                    val d = avisa.getDescriptor(UUID.fromString("00002902-0000-1000-8000-00805f9b34fb"))
                    if (d == null) { listo.countDown(); return }
                    d.value = if (avisa.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                    g.writeDescriptor(d)
                    return
                }
                listo.countDown()
            }
            override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, st: Int) = listo.countDown()
            override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, st: Int) { escrito.offer(st) }
            @Deprecated("Para Android 12 y anteriores")
            override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) { if (Build.VERSION.SDK_INT < 33) c.value?.forEach { llega.offer(it) } }
            override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, v: ByteArray) { v.forEach { llega.offer(it) } }
        }, BluetoothDevice.TRANSPORT_LE)
        if (!listo.await(15, TimeUnit.SECONDS) || cortado || escribe == null) { close(); throw IOException("No se pudo abrir el Bluetooth del adaptador") }
    }

    override fun pedir(comando: String, espera: Long): String {
        llega.clear()
        val c = escribe!!
        for (p in (comando + "\r").toByteArray(Charsets.US_ASCII).toList().chunked(paquete)) {
            escrito.clear()
            c.writeType = if (c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            c.value = p.toByteArray()
            if (cortado || !gatt.writeCharacteristic(c)) throw IOException("Se cortó la conexión")
            escrito.poll(1500, TimeUnit.MILLISECONDS)
        }
        val s = StringBuilder()
        val fin = System.nanoTime() + espera * 1_000_000
        while (System.nanoTime() < fin) {
            if (cortado) throw IOException("Se cortó la conexión")
            val b = llega.poll(50, TimeUnit.MILLISECONDS) ?: continue
            if (b.toInt() == '>'.code) return s.toString()
            if (b.toInt() != 0) s.append(b.toInt().toChar())
        }
        throw IOException("El adaptador no contesta")
    }
    override fun close() { try { gatt.disconnect() } finally { gatt.close() } }
}
