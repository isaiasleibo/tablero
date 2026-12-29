package com.tablero.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.tablero.app.nucleo.Nucleo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** El widget para anotar una carga: abre su ventana encima de lo que haya, sin pasar por la app. */
class WidgetCarga : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) { Nucleo.iniciar(c); Nucleo.h.post { actualizar(c) } }

    companion object {
        /** Se llama desde el hilo de [Nucleo], que es el que lee la base. */
        fun actualizar(c: Context) {
            val m = AppWidgetManager.getInstance(c) ?: return
            val yo = ComponentName(c, WidgetCarga::class.java)
            if (m.getAppWidgetIds(yo).isEmpty()) return
            val u = Nucleo.auto?.let { Nucleo.base.cargas(it.id).firstOrNull() }
            val v = RemoteViews(c.packageName, R.layout.widget_carga)
            if (u != null) v.setTextViewText(R.id.w_detalle, "Última: ${"%.1f".format(Locale.US, u.litros).replace('.', ',')} L, ${SimpleDateFormat("d MMM", Locale.forLanguageTag("es-AR")).format(Date(u.hora))}")
            v.setOnClickPendingIntent(R.id.w_raiz, PendingIntent.getActivity(c, 3, Intent(c, VentanaCarga::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            m.updateAppWidget(yo, v)
        }
    }
}
