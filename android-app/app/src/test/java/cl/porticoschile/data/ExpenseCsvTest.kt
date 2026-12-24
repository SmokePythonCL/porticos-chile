package cl.porticoschile.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

class ExpenseCsvTest {
    private fun at(text: String) = LocalDateTime.parse(text).atZone(CHILE).toInstant().toEpochMilli()

    @Test fun `ordena por hora chilena y escapa separadores`() {
        val csv = listOf(
            Expense("b", at("2027-01-05T18:30:05"), "Ruta 68", "Lo \"Prado\"; norte", 4000),
            Expense("a", at("2027-01-05T07:15:00"), "Costanera Norte", "Tramo P3", 753),
        ).toCsv()
        assertEquals(
            "\uFEFFFecha;Hora;Autopista;Punto de cobro;Monto\r\n" +
                "2027-01-05;07:15:00;Costanera Norte;Tramo P3;753\r\n" +
                "2027-01-05;18:30:05;Ruta 68;\"Lo \"\"Prado\"\"; norte\";4000\r\n",
            csv,
        )
    }
}
