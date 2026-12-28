package cl.porticoschile.ui.route

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.porticoschile.core.Catalog
import cl.porticoschile.core.NoTagPayment
import cl.porticoschile.data.Favorite
import cl.porticoschile.data.Place
import cl.porticoschile.data.clp
import cl.porticoschile.ui.ChargeRow
import cl.porticoschile.ui.HOUR
import cl.porticoschile.ui.MainViewModel
import cl.porticoschile.ui.MapState
import cl.porticoschile.ui.RouteOption
import cl.porticoschile.ui.SearchTarget
import cl.porticoschile.ui.Warnings
import cl.porticoschile.ui.googleMapsLinks
import kotlin.math.roundToInt

@Composable
fun RouteSheet(vm: MainViewModel, state: MapState, onStart: (List<String>) -> Unit) {
    val destination = state.destination ?: return
    val option = state.option
    val vehicle by vm.prefs.vehicle.collectAsStateWithLifecycle()
    val catalog by vm.catalog.collectAsStateWithLifecycle()
    when {
        state.loading -> Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                CircularProgressIndicator()
                Text("Buscando rutas y peajes")
            }
        }
        option == null -> Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(state.error ?: "No pude calcular la ruta.", style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(vm::calculate) { Text("Reintentar") }
                TextButton({ vm.openSearch(SearchTarget.ORIGIN) }) { Text("Elegir partida") }
            }
        }
        else -> LazyColumn(Modifier.heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.72f).dp), contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TotalCost(option, Modifier.weight(1f))
                    FavoriteMenu(vm)
                }
                if (state.options.size > 1) RouteChips(state.options, state.selected, vm::select)
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ onStart(googleMapsLinks(destination, option.avoidsTolls, state.stops)) }, Modifier.weight(1f)) { Text("Ir con Google Maps", textAlign = TextAlign.Center) }
                }
                DepartureChip(state.departure, vm::setDeparture)
                TextButton({ vm.openSearch(SearchTarget.ORIGIN) }, contentPadding = PaddingValues(horizontal = 0.dp)) {
                    Text("Desde ${state.origin?.name ?: "mi ubicación"}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                StopsLine(state.stops)
            }
            if (option.avoidsTolls) item {
                Text(
                    "Google Maps se abre evitando peajes y puede elegir otro camino.",
                    Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            option.cheaper?.let { c ->
                item {
                    Text(
                        "Si sales a las ${c.at.format(HOUR)} ahorras ${clp(c.saving)} en peajes.",
                        Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            item { HourChart(option.byHour, state.departure == null, Modifier.padding(vertical = 8.dp)) }
            item { Warnings(option.cost, Modifier.padding(vertical = 8.dp)) }
            if (option.cost.charges.isEmpty()) item { Text("Esta ruta no pasa por peajes ni pórticos.", Modifier.padding(vertical = 16.dp)) }
            items(option.cost.charges) { c ->
                ChargeRow(c)
                HorizontalDivider()
            }
            if (!vehicle.hasTag) items(noTagPayments(catalog, option)) { (name, payment) -> NoTagRow(name, payment) }
        }
    }
}

private fun noTagPayments(catalog: Catalog?, option: RouteOption): List<Pair<String, NoTagPayment>> =
    option.cost.charges.mapNotNull { it.passes.first().gantry.concession }.distinct()
        .mapNotNull { id -> catalog?.concessionById?.get(id)?.let { c -> c.noTag?.let { c.name to it } } }

@Composable
private fun NoTagRow(name: String, payment: NoTagPayment) {
    val links = LocalUriHandler.current
    ListItem(
        overlineContent = { Text("Cómo pagar sin TAG") },
        headlineContent = { Text(name) },
        supportingContent = { Text(payment.`when`) },
        trailingContent = { TextButton({ links.openUri(payment.url) }) { Text("Abrir sitio") } },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

/** Rutas para elegir. El nombre y los km sirven para reconocer la que muestra Google Maps. */
@Composable
fun RouteChips(options: List<RouteOption>, selected: Int, onSelect: (Int) -> Unit) {
    val row = rememberLazyListState()
    LaunchedEffect(selected) { if (selected >= 0) row.animateScrollToItem(selected) }
    LazyRow(state = row, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(options) { i, o ->
            FilterChip(i == selected, { onSelect(i) }, { Text("${o.name} · ${o.km.roundToInt()} km · ${clp(o.cost.total)}") })
        }
    }
}

/** Paradas con nombre: las que solo fijan el camino no dicen nada a quien lee. */
@Composable
fun StopsLine(stops: List<Place>) {
    val names = stops.map { it.name }.filter { it.isNotEmpty() }
    if (names.isNotEmpty()) Text(
        "Pasando por ${names.joinToString(", ")}", Modifier.padding(bottom = 8.dp),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun TotalCost(option: RouteOption, modifier: Modifier = Modifier) = Column(modifier) {
    Text("${clp(option.cost.total)} en peajes", style = MaterialTheme.typography.headlineMedium)
    Text(
        "${duration(option.minutes)} · ${option.km.roundToInt()} km · ${clp(option.fuel)} en combustible",
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text("${clp(option.total)} en total", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

fun duration(minutes: Int) = if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min"

@Composable
private fun FavoriteMenu(vm: MainViewModel) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }) { Icon(Icons.Default.MoreVert, "Guardar destino") }
        DropdownMenu(open, { open = false }) {
            Favorite.entries.forEach { f ->
                DropdownMenuItem({ Text("Guardar como ${f.label.lowercase()}") }, { vm.saveFavorite(f); open = false })
            }
        }
    }
}
