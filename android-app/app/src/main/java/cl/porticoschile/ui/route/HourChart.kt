package cl.porticoschile.ui.route

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import cl.porticoschile.data.clp
import cl.porticoschile.ui.HOUR
import cl.porticoschile.ui.HourCost

/** Peajes según la hora de salida; la primera barra es la salida elegida, o ahora si [now]. Parten de cero para no exagerar la diferencia. */
@Composable
fun HourChart(hours: List<HourCost>, now: Boolean, modifier: Modifier = Modifier) {
    val max = hours.maxOf { it.tolls }
    val min = hours.minOf { it.tolls }
    if (max - min < 1) return // cuesta lo mismo todo el día
    var picked by remember(hours) { mutableIntStateOf(0) }
    val cheapest = hours.indexOfFirst { it.tolls == min }
    val colors = MaterialTheme.colorScheme
    fun hour(i: Int) = if (i == 0 && now) "Ahora" else hours[i].at.format(HOUR)
    // Las 24 horas cruzan la medianoche: sin el día, la misma hora podría ser hoy o mañana
    fun name(i: Int) = hours[i].at.toLocalDate().let { if (it == hours[0].at.toLocalDate()) hour(i) else "${dayName(it)}, ${hour(i)}" }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Peajes según la hora de salida", style = MaterialTheme.typography.titleSmall)
        Column {
            Text("${name(picked)}: ${clp(hours[picked].tolls)}", style = MaterialTheme.typography.bodyLarge)
            Text(
                if (hours[picked].tolls == min) (if (now) "Es lo más barato de las próximas 24 horas" else "Es lo más barato de las 24 horas siguientes") else "Lo más barato: ${name(cheapest)}, ${clp(min)}",
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
            )
        }
        Row(Modifier.fillMaxWidth().height(96.dp)) {
            hours.forEachIndexed { i, hour ->
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .clickable(role = Role.Button) { picked = i }
                        .semantics {
                            contentDescription = (if (i == 0 && now) "Salir ahora" else "Salir: ${name(i)}") + ", ${clp(hour.tolls)}"
                            selected = i == picked
                        }
                        .padding(horizontal = 1.dp),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    val color = when (i) {
                        picked -> colors.primary
                        cheapest -> colors.tertiary
                        else -> colors.secondaryContainer
                    }
                    Box(
                        Modifier.fillMaxWidth().fillMaxHeight((hour.tolls / max).toFloat().coerceAtLeast(0.02f))
                            .background(color, MaterialTheme.shapes.extraSmall),
                    )
                }
            }
        }
        // Cuatro tramos de seis barras: cada rótulo queda bajo el inicio del suyo
        Row(Modifier.fillMaxWidth()) {
            (hours.indices step 6).filter { it + 6 <= hours.size }.forEach { i ->
                Text(hour(i), Modifier.weight(6f), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
            Spacer(Modifier.weight((hours.size % 6).coerceAtLeast(1).toFloat()))
        }
    }
}
