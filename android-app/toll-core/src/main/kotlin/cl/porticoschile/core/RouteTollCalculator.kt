package cl.porticoschile.core

import java.time.Duration
import java.time.LocalDateTime
import kotlin.math.abs

/**
 * Ruta entregada por OSRM. [nodes] son los nodos OSM recorridos; [seconds] y [meters] miden cada tramo
 * entre nodos consecutivos. Si faltan, se recurre a la geometría de [path].
 */
data class RouteTrack(
    val path: List<LatLon>,
    val nodes: List<Long>,
    val seconds: List<Double>,
    val meters: List<Double>,
    val totalSeconds: Double,
)

class RouteTollCalculator(private val catalog: Catalog) {
    private val pricer = TripPricer(catalog)

    fun calculate(route: RouteTrack, departure: LocalDateTime, payer: Payer): TripCost =
        calculate(route, listOf(departure), payer).single()

    /** El mismo viaje a distintas horas: los pórticos se buscan una sola vez. */
    fun calculate(route: RouteTrack, departures: List<LocalDateTime>, payer: Payer): List<TripCost> {
        val exact = route.nodes.isNotEmpty()
        val start = departures.first()
        val passes = if (exact) byNode(route, start) else byGeometry(route, start)
        return departures.map { at ->
            val shift = Duration.between(start, at)
            pricer.price(passes.map { it.copy(at = it.at + shift) }, payer, geometric = !exact)
        }
    }

    private fun byNode(route: RouteTrack, departure: LocalDateTime): List<Pass> {
        var seconds = 0.0
        var meters = 0.0
        val aligned = route.path.size == route.nodes.size
        return buildList {
            route.nodes.forEachIndexed { i, node ->
                if (i > 0) {
                    seconds += route.seconds.getOrElse(i - 1) { 0.0 }
                    meters += route.meters.getOrElse(i - 1) { 0.0 }
                }
                gantryAt(node, route.path.getOrNull(i), aligned)?.let { g ->
                    val here = route.path.getOrNull(i)
                    val from = route.path.getOrNull(i - 1)
                    val facing = if (from != null && here != null && from != here) g.facing(headingDegrees(from, here)) else g
                    add(Pass(facing, departure.plusSeconds(seconds.toLong()), meters / 1000))
                }
            }
        }
    }

    /**
     * OSRM entrega los ID como número con 10 dígitos significativos: desde 10^10 llegan redondeados y no
     * identifican al nodo. Ahí decide la posición, porque [RouteTrack.path] trae un punto por nodo.
     */
    private fun gantryAt(node: Long, point: LatLon?, aligned: Boolean): Gantry? {
        if (node < ROUNDED_IDS_FROM) return catalog.gantryByNode[node]
            // Al partir o llegar a mitad de una calle, OSRM nombra el nodo siguiente aunque no se alcance a pasar por él
            ?.takeIf { point == null || !aligned || distanceMeters(it, point) < REACHED_METERS }
        if (point == null) return null
        return recent.filter { abs(it.id - node) <= 10 && distanceMeters(it, point) < 1.0 }.minByOrNull { distanceMeters(it, point) }
    }

    private val recent = catalog.gantries.filter { it.id >= ROUNDED_IDS_FROM }

    private fun byGeometry(route: RouteTrack, departure: LocalDateTime): List<Pass> {
        val total = route.path.zipWithNext(::distanceMeters).sum().coerceAtLeast(1.0)
        var meters = 0.0
        return buildList {
            for ((a, b) in route.path.zipWithNext()) {
                val length = distanceMeters(a, b)
                if (length == 0.0) continue
                val heading = headingDegrees(a, b)
                catalog.gantries
                    .filter { distanceMeters(it, a) < length + ON_ROAD_METERS && it.passable(heading) }
                    .filter { abs(crossingOffset(it, heading, a, b) ?: Double.MAX_VALUE) <= ON_ROAD_METERS }
                    .sortedBy { distanceMeters(it, a) }
                    .forEach { add(Pass(it.facing(heading), departure.plusSeconds((route.totalSeconds * meters / total).toLong()), meters / 1000)) }
                meters += length
            }
        }
    }

    private fun Gantry.passable(heading: Double) =
        headings.any { headingDifference(it, heading) < 40 || twoWay && headingDifference(it + 180, heading) < 40 }

    private companion object {
        const val ON_ROAD_METERS = 6.0
        const val REACHED_METERS = 50.0
        const val ROUNDED_IDS_FROM = 10_000_000_000L
    }
}
