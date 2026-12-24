package cl.porticoschile.trip

import cl.porticoschile.core.Catalog
import cl.porticoschile.core.Charge
import cl.porticoschile.core.Fix
import cl.porticoschile.core.GapRecovery
import cl.porticoschile.core.JumpGuard
import cl.porticoschile.core.LiveTollDetector
import cl.porticoschile.core.Pass
import cl.porticoschile.core.Payer
import cl.porticoschile.core.RoutePlan
import cl.porticoschile.core.TripCost
import cl.porticoschile.core.TripPricer
import cl.porticoschile.core.distanceMeters
import cl.porticoschile.core.headingDegrees
import cl.porticoschile.data.CHILE
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant
import java.time.LocalDateTime
import kotlin.math.roundToInt

data class TripState(
    val running: Boolean = false,
    val cost: TripCost = TripCost(emptyList(), 0.0),
    val speedKmh: Int = 0,
    val hasFix: Boolean = false,
    val ahead: LiveTollDetector.Ahead? = null,
    /** Último cobro, visible unos segundos después del cruce. */
    val justCharged: Charge? = null,
    /** Se cortó el GPS cerca de pórticos y no se pudo saber cuáles se cruzaron. */
    val mayMiss: Boolean = false,
    /** Costo calculado de la ruta que se sigue. */
    val planned: PlannedCost? = null,
    val calculating: Boolean = false,
    val notice: String? = null,
    /** Metros en línea recta desde donde empezó el viaje. */
    val metersFromStart: Double = 0.0,
)

/** [approximate]: la app de mapas va por un camino parecido, pero no el mismo que se calculó. */
data class PlannedCost(val total: Double, val charges: Int, val destination: String, val approximate: Boolean = false)

/** Bajo 4 km/h, o bajo el error que informa el GPS, un auto detenido y uno en marcha no se distinguen. */
fun shownSpeedKmh(metersPerSecond: Float, error: Float?): Int =
    if (metersPerSecond < maxOf(4 / 3.6f, error ?: 0f)) 0 else (metersPerSecond * 3.6f).roundToInt()

/** Estado del viaje en curso. Lo escribe el servicio; lo leen la burbuja, la app y Android Auto. */
object TripMonitor {
    val state = MutableStateFlow(TripState())
    val current: StateFlow<TripState> get() = state
}

/** Última ruta que se eligió seguir. El servicio corre en el mismo proceso, y la geometría no cabe en un Intent. */
object PlannedTrip {
    class Route(val plan: RoutePlan, val cost: PlannedCost)

    @Volatile var route: Route? = null

    fun matching(gantries: Set<Long>) = route?.takeIf { it.plan.gantries == gantries }
}

class TripTracker(catalog: Catalog) {
    private val gaps = GapRecovery(catalog)
    private val jumps = JumpGuard()
    private val detector = LiveTollDetector(catalog)
    private val pricer = TripPricer(catalog)
    private val passes = mutableListOf<Pass>()
    private var previous: Fix? = null
    private var start: Fix? = null
    private var km = 0.0

    fun expect(gantries: Set<Long>) {
        detector.expected = gantries
        gaps.plan = PlannedTrip.matching(gantries)?.plan
    }

    fun reset() {
        detector.reset()
        gaps.reset()
        jumps.reset()
        passes.clear()
        previous = null
        start = null
        km = 0.0
    }

    class Update(val cost: TripCost, val crossed: Boolean, val ahead: LiveTollDetector.Ahead?, val mayMiss: Boolean, val metersFromStart: Double)

    fun onFix(fix: Fix, speedKmh: Int, payer: Payer): Update {
        val from = previous
        var ahead: LiveTollDetector.Ahead? = null
        if (from == null) {
            if (!LiveTollDetector.isImprecise(fix)) {
                previous = fix
                start = fix
            }
        } else if (!LiveTollDetector.isImprecise(fix) && jumps.check(from, fix) != JumpGuard.Verdict.REJECTED) {
            val moved = distanceMeters(from, fix)
            if (moved > 4) {
                km += moved / 1000
                if (speedKmh > 15) ahead = detector.ahead(heading = headingDegrees(from, fix), at = fix)
                previous = fix
            }
        }

        val crossed = detector.onFix(fix)
        val recovered = gaps.onFix(fix, crossed)
        fun at(timeMs: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(timeMs), CHILE)
        recovered.forEach { passes += Pass(it.gantry, at(it.timeMs), (km - it.metersAgo / 1000).coerceAtLeast(0.0), inferred = true) }
        crossed.forEach { passes += Pass(it, at(fix.timeMs), km) }
        return Update(pricer.price(passes, payer), crossed.isNotEmpty() || recovered.isNotEmpty(), ahead, gaps.mayMiss, start?.let { distanceMeters(it, previous ?: it) } ?: 0.0)
    }
}
