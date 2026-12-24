package cl.porticoschile.sharing

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class GoogleMapsUrlParserTest {

    @Test
    fun testParseAtCoordinates() = runTest {
        val input = "Costanera Center https://www.google.com/maps/place/Costanera+Center/@-33.4174351,-70.6087799,17z/data=foo"
        val result = GoogleMapsUrlParser.parseSharedText(input)
        assertNotNull(result)
        assertEquals(-33.4174351, result!!.latitude, 0.0001)
        assertEquals(-70.6087799, result.longitude, 0.0001)
        assertEquals("Costanera Center", result.title)
    }

    @Test
    fun testParseProtobufDataCoordinates() = runTest {
        val input = "https://www.google.com/maps/search/?api=1&query=Mall!3d-33.51234!4d-70.59876"
        val result = GoogleMapsUrlParser.parseSharedText(input)
        assertNotNull(result)
        assertEquals(-33.51234, result!!.latitude, 0.0001)
        assertEquals(-70.59876, result.longitude, 0.0001)
    }

    @Test
    fun testParseQueryParamCoordinates() = runTest {
        val input = "https://maps.google.com/?q=-33.4372,-70.6506"
        val result = GoogleMapsUrlParser.parseSharedText(input)
        assertNotNull(result)
        assertEquals(-33.4372, result!!.latitude, 0.0001)
        assertEquals(-70.6506, result.longitude, 0.0001)
    }

    @Test
    fun testParseDirDestinationCoordinates() = runTest {
        val input = "https://www.google.com/maps/dir/Current+Location/-33.4567,-70.6677"
        val result = GoogleMapsUrlParser.parseSharedText(input)
        assertNotNull(result)
        assertEquals(-33.4567, result!!.latitude, 0.0001)
        assertEquals(-70.6677, result.longitude, 0.0001)
    }

    @Test
    fun testParseRawCoordinatesInText() = runTest {
        val input = "Punto de encuentro: -33.4215, -70.6120"
        val result = GoogleMapsUrlParser.parseSharedText(input)
        assertNotNull(result)
        assertEquals(-33.4215, result!!.latitude, 0.0001)
        assertEquals(-70.6120, result.longitude, 0.0001)
    }

    @Test
    fun testParseGeoUri() = runTest {
        val input = "geo:-33.4429,-70.6539?q=-33.4429,-70.6539(Plaza+de+Armas)"
        val result = GoogleMapsUrlParser.parseSharedText(input)
        assertNotNull(result)
        assertEquals(-33.4429, result!!.latitude, 0.0001)
        assertEquals(-70.6539, result.longitude, 0.0001)
        assertEquals("Plaza de Armas", result.title)
    }

    @Test
    fun `solo consulta enlaces de mapas`() {
        listOf("https://maps.app.goo.gl/abc", "https://www.google.com/maps", "https://waze.com/ul").forEach { assertTrue(it, GoogleMapsUrlParser.isMapsHost(it)) }
        listOf("http://192.168.1.1/", "http://localhost:8080", "https://evilgoogle.com/", "https://google.com.evil.cl/", "https://google.com@10.0.0.1/")
            .forEach { assertFalse(it, GoogleMapsUrlParser.isMapsHost(it)) }
    }
}
