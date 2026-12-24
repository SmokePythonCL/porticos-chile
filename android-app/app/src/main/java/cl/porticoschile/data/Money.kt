package cl.porticoschile.data

import cl.porticoschile.core.Charge
import cl.porticoschile.core.Note
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

private val format: NumberFormat = NumberFormat.getIntegerInstance(Locale.forLanguageTag("es-CL"))

fun clp(amount: Int): String = "$" + synchronized(format) { format.format(amount) }

fun clp(amount: Double): String = clp(amount.roundToInt())

/** Monto de un cobro tal como se muestra. */
fun Charge.label(): String = when {
    Note.FREE_LATERAL in quote.notes -> "Gratis"
    covered -> "Incluido"
    else -> quote.amount?.let(::clp) ?: "Sin tarifa"
}

fun charges(count: Int): String = if (count == 1) "1 cobro" else "$count cobros"
