package com.tablero.app.nucleo

/**
 * Qué ubicaciones creer. Un salto imposible suele ser una lectura mala y se descarta; pero si las que siguen coinciden
 * entre sí, la mala era la primera (una vieja del celu, por ejemplo) y hay que mudarse. Si no, se perdería el recorrido
 * hasta que el salto «alcance» a ser posible: con 600 km de diferencia, casi dos horas.
 */
class Lugares(private val distancia: (Double, Double, Double, Double) -> Double) {
    enum class Que { BIEN, DUDA, MUDANZA }
    private class P(val la: Double, val lo: Double, val t: Long)
    private var buena: P? = null; private var otra: P? = null; private var seguidas = 0
    fun olvidar() { buena = null; otra = null; seguidas = 0 }

    private fun posible(a: P, b: P): Boolean { val d = distancia(a.la, a.lo, b.la, b.lo); return d <= 300 || d / ((b.t - a.t) / 1000.0).coerceAtLeast(1.0) <= 100 }
    fun ver(la: Double, lo: Double, t: Long): Que {
        val p = P(la, lo, t); val b = buena
        if (b == null || posible(b, p)) { buena = p; otra = null; seguidas = 0; return Que.BIEN }
        val o = otra; seguidas = if (o != null && t - o.t < 5000 && posible(o, p)) seguidas + 1 else 1; otra = p
        if (seguidas < 8) return Que.DUDA
        buena = p; otra = null; seguidas = 0; return Que.MUDANZA
    }
}
