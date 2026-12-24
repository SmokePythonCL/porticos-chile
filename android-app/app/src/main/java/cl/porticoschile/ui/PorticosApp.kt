package cl.porticoschile.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Toll
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import cl.porticoschile.ui.expenses.ExpensesScreen
import cl.porticoschile.ui.gantries.GantriesScreen
import cl.porticoschile.ui.map.MapScreen
import cl.porticoschile.ui.settings.SettingsScreen

private enum class Tab(val label: String) { MAP("Mapa"), GANTRIES("Pórticos"), EXPENSES("Gastos") }

@Composable
fun PorticosApp(vm: MainViewModel) {
    var tab by rememberSaveable { mutableStateOf(Tab.MAP) }
    var settings by rememberSaveable { mutableStateOf(false) }
    if (settings) {
        BackHandler { settings = false }
        SettingsScreen(vm, onBack = { settings = false })
        return
    }
    BackHandler(tab != Tab.MAP) { tab = Tab.MAP }
    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = {
                            Icon(
                                when (t) {
                                    Tab.MAP -> Icons.Default.Map
                                    Tab.GANTRIES -> Icons.Default.Toll
                                    Tab.EXPENSES -> Icons.AutoMirrored.Default.ReceiptLong
                                },
                                contentDescription = null,
                            )
                        },
                        label = { Text(t.label) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
            when (tab) {
                Tab.MAP -> MapScreen(vm, onSettings = { settings = true })
                Tab.GANTRIES -> GantriesScreen(vm)
                Tab.EXPENSES -> ExpensesScreen(vm)
            }
        }
    }
}
