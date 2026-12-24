package cl.porticoschile.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json

/** Catálogo generado por tools/build_catalog.py. Si el JSON no calza, falla: nunca devuelve $0 en silencio. */
@Serializable
data class Catalog(
    val schema: Int,
    val holidays: Set<String>,
    val concessions: List<Concession>,
    val gantries: List<Gantry>,
    val cameras: List<SpeedCamera>,
) {
    @Transient val gantryByNode: Map<Long, Gantry> = gantries.associateBy { it.id }
    @Transient val concessionById: Map<String, Concession> = concessions.associateBy { it.id }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): Catalog = json.decodeFromString<Catalog>(text).also {
            require(it.schema == 2) { "Catálogo con esquema ${it.schema} no soportado" }
        }
    }
}

@Serializable
data class Concession(val id: String, val name: String, val periods: List<Period>, val noTag: NoTagPayment? = null)

/** Dónde y cuándo regularizar un paso sin TAG. */
@Serializable
data class NoTagPayment(val `when`: String, val url: String)

/** Pagar un peaje de [after] da un paso gratis por uno de [on] durante [hours] horas. */
@Serializable
data class FreeLateral(
    val hours: Long,
    val after: Set<String>,
    val on: Set<String>,
    /** Rige también sin TAG; si no, exige TAG habilitado. */
    val withoutTag: Boolean = false,
)

@Serializable
data class ClassPrices(val car: Double, val moto: Double, val heavy: Double, val trailer: Double) {
    fun of(vehicle: VehicleClass) = when (vehicle) {
        VehicleClass.CAR -> car
        VehicleClass.MOTO -> moto
        VehicleClass.HEAVY -> heavy
        VehicleClass.TRAILER -> trailer
    }
}

@Serializable
data class Period(
    val from: String,
    val to: String,
    val source: String,
    val noTagFactor: Double? = null,
    /** La concesión redondea el recargo a este múltiplo de pesos. */
    val noTagRound: Int? = null,
    /** Se suma a las tarifas, una vez al día. */
    val noTagDailyFee: Double? = null,
    /** Reemplaza a las tarifas: un valor único por día o por pasada, sin importar cuántos pórticos se crucen. */
    val noTagDay: ClassPrices? = null,
    val noTagPass: ClassPrices? = null,
    val freeLateral: FreeLateral? = null,
    val tariffs: Map<String, Tariff>,
)

/** Cada lista es [fuera de punta, punta, saturación]; puede traer solo los tramos que existen. */
@Serializable
data class Tariff(
    val car: List<Double>,
    val moto: List<Double>,
    val heavy: List<Double>,
    val trailer: List<Double>,
    val slots: Map<String, List<List<String>>> = emptyMap(),
    val peaks: List<PeakWindow> = emptyList(),
    val peakHoursUnknown: Boolean = false,
    /** Manda sobre el de la concesión; 1.0 es una plaza donde sin TAG se paga lo mismo por vía manual. */
    val noTagFactor: Double? = null,
) {
    fun rates(vehicle: VehicleClass) = when (vehicle) {
        VehicleClass.CAR -> car
        VehicleClass.MOTO -> moto
        VehicleClass.HEAVY -> heavy
        VehicleClass.TRAILER -> trailer
    }
}

/**
 * Punta de fin de semana en carretera, de [from] a [to] (HH:mm, "24:00" es el fin del día).
 * [on] es un día ("friday") o una parte del fin de semana largo: "eve" (víspera), "first", "last" o "long" (todos sus días).
 */
@Serializable
data class PeakWindow(
    val on: String,
    val from: String,
    val to: String,
    /** Fechas MM-dd inclusive; puede cruzar el año. */
    val season: List<String>? = null,
    /** No rige dentro de un fin de semana largo. */
    val skipLong: Boolean = false,
)

@Serializable
data class Gantry(
    val id: Long,
    override val lat: Double,
    override val lon: Double,
    val headings: List<Double>,
    val twoWay: Boolean,
    /** Metros a izquierda y derecha donde todavía se está bajo este pórtico y no en la vía vecina. */
    val clearance: List<Double>,
    val concession: String?,
    val tariff: String?,
    val code: String,
    val name: String,
    val plaza: String,
    /** En vías de doble sentido, la tarifa al ir en contra de headings[0], si es distinta. */
    val reverse: String? = null,
) : GeoPoint {
    /** Este peaje con la tarifa del sentido en que se cruza. */
    fun facing(heading: Double): Gantry = if (reverse != null && headingDifference(headings.first(), heading) > 90) copy(tariff = reverse) else this
}

@Serializable
data class SpeedCamera(
    val id: Long,
    override val lat: Double,
    override val lon: Double,
    val maxSpeed: Int?,
    val headings: List<Double>,
) : GeoPoint

enum class VehicleClass { CAR, MOTO, HEAVY, TRAILER }

enum class Tier { BASE, PEAK, SATURATION }
