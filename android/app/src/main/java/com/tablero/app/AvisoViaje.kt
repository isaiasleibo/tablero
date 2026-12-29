package com.tablero.app

import android.app.*
import android.content.*
import com.tablero.app.nucleo.Nucleo
import com.tablero.app.nucleo.Viaje
import java.text.SimpleDateFormat
import java.util.*

/**
 * «¿Estás viajando en tu auto?», o «¿En qué auto vas?» si hay varios. Se puede contestar en el momento o después: mientras
 * no se conteste, el viaje queda pendiente y no cuenta para nada.
 */
class AvisoViaje : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { Nucleo.iniciar(c); Nucleo.confirmarViaje(i.getLongExtra("id", 0), i.getBooleanExtra("si", false), i.getLongExtra("auto", -1).takeIf { it >= 0 }) }

    companion object {
        private fun numero(id: Long) = 1000 + (id % 10_000).toInt()
        /** Con [fin], el viaje ya terminó. */
        fun mostrar(c: Context, id: Long, inicio: Long, duda: Int, fin: Long? = null, km: Double = 0.0) {
            val m = c.getSystemService(NotificationManager::class.java); val h = SimpleDateFormat("HH:mm", Locale.US); val autos = Nucleo.opciones(); val varios = autos.size > 1
            m.createNotificationChannel(NotificationChannel("dudas", "Qué auto es", NotificationManager.IMPORTANCE_HIGH))
            var n = 0
            fun accion(t: String, si: Boolean, auto: Long? = null) = Notification.Action.Builder(null, t, PendingIntent.getBroadcast(c, numero(id) * 10 + n++, Intent(c, AvisoViaje::class.java).putExtra("id", id).putExtra("si", si).apply { if (auto != null) putExtra("auto", auto) }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build()
            val b = Notification.Builder(c, "dudas").setSmallIcon(R.drawable.ic_auto).setContentTitle(titulo(duda, varios, fin != null))
                .setContentText(if (fin == null) "Lo estoy grabando igual. También podés contestar después." else "${"%.1f".format(km).replace('.', ',')} km, de ${h.format(Date(inicio))} a ${h.format(Date(fin))}. Si no contestás, queda pendiente.")
                .setOnlyAlertOnce(true).setContentIntent(PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            // Android muestra hasta tres botones: con más autos, el resto se elige adentro de la app.
            if (varios) autos.take(if (duda == Viaje.ES_MIO) 2 else 3).forEach { b.addAction(accion(it.nombre, true, it.id)) } else b.addAction(accion("Sí, en mi auto", true))
            if (duda == Viaje.ES_MIO) b.addAction(accion("No", false))
            m.notify(numero(id), b.build())
        }
        fun titulo(duda: Int, varios: Boolean, termino: Boolean) = when { duda == Viaje.CUAL || varios -> if (termino) "¿En qué auto viajaste?" else "¿En qué auto vas?"; termino -> "¿Viajaste en tu auto?"; else -> "¿Estás viajando en tu auto?" }
        fun sacar(c: Context, id: Long) = c.getSystemService(NotificationManager::class.java).cancel(numero(id))
    }
}
