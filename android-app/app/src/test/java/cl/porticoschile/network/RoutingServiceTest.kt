package cl.porticoschile.network

import cl.porticoschile.core.LatLon
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class RoutingServiceTest {
    @Test
    fun `con una parada cada nodo calza con su punto del trazado`() {
        val route = RoutingService.parseRoute(
            JSONObject(
                """{"distance": 60, "duration": 6, "geometry": {"coordinates": [[-70.0,-33.0],[-70.1,-33.1],[-70.2,-33.2],[-70.3,-33.3]]},
                "legs": [{"annotation": {"nodes": [1,2,3], "duration": [1,2], "distance": [10,20]}},
                         {"annotation": {"nodes": [2,4], "duration": [3], "distance": [30]}}]}""",
            ),
        )
        assertEquals(listOf(1L, 2L, 3L, 4L), route.track.nodes)
        assertEquals(route.track.path.size, route.track.nodes.size)
        assertEquals(LatLon(-33.3, -70.3), route.track.path.last())
        assertEquals(listOf(1.0, 2.0, 3.0), route.track.seconds)
        assertEquals(listOf(10.0, 20.0, 30.0), route.track.meters)
    }

    @Test
    fun `nombra las rutas por sus vias principales`() {
        assertEquals("Vespucio Sur, Vespucio Norte", RoutingService.roadNames("Autopista Vespucio Sur, Autopista Vespucio Norte".split(",")))
        val trip = """{"summary": {"time": 60, "length": 3}, "legs": [{"shape": "", "maneuvers": [
            {"street_names": ["70", "Autopista Vespucio Sur"], "length": 2}, {"street_names": ["72"], "length": 9}, {"street_names": ["Avenida Grecia"], "length": 1}]}]}"""
        val routes = RoutingService.parseValhalla(JSONObject("""{"trip": $trip, "alternates": [{"trip": $trip}]}"""))
        assertEquals(listOf("Vespucio Sur, Grecia", "Vespucio Sur, Grecia"), routes.map { it.name })
    }
}
