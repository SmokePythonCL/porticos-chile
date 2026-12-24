package cl.porticoschile.ui.expenses

import android.util.Log
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.porticoschile.data.CHILE
import cl.porticoschile.data.charges
import cl.porticoschile.data.clp
import cl.porticoschile.data.toCsv
import cl.porticoschile.ui.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ES = Locale.forLanguageTag("es-CL")
private val MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", ES)
private val WHEN = DateTimeFormatter.ofPattern("EEE d, HH:mm", ES)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpensesScreen(vm: MainViewModel) {
    val all by vm.prefs.expenses.collectAsStateWithLifecycle()
    var back by rememberSaveable { mutableLongStateOf(0) }
    val month = YearMonth.now(CHILE).minusMonths(back)
    val list = all.filter { it.month == month }.sortedByDescending { it.timestamp }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(list.toCsv().toByteArray()) } }
                    .onFailure { Log.w("ExpensesScreen", "No se pudo exportar", it) }.isSuccess
            }
            Toast.makeText(context, if (saved) "Gastos exportados" else "No pude guardar el archivo", Toast.LENGTH_LONG).show()
        }
    }
    Scaffold(topBar = { TopAppBar({ Text("Gastos en peajes") }, actions = {
        IconButton({ export.launch("peajes-$month.csv") }, enabled = list.isNotEmpty()) { Icon(Icons.Default.FileDownload, "Exportar el mes a CSV") }
    }) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ back++ }) { Icon(Icons.AutoMirrored.Default.KeyboardArrowLeft, "Mes anterior") }
                    Text(month.format(MONTH).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleMedium)
                    IconButton({ back-- }, enabled = back > 0) { Icon(Icons.AutoMirrored.Default.KeyboardArrowRight, "Mes siguiente") }
                }
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(clp(list.sumOf { it.amount }), style = MaterialTheme.typography.displaySmall)
                    Text(
                        if (list.isEmpty()) "Sin cobros este mes. Aquí quedan los pórticos que detecta la burbuja mientras manejas."
                        else "${charges(list.size)} según lo detectado por la burbuja. La boleta de la concesionaria puede diferir.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (list.isNotEmpty()) {
                item { Header("Por autopista") }
                items(list.groupBy { it.highway }.mapValues { (_, v) -> v.sumOf { it.amount } }.entries.sortedByDescending { it.value }) { (name, sum) ->
                    ListItem({ Text(name) }, trailingContent = { Text(clp(sum), style = MaterialTheme.typography.titleMedium) })
                }
                item { Header("Detalle") }
                items(list, key = { it.id }) { e ->
                    ListItem(
                        headlineContent = { Text(e.gantry) },
                        supportingContent = { Text("${Instant.ofEpochMilli(e.timestamp).atZone(CHILE).format(WHEN)} · ${e.highway}") },
                        trailingContent = { Text(clp(e.amount), style = MaterialTheme.typography.titleMedium) },
                    )
                }
            }
        }
    }
}

@Composable
private fun Header(text: String) =
    Text(text, Modifier.padding(start = 16.dp, top = 24.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
