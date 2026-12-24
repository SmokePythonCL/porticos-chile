package cl.porticoschile.trip

import org.junit.Assert.assertEquals
import org.junit.Test

class ShownSpeedTest {
    @Test fun `quieto muestra cero`() {
        assertEquals(0, shownSpeedKmh(0.3f, null))
        assertEquals(0, shownSpeedKmh(0.6f, 0.2f)) // los 2 km/h del ruido del GPS
        assertEquals(0, shownSpeedKmh(1.8f, 2.5f)) // bajo el error informado
    }

    @Test fun `en marcha muestra la velocidad`() {
        assertEquals(7, shownSpeedKmh(2f, 0.5f))
        assertEquals(100, shownSpeedKmh(27.8f, 1f))
    }
}
