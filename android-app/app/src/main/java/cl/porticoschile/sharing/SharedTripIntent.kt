package cl.porticoschile.sharing

import android.content.Context
import android.content.Intent
import cl.porticoschile.MainActivity
import cl.porticoschile.data.Place
import java.time.LocalDateTime
import kotlin.math.abs

/** Pasa el viaje compartido desde la hoja al mapa sin volver a leer el enlace. */
object SharedTripIntent {
    private const val NAMES = "trip_names"
    private const val COORDS = "trip_coords"
    private const val HAS_ORIGIN = "trip_has_origin"
    private const val ROUTE_METERS = "trip_route_meters"
    private const val DEPARTURE = "trip_departure"

    /** [routeMeters]: largo de la ruta que se eligió en la hoja, para mostrar la misma. */
    class Request(val trip: SharedTrip, val routeMeters: Double, val departure: LocalDateTime?)

    fun create(context: Context, trip: SharedTrip, routeMeters: Double, departure: LocalDateTime?): Intent {
        val places = listOfNotNull(trip.origin) + trip.stops + trip.destination
        return Intent(context, MainActivity::class.java)
            .putExtra(NAMES, places.map { it.name }.toTypedArray())
            .putExtra(COORDS, places.flatMap { listOf(it.lat, it.lon) }.toDoubleArray())
            .putExtra(HAS_ORIGIN, trip.origin != null)
            .putExtra(ROUTE_METERS, routeMeters)
            .putExtra(DEPARTURE, departure?.toString())
    }

    /** La actividad es pública: otra app puede mandar cualquier cosa en estos campos. */
    fun read(intent: Intent): Request? {
        val names = intent.getStringArrayExtra(NAMES)?.takeIf { it.size <= SharedTrip.MAX_PLACES } ?: return null
        val coords = intent.getDoubleArrayExtra(COORDS)?.takeIf { it.size == names.size * 2 } ?: return null
        if (names.any { it == null } || coords.withIndex().any { (i, c) -> !(abs(c) <= if (i % 2 == 0) 90.0 else 180.0) }) return null
        val places = names.mapIndexed { i, name -> Place(name, "", coords[i * 2], coords[i * 2 + 1]) }
        val origin = if (intent.getBooleanExtra(HAS_ORIGIN, false)) places.firstOrNull() else null
        val rest = if (origin == null) places else places.drop(1)
        if (rest.isEmpty()) return null
        val departure = intent.getStringExtra(DEPARTURE)?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }?.takeIf { it.year in 2020..2100 }
        return Request(SharedTrip(rest.last(), origin, rest.dropLast(1)), intent.getDoubleExtra(ROUTE_METERS, 0.0), departure)
    }
}
