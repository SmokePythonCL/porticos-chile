package cl.porticoschile.ui.gantries

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.porticoschile.core.Catalog
import cl.porticoschile.core.Gantry
import cl.porticoschile.core.Note
import cl.porticoschile.core.TariffResolver
import cl.porticoschile.core.Tier
import cl.porticoschile.data.CHILE
import cl.porticoschile.data.VehicleConfig
import cl.porticoschile.data.clp
import cl.porticoschile.ui.MainViewModel
import cl.porticoschile.ui.TierBadge
import cl.porticoschile.ui.label
import java.text.Normalizer
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private fun String.plain() = Normalizer.normalize(lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")

private fun Gantry.title() = when {
    name.isNotEmpty() -> name
    tariff == "lateral" -> "Peaje lateral"
    concession == null -> "Peaje sin nombre"
    else -> "Peaje"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GantriesScreen(vm: MainViewModel) {
    val catalog by vm.catalog.collectAsStateWithLifecycle()
    val vehicle by vm.prefs.vehicle.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var detail by remember { mutableStateOf<Gantry?>(null) }
    val c = catalog ?: return
    val resolver = remember(c) { TariffResolver(c) }
    val now = remember(query, vehicle) { LocalDateTime.now(CHILE) }
    val groups = remember(c, query) {
        val q = query.trim().plain()
        c.gantries.asSequence()
            .distinctBy { it.plaza } // una plaza tiene varias casetas
            .filter { q.isEmpty() || q in "${it.code} ${it.name} ${c.concessionById[it.concession]?.name}".plain() }
            .sortedBy { -it.lat }
            .groupBy { c.concessionById[it.concession]?.name ?: "Sin tarifa confirmada" }
            .toSortedMap(compareBy<String> { it == "Sin tarifa confirmada" }.thenBy { it })
    }
    Scaffold(topBar = { TopAppBar({ Text("Pórticos y peajes") }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                label = { Text("Autopista, código o lugar") }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true,
            )
            LazyColumn {
                if (groups.isEmpty()) item { Text("Ningún pórtico coincide con “$query”.", Modifier.padding(24.dp)) }
                groups.forEach { (name, list) ->
                    item(name) {
                        Text(name, Modifier.padding(start = 16.dp, top = 24.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    items(list, key = { it.id }) { g ->
                        val q = resolver.quote(g.concession, g.tariff, now, vehicle.payer)
                        ListItem(
                            headlineContent = { Text(g.title()) },
                            supportingContent = if (g.code.isEmpty()) null else ({ Text(g.code) }),
                            trailingContent = {
                                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(q.amount?.let(::clp) ?: if (g.concession == "avo") "Por tramo" else "Sin tarifa", style = MaterialTheme.typography.titleMedium)
                                    if (q.tier != Tier.BASE) TierBadge(q.tier)
                                }
                            },
                            modifier = Modifier.clickable { detail = g },
                        )
                    }
                }
            }
        }
    }
    detail?.let { g -> ModalBottomSheet({ detail = null }) { GantryDetail(c, g, vehicle) } }
}

private val DAYS = listOf("weekday" to "Lunes a viernes", "saturday" to "Sábado", "sunday" to "Domingo", "holiday" to "Festivo")
private val DATE = DateTimeFormatter.ofPattern("dd-MM-yyyy")

@Composable
fun GantryDetail(catalog: Catalog, g: Gantry, vehicle: VehicleConfig) {
    val context = LocalContext.current
    val now = remember(g) { LocalDateTime.now(CHILE) }
    val concession = catalog.concessionById[g.concession]
    val period = concession?.periods?.let { list -> list.lastOrNull { LocalDate.parse(it.from) <= now.toLocalDate() } ?: list.first() }
    val tariff = period?.tariffs?.get(g.tariff)
    val quote = TariffResolver(catalog).quote(g.concession, g.tariff, now, vehicle.payer)
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(g.title(), style = MaterialTheme.typography.headlineSmall)
        Text(listOfNotNull(concession?.name, g.code.ifEmpty { null }).joinToString(" · ").ifEmpty { "Concesión no identificada" }, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (tariff == null) {
            Text(
                if (g.concession == "avo") "Vespucio Oriente cobra según el pórtico de entrada y el de salida. Calcula una ruta para ver el valor."
                else "No encontré una tarifa oficial para este peaje. Si está en tu ruta, no se suma al total.",
            )
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("${clp(quote.amount!!)} ahora", style = MaterialTheme.typography.titleLarge)
            TierBadge(quote.tier)
        }
        HorizontalDivider()
        tariff.rates(vehicle.vehicle).forEachIndexed { i, amount ->
            if (i == 0 || amount != tariff.rates(vehicle.vehicle)[i - 1]) Row {
                Text(Tier.entries[i].label, Modifier.weight(1f))
                Text(clp(amount), style = MaterialTheme.typography.titleMedium)
            }
        }
        if (tariff.slots.isNotEmpty()) {
            HorizontalDivider()
            DAYS.forEach { (key, name) ->
                val slots = tariff.slots[key].orEmpty()
                Text(name, style = MaterialTheme.typography.titleSmall)
                if (slots.isEmpty()) Text("Tarifa normal todo el día", color = MaterialTheme.colorScheme.onSurfaceVariant)
                slots.forEach { (from, to, tier) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("$from a $to", Modifier.weight(1f))
                        TierBadge(if (tier == "TS") Tier.SATURATION else Tier.PEAK)
                    }
                }
            }
        }
        if (Note.PEAK_HOURS_UNKNOWN in quote.notes) Text("La concesionaria no publica el horario punta junto a la tarifa.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider()
        val until = LocalDate.parse(period.to).format(DATE)
        Text(if (Note.OUTDATED in quote.notes) "Tarifa vencida el $until, sin confirmar para hoy." else "Vigente hasta el $until.", style = MaterialTheme.typography.bodyMedium)
        TextButton({ context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(period.source))) }) { Text("Ver tarifario oficial") }
    }
}
