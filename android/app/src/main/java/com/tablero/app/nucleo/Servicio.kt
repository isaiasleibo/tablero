package com.tablero.app.nucleo

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import com.tablero.app.MainActivity
import com.tablero.app.R

/** Lo que mantiene vivo a [Nucleo] con la pantalla bloqueada o con otra app adelante. */
class Servicio : Service() {
    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        yo = this
        Nucleo.iniciar(this)
        Vigia.programar(this)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("viaje", "Viaje", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        com.tablero.app.AvisoViaje.sacarViejos(this)
    }

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == PARAR) Nucleo.detener()
        mostrar()
        if (i == null) Nucleo.acomodar() // Android lo volvió a levantar
        return START_STICKY
    }

    private fun mostrar() {
        val dispositivo = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        val gps = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(1, aviso(), dispositivo or if (gps) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0)
            else startForeground(1, aviso())
        } catch (e: Exception) {
            // Desde el fondo y sin la ubicación «todo el tiempo», Android no deja usar el tipo ubicación.
            Log.w("Servicio", "Sin ubicación en segundo plano", e)
            try { if (Build.VERSION.SDK_INT >= 29) startForeground(1, aviso(), dispositivo) } catch (e: Exception) { Log.e("Servicio", "No arrancó", e); stopSelf() }
        }
    }

    private fun aviso(): Notification {
        val (titulo, texto) = Nucleo.textoNotificacion()
        val fijo = PendingIntent.FLAG_IMMUTABLE
        return Notification.Builder(this, "viaje").setSmallIcon(R.drawable.ic_tablero).setContentTitle(titulo).setContentText(texto)
            .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false).setCategory(Notification.CATEGORY_SERVICE)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), fijo)).apply {
                // La cuenta regresiva la lleva Android, segundo a segundo.
                Nucleo.faltaParaCerrar()?.let { setShowWhen(true); setWhen(System.currentTimeMillis() + it); setUsesChronometer(true); setChronometerCountDown(true) }
                if (Nucleo.viaje != null) addAction(Notification.Action.Builder(null, "Detener",
                    PendingIntent.getService(this@Servicio, 1, Intent(this@Servicio, Servicio::class.java).setAction(PARAR), fijo)).build())
            }.build()
    }

    /** Al deslizarla en Recientes, algunos celus cierran el proceso: se deja la alarma puesta antes. */
    override fun onTaskRemoved(i: Intent?) { if (Nucleo.hacenFalta()) Vigia.programar(this, 2000); super.onTaskRemoved(i) }

    override fun onDestroy() {
        if (yo === this) yo = null
        if (Nucleo.hacenFalta()) Vigia.programar(this, 2000)
        super.onDestroy()
    }

    companion object {
        private const val PARAR = "parar"
        @Volatile private var yo: Servicio? = null
        fun prender(c: Context) {
            if (yo != null) return
            try { c.startForegroundService(Intent(c, Servicio::class.java)) } catch (e: Exception) { Log.w("Servicio", "Android no dejó arrancar ahora", e) }
        }
        fun apagar(c: Context) { if (yo != null) c.stopService(Intent(c, Servicio::class.java)) }
        fun actualizar() { yo?.let { it.getSystemService(NotificationManager::class.java).notify(1, it.aviso()) } }
    }
}

/** Al prender el celu o actualizar la app: si había un viaje abierto, sigue o se cierra. */
class Despertador : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Nucleo.iniciar(c)
        Nucleo.acomodar()
    }
}
