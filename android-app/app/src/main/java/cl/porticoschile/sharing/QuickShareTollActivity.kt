package cl.porticoschile.sharing

import android.content.Context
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cl.porticoschile.core.LatLon
import cl.porticoschile.data.UserPreferences
import cl.porticoschile.location.currentLocation
import cl.porticoschile.location.lastLocation
import cl.porticoschile.network.Route
import cl.porticoschile.network.RoutingException
import cl.porticoschile.network.RoutingService
import cl.porticoschile.trip.PlannedTrip
import cl.porticoschile.ui.ChargeRow
import cl.porticoschile.ui.RouteOption
import cl.porticoschile.ui.TripCalculator
import cl.porticoschile.ui.Warnings
import cl.porticoschile.ui.plusDistinct
import cl.porticoschile.ui.rememberTripStarter
import cl.porticoschile.ui.route.DepartureChip
import cl.porticoschile.ui.route.RouteChips
import cl.porticoschile.ui.route.RouteMenu
import cl.porticoschile.ui.route.StopsLine
import cl.porticoschile.ui.route.TotalCost
import cl.porticoschile.ui.theme.PorticosTheme
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDateTime
import kotlin.math.roundToInt

/** Hoja que aparece sobre Google Maps al compartir un lugar o una ruta. */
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
    /** [searching]: el servidor de las demás rutas aún no responde. */
    data class Ready(val trip: SharedTrip, val options: List<RouteOption>, val searching: Boolean) : Share
}

/** Cuánto se espera al servidor de las demás rutas antes de mostrar las que ya hay. */
private const val MORE_ROUTES_MS = 5_000L

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShareSheet(text: String, onClose: () -> Unit) {
    val context = LocalContext.current
    var state by remember { mutableStateOf<Share>(Share.Loading) }
    // Se guarda por su largo: al girar la pantalla las rutas llegan de nuevo, y no siempre todas a la vez
    var chosen by rememberSaveable { mutableStateOf<Double?>(null) }
    var departure by rememberSaveable { mutableStateOf<LocalDateTime?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val startTrip = rememberTripStarter()
    suspend fun priced(routes: List<Pair<Route, Boolean>>): List<RouteOption> {
        while (true) {
            val at = departure
            val vehicle = UserPreferences.get(context).vehicle.value
            val options = withContext(Dispatchers.Default) { routes.map { (r, free) -> TripCalculator.price(context, r, vehicle, free, at) } }
            if (at == departure) return options
        }
    }
    fun show(trip: SharedTrip, options: List<RouteOption>, searching: Boolean) {
        state = Share.Ready(trip, options, searching)
        if (chosen != null) return
        // Un lugar no trae camino: vale la primera. De unas indicaciones no sabemos cuál, salvo que se pidiera sin peajes o haya una sola
        val known = when {
            !trip.directions || !searching && options.size == 1 -> options.first()
            trip.avoidTolls -> options.firstOrNull { it.isTollFree }
            else -> null
        }
        chosen = known?.route?.meters
    }
    LaunchedEffect(text, attempt) {
        var more: Deferred<List<Pair<Route, Boolean>>>? = null
        try {
            val (trip, points) = context.read(text)
            more = if (trip.directions) async { TripCalculator.more(points) } else null
            val first = RoutingService.fetchRoutes(points).map { it to false }
            val soon = more?.let { withTimeoutOrNull(MORE_ROUTES_MS) { it.await() } }
            val options = priced(first).plusDistinct(priced(soon.orEmpty()))
            show(trip, options, searching = more != null && soon == null)
            if (more == null || soon != null) return@LaunchedEffect
            val late = priced(more.await())
            (state as? Share.Ready)?.let { show(trip, it.options.plusDistinct(late), searching = false) }
        } catch (e: RoutingException) {
            more?.cancel()
            state = Share.Failed(e.message!!)
        }
    }
    // Cambiar la hora no vuelve a consultar al servidor de rutas
    fun leaveAt(at: LocalDateTime?) {
        departure = at
        scope.launch {
            do { // pueden llegar más rutas mientras se recalcula
                val shown = state as? Share.Ready ?: return@launch
                val options = priced(shown.options.map { it.route to it.avoidsTolls })
                val done = state === shown
                if (done) state = shown.copy(options = options)
            } while (!done)
        }
    }
    ModalBottomSheet(onClose) {
        when (val s = state) {
            Share.Loading -> Column(
                Modifier.fillMaxWidth().padding(48.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator()
                Text("Calculando los peajes de la ruta")
            }
            is Share.Failed -> Column(Modifier.fillMaxWidth().padding(24.dp), Arrangement.spacedBy(16.dp)) {
                Text(s.message, style = MaterialTheme.typography.bodyLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ state = Share.Loading; attempt++ }) { Text("Reintentar") }
                    TextButton(onClose) { Text("Cerrar") }
                }
            }
            is Share.Ready -> {
                val trip = s.trip
                val option = s.options.firstOrNull { it.route.meters == chosen }
                LazyColumn(contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
                    item {
                        Text("Desde ${trip.origin?.name ?: "tu ubicación"} hasta ${trip.destination.name}", style = MaterialTheme.typography.titleMedium)
                        StopsLine(trip.stops)
                        if (trip.directions && (s.options.size > 1 || s.searching)) {
                            RouteMenu(s.options, option, s.searching, { chosen = it?.route?.meters }, Modifier.padding(top = 12.dp))
                        } else if (trip.directions) {
                            Note("Es la única ruta que encontré. Revisa que en Maps también sean unos ${s.options[0].km.roundToInt()} km.")
                        } else if (s.options.size > 1) RouteChips(s.options, s.options.indexOf(option)) { chosen = s.options[it].route.meters }
                        if (trip.avoidTolls && !s.searching && s.options.none { it.isTollFree }) Note("En Maps pediste evitar peajes, pero no encontré una ruta así.")
                        DepartureChip(departure, ::leaveAt)
                        if (option != null) TotalCost(option, Modifier.padding(top = 8.dp))
                        Row(Modifier.padding(vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
                            Button({
                                // Sin ruta elegida cuenta en vivo, y olvida la que siguiera una burbuja ya abierta
                                if (option != null) option.follow(trip.destination.name) else PlannedTrip.route = null
                                startTrip(option?.gantryIds ?: LongArray(0), emptyList())
                            }) { Text("Iniciar burbuja") }
                            if (option != null) TextButton({
                                context.startActivity(SharedTripIntent.create(context, trip, option.route.meters, departure))
                                onClose()
                            }) { Text("Ver en el mapa") }
                        }
                        if (option != null) Warnings(option.cost)
                    }
                    if (option != null) items(option.cost.charges) { ChargeRow(it); HorizontalDivider() }
                }
            }
        }
    }
}

@Composable
private fun Note(text: String) = Text(
    text, Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
)

/** El viaje compartido y los puntos por los que pasa. */
private suspend fun Context.read(text: String): Pair<SharedTrip, List<LatLon>> {
    val near = lastLocation()
    val trip = GoogleMapsUrlParser.parseSharedText(text, near?.latitude, near?.longitude)
        ?: throw RoutingException("No pude reconocer la ruta o el lugar compartido.")
    val from = trip.origin?.point ?: currentLocation()?.let { LatLon(it.latitude, it.longitude) }
        ?: throw RoutingException("No tengo tu ubicación. Abre Pórticos Chile, da el permiso y activa el GPS.")
    return trip to listOf(from) + trip.stops.map { it.point } + trip.destination.point
}
