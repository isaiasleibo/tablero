package com.tablero.app.datos

import com.tablero.app.nucleo.Pisada
import com.tablero.app.nucleo.Rastro
import com.tablero.app.nucleo.Vigilia
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.tablero.app.nucleo.Carga

class Auto(
    val id: Long, val nombre: String, val marca: String?, val modelo: String?, val anio: Int?, val vin: String?,
    val combustible: String?, val tanque: Double?, val cilindrada: Double?, val preferido: Boolean = false, val uid: String = "",
)

/** El OBD2 de un auto: la dirección Bluetooth, o `wifi`; y cómo habla ese auto, para no probar todo de nuevo. El mismo puede estar en dos autos, si se pasa de uno a otro. */
class Adaptador(val auto: Long, val mac: String, val nombre: String?, val ble: Boolean, val forma: Int = -1)

/** Un renglón del recorrido. Los null son datos que en ese momento no estaban. */
class Punto(
    val t: Long, val lat: Double?, val lon: Double?, val vel: Double?, val altura: Double?,
    val nivel: Double?, val rumbo: Double?, val pendiente: Double?,
)

/** Todo queda acá, en el celu. No hay ninguna copia afuera. */
class Base(ctx: Context) : SQLiteOpenHelper(ctx.applicationContext, "tablero.db", null, 8) {
    override fun onConfigure(db: SQLiteDatabase) { db.setForeignKeyConstraintsEnabled(true); db.enableWriteAheadLogging() }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE auto(id INTEGER PRIMARY KEY, nombre TEXT NOT NULL, marca TEXT, modelo TEXT, anio INTEGER, vin TEXT, combustible TEXT, tanque REAL, cilindrada REAL, factor REAL NOT NULL DEFAULT 1)")
        db.execSQL("""CREATE TABLE viaje(id INTEGER PRIMARY KEY, auto INTEGER REFERENCES auto(id) ON DELETE CASCADE, inicio INTEGER NOT NULL, fin INTEGER,
            km REAL DEFAULT 0, segMov REAL DEFAULT 0, velMax REAL, litros REAL, litrosObd REAL DEFAULT 0, kmObd REAL DEFAULT 0, medido INTEGER, fuente TEXT,
            precio REAL, altMin REAL, altMax REAL, subida REAL, bajada REAL, rpmMax REAL, tempMax REAL, simulado INTEGER DEFAULT 0, paradas TEXT, origen TEXT, duda INTEGER DEFAULT 0)""")
        db.execSQL("""CREATE TABLE punto(viaje INTEGER NOT NULL REFERENCES viaje(id) ON DELETE CASCADE, t INTEGER NOT NULL, lat REAL, lon REAL, vel REAL, altura REAL,
            rpm REAL, temp REAL, turbo REAL, carga REAL, lh REAL, nivel REAL, rumbo REAL, pendiente REAL)""")
        db.execSQL("CREATE INDEX punto_viaje ON punto(viaje, t)")
        db.execSQL("CREATE TABLE carga(id INTEGER PRIMARY KEY, auto INTEGER REFERENCES auto(id) ON DELETE CASCADE, t INTEGER NOT NULL, litros REAL NOT NULL, precio REAL, lleno INTEGER NOT NULL, odometro REAL, antes REAL, despues REAL)")
        // Lo andado por minuto, se guarde o no como viaje: sin esto, los viajes cortos faltarían en el consumo.
        db.execSQL("CREATE TABLE andado(auto INTEGER REFERENCES auto(id) ON DELETE CASCADE, t INTEGER NOT NULL, km REAL, kmObd REAL, litrosObd REAL)")
        db.execSQL("CREATE INDEX andado_auto ON andado(auto, t)")
        cuatro(db); cinco(db); seis(db); siete(db); ocho(db)
    }

    /**
     * La versión 4: con qué se reconoce cada auto, y lo que hace falta para sincronizar. Cada cosa lleva un nombre único
     * (`uid`) que es el mismo en todos los celus, y `sucio` si cambió desde la última vez. Eso lo mantiene la base sola,
     * con disparadores: así ningún guardado se puede olvidar. Mientras se aplica lo que llega (`sinc.aplica`), no marcan.
     */
    private fun cuatro(db: SQLiteDatabase) {
        fun x(s: String) = db.execSQL(s)
        x("CREATE TABLE sinc(aplica INTEGER NOT NULL)"); x("INSERT INTO sinc VALUES(0)")
        x("CREATE TABLE tacho(tipo TEXT NOT NULL, uid TEXT NOT NULL, cambiado INTEGER NOT NULL, PRIMARY KEY(tipo, uid))")
        x("CREATE TABLE huella(clave TEXT PRIMARY KEY, auto INTEGER REFERENCES auto(id) ON DELETE CASCADE)")
        x("ALTER TABLE auto ADD COLUMN preferido INTEGER DEFAULT 0"); x("ALTER TABLE viaje ADD COLUMN huellas TEXT"); x("ALTER TABLE viaje ADD COLUMN equipo TEXT"); x("ALTER TABLE andado ADD COLUMN viaje TEXT")
        // 0, no hay nada que mandar o traer; 1, faltan mandar los puntos; 2, faltan traer.
        x("ALTER TABLE viaje ADD COLUMN puntos INTEGER DEFAULT 1"); x("ALTER TABLE viaje ADD COLUMN registro INTEGER DEFAULT 1")
        val ya = "CAST((julianday('now') - 2440587.5) * 86400000 AS INTEGER)"
        for (t in listOf("auto", "viaje", "carga")) {
            x("ALTER TABLE $t ADD COLUMN uid TEXT"); x("ALTER TABLE $t ADD COLUMN cambiado INTEGER DEFAULT 0"); x("ALTER TABLE $t ADD COLUMN sucio INTEGER DEFAULT 1")
            x("UPDATE $t SET uid=lower(hex(randomblob(12))), cambiado=$ya"); x("CREATE UNIQUE INDEX ${t}_uid ON $t(uid)")
            x("CREATE TRIGGER ${t}_nace AFTER INSERT ON $t WHEN NEW.uid IS NULL BEGIN UPDATE $t SET uid=lower(hex(randomblob(12))), cambiado=$ya, sucio=1 WHERE id=NEW.id; END")
            x("CREATE TRIGGER ${t}_cambia AFTER UPDATE ON $t WHEN NEW.sucio=OLD.sucio AND NEW.cambiado=OLD.cambiado AND (SELECT aplica FROM sinc)=0 BEGIN UPDATE $t SET sucio=1, cambiado=max($ya, OLD.cambiado+1) WHERE id=NEW.id; END")
            x("CREATE TRIGGER ${t}_muere AFTER DELETE ON $t WHEN OLD.uid IS NOT NULL AND (SELECT aplica FROM sinc)=0 BEGIN INSERT OR REPLACE INTO tacho VALUES('$t', OLD.uid, $ya); END")
        }
        x("CREATE TRIGGER huella_nace AFTER INSERT ON huella WHEN NEW.auto IS NOT NULL AND (SELECT aplica FROM sinc)=0 BEGIN UPDATE auto SET sucio=1, cambiado=max($ya, cambiado+1) WHERE id=NEW.auto; END")
    }
    override fun onUpgrade(db: SQLiteDatabase, a: Int, b: Int) {
        // Sin valor: todavía no se buscaron (es de una versión anterior). Vacío: no tuvo.
        if (a < 2) db.execSQL("ALTER TABLE viaje ADD COLUMN paradas TEXT")
        // Con duda: se grabó por moverse, y falta que la persona diga si era su auto. No cuenta para nada hasta entonces.
        if (a < 3) { db.execSQL("ALTER TABLE viaje ADD COLUMN origen TEXT"); db.execSQL("ALTER TABLE viaje ADD COLUMN duda INTEGER DEFAULT 0") }
        if (a < 4) cuatro(db)
        if (a < 5) cinco(db)
        if (a < 6) seis(db)
        if (a < 7) siete(db)
        if (a < 8) ocho(db)
    }
    /** La versión 7: el rastro de afuera de los trayectos, los ratos en que la app estuvo despierta, y la batería. Son de este celu: no se sincronizan. */
    private fun siete(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE rastro(t INTEGER PRIMARY KEY, lat REAL NOT NULL, lon REAL NOT NULL, vel REAL, precision REAL)")
        db.execSQL("CREATE TABLE vigilia(desde INTEGER PRIMARY KEY, hasta INTEGER NOT NULL, por TEXT NOT NULL)")
        db.execSQL("CREATE TABLE pila(t INTEGER PRIMARY KEY, nivel INTEGER, carga INTEGER, que TEXT)")
    }
    /** La versión 8: el rastro de los otros celus de la cuenta, un día por renglón, tal como llegó. */
    private fun ocho(db: SQLiteDatabase) = db.execSQL("CREATE TABLE ajeno(de TEXT NOT NULL, dia INTEGER NOT NULL, nombre TEXT, datos BLOB NOT NULL, PRIMARY KEY(de, dia))")
    /** Lo que dejó este celu en un día, para mandar. Una vigilia que sigue de un día al otro se corta en la medianoche. */
    fun diaDeRastro(d: Long): String {
        val a = d * Rastro.DIA; val b = a + Rastro.DIA - 1
        return (readableDatabase.rawQuery("SELECT * FROM vigilia WHERE hasta>=$a AND desde<=$b ORDER BY desde", null).lista { "v,${maxOf(a, it.l("desde")!!)},${minOf(b, it.l("hasta")!!)},${if (it.l("desde")!! < a) "sigue" else it.s("por")}" } +
            rastro(a, b).map { "p,${it.t},${it.lat},${it.lon},${it.vel ?: ""},${it.precision ?: ""}" }).joinToString("\n")
    }
    /** Los días en que hay algo, desde ése. */
    fun diasConRastro(desde: Long): List<Long> = readableDatabase.rawQuery("SELECT DISTINCT d FROM (SELECT t/${Rastro.DIA} d FROM rastro WHERE t>=$desde UNION SELECT desde/${Rastro.DIA} FROM vigilia WHERE hasta>=$desde UNION SELECT hasta/${Rastro.DIA} FROM vigilia WHERE hasta>=$desde) ORDER BY d", null).lista { it.getLong(0) }
    fun ponerAjeno(de: String, dia: Long, nombre: String, datos: ByteArray) = writableDatabase.insertWithOnConflict("ajeno", null, ContentValues().apply { put("de", de); put("dia", dia); put("nombre", nombre); put("datos", datos) }, SQLiteDatabase.CONFLICT_REPLACE)
    fun ajenos(a: Long, b: Long): Map<String, List<ByteArray>> = readableDatabase.rawQuery("SELECT de, datos FROM ajeno WHERE dia BETWEEN $a AND $b ORDER BY dia", null).lista { it.s("de")!! to it.getBlob(1) }.groupBy({ it.first }) { it.second }
    fun borrarAjenos() = writableDatabase.delete("ajeno", null, null)
    private fun pisada(c: Cursor) = Pisada(c.l("t")!!, c.d("lat")!!, c.d("lon")!!, c.d("vel"), c.d("precision"))
    fun pisar(p: Pisada) = writableDatabase.insertWithOnConflict("rastro", null, ContentValues().apply { put("t", p.t); put("lat", p.lat); put("lon", p.lon); put("vel", p.vel); put("precision", p.precision) }, SQLiteDatabase.CONFLICT_IGNORE)
    fun rastro(a: Long, b: Long): List<Pisada> = readableDatabase.rawQuery("SELECT * FROM rastro WHERE t BETWEEN $a AND $b ORDER BY t", null).lista(::pisada)
    /** Cuántas marcas hay, y desde cuándo. */
    fun cuantoRastro(): Pair<Long, Long?> = readableDatabase.rawQuery("SELECT count(*) n, min(t) t FROM rastro", null).lista { it.l("n")!! to it.l("t") }.first()
    fun borrarRastro(a: Long = 0, b: Long = Long.MAX_VALUE) = writableDatabase.delete("rastro", "t BETWEEN $a AND $b", null)
    /** Los puntos de un viaje que no van a quedar en él pasan al rastro. */
    fun alRastro(viaje: Long, desde: Long = 0) = writableDatabase.execSQL("INSERT OR IGNORE INTO rastro SELECT t, lat, lon, vel, NULL FROM punto WHERE viaje=$viaje AND t>$desde AND lat IS NOT NULL AND lon IS NOT NULL")
    private fun lugar(donde: String, orden: String) = readableDatabase.rawQuery("SELECT * FROM (SELECT * FROM (SELECT t, lat, lon, vel, precision FROM rastro WHERE t$donde ORDER BY t $orden LIMIT 1) UNION ALL SELECT * FROM (SELECT p.t, p.lat, p.lon, p.vel, NULL precision FROM punto p JOIN viaje v ON v.id=p.viaje WHERE p.viaje=(SELECT id FROM viaje WHERE ${if (orden == "DESC") "inicio$donde ORDER BY inicio DESC" else "ifnull(fin, inicio)$donde ORDER BY inicio"} LIMIT 1) AND p.t$donde AND p.lat IS NOT NULL AND ifnull(v.simulado,0)=0 ORDER BY p.t $orden LIMIT 1)) ORDER BY t $orden LIMIT 1", null).lista(::pisada).firstOrNull()
    fun lugarAntes(t: Long) = lugar("<=$t", "DESC")
    fun lugarDespues(t: Long) = lugar(">=$t", "ASC")
    /** De qué hora a qué hora hubo trayectos, de este celu o de otro. */
    fun tramos(a: Long, b: Long): List<Pair<Long, Long>> = readableDatabase.rawQuery("SELECT inicio, ifnull(fin, ${Long.MAX_VALUE}) f FROM viaje WHERE inicio<$b AND ifnull(fin, $b)>$a AND ifnull(simulado,0)=0", null).lista { it.l("inicio")!! to it.l("f")!! }
    fun vigilar(v: Vigilia) = writableDatabase.insertWithOnConflict("vigilia", null, ContentValues().apply { put("desde", v.desde); put("hasta", v.hasta); put("por", v.por) }, SQLiteDatabase.CONFLICT_REPLACE)
    fun vigilias(a: Long, b: Long): List<Vigilia> = readableDatabase.rawQuery("SELECT * FROM vigilia WHERE hasta>=ifnull((SELECT max(hasta) FROM vigilia WHERE hasta<=$a), 0) AND desde<=ifnull((SELECT min(desde) FROM vigilia WHERE desde>=$b), $b) ORDER BY desde", null).lista { Vigilia(it.l("desde")!!, it.l("hasta")!!, it.s("por")!!) }
    fun ultimaVigilia() = readableDatabase.rawQuery("SELECT * FROM vigilia ORDER BY desde DESC LIMIT 1", null).lista { Vigilia(it.l("desde")!!, it.l("hasta")!!, it.s("por")!!) }.firstOrNull()
    fun anotarPila(t: Long, nivel: Int, carga: Boolean, que: String) { writableDatabase.execSQL("INSERT OR REPLACE INTO pila VALUES(?, ?, ?, ?)", arrayOf<Any>(t, nivel, if (carga) 1 else 0, que)); writableDatabase.delete("pila", "t<${t - 30 * 24 * 3600_000L}", null) }
    fun pila(desde: Long) = readableDatabase.rawQuery("SELECT * FROM pila WHERE t>$desde ORDER BY t", null).lista { it.mapa() }
    /** La versión 6: cada auto con su adaptador OBD2. Es de este celu y no se sincroniza: cada uno se vincula por su cuenta. */
    private fun seis(db: SQLiteDatabase) = db.execSQL("CREATE TABLE adaptador(auto INTEGER PRIMARY KEY REFERENCES auto(id) ON DELETE CASCADE, mac TEXT NOT NULL, nombre TEXT, ble INTEGER DEFAULT 0, forma INTEGER DEFAULT -1)")
    /**
     * La versión 5: se graban todos los trayectos y no se pregunta nada. `modo` dice cómo fue (vacío, en un vehículo; ver
     * [com.tablero.app.nucleo.Modo]), y un viaje sin auto es de un vehículo no identificado. Los que esperaban una respuesta quedan así.
     */
    private fun cinco(db: SQLiteDatabase) { db.execSQL("ALTER TABLE viaje ADD COLUMN modo TEXT"); db.execSQL("UPDATE viaje SET auto=NULL, duda=0, litros=NULL, precio=NULL, medido=0, fuente=NULL WHERE duda>0") }

    fun autos(): List<Auto> = readableDatabase.rawQuery("SELECT * FROM auto ORDER BY id", null).lista {
        Auto(it.l("id")!!, it.s("nombre")!!, it.s("marca"), it.s("modelo"), it.l("anio")?.toInt(), it.s("vin"), it.s("combustible"), it.d("tanque"), it.d("cilindrada"), it.l("preferido") == 1L, it.s("uid").orEmpty())
    }
    fun guardarAuto(id: Long?, v: ContentValues): Long {
        if (id != null) { writableDatabase.update("auto", v, "id=?", arrayOf("$id")); return id }
        if (!v.containsKey("nombre")) v.put("nombre", "Mi auto")
        return writableDatabase.insertOrThrow("auto", null, v)
    }
    fun adaptadores(): List<Adaptador> = readableDatabase.rawQuery("SELECT * FROM adaptador ORDER BY auto", null).lista { Adaptador(it.l("auto")!!, it.s("mac")!!, it.s("nombre"), it.l("ble") == 1L, it.l("forma")?.toInt() ?: -1) }
    fun ponerAdaptador(a: Adaptador) = writableDatabase.insertWithOnConflict("adaptador", null, ContentValues().apply { put("auto", a.auto); put("mac", a.mac); put("nombre", a.nombre); put("ble", if (a.ble) 1 else 0); put("forma", a.forma) }, SQLiteDatabase.CONFLICT_REPLACE)
    fun sacarAdaptador(auto: Long) = writableDatabase.delete("adaptador", "auto=?", arrayOf("$auto"))
    /** De quién es cada huella. Con null, la comparten dos autos iguales. */
    fun huellas(): Map<String, Long?> = readableDatabase.rawQuery("SELECT * FROM huella", null).lista { it.s("clave")!! to it.l("auto") }.toMap()
    fun ponerHuella(clave: String, auto: Long?) = writableDatabase.insertWithOnConflict("huella", null, ContentValues().apply { put("clave", clave); put("auto", auto) }, SQLiteDatabase.CONFLICT_REPLACE)
    fun olvidarHuellas(auto: Long) { writableDatabase.delete("huella", "auto=?", arrayOf("$auto")); writableDatabase.execSQL("UPDATE auto SET sucio=1, cambiado=cambiado+1 WHERE id=$auto") }
    fun preferir(id: Long?) = writableDatabase.execSQL("UPDATE auto SET preferido=(id=${id ?: -1}) WHERE preferido<>(id=${id ?: -1})")
    fun borrarAuto(id: Long) = writableDatabase.delete("auto", "id=?", arrayOf("$id"))

    fun abrirViaje(auto: Long?, inicio: Long, simulado: Boolean): Long =
        writableDatabase.insertOrThrow("viaje", null, ContentValues().apply { put("auto", auto); put("inicio", inicio); put("simulado", if (simulado) 1 else 0) })
    fun actualizarViaje(id: Long, v: ContentValues) = writableDatabase.update("viaje", v, "id=?", arrayOf("$id"))
    fun borrarViaje(id: Long) = writableDatabase.delete("viaje", "id=?", arrayOf("$id"))
    fun borrarPuntosDesde(id: Long, t: Long) = writableDatabase.delete("punto", "viaje=? AND t>?", arrayOf("$id", "$t"))
    fun olvidarUbicacion(id: Long) = writableDatabase.execSQL("UPDATE punto SET lat=NULL, lon=NULL, altura=NULL WHERE viaje=?", arrayOf<Any>(id))
    fun viajeAbierto(): Map<String, Any?>? = readableDatabase.rawQuery("SELECT * FROM viaje WHERE fin IS NULL ORDER BY id DESC LIMIT 1", null).lista { it.mapa() }.firstOrNull()
    fun ultimoPunto(id: Long): Long? = readableDatabase.rawQuery("SELECT max(t) t FROM punto WHERE viaje=?", arrayOf("$id")).lista { it.l("t") }.firstOrNull()
    fun viajes(auto: Long?): List<Map<String, Any?>> =
        readableDatabase.rawQuery("SELECT * FROM viaje WHERE fin IS NOT NULL ${if (auto != null) "AND auto=$auto" else ""} ORDER BY inicio DESC", null).lista { it.mapa() }
    /** Si un viaje en un vehículo terminó entre esas horas. */
    fun terminoViaje(a: Long, b: Long) = readableDatabase.rawQuery("SELECT 1 FROM viaje WHERE modo IS NULL AND fin BETWEEN $a AND $b LIMIT 1", null).lista { 1 }.isNotEmpty()
    fun viaje(id: Long) = readableDatabase.rawQuery("SELECT * FROM viaje WHERE id=?", arrayOf("$id")).lista { it.mapa() }.firstOrNull()

    fun guardarPuntos(viaje: Long, ps: List<Punto>) = writableDatabase.run {
        beginTransaction()
        try {
            val s = compileStatement("INSERT INTO punto(viaje,t,lat,lon,vel,altura,nivel,rumbo,pendiente) VALUES(?,?,?,?,?,?,?,?,?)")
            for (p in ps) {
                s.clearBindings(); s.bindLong(1, viaje); s.bindLong(2, p.t)
                listOf(p.lat, p.lon, p.vel, p.altura, p.nivel, p.rumbo, p.pendiente).forEachIndexed { i, x -> if (x != null) s.bindDouble(i + 3, x) }
                s.executeInsert()
            }
            setTransactionSuccessful()
        } finally { endTransaction() }
    }
    /** Las paradas de más de diez minutos de un viaje. Se buscan una vez, y quedan anotadas. */
    fun paradas(m: Map<String, Any?>): List<com.tablero.app.nucleo.Parada> = (m["paradas"] as? String)?.let { com.tablero.app.nucleo.Paradas.leer(it) } ?: buscarParadas(m["id"] as Long)
    fun buscarParadas(id: Long) = com.tablero.app.nucleo.Paradas.de(puntos(id)).also { actualizarViaje(id, ContentValues().apply { put("paradas", com.tablero.app.nucleo.Paradas.texto(it)) }) }

    /** Cambia sólo el nivel de cada punto, por el calculado más cerca de su hora (hasta 2 segundos). */
    fun cambiarNiveles(viaje: Long, ns: List<Pair<Long, Double>>) = writableDatabase.run {
        val ts = rawQuery("SELECT DISTINCT t FROM punto WHERE viaje=?", arrayOf("$viaje")).lista { it.getLong(0) }
        beginTransaction()
        try {
            val s = compileStatement("UPDATE punto SET nivel=? WHERE viaje=? AND t=?")
            for (t in ts) {
                val i = ns.binarySearch { it.first.compareTo(t) }.let { if (it < 0) -it - 1 else it }
                val n = listOfNotNull(ns.getOrNull(i - 1), ns.getOrNull(i)).minByOrNull { kotlin.math.abs(it.first - t) }?.takeIf { kotlin.math.abs(it.first - t) <= 2000 } ?: continue
                s.bindDouble(1, n.second); s.bindLong(2, viaje); s.bindLong(3, t); s.executeUpdateDelete()
            }
            setTransactionSuccessful()
        } finally { endTransaction() }
    }
    fun puntos(viaje: Long): List<Punto> = readableDatabase.rawQuery("SELECT * FROM punto WHERE viaje=? ORDER BY t", arrayOf("$viaje")).lista {
        Punto(it.l("t")!!, it.d("lat"), it.d("lon"), it.d("vel"), it.d("altura"), it.d("nivel"), it.d("rumbo"), it.d("pendiente"))
    }

    /** Sólo por dónde se pasó, salteando para que queden unos [tope] puntos: es lo que hace falta para dibujar. */
    fun recorrido(viaje: Long, tope: Int): List<DoubleArray> {
        val (n, a, b) = readableDatabase.rawQuery("SELECT count(*), min(rowid), max(rowid) FROM punto WHERE viaje=? AND lat IS NOT NULL", arrayOf("$viaje")).lista { Triple(it.getLong(0), it.getLong(1), it.getLong(2)) }.first()
        return readableDatabase.rawQuery("SELECT lat, lon FROM punto WHERE viaje=? AND lat IS NOT NULL AND lon IS NOT NULL AND (rowid % ? = 0 OR rowid IN (?, ?)) ORDER BY t", arrayOf("$viaje", "${(n / tope).coerceAtLeast(1)}", "$a", "$b")).lista { doubleArrayOf(it.getDouble(0), it.getDouble(1)) }
    }

    fun cargas(auto: Long): List<Carga> = readableDatabase.rawQuery("SELECT * FROM carga WHERE auto=? ORDER BY t DESC", arrayOf("$auto")).lista {
        Carga(it.l("id")!!, it.l("t")!!, it.d("litros")!!, it.d("precio"), it.l("lleno") == 1L, it.d("odometro"))
    }
    fun guardarCarga(id: Long?, v: ContentValues): Long {
        if (id != null) { writableDatabase.update("carga", v, "id=?", arrayOf("$id")); return id }
        return writableDatabase.insertOrThrow("carga", null, v)
    }
    fun borrarCarga(id: Long) = writableDatabase.delete("carga", "id=?", arrayOf("$id"))

    fun sumarAndado(auto: Long, t: Long, km: Double, kmObd: Double, litrosObd: Double, viaje: String? = null) {
        writableDatabase.insert("andado", null, ContentValues().apply { put("auto", auto); put("viaje", viaje); put("t", t); put("km", km); put("kmObd", kmObd); put("litrosObd", litrosObd) })
    }
    /** El viaje era de otro auto: sus km y sus litros cuentan para ése. Los de este celu se anotaron por minuto, sin decir de qué viaje: se restan de uno y se suman al otro. */
    fun pasarAndado(m: Map<String, Any?>, a: Long?) {
        val de = m["auto"] as? Long; if (de == a) return; val uid = m["uid"] as? String ?: ""
        if ((if (a == null) writableDatabase.delete("andado", "viaje=?", arrayOf(uid)) else writableDatabase.update("andado", ContentValues().apply { put("auto", a) }, "viaje=?", arrayOf(uid))) > 0) return
        fun d(k: String) = (m[k] as? Number)?.toDouble() ?: 0.0
        val t = m["fin"] as? Long ?: return
        if (de != null) sumarAndado(de, t, -d("km"), -d("kmObd"), -d("litrosObd"))
        // El de otro celu se anota con su nombre: si allá lo borran, acá se va entero.
        if (a != null) sumarAndado(a, t, d("km"), d("kmObd"), d("litrosObd"), uid.takeIf { m["equipo"] != null })
    }
    /** Km y litros medidos con el OBD2 desde una fecha. */
    fun medido(auto: Long, desde: Long, hasta: Long = Long.MAX_VALUE): Pair<Double, Double> = readableDatabase.rawQuery("SELECT sum(kmObd) a, sum(litrosObd) b FROM andado WHERE auto=? AND t>? AND t<=?", arrayOf("$auto", "$desde", "$hasta")).lista { (it.d("a") ?: 0.0) to (it.d("b") ?: 0.0) }.first()
    fun andado(auto: Long, desde: Long, hasta: Long): Double =
        readableDatabase.rawQuery("SELECT sum(km) a FROM andado WHERE auto=? AND t>? AND t<=?", arrayOf("$auto", "$desde", "$hasta")).lista { it.d("a") ?: 0.0 }.first()
}

private fun Cursor.i(n: String) = getColumnIndexOrThrow(n)
fun Cursor.d(n: String): Double? = i(n).let { if (isNull(it)) null else getDouble(it) }
fun Cursor.l(n: String): Long? = i(n).let { if (isNull(it)) null else getLong(it) }
fun Cursor.s(n: String): String? = i(n).let { if (isNull(it)) null else getString(it) }
fun <T> Cursor.lista(f: (Cursor) -> T): List<T> = use { val r = ArrayList<T>(); while (moveToNext()) r += f(this); r }
fun Cursor.mapa(): Map<String, Any?> = columnNames.mapIndexed { k, n ->
    n to when (getType(k)) { Cursor.FIELD_TYPE_NULL -> null; Cursor.FIELD_TYPE_INTEGER -> getLong(k); Cursor.FIELD_TYPE_FLOAT -> getDouble(k); else -> getString(k) }
}.toMap()
