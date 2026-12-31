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
        private const val ID = 3
        private const val CANAL = "pendientes"
        private fun numero(id: Long) = 1000 + (id % 10_000).toInt()

        /**
         * Una sola para todos los viajes sin contestar, y no salta en la pantalla. Suena sólo si la persona lo eligió. Andando no se avisa nada:
         * la pregunta está adentro de la app, y muchas se contestan solas (el OBD2, u otro celu que ya lo graba).
         */
        fun mostrar(c: Context, dudas: List<Map<String, Any?>>, nuevo: Boolean = true) {
            val m = c.getSystemService(NotificationManager::class.java); val modo = Nucleo.ajustes.avisoViajes; if (dudas.isEmpty() || modo == Canales.NO) { m.cancel(ID); return }
            val canal = Canales.de(c, CANAL, "Viajes sin contestar", modo)
            val b = Notification.Builder(c, canal).setSmallIcon(R.drawable.ic_auto).setOnlyAlertOnce(!nuevo).setContentIntent(PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            if (dudas.size > 1) { m.notify(ID, b.setContentTitle("${dudas.size} viajes sin contestar").setContentText("Tocá para decir si fueron en tu auto.").build()); return }
            val d = dudas[0]; val id = d["id"] as Long; val duda = (d["duda"] as Long).toInt(); val h = SimpleDateFormat("HH:mm", Locale.US); val autos = Nucleo.opciones(); val varios = autos.size > 1
            var n = 0
            fun accion(t: String, si: Boolean, auto: Long? = null) = Notification.Action.Builder(null, t, PendingIntent.getBroadcast(c, numero(id) * 10 + n++, Intent(c, AvisoViaje::class.java).putExtra("id", id).putExtra("si", si).apply { if (auto != null) putExtra("auto", auto) }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)).build()
            b.setContentTitle(titulo(duda, varios, true)).setContentText("${"%.1f".format((d["km"] as? Number)?.toDouble() ?: 0.0).replace('.', ',')} km, de ${h.format(Date(d["inicio"] as Long))} a ${h.format(Date(d["fin"] as Long))}. Si no contestás, queda pendiente.")
            // Android muestra hasta tres botones: con más autos, el resto se elige adentro de la app.
            if (varios) autos.take(if (duda == Viaje.ES_MIO) 2 else 3).forEach { b.addAction(accion(it.nombre, true, it.id)) } else b.addAction(accion("Sí, en mi auto", true))
            if (duda == Viaje.ES_MIO) b.addAction(accion("No", false))
            m.notify(ID, b.build())
        }
        /** Cambiaron los pendientes: se corrige la que esté a la vista. Si la deslizaron, no vuelve. */
        fun alDia(c: Context, dudas: List<Map<String, Any?>>) { if (c.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id == ID }) mostrar(c, dudas, false) }
        /** Hasta la 3.8.2 estos dos saltaban en la pantalla. A un canal ya creado no se le puede confiar el cambio: se sacan y hay otros. */
        fun sacarViejos(c: Context) = c.getSystemService(NotificationManager::class.java).run { deleteNotificationChannel("dudas"); deleteNotificationChannel("cargas") }
        fun titulo(duda: Int, varios: Boolean, termino: Boolean) = when { duda == Viaje.CUAL || varios -> if (termino) "¿En qué auto viajaste?" else "¿En qué auto vas?"; termino -> "¿Viajaste en tu auto?"; else -> "¿Estás viajando en tu auto?" }
    }
}
