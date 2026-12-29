package com.tablero.app.nucleo

/**
 * El nivel del tanque a partir del dato crudo del OBD2, que es la posición del flotador: con el auto andando la
 * nafta se corre y el número sube y baja. La aguja del auto lo filtra; esto hace algo parecido:
 *  - quieto unos segundos, la nafta se asienta y la medida es buena;
 *  - andando, el nivel baja con lo que se gasta y la medida corrige muy de a poco.
 *
 * Una carga, en cambio, se toma enseguida, por tres caminos: al volver el dato después de una pausa (se apagó para
 * cargar), quieto con el motor en marcha, y andando, si todas las lecturas quedan muy por encima de lo que se creía.
 *
 * [nivel] y [firme] van en la escala del flotador; lo que se muestra pasa por [aguja].
 */
class Tanque(var nivel: Double? = null, tope: Double = 100.0) {
    private val ultimas = ArrayDeque<Double>()          // una por segundo, el último minuto
    private val quietas = ArrayDeque<Double>()          // sólo las de esta parada
    private val primeras = ArrayList<Double>()          // las de recién arrancado
    private var arrancando = true
    private var quieto = 0.0
    /** La medida de esta parada, cuando ya se asentó. */
    var firme: Double? = null; private set
    /** Si en este paso el nivel saltó para arriba: se cargó. */
    var salto = false; private set

    /** Lo que marca el flotador con el tanque lleno. No llega a 100: en la Rampage se traba en 92,9. */
    var tope = tope; private set
    private val andando = ArrayDeque<Double>()
    fun aguja(x: Double?) = x?.let { (it / tope * 100).coerceIn(0.0, 100.0) }

    /** El dato vuelve después de una pausa: pudo haberse cargado en el medio, así que se mide de nuevo. */
    fun arranco() { arrancando = true; primeras.clear(); ultimas.clear(); quietas.clear(); quieto = 0.0; firme = null }

    fun sumar(crudo: Double, vel: Double?, gastado: Double, tanque: Double?, dt: Double): Double? {
        salto = false
        buscarTope(crudo, vel)
        ultimas.addLast(crudo); while (ultimas.size > 60) ultimas.removeFirst()
        if (vel != null && vel < 2) quieto += dt else { quieto = 0.0; quietas.clear() }
        if (quieto > ASIENTO) { quietas.addLast(crudo); while (quietas.size > 20) quietas.removeFirst() }
        firme = if (quietas.size >= 8) mediana(quietas) else null
        val inicial = if (arrancando) { primeras += crudo; if (primeras.size >= 8) { arrancando = false; mediana(primeras) } else null } else null

        val f = firme
        val n = nivel ?: run { nivel = inicial; return nivel }
        var x = n - if (tanque != null && tanque > 0) gastado / tanque * tope else 0.0
        val nuevo = when {
            inicial != null && inicial - x >= Recarga.CLARO -> inicial
            f != null && quietas.size >= 15 && f - x >= Recarga.CLARO -> f
            // Una bajada larga levanta el flotador unos 10 puntos: por eso se pide que hasta las lecturas bajas estén muy arriba.
            ultimas.size >= 45 && ultimas.sorted()[ultimas.size / 10] - x >= Recarga.CLARO + 3 -> mediana(ultimas)
            else -> null
        }
        if (nuevo != null) { x = nuevo; salto = true }
        else if (f != null) x += (f - x) * 0.08
        else if (ultimas.size >= 60) x += (mediana(ultimas) - x) * 0.002
        nivel = x.coerceIn(0.0, 100.0)
        return nivel
    }

    /**
     * Con el tanque lleno el flotador queda trabado arriba: andando, la nafta lo mueve sólo para abajo y el máximo se
     * repite siempre igual. A medio tanque se mueve para los dos lados, así que no se confunde.
     */
    private fun buscarTope(crudo: Double, vel: Double?) {
        if (tope < 100 && crudo > tope + 0.1) { tope = crudo; return }
        if ((vel ?: 0.0) < 15) return
        andando.addLast(crudo); while (andando.size > 180) andando.removeFirst()
        if (andando.size < 180 || tope < 100) return
        val m = andando.max()
        if (m in 85.0..99.5 && andando.count { it > m - 0.1 } >= 72 && andando.count { it < m - 3 } >= 12) tope = m
    }

    companion object {
        const val ASIENTO = 5.0
        fun mediana(l: Collection<Double>): Double = l.sorted().let { if (it.size % 2 == 1) it[it.size / 2] else (it[it.size / 2 - 1] + it[it.size / 2]) / 2 }
    }
}
