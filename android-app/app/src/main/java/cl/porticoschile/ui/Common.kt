package cl.porticoschile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cl.porticoschile.core.Charge
import cl.porticoschile.core.Note
import cl.porticoschile.core.Tier
import cl.porticoschile.core.TripCost
import cl.porticoschile.data.clp
import cl.porticoschile.data.label
import cl.porticoschile.ui.theme.LocalTariffColors
import java.time.format.DateTimeFormatter

val HOUR: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

val Tier.label get() = when (this) {
    Tier.BASE -> "Normal"
    Tier.PEAK -> "Punta"
    Tier.SATURATION -> "Saturación"
}

@Composable
fun TierBadge(tier: Tier, modifier: Modifier = Modifier) {
    val c = LocalTariffColors.current.of(tier)
    Surface(color = c.container, contentColor = c.content, shape = MaterialTheme.shapes.extraSmall, modifier = modifier) {
        Text(tier.label, Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun ChargeRow(charge: Charge, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            charge.at.format(HOUR), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(charge.title, style = MaterialTheme.typography.bodyLarge)
            Text(
                listOfNotNull(charge.concession, charge.code.ifEmpty { null }).joinToString(" · ").ifEmpty { "Concesión no identificada" },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val amount = charge.quote.amount
            Text(charge.label(), style = MaterialTheme.typography.titleMedium)
            if (amount != null && charge.quote.tier != Tier.BASE) TierBadge(charge.quote.tier)
        }
    }
}

/** Avisos sobre la confianza del total, en lenguaje directo. Vacío si todo es tarifa oficial vigente. */
fun TripCost.warnings(): List<String> = buildList {
    if (unpriced > 0) add(if (unpriced == 1) "Un peaje no tiene tarifa confirmada y no está sumado." else "$unpriced peajes no tienen tarifa confirmada y no están sumados.")
    fun names(note: Note) = charges.filter { note in it.quote.notes }.mapNotNull { it.concession }.distinct().joinToString(", ")
    if (Note.OUTDATED in notes) add("Tarifa anterior, sin confirmar para esta fecha: ${names(Note.OUTDATED)}.")
    if (Note.PEAK_HOURS_UNKNOWN in notes) add("Puede costar más en hora punta. No tengo el horario de: ${names(Note.PEAK_HOURS_UNKNOWN)}.")
    if (Note.ESTIMATED in notes) add("Monto estimado: ${names(Note.ESTIMATED)}.")
    if (Note.NO_TAG_SURCHARGE_UNKNOWN in notes) add("Sin TAG pagarás más. No tengo el recargo de: ${names(Note.NO_TAG_SURCHARGE_UNKNOWN)}.")
    if (Note.NO_TAG_FLAT in notes) add("Sin TAG se cobra un valor único por día o por pasada en: ${names(Note.NO_TAG_FLAT)}.")
    if (Note.FREE_LATERAL in notes) add("Lateral gratis por pagar antes un troncal en: ${names(Note.FREE_LATERAL)}. Pierdes el beneficio si tienes deuda de TAG o pagas de distinta forma en cada peaje.")
    if (dailyFees > 0) add("Incluye ${clp(dailyFees)} de cargo diario por circular sin TAG.")
}

@Composable
fun Warnings(cost: TripCost, modifier: Modifier = Modifier) {
    val list = cost.warnings()
    if (list.isEmpty()) return
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = MaterialTheme.shapes.medium, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.Info, null)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { list.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) } }
        }
    }
}
