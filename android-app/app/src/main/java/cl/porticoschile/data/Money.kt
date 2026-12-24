package cl.porticoschile.data

import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

private val format: NumberFormat = NumberFormat.getIntegerInstance(Locale.forLanguageTag("es-CL"))

fun clp(amount: Int): String = "$" + synchronized(format) { format.format(amount) }

fun clp(amount: Double): String = clp(amount.roundToInt())

fun charges(count: Int): String = if (count == 1) "1 cobro" else "$count cobros"
