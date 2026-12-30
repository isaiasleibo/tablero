package com.tablero.app

import com.tablero.app.nucleo.*
import com.tablero.app.obd.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.sin
import java.util.Random

@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class) @org.robolectric.annotation.Config(sdk = [35])
class NucleoTest {
    @Test fun `un dato vencido no existe y se usa la fuente que sigue`() {
        var t = 0L; val d = Datos { t }
        d.poner(Clave.VELOCIDAD, 50.0, Fuente.GPS, 5000); d.poner(Clave.VELOCIDAD, 52.0, Fuente.AUTO, 1000)
        assertEquals(52.0, d.valor(Clave.VELOCIDAD)!!, 0.0)
        t = 1500; assertEquals(Fuente.GPS, d.leer(Clave.VELOCIDAD)!!.fuente)
        t = 6000; assertNull(d.leer(Clave.VELOCIDAD))
        d.poner(Clave.NIVEL, 40.0, Fuente.AUTO, Datos.SIEMPRE); t = 9_000_000; assertEquals(40.0, d.valor(Clave.NIVEL)!!, 0.0)
        d.borrar(Fuente.AUTO); assertNull(d.valor(Clave.NIVEL))
        d.poner(Clave.ALTURA, Double.NaN, Fuente.AUTO, 1000); assertNull(d.valor(Clave.ALTURA))
    }

    @Test fun `respuestas del OBD2`() {
        // La primera respuesta de verdad de la Rampage: dos centralitas a la vez.
        val s = Respuesta.soportados("4100BE3EA813 \r1: 06410098180001 \r\r", 0)
        assertEquals(setOf(1, 3, 4, 5, 6, 7, 0x0B, 0x0C, 0x0D, 0x0E, 0x0F, 0x11, 0x13, 0x15, 0x1C, 0x1F, 0x20), s)
        fun v(p: Int, t: String) = Pids.lista.first { it.codigo == p }.let { it.leer(Respuesta.datos(t, 1, p).first())!! }
        assertEquals(800.0, v(0x0C, "410C0C80\r1:04410C0C84\r"), 0.0); assertEquals(800.0, v(0x0C, "1:04410C0C80\r"), 0.0); assertEquals(1726.0, v(0x0C, "41 0C 1A F8 \r\n"), 0.0)
        assertEquals("1D4GP00R55B123456", Respuesta.vin("014\r0:490201314434\r1:47503030523535\r2:42313233343536\r"))
        assertTrue(Respuesta.datos("NO DATA", 1, 0x0C).isEmpty()); assertTrue(Respuesta.soportados("UNABLE TO CONNECT", 0).isEmpty())
        // Sin caudal de aire, como la Rampage: sale de la presión de admisión y el tamaño del motor.
        val d = mapOf(Clave.MAP to 35.0, Clave.RPM to 800.0, Clave.TEMP_ADMISION to 30.0)
        assertTrue(Calculo.litrosHora({ d[it] }, Combustible.NAFTA, 2.0, 1.0)!!.valor in 0.8..2.0); assertNull(Calculo.litrosHora({ d[it] }, Combustible.NAFTA, null, 1.0))
    }

    @Test fun `promedio por nivel del tanque`() {
        val n = PorNivel(); val r = Random(1)
        n.sumar(80.0, 0.0); assertNull(n.promedio(55.0))
        // 10 L/100 km con 55 L: 100 km son 18,2 %. Con ruido y saltos de 1 %.
        for (i in 1..6000) n.sumar(Math.round(80 - 18.18 * i / 6000 + r.nextGaussian()).toDouble(), 100.0 / 6000)
        assertEquals(10.0, n.promedio(55.0)!!.valor, 0.8); assertNull(n.promedio(null))
        n.sumar(100.0, 0.1); assertNull(n.promedio(55.0)) // cargó: se empieza de nuevo
        // Una carga chica (3 %) después de haber gastado: tampoco puede ensuciar el promedio.
        // Con el arranque más bajo, igual y más alto que el nivel nuevo: el último caso es el que fallaba.
        for ((inicio, ultimo) in listOf(65.0 to 65.0, 68.0 to 63.5, 90.0 to 64.0)) {
            val m = PorNivel(inicio, 16.0, ultimo)
            for (i in 1..3000) m.sumar(Math.round(68 - 18.18 * i / 6000).toDouble(), 100.0 / 6000)
            assertEquals("$inicio $ultimo", 10.0, m.promedio(55.0)!!.valor, 0.9)
        }
    }

    @Test fun `se da cuenta de una carga`() {
        val r = Random(5); var t = 0L
        fun correr(x: Recarga, s: Int, nivel: (Int) -> Double): List<Cargado> = (0 until s).mapNotNull { i -> t += 1000; x.sumar(Math.round(nivel(i)).toDouble(), t, 55.0) }
        val x = Recarga()
        assertTrue(correr(x, 3000) { 40 - it / 300.0 + r.nextGaussian() }.isEmpty())                  // gasta, con ruido
        val y = Recarga(x.antes)                                                                      // apagó, cargó y volvió
        val c = correr(y, 600) { 80 + r.nextGaussian() * 0.7 }.single(); assertEquals(27.5, c.litros, 1.5); assertFalse(c.lleno)
        assertTrue(correr(y, 1200) { 80 - it / 300.0 }.isEmpty())                                     // no lo repite
        assertTrue(correr(y, 900) { if (it in 100..160) 86.0 else 76.0 }.isEmpty())                   // una subida: vuelve atrás
        val z = correr(y, 900) { minOf(100.0, 76 + it / 8.0) }.single(); assertEquals(13.2, z.litros, 1.2); assertTrue(z.lleno)  // surtidor con el auto conectado
        assertEquals(z.litros, Cargado.de(z.texto())!!.litros, 0.0); assertNull(Cargado.de(null))
        // Un salto claro avisa a los 10 segundos; uno chico, al minuto y medio.
        val q = Recarga(40.0); assertTrue(correr(q, 10) { 80.0 }.isEmpty()); assertEquals(1, correr(q, 3) { 80.0 }.size)
        val s = Recarga(40.0); assertTrue(correr(s, 85) { 49.0 }.isEmpty()); assertEquals(1, correr(s, 10) { 49.0 }.size)
        assertTrue(correr(Recarga(40.0), 200) { if (it < 7) 80.0 else 40.0 }.isEmpty())                // un pico de pocos segundos
        // Si siguió cargando después del aviso, es la misma carga; al rato, otra.
        val u = Cargado(10.0, 40.0, 58.0, 0).seguida(Cargado(12.0, 58.0, 80.0, 60_000)); assertEquals(22.0, u.litros, 0.0); assertEquals(40.0, u.antes, 0.0); assertEquals(80.0, u.despues, 0.0)
        assertEquals(12.0, Cargado(10.0, 40.0, 58.0, 0).seguida(Cargado(12.0, 58.0, 80.0, 3_600_000)).litros, 0.0)
        assertEquals(30.0, Cargado(22.0, 60.0, 99.0, 0).seguida(Cargado(30.0, 40.0, 94.0, 600_000)).litros, 0.0)   // bajó en el medio
    }

    @Test fun `de tanque lleno a tanque lleno`() {
        val c = listOf(Carga(1, 100, 40.0, null, true, 1000.0), Carga(2, 200, 20.0, null, false, null), Carga(3, 300, 30.0, 60000.0, true, 1500.0), Carga(4, 400, 44.0, null, true, null))
        val and = { d: Long, _: Long -> if (d == 100L) 490.0 else 400.0 }
        val t = Cargas.tramos(c.shuffled(), and)
        assertEquals(listOf(10.0, 11.0), t.map { it.l100 }); assertEquals(94.0 / 9, Cargas.promedio(t)!!.valor, 0.001)
        assertNull(Cargas.promedio(Cargas.tramos(c.take(2), and)))
        assertEquals(60.0, Cargas.tanqueSugerido(36.0, 40.0, 100.0, 55.0)!!, 0.01); assertNull(Cargas.tanqueSugerido(33.0, 40.0, 100.0, 55.0))
    }

    @Test fun `el nivel no baila con la nafta`() {
        val r = java.util.Random(7); val x = Tanque(); var real = 50.0
        // Quieto un rato, el número se asienta en el de verdad.
        repeat(30) { x.sumar(real + r.nextGaussian() * 0.5, 0.0, 0.0, 55.0, 1.0) }; assertEquals(50.0, x.nivel!!, 1.0)
        // Media hora de ciudad: al acelerar la nafta se va atrás y el flotador marca hasta 15 puntos de más o de menos.
        var peor = 0.0
        for (s in 0 until 1800) {
            val vel = if (s % 120 < 20) 0.0 else 45.0
            val ola = if (vel == 0.0) 0.0 else 15 * kotlin.math.sin(s / 9.0) + 4
            val g = 8.0 / 3600; real -= g / 55 * 100
            x.sumar(real + ola + r.nextGaussian(), vel, g, 55.0, 1.0); peor = maxOf(peor, kotlin.math.abs(x.nivel!! - real))
        }
        assertTrue("se corrió $peor", peor < 2.5)
        // Una carga se ve enseguida de asentarse, y volver a arrancar con lo guardado no salta.
        repeat(25) { x.sumar(95.0, 0.0, 0.0, 55.0, 1.0) }; assertEquals(95.0, x.nivel!!, 1.0)
        val y = Tanque(95.0); assertEquals(95.0, y.sumar(80.0, 40.0, 0.0, 55.0, 1.0)!!, 0.1)
        assertNull(Tanque().sumar(40.0, 60.0, 0.0, 55.0, 1.0))                                        // sin medida buena todavía: --
    }

    /** El viaje del 28/12/2026: se apagó con 27 %, se llenó y volvió. Datos reales, sin el recorrido. */
    private fun viajeConCarga() = java.io.File(javaClass.getResource("/carga-en-viaje.csv")!!.toURI()).let { Arreglo.leer(it, Arreglo.VIAJE_CON_CARGA, java.time.ZoneId.of("America/Argentina/Buenos_Aires")) }

    @Test fun `llenar el tanque se ve enseguida`() {
        val h = Arreglo.rehacer(viajeConCarga(), 55.0); val c = h.carga!!
        assertEquals(92.94, h.tope, 0.01)
        assertEquals(29.5, c.antes, 1.5); assertEquals(100.0, c.despues, 0.5); assertTrue(c.lleno); println("CARGA ${c.litros} L, de ${c.antes} a ${c.despues}")
        val vuelve = h.niveles.zipWithNext().first { (a, b) -> b.first - a.first > 60_000 }.second.first
        assertTrue(h.niveles.filter { it.first > vuelve + 8000 }.all { it.second > 97 })
        val antes = h.niveles.filter { it.first < vuelve }.map { it.second }; assertTrue("${antes.min()} ${antes.max()}", antes.min() > 25 && antes.max() < 33)
    }

    @Test fun `cargar sin apagar el motor`() {
        // Quieto, el surtidor sube el nivel de a poco; o el celu se conectó ya andando y nunca vio la parada.
        val x = Tanque(30.0); repeat(20) { x.sumar(30.0, 0.0, 0.0, 55.0, 1.0) }
        repeat(180) { x.sumar(30 + it / 3.0, 0.0, 0.0, 55.0, 1.0) }; repeat(25) { x.sumar(90.0, 0.0, 0.0, 55.0, 1.0) }; assertEquals(90.0, x.nivel!!, 1.5)
        val y = Tanque(30.0); repeat(10) { y.sumar(30.0, 40.0, 0.0, 55.0, 1.0) }
        val r = Random(3); repeat(110) { y.sumar(80 + r.nextGaussian() * 5, 40.0, 0.0, 55.0, 1.0) }; assertEquals(80.0, y.nivel!!, 3.0)
        // Una bajada larga levanta el flotador 10 puntos: no es una carga. Volver de una pausa con la nafta corrida, tampoco.
        val z = Tanque(30.0); repeat(300) { z.sumar(40 + r.nextGaussian() * 2, 40.0, 0.0, 55.0, 1.0) }; assertTrue(z.nivel!! < 36)
        val w = Tanque(30.0); w.arranco(); repeat(10) { w.sumar(38.0, 10.0, 0.0, 55.0, 1.0); assertFalse(w.salto) }
        // A medio tanque, o en 90 con la nafta moviéndose para los dos lados, no se inventa un tope.
        val q = Tanque(88.0); repeat(1000) { q.sumar(88 + r.nextGaussian() * 3, 60.0, 0.0, 55.0, 1.0) }; assertEquals(100.0, q.tope, 0.0)
        val k = Tanque(88.0); repeat(1000) { k.sumar(88.0, 60.0, 0.0, 55.0, 1.0) }; assertEquals(100.0, k.tope, 0.0)
    }

    @Test fun `de dónde salió el consumo`() {
        val v = Viaje(1, 0, 1, false); assertNull(v.deDonde()); val m = Consumo(5.0, "OBD2, caudal de combustible", true); val e = Consumo(5.0, "OBD2, presión de admisión", false)
        repeat(99) { v.litrosObd += 0.01; v.contar(m, 0.01) }; v.litrosObd += 0.01; v.contar(e, 0.01); assertEquals("el último segundo no manda", m.fuente to true, v.deDonde())
        repeat(20) { v.litrosObd += 0.01; v.contar(e, 0.01) }; assertEquals(m.fuente to false, v.deDonde()); v.litrosObd += 5; assertNull("si Android la cerró en el medio, no se sabe", v.deDonde())
    }

    @Test fun `una versión nueva`() {
        assertTrue(Version.mayor("3.10.0", "3.9.9")); assertTrue(Version.mayor("3.5.1", "3.5")); assertFalse(Version.mayor("3.5.0", "3.5")); assertFalse(Version.mayor("3.4.9", "3.5.0"))
        fun j(tag: String, url: String) = """{"tag_name":"$tag","body":"- Algo","assets":[{"browser_download_url":"https://github.com/isaiasleibo/tablero/releases/download/$tag/notas.txt"},{"browser_download_url":"$url"}]}"""
        val u = "https://github.com/isaiasleibo/tablero/releases/download/v9.1.0/Tablero-9.1.0.apk"; val v = Version.leer(j("v9.1.0", u))!!; assertEquals("9.1.0", v.numero); assertEquals(u, v.url); assertNull(Version.leer(j("v9.1.0", "https://otro.com/x.apk"))); assertNull(Version.leer(j("prueba", u)))
    }

    @Test fun clima() {
        fun j(codigo: Int, horas: String) = """{"current":{"temperature_2m":31.1,"apparent_temperature":32.3,"weather_code":$codigo,"is_day":1,"wind_speed_10m":16.1,"wind_gusts_10m":null,"relative_humidity_2m":50},"hourly":{"time":[1000,4600,8200],"temperature_2m":[31.1,null,27.0],"precipitation_probability":[13,24,80],"weather_code":[$horas],"is_day":[1,1,0]},"daily":{"time":[0,86400],"temperature_2m_max":[32.4,25.2],"temperature_2m_min":[21.6,16.5],"precipitation_probability_max":[31,null],"weather_code":[95,999]}}"""
        val t = Clima.leer(j(2, "1,1,95"), 0); assertEquals("solnube", t.icono); assertNull(t.rafagas); assertEquals(2, t.horas.size); assertEquals(Cielo.TORMENTA, t.lluviaDesde(1_000_000)!!.cielo); assertNull(t.lluviaDesde(9_000_000)); assertNull(t.dias[1].cielo); assertNull(t.dias[1].lluvia)
        assertNull(Clima.leer(j(61, "61,61,61"), 0).lluviaDesde(1_000_000))   // si ya llueve, no avisa que va a llover
        assertThrows(org.json.JSONException::class.java) { Clima.leer("{}", 0) }
        // El cielo de ahora es el medido, si hay un aeropuerto cerca y el dato es fresco.
        val T = 1_798_578_000L; fun m(id: String, la: Double, cubre: String, tiempo: String? = null, hace: Long = 0) = """{"icaoId":"$id","obsTime":${T - hace},"lat":$la,"lon":-58.4,"cover":"$cubre","wxString":${tiempo?.let { "\"$it\"" }}}"""
        fun ve(vararg l: String) = Clima.medido("[${l.joinToString(",")}]", -34.6, -58.4, T * 1000 + 60_000)
        assertEquals("SABE" to Cielo.DESPEJADO, ve(m("SAEZ", -34.8, "OVC", "RA"), m("SABE", -34.56, "CAVOK"), m("SABE", -34.56, "OVC", "+TSRA", 3600))!!.let { it.donde to it.cielo })
        assertEquals(Cielo.TORMENTA, ve(m("A", -34.6, "BKN", "+TSRA BR"))!!.cielo); assertEquals(Cielo.CHAPARRONES, ve(m("A", -34.6, "BKN", "-SHRA"))!!.cielo); assertEquals("en los alrededores no es acá", Cielo.ALGO, ve(m("A", -34.6, "SCT", "VCSH RERA"))!!.cielo)
        assertNull("lejos", ve(m("A", -35.1, "CAVOK"))); assertNull("viejo", ve(m("A", -34.6, "CAVOK", null, 6000))); assertNull(Clima.medido("", 0.0, 0.0, 0)); assertEquals("si el más cercano no dice, el que sigue", "B", ve(m("A", -34.6, "?"), m("B", -34.7, "FEW"))!!.donde)
        assertEquals(Cielo.LLOVIZNA, t.let { Clima.leer(j(2, "1,1,95"), 0, Clima.Visto(Cielo.LLOVIZNA, "SABE")) }.cielo)
        // Buenos Aires, 29/12/2026 a las 18:15: uno solo daba lluvia y el cielo estaba despejado.
        assertEquals(Cielo.ALGO, Clima.acuerdo(listOf(80, 0, 3, 0, 2))); assertEquals(Cielo.CHAPARRONES, Clima.acuerdo(listOf(80, 80, 0, 61, 3))); assertNull(Clima.acuerdo(emptyList()))
    }

    @Test fun `la autonomía no se cae en el primer km`() {
        assertEquals(12.3, Calculo.parejo(0.206, 1.02, 12.0)!!, 0.4); assertEquals(10.7, Calculo.parejo(20.0, 200.0, 12.0)!!, 0.6)
        assertNull(Calculo.parejo(0.2, 1.0, null)); assertEquals(10.0, Calculo.parejo(1.0, 10.0, null)!!, 1e-9)
    }

    @Test fun `cada centralita por su lado`() {
        val r = com.tablero.app.obd.Respuesta.porCentralita("18DAF11003412F20\r18DAF11803412FA6\r", 1, 0x2F)
        assertEquals(setOf("10", "18"), r.keys); assertEquals(0x20, r["10"]!![0]); assertEquals(0xA6, r["18"]!![0])
        assertEquals(0x80, com.tablero.app.obd.Respuesta.porCentralita("7E8 03 41 2F 80 00 00 00 00\r", 1, 0x2F)["7E8"]!!.single())
        assertTrue(com.tablero.app.obd.Respuesta.porCentralita("NO DATA", 1, 0x2F).isEmpty()); assertTrue(com.tablero.app.obd.Respuesta.porCentralita("412F80", 1, 0x2F).isEmpty())
    }

    @Test fun `las cargas corrigen el consumo`() {
        fun c(id: Long, h: Long, l: Double) = Carga(id, h, l, null, true, null)
        val t = Cargas.tramos(listOf(c(1, 100, 40.0), c(2, 200, 44.0))) { _, _ -> 400.0 }
        assertEquals(1.1, Cargas.correccion(t) { _, _ -> 400.0 to 40.0 }, 1e-9)
        assertEquals(1.1, Cargas.correccion(t) { _, _ -> 360.0 to 36.0 }, 1e-9)                       // al OBD2 le faltó un pedazo
        assertEquals(1.0, Cargas.correccion(t) { _, _ -> 100.0 to 10.0 }, 0.0)                        // vio muy poco: no se corrige
        assertEquals(1.0, Cargas.correccion(emptyList()) { _, _ -> 0.0 to 0.0 }, 0.0)
    }

    @Test fun `un viaje corto no se guarda`() {
        assertFalse(ReglasViaje.seGuarda(0.49)); assertTrue(ReglasViaje.seGuarda(0.5))   // con 500 m alcanza, dure lo que dure
        // Conectado no termina nunca; desconectado, a los minutos elegidos aunque el celu se mueva; a mano, por quieto.
        fun fin(con: Boolean, des: Long?, quieto: Long) = ReglasViaje.termino(con, des, 5, quieto)
        assertFalse(fin(true, null, 9_000_000)); assertFalse(fin(false, 299_000, 9_000_000)); assertTrue(fin(false, 300_000, 0)); assertFalse(fin(false, null, 299_000)); assertTrue(fin(false, null, 300_000))
    }

    private fun recorrer(baro: Boolean): Triple<Double, Double, Double> {
        val a = Altimetro(); val r = Random(3); val ds = Desnivel(); var err = 0.0; var pen = 0.0; var ePen = 0.0; var suma = 0.0; var cuantos = 0
        for (s in 0..1200) {
            val t = s * 1000L; val km = s * 0.02; val real = 400 + 100 * (1 - Math.cos(km / 24 * 2 * Math.PI)) // sube y baja 200 m; desde que se empieza a medir, 181
            if (baro) a.presion(1013.25 * Math.pow(1 - (real + 37) / 44330.77, 1 / 0.190263), t) // la presión del día, corrida
            a.gps(real + r.nextGaussian() * 5, 6.0, t)
            val h = a.altura(t)!!; val p = a.pendiente(km, h)
            if (s > 120) { err = maxOf(err, Math.abs(h - real)); ds.sumar(h, a.conBarometro); pen = 100 * 100 * 2 * Math.PI / 24000 * sin(km / 24 * 2 * Math.PI); if (p != null) { ePen = maxOf(ePen, Math.abs(p - pen)); suma += Math.abs(p - pen); cuantos++ } }
        }
        println("pendiente promedio: error ${suma / cuantos}"); assertTrue(suma / cuantos < if (baro) 0.3 else 1.0)
        return Triple(err, ds.subida, ePen)
    }
    @Test fun `la altura no salta`() {
        val (e, s, p) = recorrer(false); println("GPS: error $e, subida $s, pendiente $p"); assertTrue(e < 9); assertTrue("$s", s in 165.0..200.0); assertTrue("$p", p < 3)
        val (e2, s2, p2) = recorrer(true); println("Barómetro: error $e2, subida $s2, pendiente $p2"); assertTrue(e2 < 4); assertTrue("$s2", s2 in 170.0..192.0); assertTrue("$p2", p2 < 1)
        val a = Altimetro(); assertNull(a.altura(0)); assertFalse(a.corregir(500.0, 0)); a.gps(480.0, 5.0, 0); assertTrue(a.corregir(500.0, 0)); assertEquals(500.0, a.altura(10)!!, 0.01); assertNull(a.altura(20_000))
    }
}
