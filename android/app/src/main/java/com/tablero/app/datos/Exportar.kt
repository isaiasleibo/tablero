package com.tablero.app.datos

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object Exportar {
    private fun iso(t: Long) = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(t))
    private fun n(v: Double?, d: Int) = if (v == null) "" else String.format(Locale.US, "%.${d}f", v)

    fun gpx(nombre: String, ps: List<Punto>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"Tablero\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        append("<trk><name>").append(nombre.replace("&", "&amp;").replace("<", "&lt;")).append("</name><trkseg>\n")
        for (p in ps) if (p.lat != null && p.lon != null) {
            append("<trkpt lat=\"${n(p.lat, 6)}\" lon=\"${n(p.lon, 6)}\">")
            if (p.altura != null) append("<ele>${n(p.altura, 1)}</ele>")
            append("<time>${iso(p.t)}</time></trkpt>\n")
        }
        append("</trkseg></trk>\n</gpx>\n")
    }

    fun csv(ps: List<Punto>): String = buildString {
        append("hora_utc,latitud,longitud,velocidad_kmh,altura_m,pendiente_pct,rumbo_grados,combustible_pct\n")
        for (p in ps) append(listOf(iso(p.t), n(p.lat, 6), n(p.lon, 6), n(p.vel, 1), n(p.altura, 1), n(p.pendiente, 1), n(p.rumbo, 0), n(p.nivel, 1)).joinToString(",")).append('\n')
    }
}
