package cl.porticoschile.capture

import kotlin.math.abs

/** Lo mínimo que se necesita de un elemento en pantalla. Permite probar el lector sin Android. */
interface ScreenNode {
    val id: String
    val text: String
    val description: String
    val selected: Boolean
    val children: Sequence<ScreenNode>
}

/** Indicaciones en auto que se están viendo en Google Maps. */
data class Directions(val destination: String, val meters: Double, val stops: Int)

enum class MapsScreen { DIRECTIONS, HOME, OTHER }

/**
 * Lee la pantalla de indicaciones de Google Maps por los identificadores de sus elementos, que no cambian con el idioma.
 * Si Maps cambia su diseño devuelve null: la app sigue contando en vivo, solo que sin el total por adelantado.
 */
object DirectionsReader {
    fun screen(root: ScreenNode): MapsScreen = when {
        root.find(HEADER) != null && root.find(MODES) != null -> MapsScreen.DIRECTIONS
        root.find(SEARCH) != null || root.find(PLACE) != null -> MapsScreen.HOME
        else -> MapsScreen.OTHER
    }

    fun read(root: ScreenNode): Directions? {
        val stops = root.find(HEADER)?.all()?.map { it.text.trim() }?.filter { it.isNotEmpty() }?.toList() ?: return null
        if (stops.size < 2) return null // aún no se elige destino
        val mode = root.find(MODES)?.all()?.firstOrNull { it.selected && it.description.isNotEmpty() }?.description.orEmpty()
        if (NOT_DRIVING.containsMatchIn(mode)) return null
        val meters = root.find(SUMMARY)?.all()?.firstNotNullOfOrNull { parseDistance(it.text) } ?: return null
        return Directions(stops.last(), meters, stops.size - 2)
    }

    /** "(118 km)", "5,6 km", "1.250 km" o "850 m" en metros. */
    internal fun parseDistance(text: String): Double? {
        val m = DISTANCE.matchEntire(text.trim()) ?: return null
        val number = m.groupValues[1]
        // Maps muestra a lo más un decimal, así que tres cifras tras el separador son miles
        val value = if (THOUSANDS.matches(number)) number.filter { it.isDigit() } else number.replace(',', '.')
        return value.toDoubleOrNull()?.times(if (m.groupValues[2].lowercase() == "km") 1000 else 1)
    }

    private fun ScreenNode.all(): Sequence<ScreenNode> = sequence {
        yield(this@all)
        children.forEach { yieldAll(it.all()) }
    }

    private fun ScreenNode.find(id: String) = all().firstOrNull { it.id == id }

    const val FOOTER = "trip_details_footer_layout"
    private const val HEADER = "header_container"
    private const val MODES = "directions_mode_tabs"
    private const val SUMMARY = "trip_details_summary_header"
    private const val SEARCH = "search_omnibox_container"
    private const val PLACE = "place_page_view"
    private val DISTANCE = Regex("""\(?(\d[\d.,]*)[\s\u00A0\u202F]*(km|m)\)?""", RegexOption.IGNORE_CASE)
    private val THOUSANDS = Regex("""\d{1,3}([.,]\d{3})+""")

    /** Se descarta lo que no es auto; un rótulo desconocido se toma como auto. */
    private val NOT_DRIVING = Regex(
        "transit|transporte|walk|a pie|camina|bicy|cycl|bici|ride|viaje|vuelo|flight", RegexOption.IGNORE_CASE,
    )
}

/** Mismo camino que el de Maps, salvo redondeos. Más allá de eso puede ir por otra autopista, con otros peajes. */
fun isSameRoute(route: Double, meters: Double) = abs(route - meters) <= maxOf(meters * 0.025, 300.0)

/**
 * Índice de la ruta que más se parece a la de Maps, o null si ninguna calza. La distancia es la comprobación de que se
 * encontró el lugar correcto: sin ella, un nombre repetido mostraría el precio de otro viaje.
 */
fun closestRoute(routes: List<Double>, meters: Double): Int? {
    val margin = maxOf(meters * 0.10, 500.0)
    return routes.indices.minByOrNull { abs(routes[it] - meters) }?.takeIf { abs(routes[it] - meters) <= margin }
}
