package cl.porticoschile.overlay

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.porticoschile.data.charges
import cl.porticoschile.data.clp
import cl.porticoschile.trip.PlannedCost
import cl.porticoschile.trip.TripMonitor
import cl.porticoschile.trip.TripState
import kotlin.math.roundToInt

@Composable
fun TripBubble(onReset: () -> Unit, onClose: () -> Unit) {
    val trip by TripMonitor.current.collectAsStateWithLifecycle()
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    BubbleSurface(
        when {
            trip.justCharged != null -> colors.primaryContainer
            trip.ahead?.camera != null -> colors.errorContainer
            else -> colors.surfaceContainerHigh
        },
    ) {
        // Sin animar el tamaño: la ventana flotante se reacomoda en cada cuadro y el contenido se ve cortado
        if (expanded) Expanded(trip, { expanded = false }, onReset, onClose) else Collapsed(trip) { expanded = true }
    }
}

/** El margen deja espacio para la sombra dentro de la ventana. */
@Composable
fun BubbleSurface(color: Color = MaterialTheme.colorScheme.surfaceContainerHigh, content: @Composable () -> Unit) =
    Surface(Modifier.padding(8.dp), MaterialTheme.shapes.extraLarge, color, shadowElevation = 4.dp, content = content)

@Composable
private fun Collapsed(trip: TripState, onExpand: () -> Unit) {
    val planned = trip.planned?.takeIf { trip.cost.charges.isEmpty() }
    Column(
        Modifier.clickable(onClickLabel = "Ver detalle del viaje", onClick = onExpand)
            .widthIn(min = 136.dp).padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        val calculating = trip.calculating && trip.cost.charges.isEmpty()
        Text(if (calculating) "Calculando" else planned?.label ?: clp(trip.cost.total), style = MaterialTheme.typography.titleLarge)
        Text(status(trip), style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

private val PlannedCost.label get() = (if (approximate) "≈ " else "") + clp(total)

private fun status(trip: TripState): String {
    val ahead = trip.ahead
    val charge = trip.justCharged
    val planned = trip.planned
    return when {
        charge != null -> charge.quote.amount?.let { "+${clp(it)}" } ?: "Sin tarifa"
        ahead?.camera != null -> "Radar a ${ahead.meters.toInt()} m" + (ahead.camera?.maxSpeed?.let { ", máx. $it" } ?: "")
        trip.calculating -> "Peajes de la ruta"
        ahead?.gantry != null -> "Pórtico a ${ahead.meters.toInt()} m"
        planned != null && trip.cost.charges.isEmpty() -> if (planned.charges == 0) "Sin peajes" else "${charges(planned.charges)} en la ruta"
        planned != null -> "de ${planned.label}"
        !trip.hasFix -> "Buscando GPS"
        trip.notice != null && trip.cost.charges.isEmpty() -> "Contando en vivo"
        else -> "${trip.speedKmh} km/h"
    }
}

@Composable
private fun Expanded(trip: TripState, onCollapse: () -> Unit, onReset: () -> Unit, onClose: () -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.width(288.dp).padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(clp(trip.cost.total), style = MaterialTheme.typography.headlineSmall)
                Text("${charges(trip.cost.charges.size)} · ${trip.speedKmh} km/h", style = MaterialTheme.typography.bodyMedium, color = muted)
            }
            IconButton(onCollapse) { Icon(Icons.Default.ExpandLess, "Achicar burbuja") }
        }
        trip.planned?.let {
            Text(
                "${it.label} en total hasta ${it.destination}" + if (it.approximate) ". Maps va por un camino algo distinto." else "", style = MaterialTheme.typography.bodyMedium,
                color = muted, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        if (trip.cost.charges.isEmpty()) Text("Aún no cruzas pórticos.", style = MaterialTheme.typography.bodyMedium)
        trip.cost.charges.takeLast(4).reversed().forEach { c ->
            Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    listOfNotNull(c.concession, c.code.ifEmpty { null }).joinToString(" ").ifEmpty { c.title },
                    Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(c.quote.amount?.let { clp(it.roundToInt()) } ?: "Sin tarifa", style = MaterialTheme.typography.labelLarge)
            }
        }
        trip.notice?.let { Text(it, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = muted) }
        if (trip.mayMiss) {
            Text(
                "Se cortó el GPS cerca de un pórtico. Puede faltar algún cobro.",
                Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            )
        }
        Row(Modifier.align(Alignment.End)) {
            TextButton(onReset) { Text("Reiniciar") }
            TextButton(onClose) { Text("Cerrar") }
        }
    }
}
