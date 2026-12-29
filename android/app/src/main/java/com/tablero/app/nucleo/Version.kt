package com.tablero.app.nucleo

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Si salió una versión nueva en GitHub. Sólo avisa y lleva a descargarla: no la instala, porque conviene hacerlo con
 * KingInstaller. No manda nada de la persona.
 */
object Version {
    private const val REPO = "isaiasleibo/tablero"; private const val CADA = 12 * 3600_000L
    class Nueva(val numero: String, val url: String, val notas: String)
    private fun p(c: Context) = c.getSharedPreferences("version", Context.MODE_PRIVATE)
    @Volatile private var pidiendo = false

    fun actual(c: Context) = c.packageManager.getPackageInfo(c.packageName, 0).versionName.orEmpty().removeSuffix("-prueba")
    /** La última que se vio, si es más nueva que ésta. */
    fun nueva(c: Context): Nueva? = p(c).run { val v = getString("numero", null) ?: return null; if (mayor(v, actual(c))) Nueva(v, getString("url", "")!!, getString("notas", "")!!) else null }
    fun callada(c: Context) = p(c).getString("callada", null) == p(c).getString("numero", "")
    fun callar(c: Context) { p(c).edit().putString("callada", p(c).getString("numero", "")).apply() }

    /** Cada doce horas, con la app abierta. Si falla, prueba de nuevo a la hora. */
    fun mirar(c: Context) {
        val t = System.currentTimeMillis(); if (pidiendo || t - p(c).getLong("visto", 0) in 0 until CADA) return
        pidiendo = true
        Thread { try { ya(c) } catch (e: Exception) { p(c).edit().putLong("visto", t - CADA + 3600_000).apply() } finally { pidiendo = false } }.start()
    }
    fun ya(c: Context) {
        val x = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
        try {
            x.connectTimeout = 10_000; x.readTimeout = 10_000; x.setRequestProperty("Accept", "application/vnd.github+json"); x.setRequestProperty("User-Agent", "Tablero")
            if (x.responseCode != 200 && x.responseCode != 404) error("contestó ${x.responseCode}")
            val n = if (x.responseCode == 404) null else leer(x.inputStream.bufferedReader().readText())
            p(c).edit().putLong("visto", System.currentTimeMillis()).putString("numero", n?.numero).putString("url", n?.url).putString("notas", n?.notas).apply()
        } finally { x.disconnect() }
    }
    /** Sin el APK adentro no sirve: todavía se está subiendo. */
    fun leer(t: String): Nueva? {
        val j = JSONObject(t); val v = j.getString("tag_name").removePrefix("v"); if (!Regex("[0-9]+([.][0-9]+)*").matches(v)) return null
        val a = j.getJSONArray("assets"); val u = (0 until a.length()).map { a.getJSONObject(it).getString("browser_download_url") }.firstOrNull { it.endsWith(".apk") && it.startsWith("https://github.com/$REPO/releases/download/") } ?: return null
        return Nueva(v, u, j.optString("body").take(1500))
    }
    private fun partes(s: String): List<Int> = s.split('.').map { p -> p.filter { it.isDigit() }.toIntOrNull() ?: 0 }
    fun mayor(a: String, b: String): Boolean {
        val x = partes(a); val y = partes(b)
        for (i in 0 until maxOf(x.size, y.size)) { val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }; if (d != 0) return d > 0 }
        return false
    }
}
