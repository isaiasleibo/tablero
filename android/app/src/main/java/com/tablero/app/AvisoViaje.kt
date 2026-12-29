package com.tablero.app

import android.app.*
import android.content.*
import com.tablero.app.nucleo.Nucleo
import java.text.SimpleDateFormat
import java.util.*

/** «¿Estás viajando en tu auto?»: se puede contestar en el momento o después. Mientras no se conteste, el viaje queda pendiente. */
class AvisoViaje : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { Nucleo.iniciar(c); Nucleo.confirmarViaje(i.getLongExtra("id", 0), i.getBooleanExtra("si", false)) }

    companion object {
        private fun numero(id: Long) = 1000 + (id % 10_000).toInt()
        /** Con [fin], el viaje ya terminó. */
        fun mostrar(c: Context, id: Long, inicio: Long, fin: Long? = null, km: Double = 0.0) {
            val m = c.getSystemService(NotificationManager::class.java); val h = SimpleDateFormat("HH:mm", Locale.US)
            m.createNotificationChannel(NotificationChannel("dudas", "¿Es un viaje tuyo?", NotificationManager.IMPORTANCE_HIGH))
            fun accion(t: String, si: Boolean) = Notification.Action.Builder(null, t, PendingIntent.getBroadcast(c, numero(id) * 2 + if (si) 1 else 0, Intent(c, AvisoViaje::class.java).putExtra("id", id).putExtra("si", si), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build()
            m.notify(numero(id), Notification.Builder(c, "dudas").setSmallIcon(R.drawable.ic_viaje).setContentTitle(if (fin == null) "¿Estás viajando en tu auto?" else "¿Viajaste en tu auto?")
                .setContentText(if (fin == null) "Lo estoy grabando por las dudas. También podés contestar después." else "${"%.1f".format(km).replace('.', ',')} km, de ${h.format(Date(inicio))} a ${h.format(Date(fin))}. Si no contestás, queda pendiente.")
                .setOnlyAlertOnce(true).setContentIntent(PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)).addAction(accion("Sí, en mi auto", true)).addAction(accion("No", false)).build())
        }
        fun sacar(c: Context, id: Long) = c.getSystemService(NotificationManager::class.java).cancel(numero(id))
    }
}
