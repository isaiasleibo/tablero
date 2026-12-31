package com.tablero.app

import android.app.*
import android.content.Context

/** Cómo llega cada aviso que se puede elegir: en silencio, con sonido o de ninguna forma. Ni con sonido salta en la pantalla. */
object Canales {
    const val SILENCIO = "silencio"; const val SONIDO = "sonido"; const val NO = "no"
    val MODOS = setOf(SILENCIO, SONIDO, NO)

    /** Los que ya no se usan: hasta la 3.8.2 dos saltaban en la pantalla, y hasta la 3.9.0 se preguntaba si el viaje era en su auto. */
    fun sacarViejos(c: Context) = c.getSystemService(NotificationManager::class.java).run { cancel(3); for (k in listOf("dudas", "cargas", "pendientes", "pendientes-sonido")) deleteNotificationChannel(k) }

    /** El canal para ese modo. Android no deja subirle el volumen a uno ya creado: hay uno por modo, y el que no se usa se saca. */
    fun de(c: Context, id: String, nombre: String, modo: String): String {
        val m = c.getSystemService(NotificationManager::class.java); val fuerte = modo == SONIDO; val con = "$id-sonido"
        m.deleteNotificationChannel(if (fuerte) id else con)
        return (if (fuerte) con else id).also { m.createNotificationChannel(NotificationChannel(it, nombre, if (fuerte) NotificationManager.IMPORTANCE_DEFAULT else NotificationManager.IMPORTANCE_LOW)) }
    }
}
