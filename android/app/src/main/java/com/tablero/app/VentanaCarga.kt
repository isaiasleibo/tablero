package com.tablero.app

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import com.getcapacitor.BridgeActivity
import com.getcapacitor.WebViewListener
import com.tablero.app.celu.Puente
import com.tablero.app.nucleo.Nucleo

/** La ventana para anotar una carga: la abren el widget, el aviso y el atajo, encima de lo que haya. Es la misma interfaz, que sabe que está acá ([Puente.arranque]). */
class VentanaCarga : BridgeActivity() {
    // Capacitor pone su tema, que es opaco: acá va siempre el transparente, para que se vea lo de atrás.
    override fun setTheme(t: Int) = super.setTheme(R.style.Ventana)
    override fun onCreate(b: Bundle?) {
        registerPlugin(Puente::class.java)
        Nucleo.iniciar(this)
        super.onCreate(b)
        // Sin terminar la configuración no hay auto al que anotarle la carga.
        if (!Nucleo.ajustes.asistente) { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return finish() }
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT)); bridge.webView.setBackgroundColor(Color.TRANSPARENT)
        bridge.addWebViewListener(object : WebViewListener() { override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean { finish(); return true } })
    }
    // Al irse a otra app se cierra: no queda una ventana suelta para después.
    override fun onStop() { super.onStop(); if (!isChangingConfigurations) finish() }
}
