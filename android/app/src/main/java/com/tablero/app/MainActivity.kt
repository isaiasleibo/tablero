package com.tablero.app

import android.os.Bundle
import android.os.SystemClock
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.getcapacitor.BridgeActivity
import com.getcapacitor.WebViewListener
import com.tablero.app.celu.Puente
import com.tablero.app.nucleo.Nucleo

class MainActivity : BridgeActivity() {
    override fun onCreate(b: Bundle?) {
        Puente.listo = false; val t = SystemClock.elapsedRealtime()
        installSplashScreen().setKeepOnScreenCondition { !Puente.listo && SystemClock.elapsedRealtime() - t < 4000 }
        registerPlugin(Puente::class.java)
        Nucleo.iniciar(this)
        super.onCreate(b)
        // Si se cae el dibujado de la interfaz, Android cerraría toda la app y con ella el viaje: se rearma sólo la pantalla.
        bridge.addWebViewListener(object : WebViewListener() { override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean { recreate(); return true } })
    }
    // Con nombre propio: si Android rearma la pantalla, la vieja se va después de que llegó la nueva, y apagaría el GPS.
    private val yo = "celu ${hashCode()}"
    override fun onStart() { super.onStart(); Nucleo.mirar(yo, true) }
    override fun onStop() { super.onStop(); Nucleo.mirar(yo, false) }
}
