package cl.porticoschile.ui

import android.content.Context
import cl.porticoschile.core.LatLon
import cl.porticoschile.core.RoutePlan
import cl.porticoschile.core.RouteTollCalculator
import cl.porticoschile.core.TripCost
import cl.porticoschile.data.CHILE
import cl.porticoschile.data.TollCatalog
import cl.porticoschile.data.VehicleConfig
import cl.porticoschile.network.Route
import cl.porticoschile.network.RoutingService
import cl.porticoschile.trip.PlannedCost
import cl.porticoschile.trip.PlannedTrip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** Salir más tarde y pagar menos. */
data class CheaperDeparture(val at: LocalDateTime, val saving: Double)

/** Costo de peajes al salir a cierta hora. */
data class HourCost(val at: LocalDateTime, val tolls: Double)

data class RouteOption(
    val route: Route, val cost: TripCost, val fuel: Double, val departure: LocalDateTime, val cheaper: CheaperDeparture?,
    /** La salida y cada hora en punto de las 24 siguientes. */
    val byHour: List<HourCost>,
    val avoidsTolls: Boolean,
    /** Lo mismo saliendo ahora: es lo que cobra la burbuja, aunque se esté mirando otro horario. */
    val costNow: TripCost,
) {
    val km get() = route.meters / 1000
    val name get() = if (avoidsTolls) "Evita peajes" else route.name.ifEmpty { "Otra ruta" }
    val isTollFree get() = avoidsTolls || cost.charges.isEmpty()
    val minutes get() = (route.seconds / 60).roundToInt()
    val total get() = cost.total + fuel
    val gantryIds get() = cost.charges.flatMap { c -> c.passes.map { it.gantry.id } }.toLongArray()

    /** Deja esta ruta como la que seguirá la burbuja. */
    fun follow(destination: String, approximate: Boolean = false) {
        PlannedTrip.route = PlannedTrip.Route(
            RoutePlan(route.track.path, route.track.totalSeconds, costNow.charges.flatMap { it.passes }),
            PlannedCost(costNow.total, costNow.charges.size, destination, approximate),
        )
    }
}

/**
 * Agrega al final las que cambian lo que se paga: con los mismos pórticos, sería la misma opción repetida.
 * La que evita peajes solo sirve si de verdad es la más barata.
 */
fun List<RouteOption>.plusDistinct(more: List<RouteOption>) = more.fold(this) { all, o ->
    val useless = o.avoidsTolls && all.any { it.cost.total <= o.cost.total }
    if (useless || all.any { it.gantryIds.toSet() == o.gantryIds.toSet() }) all else all + o
}

object TripCalculator {
    suspend fun routes(context: Context, points: List<LatLon>, vehicle: VehicleConfig, departure: LocalDateTime? = null): List<RouteOption> {
        val routes = RoutingService.fetchRoutes(points)
        return withContext(Dispatchers.Default) { routes.map { price(context, it, vehicle, departure = departure) } }
    }

    /**
     * Rutas que se suman a las primeras: otros caminos y uno que evita peajes. El segundo valor dice si los evita.
     * Va aparte porque el servidor que las da es más lento.
     */
    suspend fun more(points: List<LatLon>): List<Pair<Route, Boolean>> = coroutineScope {
        val tollFree = async { RoutingService.fetchTollFree(points) }
        RoutingService.fetchAlternatives(points).map { it to false } + listOfNotNull(tollFree.await()?.let { it to true })
    }

    /** Último día que se puede calcular: hasta ahí llegan los feriados del catálogo, y sin ellos la hora punta sale mal. */
    fun lastDay(context: Context): LocalDate = LocalDate.of(TollCatalog.get(context).holidays.max().take(4).toInt(), 12, 31)

    /** [departure] null: ahora. */
    fun price(context: Context, route: Route, vehicle: VehicleConfig, avoidsTolls: Boolean = false, departure: LocalDateTime? = null): RouteOption {
        val calculator = RouteTollCalculator(TollCatalog.get(context))
        val now = LocalDateTime.now(CHILE)
        val start = departure ?: now
        val soon = (15L..120L step 15).map { start.plusMinutes(it) }
        val hours = (1L..24L).map { start.truncatedTo(ChronoUnit.HOURS).plusHours(it) }
        val costs = calculator.calculate(route.track, listOf(start) + soon + hours + now, vehicle.payer)
        val cost = costs.first()
        val cheaper = soon.zip(costs.drop(1)) { at, c -> CheaperDeparture(at, cost.total - c.total) }
            .filter { it.saving >= 300 }
            .maxByOrNull { it.saving }
        val fuel = route.meters / 1000 / vehicle.kmPerLiter.coerceAtLeast(1f) * vehicle.fuelPrice
        val byHour = listOf(HourCost(start, cost.total)) + hours.zip(costs.drop(1 + soon.size)) { at, c -> HourCost(at, c.total) }
        return RouteOption(route, cost, fuel, start, cheaper, byHour, avoidsTolls, costs.last())
    }
}
