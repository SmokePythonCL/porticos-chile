package cl.porticoschile.sharing

import cl.porticoschile.data.Place
import cl.porticoschile.network.RoutingException
import cl.porticoschile.network.RoutingService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import kotlin.math.abs

/** Viaje compartido desde un mapa. [origin] null: parte desde donde está el teléfono. Una parada sin nombre solo fija el camino. */
data class SharedTrip(
    val destination: Place,
    val origin: Place? = null,
    val stops: List<Place> = emptyList(),
    val avoidTolls: Boolean = false,
    /** Viene de unas indicaciones, que ya tenían un camino. El enlace no dice cuál: hay que preguntarlo. */
    val directions: Boolean = false,
) {
    companion object {
        /** Más que los que admite Google Maps, contando los que solo fijan el camino. */
        const val MAX_PLACES = 30
    }
}

object GoogleMapsUrlParser {

    private val MAPS_HOSTS = listOf("goo.gl", "google.com", "google.cl", "openstreetmap.org", "osm.org")
    private val URL_REGEX = Regex("https?://[^\\s<>\"]+")
    private val AT_COORDS_REGEX = Regex("@(-?\\d+\\.\\d+),(-?\\d+\\.\\d+)")
    private val DATA_COORDS_REGEX = Regex("!3d(-?\\d+\\.\\d+)!4d(-?\\d+\\.\\d+)")
    private val QUERY_COORDS_REGEX = Regex("[?&](?:q|destination|daddr|ll)=(-?\\d+\\.\\d+),(-?\\d+\\.\\d+)")
    private val RAW_COORDS_REGEX = Regex("(-?\\d{1,2}\\.\\d{3,8})[\\s,]+(-?\\d{1,3}\\.\\d{3,8})")

    /**
     * Viaje descrito por cualquier texto compartido desde Google Maps, un navegador o un URI geo. Null si no se
     * reconoce, o si no se pudo ubicar alguno de los puntos de la ruta.
     * @throws RoutingException si no se pudo abrir el enlace.
     */
    suspend fun parseSharedText(
        sharedText: String,
        userLat: Double? = null,
        userLon: Double? = null
    ): SharedTrip? = withContext(Dispatchers.IO) {
        val trimmed = sharedText.trim()
        if (trimmed.isEmpty()) return@withContext null

        // 1. Manejo de geo: URI
        if (trimmed.startsWith("geo:", ignoreCase = true)) {
            return@withContext parseGeoUri(trimmed)?.let(::SharedTrip)
        }

        // 2. Extraer posible URL del texto
        val urlMatch = URL_REGEX.find(trimmed)
        val extractedUrl = urlMatch?.value

        // Extraer posible título antes o alrededor de la URL
        val textWithoutUrl = if (extractedUrl != null) {
            trimmed.replace(extractedUrl, "").trim().lines().firstOrNull { it.isNotBlank() } ?: ""
        } else {
            trimmed
        }

        if (extractedUrl != null) {
            // Resolver redirecciones (por ejemplo maps.app.goo.gl -> google.com/maps/...)
            val expandedUrl = if (isMapsHost(extractedUrl)) expand(extractedUrl.replaceFirst("http://", "https://")) else extractedUrl

            // Con indicaciones, buscar coordenadas sueltas confundiría el inicio con el destino
            if (isMapsHost(expandedUrl)) {
                DirectionsLink.parse(expandedUrl)?.let { return@withContext resolve(it, userLat, userLon) }
            }

            // A) Buscar en !3dLat!4dLon (formato protobuf de Google Maps)
            val dataMatch = DATA_COORDS_REGEX.find(expandedUrl)
            if (dataMatch != null) {
                val lat = dataMatch.groupValues[1].toDoubleOrNull()
                val lon = dataMatch.groupValues[2].toDoubleOrNull()
                if (lat != null && lon != null) {
                    val placeName = extractPlaceName(expandedUrl, textWithoutUrl)
                    return@withContext SharedTrip(Place(placeName, "", lat, lon))
                }
            }

            // B) Buscar en parámetros de consulta: destination=, q=, daddr=
            val queryMatch = QUERY_COORDS_REGEX.find(expandedUrl)
            if (queryMatch != null) {
                val lat = queryMatch.groupValues[1].toDoubleOrNull()
                val lon = queryMatch.groupValues[2].toDoubleOrNull()
                if (lat != null && lon != null) {
                    val placeName = extractPlaceName(expandedUrl, textWithoutUrl)
                    return@withContext SharedTrip(Place(placeName, "", lat, lon))
                }
            }

            // C) Último recurso: @lat,lon es el centro de la vista, no necesariamente el lugar
            val atMatch = AT_COORDS_REGEX.find(expandedUrl)
            if (atMatch != null) {
                val lat = atMatch.groupValues[1].toDoubleOrNull()
                val lon = atMatch.groupValues[2].toDoubleOrNull()
                if (lat != null && lon != null) {
                    val placeName = extractPlaceName(expandedUrl, textWithoutUrl)
                    return@withContext SharedTrip(Place(placeName, "", lat, lon))
                }
            }

            // D) Si no hay coordenadas numéricas en la URL, extraer el nombre del lugar de /place/ o q=
            val fallbackPlace = extractPlaceName(expandedUrl, textWithoutUrl)
            if (fallbackPlace.isNotBlank() && fallbackPlace != "Destino") {
                val searchResults = RoutingService.searchAddress(fallbackPlace, userLat, userLon)
                if (searchResults.isNotEmpty()) {
                    val first = searchResults.first()
                    return@withContext SharedTrip(Place(first.name, "", first.latitude, first.longitude))
                }
            }
        }

        // 3. Si no vino URL o la URL no arrojó coordenadas, buscar coordenadas directas en el texto
        val rawMatch = RAW_COORDS_REGEX.find(trimmed)
        if (rawMatch != null) {
            val lat = rawMatch.groupValues[1].toDoubleOrNull()
            val lon = rawMatch.groupValues[2].toDoubleOrNull()
            if (lat != null && lon != null && lat in -90.0..90.0 && lon in -180.0..180.0) {
                val label = if (textWithoutUrl.isNotBlank()) textWithoutUrl else "Punto de Destino"
                return@withContext SharedTrip(Place(label, "", lat, lon))
            }
        }

        // 4. Último recurso: usar el texto como término de búsqueda
        if (textWithoutUrl.length >= 3) {
            val searchResults = RoutingService.searchAddress(textWithoutUrl, userLat, userLon)
            if (searchResults.isNotEmpty()) {
                val first = searchResults.first()
                return@withContext SharedTrip(Place(first.name, "", first.latitude, first.longitude))
            }
        }

        null
    }

    private suspend fun resolve(link: DirectionsLink, userLat: Double?, userLon: Double?): SharedTrip? {
        if (link.points.size > SharedTrip.MAX_PLACES || link.points.any { abs(it.lat ?: 0.0) > 90 || abs(it.lon ?: 0.0) > 180 }) return null
        val places = link.points.mapIndexed { i, p ->
            when {
                p.lat != null && p.lon != null -> Place(
                    when {
                        p.here -> "la ubicación compartida"
                        i == 0 || i == link.points.lastIndex -> p.name.ifEmpty { "punto en el mapa" }
                        else -> p.name
                    },
                    "", p.lat, p.lon,
                )
                i == 0 && (p.here || p.name.isEmpty()) -> null
                else -> RoutingService.searchAddress(p.name, userLat, userLon).firstOrNull()?.let { Place(it.name, it.details, it.latitude, it.longitude) }
                    ?: return null
            }
        }
        return SharedTrip(places.last() ?: return null, places.first(), places.subList(1, places.lastIndex).filterNotNull(), link.avoidTolls, directions = true)
    }

    private fun parseGeoUri(geoUri: String): Place? {
        try {
            // Formato: geo:lat,lon?q=lat,lon(label) o geo:0,0?q=Avenida...
            val clean = geoUri.substringAfter("geo:")
            val parts = clean.split("?")
            val coordsPart = parts[0]
            val queryPart = parts.getOrNull(1)

            val insideParen = queryPart?.let { Regex("\\((.*?)\\)").find(it)?.groupValues?.get(1) }
            val customLabel = if (!insideParen.isNullOrBlank()) {
                URLDecoder.decode(insideParen, "UTF-8").replace('+', ' ')
            } else null

            if (coordsPart.isNotBlank() && coordsPart != "0,0") {
                val latLon = coordsPart.split(",")
                val lat = latLon.getOrNull(0)?.toDoubleOrNull()
                val lon = latLon.getOrNull(1)?.toDoubleOrNull()
                if (lat != null && lon != null) {
                    val label = customLabel ?: queryPart?.let {
                        val qVal = it.substringAfter("q=").substringBefore("&")
                        if (!qVal.matches(RAW_COORDS_REGEX)) URLDecoder.decode(qVal, "UTF-8").replace('+', ' ') else null
                    } ?: "Destino"
                    return Place(label, "", lat, lon)
                }
            }

            if (queryPart != null) {
                val qVal = queryPart.substringAfter("q=").substringBefore("&")
                val decoded = URLDecoder.decode(qVal, "UTF-8").replace('+', ' ')
                val coordMatch = RAW_COORDS_REGEX.find(decoded)
                if (coordMatch != null) {
                    val lat = coordMatch.groupValues[1].toDoubleOrNull()
                    val lon = coordMatch.groupValues[2].toDoubleOrNull()
                    val label = customLabel ?: "Destino"
                    if (lat != null && lon != null) {
                        return Place(label, "", lat, lon)
                    }
                }
            }
        } catch (_: Exception) {}
        return null
    }

    private fun extractPlaceName(url: String, fallbackText: String): String {
        if (fallbackText.isNotBlank()) return fallbackText

        try {
            // Ejemplo: .../place/Costanera+Center/@...
            val placeMatch = Regex("/place/([^/@?]+)").find(url)
            if (placeMatch != null) {
                val raw = placeMatch.groupValues[1]
                return URLDecoder.decode(raw, "UTF-8").replace("+", " ").trim()
            }

            // Parámetro q=
            val qMatch = Regex("[?&]q=([^&]+)").find(url)
            if (qMatch != null) {
                val raw = qMatch.groupValues[1]
                val decoded = URLDecoder.decode(raw, "UTF-8").replace("+", " ").trim()
                if (!decoded.matches(RAW_COORDS_REGEX)) {
                    return decoded
                }
            }
        } catch (_: Exception) {}

        return "Destino"
    }

    /** Solo se consultan enlaces de mapas: otra app podría compartir una dirección cualquiera, incluso de la red local. */
    internal fun isMapsHost(url: String): Boolean {
        val host = runCatching { URI(url).host }.getOrNull()?.lowercase() ?: return false
        return MAPS_HOSTS.any { host == it || host.endsWith(".$it") }
    }

    /** Los enlaces cortos no traen ningún dato: si no se abren, no hay nada que leer. */
    private fun isShort(url: String) = runCatching { URI(url).host }.getOrNull()?.lowercase().let { it == "goo.gl" || it?.endsWith(".goo.gl") == true }

    /**
     * Dirección completa de un enlace. [redirect] da el siguiente salto, o null si no hay. Un corte de red pasajero se
     * reintenta, y si persiste se dice: antes parecía que la ruta no se reconocía.
     */
    internal suspend fun expand(link: String, redirect: (String) -> String? = ::nextHop): String {
        var url = link
        var failures = 0
        var hops = 0
        while (hops < 6) {
            val next = try {
                redirect(url)
            } catch (e: IOException) {
                if (!isShort(url)) return url // ya trae los datos
                if (++failures == 3) throw RoutingException("No pude abrir el enlace de Google Maps. Revisa tu internet e intenta de nuevo.", e)
                delay(1_000)
                continue
            } ?: return url
            hops++
            if (!isMapsHost(next)) return url
            url = next
            if ("/maps/dir/" in url || "/maps/place/" in url) return url
        }
        return url
    }

    private fun nextHop(from: String): String? {
        val url = URL(from)
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 6000
            conn.readTimeout = 6000
            conn.requestMethod = "HEAD"
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14; Mobile)")
            val code = conn.responseCode
            if (code == 429 || code >= 500) throw IOException("Respuesta $code")
            return if (code in 300..399) conn.getHeaderField("Location")?.let { URL(url, it).toString() } else null
        } finally {
            conn.disconnect()
        }
    }
}
