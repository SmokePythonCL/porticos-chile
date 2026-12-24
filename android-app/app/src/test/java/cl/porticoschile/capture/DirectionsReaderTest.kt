package cl.porticoschile.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DirectionsReaderTest {
    private class N(
        override val id: String = "", override val text: String = "", override val description: String = "",
        override val selected: Boolean = false, vararg val kids: N,
    ) : ScreenNode {
        override val children get() = kids.asSequence()
    }

    /** Estructura vista en Google Maps 26.50. */
    private fun maps(stops: List<String>, mode: String, distance: String) = N(
        kids = arrayOf(
            N(
                "directions_mode_tabs",
                kids = arrayOf(N(description = mode, selected = true, kids = arrayOf(N(text = "22 min", selected = true))), N(description = "Otro")),
            ),
            N("trip_details_contents", kids = arrayOf(N("trip_details_summary_header", kids = arrayOf(N(text = "22 min"), N(text = distance), N(text = "Peajes"))))),
            N("header_container", kids = stops.map { N(text = it) }.toTypedArray()),
        ),
    )

    private val auto = "Modo en automóvil: 22 minutos"

    @Test fun `lee destino y distancia en auto`() {
        val screen = maps(listOf("Tu ubicación", "Av. Providencia 1550"), auto, "(5,6\u00A0km)")
        assertEquals(MapsScreen.DIRECTIONS, DirectionsReader.screen(screen))
        assertEquals(Directions("Av. Providencia 1550", 5600.0, 0), DirectionsReader.read(screen))
        assertEquals(Directions("Prat Pier", 118_000.0, 0), DirectionsReader.read(maps(listOf("Your location", "Prat Pier"), "Driving mode: 1 hour 35 minutes", "(118 km)")))
    }

    @Test fun `ignora a pie, bicicleta y transporte publico`() {
        for (mode in listOf("Walking mode: 1 hour", "Modo a pie: 1 hora", "Transit mode: 27 minutes", "Modo en transporte público: 27 minutos", "Bicycling mode: 31 minutes", "Modo en bicicleta: 31 minutos"))
            assertNull(mode, DirectionsReader.read(maps(listOf("Tu ubicación", "Costanera Center"), mode, "(5,6 km)")))
    }

    @Test fun `cuenta las paradas y usa el ultimo destino`() =
        assertEquals(Directions("Viña del Mar", 130_000.0, 1), DirectionsReader.read(maps(listOf("Tu ubicación", "Casablanca", "Viña del Mar"), auto, "(130 km)")))

    @Test fun `sin destino o sin distancia no adivina`() {
        assertNull(DirectionsReader.read(maps(listOf("Tu ubicación"), auto, "(5,6 km)")))
        assertNull(DirectionsReader.read(maps(listOf("Tu ubicación", "Talca"), auto, "")))
        assertNull(DirectionsReader.read(N()))
    }

    @Test fun `distancias en ambos formatos`() {
        for ((text, meters) in listOf("(118 km)" to 118_000.0, "5.6 km" to 5600.0, "5,6 km" to 5600.0, "1.250 km" to 1_250_000.0, "1,250 km" to 1_250_000.0, "850 m" to 850.0))
            assertEquals(text, meters, DirectionsReader.parseDistance(text)!!, 0.1)
        for (text in listOf("22 min", "1 h 35 min", "Peajes", "8% km", "")) assertNull(text, DirectionsReader.parseDistance(text))
    }

    @Test fun `elige la ruta que mas se parece y rechaza otro lugar`() {
        assertEquals(1, closestRoute(listOf(115_000.0, 122_000.0, 146_000.0), 121_000.0))
        assertNull(closestRoute(listOf(62_000.0, 64_000.0), 118_000.0))
        assertEquals(0, closestRoute(listOf(1_300.0), 900.0)) // en trayectos cortos importan más los metros que el porcentaje
        assertNull(closestRoute(emptyList(), 1000.0))
    }

    @Test fun `avisa cuando el camino no es el mismo`() {
        assertEquals(true, isSameRoute(257_700.0, 257_000.0))
        assertEquals(false, isSameRoute(117_600.0, 122_000.0)) // Maps va por Costanera Norte
    }
}
