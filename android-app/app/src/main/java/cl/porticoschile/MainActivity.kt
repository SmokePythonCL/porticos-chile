package cl.porticoschile

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import cl.porticoschile.sharing.SharedTripIntent
import cl.porticoschile.ui.MainViewModel
import cl.porticoschile.ui.PorticosApp
import cl.porticoschile.ui.theme.PorticosTheme

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) openTrip(intent)
        setContent { PorticosTheme { PorticosApp(vm) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openTrip(intent)
    }

    private fun openTrip(intent: Intent) {
        SharedTripIntent.read(intent)?.let { vm.open(it.trip, it.routeMeters, it.departure) }
    }
}
