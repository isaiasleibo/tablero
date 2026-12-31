package com.tablero.app.auto

import android.content.Intent
import androidx.car.app.*
import androidx.car.app.hardware.CarHardwareManager
import androidx.car.app.hardware.common.CarValue
import androidx.car.app.hardware.common.OnCarDataAvailableListener
import androidx.car.app.hardware.info.*
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.tablero.app.nucleo.*
import com.tablero.app.nucleo.Datos.Companion.SIEMPRE

class ServicioAuto : CarAppService() {
    // App de uso propio: vale cualquier Android Auto, también el emulador.
    override fun createHostValidator() = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
    override fun onCreateSession() = Sesion()
}

class Sesion : Session() {
    private var lector: LectorAuto? = null
    private val alAvisar: (String) -> Unit = { t -> if (Nucleo.ajustes.cartelesAuto) carContext.mainExecutor.execute { runCatching { CarToast.makeText(carContext, t, CarToast.LENGTH_LONG).show() } } }

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) {
                Nucleo.iniciar(carContext)
                Nucleo.sesionAuto(true); Registro.evento("Tablero abierto en el auto, interfaz de Android Auto")
                Nucleo.alAvisar += alAvisar
                lector = LectorAuto(carContext).also { it.arrancar() }
            }
            override fun onDestroy(owner: LifecycleOwner) {
                lector?.parar(); Nucleo.alAvisar -= alAvisar
                Nucleo.sesionAuto(false)
            }
        })
    }
    private var pantalla: Pantalla? = null
    override fun onCreateScreen(intent: Intent): Screen {
        Nucleo.iniciar(carContext)
        fun abrir() = Pantalla(carContext).also { pantalla = it }
        return if (Nucleo.ajustes.asistente) abrir() else Configurar(carContext, ::abrir)
    }
    /** Se volvió a abrir desde el menú del auto con la sesión todavía viva. */
    override fun onNewIntent(intent: Intent) { if (pantalla != null) carContext.getCarService(ScreenManager::class.java).popToRoot(); pantalla?.let { it.ir(0); it.invalidate() } }
}

/** Lo que el auto comparte. Cada dato se pide aparte: si uno falla o falta su permiso, los otros siguen. */
class LectorAuto(private val c: CarContext) {
    private val d = Nucleo.datos
    private val ex = c.mainExecutor
    private var info: CarInfo? = null
    private var sens: androidx.car.app.hardware.info.CarSensors? = null
    private val pedidos = HashSet<String>()
    private var vivo = false

    private fun <T : Any> CarValue<T>?.o(): T? = if (this != null && status == CarValue.STATUS_SUCCESS) value else null
    private fun pon(k: Clave, v: Double?, dura: Long = SIEMPRE) = d.poner(k, v, Fuente.AUTO, dura)

    private val velocidad = OnCarDataAvailableListener<Speed> { s ->
        // La cruda es la que mide el auto; la del tablero suele venir redondeada para arriba.
        val v = s.rawSpeedMetersPerSecond.o() ?: s.displaySpeedMetersPerSecond.o()
        pon(Clave.VELOCIDAD, v?.let { kotlin.math.abs(it) * 3.6 }, 30_000)
    }
    private val energia = OnCarDataAvailableListener<EnergyLevel> { e ->
        pon(Clave.NIVEL, e.fuelPercent.o()?.toDouble())
        pon(Clave.AUTONOMIA, e.rangeRemainingMeters.o()?.div(1000.0))
        pon(Clave.RESERVA, e.energyIsLow.o()?.let { if (it) 1.0 else 0.0 })
    }
    private val km = OnCarDataAvailableListener<Mileage> { m -> 
        // Dice metros, pero Android Auto pasa los km tal cual. Se aceptan las dos formas: nadie tiene un auto con más de un millón de km.
        pon(Clave.ODOMETRO, m.odometerMeters.o()?.toDouble()?.let { if (it > 1_000_000) it / 1000 else it })
    }
    private val peaje = OnCarDataAvailableListener<TollCard> { p -> Nucleo.tarjetaPeaje(p.cardState.o() == TollCard.TOLLCARD_STATE_VALID) }
    private val brujula = OnCarDataAvailableListener<Compass> { b -> pon(Clave.RUMBO, b.orientations.o()?.firstOrNull()?.let { (it.toDouble() + 360) % 360 }, 10_000) }
    private val lugar = OnCarDataAvailableListener<CarHardwareLocation> { l -> l.location.o()?.let { x -> Nucleo.h.post { Nucleo.sensores.desdeAuto(x) } } }

    fun arrancar() {
        if (c.carAppApiLevel < 3) return
        vivo = true
        val hw = runCatching { c.getCarService(CarHardwareManager::class.java) }.getOrNull() ?: return
        info = runCatching { hw.carInfo }.getOrNull(); sens = runCatching { hw.carSensors }.getOrNull()
        pedir()
    }

    /** Se repite mientras falte algo: un permiso puede darse con el auto ya conectado. */
    private fun pedir() {
        if (!vivo) return
        fun una(k: String, f: () -> Unit) { if (k !in pedidos) runCatching { f(); pedidos += k } }
        fun hay(p: String) = c.checkSelfPermission(p) == android.content.pm.PackageManager.PERMISSION_GRANTED
        info?.let { i ->
            una("modelo") { i.fetchModel(ex) { m -> Nucleo.datosDelAuto(m.manufacturer.o(), m.name.o(), m.year.o()) } }
            una("peaje") { i.addTollListener(ex, peaje) }
            if (hay(FUEL)) {
                una("energia") { i.addEnergyLevelListener(ex, energia) }
                una("perfil") { i.fetchEnergyProfile(ex) { p ->
                    Nucleo.combustibleAuto = p.fuelTypes.o()?.firstNotNullOfOrNull {
                        when (it) {
                            EnergyProfile.FUEL_TYPE_UNLEADED, EnergyProfile.FUEL_TYPE_LEADED, EnergyProfile.FUEL_TYPE_E85 -> "nafta"
                            EnergyProfile.FUEL_TYPE_DIESEL_1, EnergyProfile.FUEL_TYPE_DIESEL_2, EnergyProfile.FUEL_TYPE_BIODIESEL -> "diesel"
                            EnergyProfile.FUEL_TYPE_CNG -> "gnc"
                            else -> null
                        }
                    }
                } }
            }
            if (hay(SPEED)) una("velocidad") { i.addSpeedListener(ex, velocidad) }
            if (hay(MILEAGE)) una("km") { i.addMileageListener(ex, km) }
        }
        sens?.let { s ->
            una("brujula") { s.addCompassListener(CarSensors.UPDATE_RATE_NORMAL, ex, brujula) }
            if (Nucleo.sensores.permiso()) una("lugar") { s.addCarHardwareLocationListener(CarSensors.UPDATE_RATE_NORMAL, ex, lugar) }
        }
        if (pedidos.size < 8) Nucleo.h.postDelayed({ ex.execute { pedir() } }, 5000)
    }

    fun parar() {
        vivo = false
        runCatching { info?.removeTollListener(peaje) }; runCatching { info?.removeSpeedListener(velocidad) }; runCatching { info?.removeEnergyLevelListener(energia) }; runCatching { info?.removeMileageListener(km) }
        runCatching { sens?.removeCompassListener(brujula) }; runCatching { sens?.removeCarHardwareLocationListener(lugar) }
    }

    companion object {
        const val FUEL = "com.google.android.gms.permission.CAR_FUEL"
        const val SPEED = "com.google.android.gms.permission.CAR_SPEED"
        const val MILEAGE = "com.google.android.gms.permission.CAR_MILEAGE"
        val PERMISOS = arrayOf(FUEL, SPEED, MILEAGE)
    }
}
