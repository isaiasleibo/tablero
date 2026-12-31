package com.tablero.app

import android.app.*
import android.content.*
import com.tablero.app.nucleo.Cargado
import com.tablero.app.nucleo.Nucleo
import kotlin.math.roundToInt

/** «¿Cargaste unos 32 litros?»: al tocarlo se abre la ventana con los litros puestos, y falta poner cuánto se pagó. */
class AvisoCarga : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Nucleo.iniciar(c)
        Nucleo.descartarRecarga()
    }

    companion object {
        private const val ID = 2

        fun mostrar(c: Context, x: Cargado) {
            val m = c.getSystemService(NotificationManager::class.java); val modo = Nucleo.ajustes.avisoNafta; if (modo == Canales.NO) { m.cancel(ID); return }
            val canal = Canales.de(c, "nafta", "Cargas de combustible", modo)
            val fijo = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            val unidad = if (Nucleo.auto?.combustible == "gnc") "m³" else "litros"
            val t = "El tanque pasó de ${x.antes.roundToInt()} % a ${x.despues.roundToInt()} %. Tocá para poner cuánto pagaste."
            m.notify(ID, Notification.Builder(c, canal).setSmallIcon(R.drawable.ic_consumo).setContentTitle("¿Cargaste unos ${x.litros.roundToInt()} $unidad?").setContentText(t)
                .setStyle(Notification.BigTextStyle().bigText(t)).setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(c, 4, Intent(c, VentanaCarga::class.java), fijo))
                .addAction(Notification.Action.Builder(null, "No cargué", PendingIntent.getBroadcast(c, 6, Intent(c, AvisoCarga::class.java), fijo)).build()).build())
        }
        fun sacar(c: Context) = c.getSystemService(NotificationManager::class.java).cancel(ID)
    }
}
