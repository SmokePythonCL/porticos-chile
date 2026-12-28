package cl.porticoschile.ui.route

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cl.porticoschile.data.clp
import cl.porticoschile.ui.RouteOption
import kotlin.math.roundToInt

private fun RouteOption.summary() = "${km.roundToInt()} km · ${duration(minutes)} sin tráfico"

/**
 * Pregunta cuál de las rutas es la de Google Maps, ocupando siempre lo mismo. [selected] null: ninguna.
 * [searching]: aún pueden llegar más, que aparecen dentro del menú sin mover el resto.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RouteMenu(options: List<RouteOption>, selected: RouteOption?, searching: Boolean, onSelect: (RouteOption?) -> Unit, modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    ExposedDropdownMenuBox(open, { open = it }, modifier) {
        OutlinedTextField(
            value = selected?.name ?: "Elige una ruta",
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text("Por dónde va tu ruta en Maps") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(open) },
            supportingText = { Text("Si no aparece, inicia la burbuja igual: suma cada pórtico que pases y te da el total al final.") },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(open, { open = false }) {
            options.forEach { o ->
                DropdownMenuItem(
                    text = {
                        Column(Modifier.padding(vertical = 8.dp)) {
                            Text(o.name, style = MaterialTheme.typography.bodyLarge)
                            Text(o.summary(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    trailingIcon = { Text(clp(o.cost.total), style = MaterialTheme.typography.titleMedium) },
                    onClick = { open = false; onSelect(o) },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding,
                )
            }
            HorizontalDivider()
            if (searching) DropdownMenuItem({ Text("Buscando más rutas", style = MaterialTheme.typography.bodyLarge) }, {}, enabled = false, contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding)
            DropdownMenuItem({ Text("Mi ruta no aparece", style = MaterialTheme.typography.bodyLarge) }, { open = false; onSelect(null) }, contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding)
        }
    }
}
