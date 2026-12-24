package cl.porticoschile.sharing

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cl.porticoschile.MainActivity
import cl.porticoschile.data.UserPreferences
import cl.porticoschile.location.currentLocation
import cl.porticoschile.network.RoutingException
import cl.porticoschile.ui.ChargeRow
import cl.porticoschile.ui.RouteOption
import cl.porticoschile.ui.TripCalculator
import cl.porticoschile.ui.Warnings
import cl.porticoschile.ui.rememberTripStarter
import cl.porticoschile.ui.route.TotalCost
import cl.porticoschile.ui.theme.PorticosTheme

/** Hoja que aparece sobre Google Maps o Waze al compartir un lugar. */
class QuickShareTollActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = when (intent.action) {
            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)
            else -> intent.dataString
        }.orEmpty()
        setContent { PorticosTheme { ShareSheet(text, ::finish) } }
    }
}

private sealed interface Share {
    data object Loading : Share
    data class Failed(val message: String) : Share
    data class Ready(val to: ParsedDestination, val option: RouteOption) : Share
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareSheet(text: String, onClose: () -> Unit) {
    val context = LocalContext.current
    var state by remember { mutableStateOf<Share>(Share.Loading) }
    val startTrip = rememberTripStarter()
    LaunchedEffect(text) {
        val from = context.currentLocation()
        state = if (from == null) Share.Failed("No tengo tu ubicación. Abre Pórticos Chile, da el permiso y activa el GPS.")
        else {
            val to = GoogleMapsUrlParser.parseSharedText(text, from.latitude, from.longitude)
            if (to == null) Share.Failed("No pude reconocer el lugar compartido.")
            else try {
                Share.Ready(to, TripCalculator.routes(context, from.latitude, from.longitude, to.latitude, to.longitude, UserPreferences.get(context).vehicle.value).first())
            } catch (e: RoutingException) {
                Share.Failed(e.message!!)
            }
        }
    }
    ModalBottomSheet(onClose) {
        when (val s = state) {
            Share.Loading -> Column(
                Modifier.fillMaxWidth().padding(48.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator()
                Text("Calculando peajes desde tu ubicación")
            }
            is Share.Failed -> Column(Modifier.fillMaxWidth().padding(24.dp), Arrangement.spacedBy(16.dp)) {
                Text(s.message, style = MaterialTheme.typography.bodyLarge)
                Button(onClose) { Text("Cerrar") }
            }
            is Share.Ready -> LazyColumn(contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
                item {
                    Text("Hasta ${s.to.title}", style = MaterialTheme.typography.titleMedium)
                    TotalCost(s.option, Modifier.padding(top = 8.dp))
                    Row(Modifier.padding(vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
                        Button({ s.option.follow(s.to.title); startTrip(s.option.gantryIds, emptyList()) }) { Text("Iniciar burbuja") }
                        TextButton({
                            context.startActivity(
                                Intent(context, MainActivity::class.java).putExtra("dest_lat", s.to.latitude)
                                    .putExtra("dest_lon", s.to.longitude).putExtra("dest_name", s.to.title),
                            )
                            onClose()
                        }) { Text("Ver en el mapa") }
                    }
                    Warnings(s.option.cost)
                }
                items(s.option.cost.charges) { ChargeRow(it); HorizontalDivider() }
            }
        }
    }
}
