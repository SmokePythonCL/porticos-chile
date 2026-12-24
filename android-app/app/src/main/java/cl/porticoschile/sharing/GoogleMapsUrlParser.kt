package cl.porticoschile.sharing

import cl.porticoschile.network.RoutingService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLDecoder
import java.util.regex.Pattern

data class ParsedDestination(
    val title: String,
    val latitude: Double,
    val longitude: Double,
    val sourceUrl: String? = null
)

object GoogleMapsUrlParser {

    private val MAPS_HOSTS = listOf("goo.gl", "google.com", "google.cl", "waze.com", "openstreetmap.org", "osm.org")
    private val URL_REGEX = Regex("https?://[^\\s<>\"]+")
    private val AT_COORDS_REGEX = Regex("@(-?\\d+\\.\\d+),(-?\\d+\\.\\d+)")
    private val DATA_COORDS_REGEX = Regex("!3d(-?\\d+\\.\\d+)!4d(-?\\d+\\.\\d+)")
    private val QUERY_COORDS_REGEX = Regex("[?&](?:q|destination|daddr|ll)=(-?\\d+\\.\\d+),(-?\\d+\\.\\d+)")
    private val DIR_COORDS_REGEX = Regex("(?:/dir/.*?/|/dir/)(-?\\d+\\.\\d+),(-?\\d+\\.\\d+)")
    private val RAW_COORDS_REGEX = Regex("(-?\\d{1,2}\\.\\d{3,8})[\\s,]+(-?\\d{1,3}\\.\\d{3,8})")

    /**
     * Extrae y resuelve las coordenadas de destino a partir de cualquier texto compartido
     * desde Google Maps, Waze, un navegador o un URI geo.
     */
    suspend fun parseSharedText(
        sharedText: String,
        userLat: Double? = null,
        userLon: Double? = null
    ): ParsedDestination? = withContext(Dispatchers.IO) {
        val trimmed = sharedText.trim()
        if (trimmed.isEmpty()) return@withContext null

        // 1. Manejo de geo: URI
        if (trimmed.startsWith("geo:", ignoreCase = true)) {
            return@withContext parseGeoUri(trimmed, userLat, userLon)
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
            val expandedUrl = if (isMapsHost(extractedUrl)) followRedirects(extractedUrl.replaceFirst("http://", "https://")) else extractedUrl

            // A) Buscar en !3dLat!4dLon (formato protobuf de Google Maps)
            val dataMatch = DATA_COORDS_REGEX.find(expandedUrl)
            if (dataMatch != null) {
                val lat = dataMatch.groupValues[1].toDoubleOrNull()
                val lon = dataMatch.groupValues[2].toDoubleOrNull()
                if (lat != null && lon != null) {
                    val placeName = extractPlaceName(expandedUrl, textWithoutUrl)
                    return@withContext ParsedDestination(placeName, lat, lon, expandedUrl)
                }
            }

            // B) Buscar en parámetros de consulta: destination=, q=, daddr=
            val queryMatch = QUERY_COORDS_REGEX.find(expandedUrl)
            if (queryMatch != null) {
                val lat = queryMatch.groupValues[1].toDoubleOrNull()
                val lon = queryMatch.groupValues[2].toDoubleOrNull()
                if (lat != null && lon != null) {
                    val placeName = extractPlaceName(expandedUrl, textWithoutUrl)
                    return@withContext ParsedDestination(placeName, lat, lon, expandedUrl)
                }
            }

            // C) Buscar en rutas de navegación /dir/
            val dirMatch = DIR_COORDS_REGEX.find(expandedUrl)
            if (dirMatch != null) {
                val lat = dirMatch.groupValues[1].toDoubleOrNull()
                val lon = dirMatch.groupValues[2].toDoubleOrNull()
                if (lat != null && lon != null) {
                    val placeName = extractPlaceName(expandedUrl, textWithoutUrl)
                    return@withContext ParsedDestination(placeName, lat, lon, expandedUrl)
                }
            }

            // D) Último recurso: @lat,lon es el centro de la vista, no necesariamente el lugar
            val atMatch = AT_COORDS_REGEX.find(expandedUrl)
            if (atMatch != null) {
                val lat = atMatch.groupValues[1].toDoubleOrNull()
                val lon = atMatch.groupValues[2].toDoubleOrNull()
                if (lat != null && lon != null) {
                    val placeName = extractPlaceName(expandedUrl, textWithoutUrl)
                    return@withContext ParsedDestination(placeName, lat, lon, expandedUrl)
                }
            }

            // E) Si no hay coordenadas numéricas en la URL, extraer el nombre del lugar de /place/ o q=
            val fallbackPlace = extractPlaceName(expandedUrl, textWithoutUrl)
            if (fallbackPlace.isNotBlank() && fallbackPlace != "Destino") {
                val searchResults = RoutingService.searchAddress(fallbackPlace, userLat, userLon)
                if (searchResults.isNotEmpty()) {
                    val first = searchResults.first()
                    return@withContext ParsedDestination(first.name, first.latitude, first.longitude, expandedUrl)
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
                return@withContext ParsedDestination(label, lat, lon)
            }
        }

        // 4. Último recurso: usar el texto como término de búsqueda
        if (textWithoutUrl.length >= 3) {
            val searchResults = RoutingService.searchAddress(textWithoutUrl, userLat, userLon)
            if (searchResults.isNotEmpty()) {
                val first = searchResults.first()
                return@withContext ParsedDestination(first.name, first.latitude, first.longitude)
            }
        }

        null
    }

    private fun parseGeoUri(geoUri: String, userLat: Double?, userLon: Double?): ParsedDestination? {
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
                    return ParsedDestination(label, lat, lon)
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
                        return ParsedDestination(label, lat, lon)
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

    private suspend fun followRedirects(urlString: String): String = withContext(Dispatchers.IO) {
        var currentUrl = urlString
        try {
            for (i in 0 until 6) {
                val url = URL(currentUrl)
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 6000
                    readTimeout = 6000
                    requestMethod = "HEAD"
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14; Mobile)")
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location") ?: break
                    currentUrl = if (loc.startsWith("http")) loc else URL(url, loc).toString()
                    if (!isMapsHost(currentUrl)) break
                } else {
                    break
                }
            }
        } catch (_: IOException) {
            // Sin red: se intenta con lo que ya trae el enlace
        }
        currentUrl
    }
}
