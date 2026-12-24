package cl.porticoschile.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.porticoschile.core.VehicleClass
import cl.porticoschile.data.MapTheme
import cl.porticoschile.ui.MainViewModel

private val NAMES = listOf(
    Triple(VehicleClass.CAR, "Auto o camioneta", "Con o sin remolque en autopistas urbanas"),
    Triple(VehicleClass.MOTO, "Moto", "En autopistas urbanas paga igual que un auto. Costanera Norte y Vespucio Sur ofrecen un convenio con 50% de descuento en la tarifa máxima; no está aplicado"),
    Triple(VehicleClass.HEAVY, "Bus o camión", "Dos ejes"),
    Triple(VehicleClass.TRAILER, "Camión con remolque", "Más de dos ejes"),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: MainViewModel, onBack: () -> Unit) {
    val config by vm.prefs.vehicle.collectAsStateWithLifecycle()
    Scaffold(
        topBar = { TopAppBar({ Text("Ajustes") }, navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Default.ArrowBack, "Volver") } }) },
    ) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())) {
            Section("Mi vehículo")
            Column(Modifier.selectableGroup()) {
                NAMES.forEach { (kind, name, help) ->
                    ListItem(
                        headlineContent = { Text(name) }, supportingContent = { Text(help) },
                        leadingContent = { RadioButton(config.vehicle == kind, null) },
                        modifier = Modifier.selectable(config.vehicle == kind, role = Role.RadioButton) { vm.saveVehicle(config.copy(vehicle = kind)) },
                    )
                }
            }
            ListItem(
                headlineContent = { Text("Tengo TAG habilitado") },
                supportingContent = { Text("Sin TAG se aplica el recargo que publica cada concesión") },
                trailingContent = { Switch(config.hasTag, null) },
                modifier = Modifier.toggleable(config.hasTag, role = Role.Switch) { vm.saveVehicle(config.copy(hasTag = it)) },
            )
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                NumberField("Rendimiento", "km/l", config.kmPerLiter.toString().removeSuffix(".0"), Modifier.weight(1f)) { v ->
                    v.replace(',', '.').toFloatOrNull()?.takeIf { it in 1f..100f }?.let { vm.saveVehicle(config.copy(kmPerLiter = it)); true } ?: false
                }
                NumberField("Combustible", "$/l", config.fuelPrice.toString(), Modifier.weight(1f)) { v ->
                    v.toIntOrNull()?.takeIf { it in 100..10_000 }?.let { vm.saveVehicle(config.copy(fuelPrice = it)); true } ?: false
                }
            }
            Section("Google Maps")
            CaptureSetting()
            Section("Aspecto del mapa")
            val theme by vm.prefs.mapTheme.collectAsStateWithLifecycle()
            Column(Modifier.selectableGroup()) {
                MapTheme.entries.forEach { t ->
                    ListItem(
                        headlineContent = { Text(t.label) }, leadingContent = { RadioButton(theme == t, null) },
                        modifier = Modifier.selectable(theme == t, role = Role.RadioButton) { vm.prefs.saveMapTheme(t) },
                    )
                }
            }
        }
    }
}

@Composable
private fun Section(title: String) = Text(
    title, Modifier.padding(start = 16.dp, top = 24.dp, bottom = 4.dp),
    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
)

@Composable
private fun NumberField(label: String, unit: String, initial: String, modifier: Modifier, onValid: (String) -> Boolean) {
    var text by remember { mutableStateOf(initial) }
    var ok by remember { mutableStateOf(true) }
    OutlinedTextField(
        text, { text = it; ok = onValid(it) }, modifier, label = { Text(label) }, suffix = { Text(unit) }, isError = !ok, singleLine = true,
        supportingText = if (ok) null else ({ Text("Valor no válido") }), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
}
