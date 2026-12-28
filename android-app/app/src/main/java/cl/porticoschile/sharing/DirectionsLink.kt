package cl.porticoschile.sharing

import java.net.URLDecoder

/** Punto de una ruta compartida. Sin coordenadas, hay que buscarlo por [name]; con [here], es la ubicación de quien comparte. */
internal data class LinkPoint(val name: String, val lat: Double? = null, val lon: Double? = null, val here: Boolean = false)

/**
 * Lo que un enlace de indicaciones de Google Maps dice de la ruta. No trae el trazado, la distancia ni la hora de salida,
 * y de la alternativa elegida solo un número, que no sirve para reconocerla en otro servidor.
 */
internal data class DirectionsLink(val points: List<LinkPoint>, val avoidTolls: Boolean = false) {
    companion object {
        private val COORDS = Regex("""(-?\d+(?:\.\d+)?),\s*(-?\d+(?:\.\d+)?)""")
        private val HERE = Regex("(my|your|current) location|(mi|tu) ubicación( actual)?", RegexOption.IGNORE_CASE)

        /** Null si [url] no es de indicaciones o no trae destino. */
        fun parse(url: String): DirectionsLink? = (fromPath(url) ?: fromQuery(url))?.takeIf { it.points.size >= 2 && it.points.last().run { lat != null && lon != null || name.isNotEmpty() } }

        /** /maps/dir/Inicio/Parada/Destino/@.../data=!4m16!4m15!1m5... */
        private fun fromPath(url: String): DirectionsLink? {
            val path = url.substringBefore('?').substringAfter("/maps/dir/", "").ifEmpty { return null }.split('/')
            val names = path.takeWhile { !it.startsWith("@") && !it.startsWith("data=") }.let { if (it.lastOrNull()?.isEmpty() == true) it.dropLast(1) else it }
            if (names.size < 2) return null
            val data = path.firstOrNull { it.startsWith("data=") }?.let { Field.tree(decode(it).removePrefix("data=")) }.orEmpty()
            val trip = data.child(4, 'm')?.children?.child(4, 'm')?.children.orEmpty()
            val waypoints = trip.filter { it.id == 1 && it.type == 'm' }
            val points = names.flatMapIndexed { i, name ->
                val w = waypoints.getOrNull(i)?.children.orEmpty()
                val place = w.child(1, 'm')?.children?.child(8, 'm')?.children // app: !8m2!3dLat!4dLon
                val spot = w.child(2, 'm')?.children // web: !2m2!1dLon!2dLat
                val point = named(name).copy(here = w.child(4, 'e')?.value == "1" || HERE.matches(decode(name)))
                listOf(
                    when {
                        place?.number(3) != null -> point.copy(lat = place.number(3), lon = place.number(4))
                        spot != null -> point.copy(lat = spot.number(2), lon = spot.number(1))
                        else -> point
                    },
                ) + w.filter { it.id == 3 && it.type == 'm' }.mapNotNull { via -> // trazado arrastrado a mano en la web
                    via.children.child(1, 'm')?.children?.let { LinkPoint("", it.number(2), it.number(1)) }?.takeIf { it.lat != null && it.lon != null }
                }
            }
            val options = trip.child(2, 'm')?.children.orEmpty()
            return DirectionsLink(points, options.child(2, 'b')?.value == "1")
        }

        /** /maps/dir/?api=1&origin=...&destination=... y el antiguo ?saddr=...&daddr=... */
        private fun fromQuery(url: String): DirectionsLink? {
            val query = url.substringAfter('?', "").substringBefore('#').split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
            val to = query["destination"] ?: query["daddr"] ?: return null
            val stops = query["waypoints"]?.let(::decode)?.split('|').orEmpty().filter { it.isNotBlank() }
            return DirectionsLink(
                listOf(named(query["origin"] ?: query["saddr"] ?: "")) + stops.map(::named) + named(to),
                query["avoid"]?.contains("tolls") == true,
            )
        }

        private fun named(raw: String): LinkPoint {
            val text = decode(raw).trim()
            val (lat, lon) = COORDS.matchEntire(text)?.destructured ?: return LinkPoint(text, here = HERE.matches(text))
            return LinkPoint("", lat.toDouble(), lon.toDouble())
        }

        private fun decode(text: String) = runCatching { URLDecoder.decode(text, "UTF-8") }.getOrDefault(text)
    }
}

/** Campo del parámetro data: "!1m5" es un mensaje que abarca los 5 campos siguientes; "!3d-33.4", un valor. */
private class Field(val id: Int, val type: Char, val value: String, val children: List<Field>) {
    companion object {
        private val TOKEN = Regex("""(\d+)([a-z])(.*)""")

        fun tree(data: String) = nest(data.split('!').mapNotNull { TOKEN.matchEntire(it)?.destructured?.toList() })

        /** Un enlace real no pasa de unos pocos niveles: uno hecho para anidar miles agotaría la pila. */
        private fun nest(tokens: List<List<String>>, depth: Int = 0): List<Field> = if (depth > 20) emptyList() else buildList {
            var i = 0
            while (i < tokens.size) {
                val (id, type, value) = tokens[i++]
                val end = if (type == "m") (i + (value.toIntOrNull() ?: 0)).coerceIn(i, tokens.size) else i
                add(Field(id.toIntOrNull() ?: -1, type[0], value, nest(tokens.subList(i, end), depth + 1)))
                i = end
            }
        }
    }
}

private fun List<Field>.child(id: Int, type: Char) = firstOrNull { it.id == id && it.type == type }

private fun List<Field>.number(id: Int) = child(id, 'd')?.value?.toDoubleOrNull()
