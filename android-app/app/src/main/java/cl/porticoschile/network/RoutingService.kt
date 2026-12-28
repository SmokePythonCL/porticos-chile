package cl.porticoschile.network

import android.util.Log
import cl.porticoschile.core.LatLon
import cl.porticoschile.core.RouteTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class SearchResult(
    val name: String,
    val details: String,
    val latitude: Double,
    val longitude: Double
)

/** [name]: vías principales, como "Vespucio Sur, Ruta 68". Vacío si el servidor no las da. */
data class Route(val track: RouteTrack, val meters: Double, val seconds: Double, val name: String = "")

/** El servidor de rutas no respondió o no encontró camino. [message] se muestra al usuario. */
class RoutingException(message: String, cause: Throwable? = null) : Exception(message, cause)

object RoutingService {

    private const val USER_AGENT = "PorticosChile/2.1 (Android)"

    private val CHILE_COMUNAS = listOf(
        "Las Condes", "Providencia", "Santiago", "Ñuñoa", "Maipú", "Maipu", "Puente Alto", "La Florida",
        "Vitacura", "Lo Barnechea", "San Miguel", "La Reina", "Peñalolén", "Penalolen", "Macul",
        "Estación Central", "Estacion Central", "Independencia", "Recoleta", "Quinta Normal", "Renca",
        "Conchalí", "Conchali", "Huechuraba", "Quilicura", "Pudahuel", "Cerro Navia", "Lo Prado",
        "San Joaquín", "San Joaquin", "La Granja", "La Pintana", "San Ramón", "San Ramon", "El Bosque",
        "Pedro Aguirre Cerda", "Lo Espejo", "Cerrillos", "Colina", "Lampa", "Paine", "Buin", "Talagante",
        "Peñaflor", "Penaflor", "Melipilla", "Viña del Mar", "Vina del Mar", "Valparaíso", "Valparaiso",
        "Quilpué", "Quilpue", "Villa Alemana", "Rancagua", "Concepción", "Concepcion", "Temuco", "La Serena", "Coquimbo"
    )

    /**
     * Búsqueda inteligente que preserva rigurosamente el número de calle ingresado
     */
    suspend fun searchAddress(
        query: String,
        userLat: Double? = null,
        userLon: Double? = null
    ): List<SearchResult> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return@withContext emptyList()

        // 1. Detectar si el usuario escribió un número de calle (ej. 4500, 120, #450)
        val numberMatch = Regex("(?i)(?:#|n°|num|numero)?\\s*(\\d{1,6})\\b").find(trimmed)
        val extractedNumber = numberMatch?.groupValues?.get(1)

        // 2. Normalizar abreviaturas comunes en Chile
        var cleanQuery = trimmed
            .replace(Regex("(?i)\\bav\\.?\\b"), "Avenida")
            .replace(Regex("(?i)\\bpje\\.?\\b"), "Pasaje")
            .replace(Regex("(?i)\\bgral\\.?\\b"), "General")
            .replace(Regex("(?i)\\bsta\\.?\\b"), "Santa")
            .replace(Regex("(?i)\\bsto\\.?\\b"), "Santo")
            .replace(Regex("(?i)\\bvic\\.?\\b"), "Vicuña")

        // 3. Detectar si el usuario incluyó una comuna en el texto
        var detectedComuna: String? = null
        for (com in CHILE_COMUNAS) {
            val pattern = Regex("(?i)\\b${Regex.escape(com)}\\b")
            if (pattern.containsMatchIn(cleanQuery)) {
                detectedComuna = com
                cleanQuery = cleanQuery.replace(pattern, "").trim().trimEnd(',', '-')
                break
            }
        }

        val results = mutableListOf<SearchResult>()

        try {
            // A) Búsqueda libre general con countrycodes=cl
            val fullQuery = if (!detectedComuna.isNullOrEmpty()) "$cleanQuery, $detectedComuna, Chile" else "$cleanQuery, Chile"
            val freeParam = URLEncoder.encode(fullQuery, "UTF-8")
            val freeUrl = buildString {
                append("https://nominatim.openstreetmap.org/search?format=jsonv2&countrycodes=cl&addressdetails=1&limit=8&q=$freeParam")
                if (userLat != null && userLon != null) {
                    append("&viewbox=${userLon - 0.4},${userLat + 0.4},${userLon + 0.4},${userLat - 0.4}")
                }
            }
            // La cercanía hace que "Talca" devuelva solo calles de Santiago con ese nombre: las ciudades van aparte y primero
            if (extractedNumber == null && userLat != null) {
                val cities = "https://nominatim.openstreetmap.org/search?format=jsonv2&countrycodes=cl&addressdetails=1&limit=3&featureType=settlement&q=$freeParam"
                results.addAll(executeNominatimQuery(cities, null))
            }
            results.addAll(executeNominatimQuery(freeUrl, extractedNumber))

            // B) Si no hubo resultados y tenemos comuna, probamos estructurada
            if (results.isEmpty() && !detectedComuna.isNullOrEmpty() && cleanQuery.isNotBlank()) {
                val streetParam = URLEncoder.encode(cleanQuery, "UTF-8")
                val cityParam = URLEncoder.encode(detectedComuna, "UTF-8")
                val structUrl = "https://nominatim.openstreetmap.org/search?format=jsonv2&countrycodes=cl&addressdetails=1&street=$streetParam&city=$cityParam&limit=6"
                results.addAll(executeNominatimQuery(structUrl, extractedNumber))
            }

            // C) Fallback a Photon si no hay respuesta de Nominatim
            if (results.isEmpty()) {
                results.addAll(searchAddressPhotonFallback(trimmed))
            }

        } catch (e: Exception) {
            e.printStackTrace()
            return@withContext searchAddressPhotonFallback(trimmed)
        }

        // Deduplicar resultados
        results.distinctBy { "${it.name.lowercase()}_${(it.latitude * 1000).toInt()}_${(it.longitude * 1000).toInt()}" }
    }

    private fun executeNominatimQuery(urlString: String, fallbackNumber: String?): List<SearchResult> {
        val list = mutableListOf<SearchResult>()
        try {
            val url = URL(urlString)
            val conn = url.openConnection() as HttpURLConnection
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Accept-Language", "es-CL,es;q=0.9")
            conn.connectTimeout = 6000
            conn.readTimeout = 6000

            val jsonText = conn.inputStream.bufferedReader().readText()
            val root = JSONArray(jsonText)

            for (i in 0 until root.length()) {
                val item = root.getJSONObject(i)
                val lat = item.getDouble("lat")
                val lon = item.getDouble("lon")
                val address = item.optJSONObject("address")

                val road = address?.optString("road", address.optString("pedestrian", address.optString("street", ""))) ?: ""
                val houseNumber = address?.optString("house_number", "") ?: ""

                val nbr = address?.optString("neighbourhood", "") ?: ""
                val suburb = address?.optString("suburb", nbr) ?: ""

                val county = address?.optString("county", "") ?: ""
                val muni = address?.optString("municipality", county) ?: ""
                val town = address?.optString("town", muni) ?: ""
                val city = address?.optString("city", town) ?: ""
                val state = address?.optString("state", "") ?: ""

                val ownName = item.optString("name").ifEmpty { item.optString("display_name").substringBefore(",") }.trim()
                val isStreet = item.optString("category") == "highway"
                val mainTitle = when {
                    road.isNotEmpty() && houseNumber.isNotEmpty() -> "$road $houseNumber"
                    isStreet && road.isNotEmpty() -> road
                    else -> ownName.ifEmpty { "Lugar" }
                }
                // El número pedido no está en OSM: se dice, en vez de ponérselo a la calle o a un lugar cualquiera
                val missing = if (isStreet && houseNumber.isEmpty() && fallbackNumber != null) "Sin el número $fallbackNumber: punto aproximado" else ""
                val subtitle = listOf(missing, suburb, city, state).filter { it.isNotEmpty() }.distinct().joinToString(", ")

                list.add(
                    SearchResult(
                        name = mainTitle,
                        details = if (subtitle.isNotEmpty()) subtitle else "Chile",
                        latitude = lat,
                        longitude = lon
                    )
                )
            }
        } catch (_: Exception) {}
        return list
    }

    private fun searchAddressPhotonFallback(query: String): List<SearchResult> {
        val results = mutableListOf<SearchResult>()
        try {
            val encodedQuery = URLEncoder.encode(query, "UTF-8")
            val url = URL("https://photon.komoot.io/api/?q=$encodedQuery&lat=-33.4489&lon=-70.6693&limit=6")
            val conn = url.openConnection() as HttpURLConnection
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.connectTimeout = 5000
            conn.readTimeout = 6000
            val jsonText = conn.inputStream.bufferedReader().readText()
            val root = JSONObject(jsonText)
            val features = root.optJSONArray("features") ?: JSONArray()
            for (i in 0 until features.length()) {
                val feat = features.getJSONObject(i)
                val coords = feat.getJSONObject("geometry").getJSONArray("coordinates")
                val props = feat.getJSONObject("properties")
                
                val street = props.optString("street", "")
                val housenumber = props.optString("housenumber", "")
                val nameProp = props.optString("name", "")

                val mainTitle = when {
                    street.isNotEmpty() && housenumber.isNotEmpty() -> "$street $housenumber"
                    nameProp.isNotEmpty() -> nameProp
                    street.isNotEmpty() -> street
                    else -> "Destino"
                }

                val city = props.optString("city", props.optString("state", "Chile"))
                val country = props.optString("country", "")
                if (country.contains("Chile", ignoreCase = true) || country.isEmpty()) {
                    results.add(
                        SearchResult(
                            name = mainTitle,
                            details = city,
                            latitude = coords.getDouble(1),
                            longitude = coords.getDouble(0)
                        )
                    )
                }
            }
        } catch (_: Exception) {}
        return results
    }

    /**
     * Rutas de OSRM que pasan por [points], con los nodos OSM recorridos, que permiten saber exactamente qué pórticos se
     * cruzan. Con paradas intermedias el servidor entrega una sola.
     */
    suspend fun fetchRoutes(points: List<LatLon>): List<Route> =
        withContext(Dispatchers.IO) {
            val url = "https://router.project-osrm.org/route/v1/driving/${points.joinToString(";") { "${it.lon},${it.lat}" }}" +
                "?overview=full&geometries=geojson&alternatives=true&annotations=nodes,duration,distance&steps=true"
            val conn = URL(url).openConnection() as HttpURLConnection
            try {
                conn.setRequestProperty("User-Agent", USER_AGENT)
                conn.connectTimeout = 10_000
                conn.readTimeout = 20_000
                if (conn.responseCode >= 500 || conn.responseCode == 429) {
                    throw RoutingException("El servidor de rutas está ocupado. Intenta de nuevo en un momento.")
                }
                val stream = if (conn.responseCode < 400) conn.inputStream else conn.errorStream
                val root = JSONObject(stream?.bufferedReader()?.use { it.readText() }.orEmpty())
                val routes = root.optJSONArray("routes")
                if (routes == null || routes.length() == 0) throw RoutingException("No hay un camino en auto hasta ese destino.")
                List(routes.length()) { parseRoute(routes.getJSONObject(it)) }
            } catch (e: IOException) {
                throw RoutingException("Sin conexión con el servidor de rutas. Revisa tu internet.", e)
            } catch (e: JSONException) {
                throw RoutingException("El servidor de rutas entregó una respuesta inesperada.", e)
            } finally {
                conn.disconnect()
            }
        }

    /** Ruta sin peajes (OSRM público no permite excluirlos). Null si no hay o el servidor falla. */
    suspend fun fetchTollFree(points: List<LatLon>): Route? = fetchValhalla(points, tollFree = true).firstOrNull()

    /** Otros caminos posibles, que OSRM no propone. Vacío si no hay o el servidor falla: es un complemento. */
    suspend fun fetchAlternatives(points: List<LatLon>): List<Route> = fetchValhalla(points, tollFree = false)

    /** Valhalla no entrega nodos OSM, así que los pórticos se revisan por geometría. */
    private suspend fun fetchValhalla(points: List<LatLon>, tollFree: Boolean): List<Route> = withContext(Dispatchers.IO) {
        val query = JSONObject()
            .put("locations", JSONArray(points.map { JSONObject().put("lat", it.lat).put("lon", it.lon) }))
            .put("costing", "auto")
        if (tollFree) query.put("costing_options", JSONObject().put("auto", JSONObject().put("exclude_tolls", true)))
        else if (points.size == 2) query.put("alternates", 2)
        val conn = URL("https://valhalla1.openstreetmap.de/route?json=" + URLEncoder.encode(query.toString(), "UTF-8")).openConnection() as HttpURLConnection
        try {
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.connectTimeout = 8_000
            conn.readTimeout = 15_000
            if (conn.responseCode != 200) emptyList() else parseValhalla(JSONObject(conn.inputStream.bufferedReader().use { it.readText() }))
        } catch (e: IOException) {
            Log.w("RoutingService", "Valhalla no respondió", e)
            emptyList()
        } catch (e: JSONException) {
            Log.w("RoutingService", "Respuesta inesperada de Valhalla", e)
            emptyList()
        } finally {
            conn.disconnect()
        }
    }

    internal fun parseValhalla(root: JSONObject): List<Route> {
        val others = root.optJSONArray("alternates")
        return (listOf(root) + List(others?.length() ?: 0) { others!!.getJSONObject(it) }).map { parseTrip(it.getJSONObject("trip")) }
    }

    private fun parseTrip(trip: JSONObject): Route {
        val summary = trip.getJSONObject("summary")
        val seconds = summary.getDouble("time")
        val legs = trip.getJSONArray("legs").let { a -> List(a.length()) { a.getJSONObject(it) } }
        val path = legs.flatMap { decodePolyline(it.getString("shape")) }
        val roads = LinkedHashMap<String, Double>()
        for (m in legs.flatMap { leg -> leg.optJSONArray("maneuvers")?.let { a -> List(a.length()) { a.getJSONObject(it) } }.orEmpty() }) {
            val names = m.optJSONArray("street_names") ?: continue
            // Trae juntos el nombre y el número de ruta: "70" solo no le dice nada a nadie
            val named = (0 until names.length()).map(names::getString).filter { n -> n.count(Char::isLetter) > 3 && ':' !in n }
            val name = named.firstOrNull { it.startsWith("Autopista") } ?: named.firstOrNull() ?: continue
            roads[name] = (roads[name] ?: 0.0) + m.optDouble("length", 0.0)
        }
        return Route(RouteTrack(path, emptyList(), emptyList(), emptyList(), seconds), summary.getDouble("length") * 1000, seconds, roadNames(roads.entries.sortedByDescending { it.value }.take(2).map { it.key }))
    }

    /** Como se las nombra al hablar: sin "Autopista" ni "Avenida". */
    internal fun roadNames(names: List<String>) = names.map { it.trim().removePrefix("Autopista ").removePrefix("Avenida ") }
        .filter { it.isNotEmpty() }.distinct().take(3).joinToString(", ")

    /** Polilínea codificada de Google con 6 decimales, la que usa Valhalla. */
    internal fun decodePolyline(text: String): List<LatLon> = buildList {
        var i = 0
        var lat = 0
        var lon = 0
        fun next(): Int {
            var shift = 0
            var value = 0
            do {
                val c = text[i++].code - 63
                value = value or ((c and 0x1f) shl shift)
                shift += 5
            } while (c >= 0x20)
            return if (value and 1 != 0) (value shr 1).inv() else value shr 1
        }
        while (i < text.length) {
            lat += next()
            lon += next()
            add(LatLon(lat / 1e6, lon / 1e6))
        }
    }

    internal fun parseRoute(route: JSONObject): Route {
        val points = route.getJSONObject("geometry").getJSONArray("coordinates")
        val legs = route.getJSONArray("legs").let { a -> List(a.length()) { a.getJSONObject(it).optJSONObject("annotation") } }
        fun numbers(key: String) = legs.map { note -> note?.optJSONArray(key)?.let { a -> List(a.length()) { a.getDouble(it) } }.orEmpty() }
        val seconds = route.getDouble("duration")
        return Route(
            track = RouteTrack(
                path = List(points.length()) { points.getJSONArray(it).run { LatLon(getDouble(1), getDouble(0)) } },
                // La parada cierra un tramo y abre el siguiente, pero el trazado la trae una vez: así cada nodo calza con su punto
                nodes = numbers("nodes").flatMapIndexed { i, nodes -> nodes.drop(if (i == 0) 0 else 1) }.map { it.toLong() },
                seconds = numbers("duration").flatten(),
                meters = numbers("distance").flatten(),
                totalSeconds = seconds,
            ),
            meters = route.getDouble("distance"),
            seconds = seconds,
            name = roadNames(route.getJSONArray("legs").let { a -> List(a.length()) { a.getJSONObject(it).optString("summary") } }.flatMap { it.split(",") }),
        )
    }
}
