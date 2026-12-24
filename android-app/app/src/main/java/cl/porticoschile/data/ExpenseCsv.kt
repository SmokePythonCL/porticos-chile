package cl.porticoschile.data

import java.time.Instant
import java.time.format.DateTimeFormatter

private val DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd")
private val TIME = DateTimeFormatter.ofPattern("HH:mm:ss")

/** Separado por punto y coma y con marca UTF-8: así lo abre bien una planilla configurada para Chile. */
fun List<Expense>.toCsv(): String = buildString {
    append("\uFEFFFecha;Hora;Autopista;Punto de cobro;Monto\r\n")
    this@toCsv.sortedBy { it.timestamp }.forEach { e ->
        val at = Instant.ofEpochMilli(e.timestamp).atZone(CHILE)
        append(listOf(at.format(DATE), at.format(TIME), cell(e.highway), cell(e.gantry), e.amount.toString()).joinToString(";")).append("\r\n")
    }
}

private fun cell(text: String) = if (text.any { it in ";\"\r\n" }) "\"" + text.replace("\"", "\"\"") + "\"" else text
