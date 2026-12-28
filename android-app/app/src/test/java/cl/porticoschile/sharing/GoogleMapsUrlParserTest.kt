package cl.porticoschile.sharing

import cl.porticoschile.core.LatLon
import cl.porticoschile.data.Place
import cl.porticoschile.network.RoutingException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class GoogleMapsUrlParserTest {

    @Test
    fun testParseAtCoordinates() = runTest {
        val input = "Costanera Center https://www.google.com/maps/place/Costanera+Center/@-33.4174351,-70.6087799,17z/data=foo"
        val result = GoogleMapsUrlParser.parseSharedText(input)
        assertNotNull(result)
        assertEquals(-33.4174351, result!!.destination.lat, 0.0001)
        assertEquals(-70.6087799, result.destination.lon, 0.0001)
        assertEquals("Costanera Center", result.destination.name)
    }

    @Test
    fun testParseProtobufDataCoordinates() = runTest {
        val input = "https://www.google.com/maps/search/?api=1&query=Mall!3d-33.51234!4d-70.59876"
        val result = GoogleMapsUrlParser.parseSharedText(input)
        assertNotNull(result)
        assertEquals(-33.51234, result!!.destination.lat, 0.0001)
        assertEquals(-70.59876, result.destination.lon, 0.0001)
    }

    @Test
    fun testParseQueryParamCoordinates() = runTest {
        val input = "https://maps.google.com/?q=-33.4372,-70.6506"
        val result = GoogleMapsUrlParser.parseSharedText(input)
        assertNotNull(result)
        assertEquals(-33.4372, result!!.destination.lat, 0.0001)
        assertEquals(-70.6506, result.destination.lon, 0.0001)
    }

    @Test
    fun testParseDirDestinationCoordinates() = runTest {
        val input = "https://www.google.com/maps/dir/Current+Location/-33.4567,-70.6677"
        val result = GoogleMapsUrlParser.parseSharedText(input)
        assertNotNull(result)
        assertEquals(-33.4567, result!!.destination.lat, 0.0001)
        assertEquals(-70.6677, result.destination.lon, 0.0001)
    }

    @Test
    fun testParseRawCoordinatesInText() = runTest {
        val input = "Punto de encuentro: -33.4215, -70.6120"
        val result = GoogleMapsUrlParser.parseSharedText(input)
        assertNotNull(result)
        assertEquals(-33.4215, result!!.destination.lat, 0.0001)
        assertEquals(-70.6120, result.destination.lon, 0.0001)
    }

    @Test
    fun testParseGeoUri() = runTest {
        val input = "geo:-33.4429,-70.6539?q=-33.4429,-70.6539(Plaza+de+Armas)"
        val result = GoogleMapsUrlParser.parseSharedText(input)
        assertNotNull(result)
        assertEquals(-33.4429, result!!.destination.lat, 0.0001)
        assertEquals(-70.6539, result.destination.lon, 0.0001)
        assertEquals("Plaza de Armas", result.destination.name)
    }

    @Test
    fun `solo consulta enlaces de mapas`() {
        listOf("https://maps.app.goo.gl/abc", "https://www.google.com/maps").forEach { assertTrue(it, GoogleMapsUrlParser.isMapsHost(it)) }
        listOf("http://192.168.1.1/", "http://localhost:8080", "https://evilgoogle.com/", "https://google.com.evil.cl/", "https://google.com@10.0.0.1/")
            .forEach { assertFalse(it, GoogleMapsUrlParser.isMapsHost(it)) }
    }

    // Enlaces reales de Google Maps para Android, ya expandidos (28-12-2026)
    private val start = "!1m5!1m4!1s0x9662cf69d4854951:0x9a87ef2fefaad0df!8m2!3d-33.4173748!4d-70.6072617"
    private val end = "!1m5!1m4!1s0x9689e12cc4732c1f:0xe0ebd511d0847b82!8m2!3d-33.037388299999996!4d-71.627336"

    private suspend fun trip(url: String) = GoogleMapsUrlParser.parseSharedText("https://www.google.com/maps/dir/$url")!!

    @Test
    fun `una ruta compartida conserva su inicio y su destino`() = runTest {
        val t = trip("Cenco+Costanera/Prat+Pier/data=!4m16!4m15$start$end!2m1!11b1!3e0?utm_source=mstt_0")
        assertEquals(Place("Cenco Costanera", "", -33.4173748, -70.6072617), t.origin)
        assertEquals(Place("Prat Pier", "", -33.037388299999996, -71.627336), t.destination)
        assertEquals(emptyList<Place>(), t.stops)
        assertFalse(t.avoidTolls)
        assertTrue(t.directions)
    }

    @Test
    fun `una ruta compartida desde mi ubicacion trae sus paradas`() = runTest {
        val t = trip("-33.4179983,-70.6059983/Curacav%C3%AD/Prat+Pier/data=!4m18!4m17!1m1!4e1!1m5!1m4!1s0x96628ca8423a0f97:0x4f6317d639b2b559!8m2!3d-33.4008239!4d-71.1267538$end!2m1!11b1!3e0")
        assertEquals(Place("la ubicación compartida", "", -33.4179983, -70.6059983), t.origin)
        assertEquals(listOf(Place("Curacaví", "", -33.4008239, -71.1267538)), t.stops)
        assertEquals("Prat Pier", t.destination.name)
    }

    @Test
    fun `reconoce si se pidio evitar peajes`() = runTest {
        assertFalse(trip("Cenco+Costanera/Prat+Pier/data=!4m17!4m16$start$end!2m1!11b1!3e0!5i1").avoidTolls)
        assertTrue(trip("-33.4179983,-70.6059983/Prat+Pier/data=!4m13!4m12!1m1!4e1$end!2m2!2b1!11b1!3e0").avoidTolls)
    }

    @Test
    fun `lee enlaces de la web con el trazado arrastrado`() = runTest {
        val t = trip("A/B/@-33.2,-71.1,10z/data=!3m1!4b1!4m18!4m17!1m10!1m1!1s0x1:0x2!2m2!1d-70.6!2d-33.4!3m4!1m2!1d-71.0!2d-33.1!3s0x3:0x4!1m5!1m1!1s0x5:0x6!2m2!1d-71.6!2d-33.0!3e0")
        assertEquals(LatLon(-33.4, -70.6), t.origin!!.point)
        assertEquals(listOf(Place("", "", -33.1, -71.0)), t.stops)
        assertEquals(LatLon(-33.0, -71.6), t.destination.point)
    }

    @Test
    fun `sin inicio en el enlace parte desde el telefono`() = runTest {
        assertNull(trip("/Prat+Pier/data=!4m9!4m8!1m0$end!3e0").origin)
        val t = trip("?api=1&destination=-33.03,-71.62&waypoints=-33.4,-71.1%7C-33.3,-71.4&avoid=tolls")
        assertNull(t.origin)
        assertEquals(listOf(LatLon(-33.4, -71.1), LatLon(-33.3, -71.4)), t.stops.map { it.point })
        assertTrue(t.avoidTolls)
    }

    @Test
    fun `un enlace mal formado no detiene la app`() {
        listOf("@-33.4,-70.6,15z", "A", "/", "A/B/data=!4m99!4m!1m5!zz!3d", "%ZZ/%ZZ/data=%").forEach { DirectionsLink.parse("https://www.google.com/maps/dir/$it") }
    }

    @Test
    fun `rechaza enlaces hechos para botar la app`() = runTest {
        val deep = (5000 downTo 1).joinToString("") { "!1m$it" }
        assertNotNull(DirectionsLink.parse("https://www.google.com/maps/dir/A/B/data=$deep"))
        assertNull(GoogleMapsUrlParser.parseSharedText("https://www.google.com/maps/dir/-33.4,-70.6/999,999/"))
        assertNull(GoogleMapsUrlParser.parseSharedText("https://www.google.com/maps/dir/" + "-33.4,-70.6/".repeat(500)))
    }

    private val short = "https://maps.app.goo.gl/abc"
    private val full = "https://www.google.com/maps/dir/A/B/data=!4m1"

    @Test
    fun `un corte pasajero no impide abrir el enlace`() = runTest {
        var calls = 0
        assertEquals(full, GoogleMapsUrlParser.expand(short) { if (++calls < 3) throw IOException() else full })
        assertEquals(3, calls) // con la dirección completa ya no consulta más
    }

    @Test
    fun `sin red lo dice en vez de no reconocer la ruta`() = runTest {
        val e = runCatching { GoogleMapsUrlParser.expand(short) { throw IOException() } }.exceptionOrNull()
        assertTrue(e is RoutingException && "internet" in e.message!!)
        assertEquals(full, GoogleMapsUrlParser.expand(full) { throw IOException() })
        assertEquals(short, GoogleMapsUrlParser.expand(short) { "https://otra.com/maps/dir/A/B" })
    }
}
