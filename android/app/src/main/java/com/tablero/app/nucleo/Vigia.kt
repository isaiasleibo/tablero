package com.tablero.app.nucleo

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.*
import android.content.*
import android.os.Build
import android.os.SystemClock
import android.util.Log

/**
 * Lo que vuelve a levantar la app si Android la cierra: una alarma seguida, y un trabajo cada 15 minutos por si
 * se pierde la alarma. Es lo mismo que usa Grabadora. Sólo «Forzar detención» lo apaga, y eso no se puede evitar.
 */
class Vigia : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) = revisar(c)

    companion object {
        fun revisar(c: Context) {
            Nucleo.iniciar(c)
            Nucleo.h.post {
                if (!Nucleo.hacenFalta()) return@post
                if (Nucleo.conServicio()) Servicio.prender(c.applicationContext)
                Servicio.actualizar() // también repone la notificación si la deslizaron
                programar(c); Nucleo.alarma()
            }
        }

        /** Grabando, cada minuto; esperando al auto, cada diez: alcanza y no gasta batería. */
        fun programar(c: Context, ms: Long = if (Nucleo.viaje != null) 60_000L else 600_000L) {
            val a = c.getSystemService(AlarmManager::class.java)
            val p = PendingIntent.getBroadcast(c, 7, Intent(c, Vigia::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val t = SystemClock.elapsedRealtime() + ms
            try {
                if (Build.VERSION.SDK_INT < 31 || a.canScheduleExactAlarms()) a.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, t, p)
                else a.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, t, p)
            } catch (e: Exception) { Log.w("Vigia", "No se pudo poner la alarma", e) }
            val j = c.getSystemService(JobScheduler::class.java)
            if (j.getPendingJob(7) == null) runCatching {
                j.schedule(JobInfo.Builder(7, ComponentName(c, VigiaTrabajo::class.java)).setPeriodic(15 * 60_000L).setPersisted(true).build())
            }
        }

        fun apagar(c: Context) {
            c.getSystemService(AlarmManager::class.java).cancel(PendingIntent.getBroadcast(c, 7, Intent(c, Vigia::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            c.getSystemService(JobScheduler::class.java).cancel(7)
        }
    }
}

class VigiaTrabajo : JobService() {
    override fun onStartJob(p: JobParameters): Boolean { Vigia.revisar(this); return false }
    override fun onStopJob(p: JobParameters) = true
}
