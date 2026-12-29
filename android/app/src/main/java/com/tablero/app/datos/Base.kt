package com.tablero.app.datos

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.tablero.app.nucleo.Carga

class Auto(
    val id: Long, val nombre: String, val marca: String?, val modelo: String?, val anio: Int?, val vin: String?,
    val combustible: String?, val tanque: Double?, val cilindrada: Double?,
)

/** Un renglón del recorrido. Los null son datos que en ese momento no estaban. */
class Punto(
    val t: Long, val lat: Double?, val lon: Double?, val vel: Double?, val altura: Double?,
    val nivel: Double?, val rumbo: Double?, val pendiente: Double?,
)

/** Todo queda acá, en el celu. No hay ninguna copia afuera. */
class Base(ctx: Context) : SQLiteOpenHelper(ctx.applicationContext, "tablero.db", null, 3) {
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
    }
    override fun onUpgrade(db: SQLiteDatabase, a: Int, b: Int) {
        // Sin valor: todavía no se buscaron (es de una versión anterior). Vacío: no tuvo.
        if (a < 2) db.execSQL("ALTER TABLE viaje ADD COLUMN paradas TEXT")
        // Con duda: se grabó por moverse, y falta que la persona diga si era su auto. No cuenta para nada hasta entonces.
        if (a < 3) { db.execSQL("ALTER TABLE viaje ADD COLUMN origen TEXT"); db.execSQL("ALTER TABLE viaje ADD COLUMN duda INTEGER DEFAULT 0") }
    }

    fun autos(): List<Auto> = readableDatabase.rawQuery("SELECT * FROM auto ORDER BY id", null).lista {
        Auto(it.l("id")!!, it.s("nombre")!!, it.s("marca"), it.s("modelo"), it.l("anio")?.toInt(), it.s("vin"), it.s("combustible"), it.d("tanque"), it.d("cilindrada"))
    }
    fun guardarAuto(id: Long?, v: ContentValues): Long {
        if (id != null) { writableDatabase.update("auto", v, "id=?", arrayOf("$id")); return id }
        if (!v.containsKey("nombre")) v.put("nombre", "Mi auto")
        return writableDatabase.insertOrThrow("auto", null, v)
    }
    fun borrarAuto(id: Long) = writableDatabase.delete("auto", "id=?", arrayOf("$id"))

    fun abrirViaje(auto: Long, inicio: Long, simulado: Boolean): Long =
        writableDatabase.insertOrThrow("viaje", null, ContentValues().apply { put("auto", auto); put("inicio", inicio); put("simulado", if (simulado) 1 else 0) })
    fun actualizarViaje(id: Long, v: ContentValues) = writableDatabase.update("viaje", v, "id=?", arrayOf("$id"))
    fun borrarViaje(id: Long) = writableDatabase.delete("viaje", "id=?", arrayOf("$id"))
    fun borrarPuntosDesde(id: Long, t: Long) = writableDatabase.delete("punto", "viaje=? AND t>?", arrayOf("$id", "$t"))
    fun olvidarUbicacion(id: Long) = writableDatabase.execSQL("UPDATE punto SET lat=NULL, lon=NULL, altura=NULL WHERE viaje=?", arrayOf<Any>(id))
    fun viajeAbierto(): Map<String, Any?>? = readableDatabase.rawQuery("SELECT * FROM viaje WHERE fin IS NULL ORDER BY id DESC LIMIT 1", null).lista { it.mapa() }.firstOrNull()
    fun ultimoPunto(id: Long): Long? = readableDatabase.rawQuery("SELECT max(t) t FROM punto WHERE viaje=?", arrayOf("$id")).lista { it.l("t") }.firstOrNull()
    fun viajes(auto: Long?): List<Map<String, Any?>> =
        readableDatabase.rawQuery("SELECT * FROM viaje WHERE fin IS NOT NULL AND ifnull(duda,0)=0 ${if (auto != null) "AND auto=$auto" else ""} ORDER BY inicio DESC", null).lista { it.mapa() }
    /** Los terminados que falta confirmar. */
    fun dudas(): List<Map<String, Any?>> = readableDatabase.rawQuery("SELECT * FROM viaje WHERE fin IS NOT NULL AND duda=1 ORDER BY inicio DESC", null).lista { it.mapa() }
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

    fun sumarAndado(auto: Long, t: Long, km: Double, kmObd: Double, litrosObd: Double) {
        writableDatabase.insert("andado", null, ContentValues().apply { put("auto", auto); put("t", t); put("km", km); put("kmObd", kmObd); put("litrosObd", litrosObd) })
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
