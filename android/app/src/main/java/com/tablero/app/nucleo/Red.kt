package com.tablero.app.nucleo

import android.content.Context
import android.net.*
import java.net.HttpURLConnection
import java.net.URL

/**
 * Por dónde salir a internet. En el auto el celu puede quedar en un Wi-Fi sin internet (el de Android Auto sin cable, el de
 * un adaptador) y los pedidos morían ahí con 4G de sobra: si la red de siempre no llega a internet, se usa una que sí.
 */
object Red {
    private fun cm(c: Context) = c.getSystemService(ConnectivityManager::class.java)
    private fun ConnectivityManager.sirve(r: Network?) = r != null && getNetworkCapabilities(r)?.let { it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) } == true
    @Suppress("DEPRECATION") private fun otra(c: Context): Network? = runCatching { cm(c).run { if (sirve(activeNetwork)) null else allNetworks.firstOrNull { sirve(it) } } }.getOrNull()
    /** Si alguna red llega a internet. Ante la duda, sí: el pedido lo dirá. */
    fun hay(c: Context) = runCatching { cm(c).run { sirve(activeNetwork) || otra(c) != null } }.getOrDefault(true)
    fun abrir(c: Context, u: String): HttpURLConnection = URL(u).let { (otra(c)?.openConnection(it) ?: it.openConnection()) as HttpURLConnection }
    /** Avisa cada vez que una red empieza a tener internet. */
    fun alVolver(c: Context, f: () -> Unit) { runCatching {
        cm(c).registerNetworkCallback(NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED).build(), object : ConnectivityManager.NetworkCallback() { override fun onAvailable(n: Network) = f() })
    } }
}
