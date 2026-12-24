package cl.porticoschile.ui

import android.content.Context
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
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** Salir más tarde y pagar menos. */
data class CheaperDeparture(val at: LocalDateTime, val saving: Double)

/** Costo de peajes al salir a cierta hora. */
data class HourCost(val at: LocalDateTime, val tolls: Double)

data class RouteOption(
    val route: Route, val cost: TripCost, val fuel: Double, val departure: LocalDateTime, val cheaper: CheaperDeparture?,
    /** Ahora y cada hora en punto de las próximas 24. */
    val byHour: List<HourCost>,
    val avoidsTolls: Boolean,
) {
    val km get() = route.meters / 1000
    val minutes get() = (route.seconds / 60).roundToInt()
    val total get() = cost.total + fuel
    val gantryIds get() = cost.charges.flatMap { c -> c.passes.map { it.gantry.id } }.toLongArray()

    /** Deja esta ruta como la que seguirá la burbuja. */
    fun follow(destination: String, approximate: Boolean = false) {
        PlannedTrip.route = PlannedTrip.Route(
            RoutePlan(route.track.path, route.track.totalSeconds, cost.charges.flatMap { it.passes }),
            PlannedCost(cost.total, cost.charges.size, destination, approximate),
        )
    }
}

object TripCalculator {
    suspend fun routes(context: Context, fromLat: Double, fromLon: Double, toLat: Double, toLon: Double, vehicle: VehicleConfig): List<RouteOption> {
        val routes = RoutingService.fetchRoutes(fromLat, fromLon, toLat, toLon)
        return withContext(Dispatchers.Default) { routes.map { price(context, it, vehicle) } }
    }

    /** Ruta que evita peajes, o null si no hay una distinta o el servidor no respondió: es un complemento. */
    suspend fun tollFree(context: Context, fromLat: Double, fromLon: Double, toLat: Double, toLon: Double, vehicle: VehicleConfig): RouteOption? {
        val route = RoutingService.fetchTollFree(fromLat, fromLon, toLat, toLon) ?: return null
        return withContext(Dispatchers.Default) { price(context, route, vehicle, avoidsTolls = true) }
    }

    fun price(context: Context, route: Route, vehicle: VehicleConfig, avoidsTolls: Boolean = false): RouteOption {
        val calculator = RouteTollCalculator(TollCatalog.get(context))
        val now = LocalDateTime.now(CHILE)
        val soon = (15L..120L step 15).map { now.plusMinutes(it) }
        val hours = (1L..24L).map { now.truncatedTo(ChronoUnit.HOURS).plusHours(it) }
        val costs = calculator.calculate(route.track, listOf(now) + soon + hours, vehicle.payer)
        val cost = costs.first()
        val cheaper = soon.zip(costs.drop(1)) { at, c -> CheaperDeparture(at, cost.total - c.total) }
            .filter { it.saving >= 300 }
            .maxByOrNull { it.saving }
        val fuel = route.meters / 1000 / vehicle.kmPerLiter.coerceAtLeast(1f) * vehicle.fuelPrice
        return RouteOption(route, cost, fuel, now, cheaper, listOf(HourCost(now, cost.total)) + hours.zip(costs.takeLast(hours.size)) { at, c -> HourCost(at, c.total) }, avoidsTolls)
    }
}
