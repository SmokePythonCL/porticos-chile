package cl.porticoschile

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import cl.porticoschile.data.Place
import cl.porticoschile.ui.MainViewModel
import cl.porticoschile.ui.PorticosApp
import cl.porticoschile.ui.theme.PorticosTheme

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) openDestination(intent)
        setContent { PorticosTheme { PorticosApp(vm) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openDestination(intent)
    }

    private fun openDestination(intent: Intent) {
        if (!intent.hasExtra("dest_lat") || !intent.hasExtra("dest_lon")) return
        vm.goTo(Place(intent.getStringExtra("dest_name") ?: "Destino", "", intent.getDoubleExtra("dest_lat", 0.0), intent.getDoubleExtra("dest_lon", 0.0)))
    }
}
