package cl.porticoschile.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cl.porticoschile.core.Catalog
import cl.porticoschile.core.Gantry
import cl.porticoschile.core.LatLon
import cl.porticoschile.data.Favorite
import cl.porticoschile.data.Place
import cl.porticoschile.data.TollCatalog
import cl.porticoschile.data.UserPreferences
import cl.porticoschile.data.VehicleConfig
import cl.porticoschile.location.currentLocation
import cl.porticoschile.location.lastLocation
import cl.porticoschile.network.Route
import cl.porticoschile.network.RoutingException
import cl.porticoschile.network.RoutingService
import cl.porticoschile.sharing.SharedTrip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import kotlin.math.abs

enum class SearchTarget { DESTINATION, ORIGIN }

data class SearchState(
    val open: Boolean = false,
    val target: SearchTarget = SearchTarget.DESTINATION,
    val query: String = "",
    val loading: Boolean = false,
    val searched: Boolean = false,
    val results: List<Place> = emptyList(),
)

data class MapState(
    /** null: la ubicación del teléfono. */
    val origin: Place? = null,
    val destination: Place? = null,
    val stops: List<Place> = emptyList(),
    /** null: ahora. */
    val departure: LocalDateTime? = null,
    val loading: Boolean = false,
    val error: String? = null,
    val options: List<RouteOption> = emptyList(),
    val selected: Int = 0,
    val gantry: Gantry? = null,
) {
    val option: RouteOption? get() = options.getOrNull(selected)
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val prefs = UserPreferences.get(app)

    private val _catalog = MutableStateFlow<Catalog?>(null)
    val catalog: StateFlow<Catalog?> = _catalog

    private val _map = MutableStateFlow(MapState())
    val map: StateFlow<MapState> = _map

    private val _search = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = _search

    private var searchJob: Job? = null
    private var routeJob: Job? = null
    private var priceJob: Job? = null

    init {
        viewModelScope.launch { _catalog.value = withContext(Dispatchers.IO) { TollCatalog.get(app) } }
    }

    fun openSearch(target: SearchTarget) {
        _search.value = SearchState(open = true, target = target)
    }

    fun closeSearch() {
        searchJob?.cancel()
        _search.value = SearchState()
    }

    fun onQuery(text: String) {
        _search.update { it.copy(query = text, searched = false) }
        searchJob?.cancel()
        if (text.trim().length < 3) {
            _search.update { it.copy(results = emptyList(), loading = false) }
            return
        }
        searchJob = viewModelScope.launch {
            delay(700) // Nominatim pide máximo una consulta por segundo
            _search.update { it.copy(loading = true) }
            val near = getApplication<Application>().lastLocation()
            val found = RoutingService.searchAddress(text, near?.latitude, near?.longitude)
            _search.update { s -> s.copy(loading = false, searched = true, results = found.map { Place(it.name, it.details, it.latitude, it.longitude) }) }
        }
    }

    fun pick(place: Place?) {
        val target = _search.value.target
        closeSearch()
        if (target == SearchTarget.ORIGIN) _map.update { it.copy(origin = place) } else _map.update { it.copy(destination = place, stops = emptyList()) }
        calculate()
    }

    fun goTo(place: Place) {
        _map.update { it.copy(destination = place, stops = emptyList(), gantry = null) }
        calculate()
    }

    /** Abre un viaje completo, como el que llega desde Google Maps. */
    fun open(trip: SharedTrip, routeMeters: Double, departure: LocalDateTime?) {
        _map.value = MapState(origin = trip.origin, destination = trip.destination, stops = trip.stops, departure = departure)
        calculate(routeMeters)
    }

    fun setDeparture(at: LocalDateTime?) {
        _map.update { it.copy(departure = at) }
        reprice()
    }

    fun calculate() = calculate(chosen = null)

    /** [chosen]: largo de la ruta ya elegida, que se vuelve a marcar cuando aparezca. */
    private fun calculate(chosen: Double?) {
        val app = getApplication<Application>()
        val state = _map.value
        val to = state.destination ?: return
        routeJob?.cancel()
        priceJob?.cancel()
        _map.update { it.copy(loading = true, error = null, options = emptyList(), selected = 0) }
        routeJob = viewModelScope.launch {
            val from = state.origin?.point ?: app.currentLocation()?.let { LatLon(it.latitude, it.longitude) }
            if (from == null) {
                _map.update { it.copy(loading = false, error = "No tengo tu ubicación. Activa el GPS o elige un punto de partida.") }
                return@launch
            }
            val points = listOf(from) + state.stops.map { it.point } + to.point
            try {
                val options = priced(RoutingService.fetchRoutes(points).map { it to false })
                _map.update { it.copy(loading = false, options = options, selected = options.indexOfRoute(chosen).coerceAtLeast(0)) }
                val missing = chosen.takeIf { options.indexOfRoute(chosen) < 0 }
                if (missing != null || options.any { it.cost.charges.isNotEmpty() }) addMore(points, missing)
            } catch (e: RoutingException) {
                _map.update { it.copy(loading = false, error = e.message) }
            }
        }
    }

    /** Se agregan al final para no mover la opción que la persona ya está mirando, salvo que sea la que había elegido. */
    private suspend fun addMore(points: List<LatLon>, chosen: Double?) {
        val more = priced(TripCalculator.more(points))
        _map.update { s ->
            val options = s.options.plusDistinct(more)
            s.copy(options = options, selected = options.indexOfRoute(chosen).takeIf { it >= 0 } ?: s.selected)
        }
    }

    private fun List<RouteOption>.indexOfRoute(meters: Double?) = if (meters == null) -1 else indexOfFirst { abs(it.route.meters - meters) < 50 }

    /** Precios con el vehículo y la salida vigentes: ambos pueden cambiar mientras se calcula. El segundo valor: evita peajes. */
    private suspend fun priced(routes: List<Pair<Route, Boolean>>): List<RouteOption> {
        while (true) {
            val vehicle = prefs.vehicle.value
            val departure = _map.value.departure
            val options = withContext(Dispatchers.Default) { routes.map { (r, free) -> TripCalculator.price(getApplication(), r, vehicle, free, departure) } }
            if (vehicle == prefs.vehicle.value && departure == _map.value.departure) return options
        }
    }

    fun select(index: Int) = _map.update { it.copy(selected = index) }

    fun clearRoute() {
        routeJob?.cancel()
        priceJob?.cancel()
        _map.value = MapState()
    }

    fun showGantry(id: Long?) = _map.update { it.copy(gantry = id?.let { i -> _catalog.value?.gantryByNode?.get(i) }) }

    fun saveFavorite(kind: Favorite) {
        _map.value.destination?.let { prefs.saveFavorite(kind, it) }
    }

    fun saveVehicle(config: VehicleConfig) {
        prefs.saveVehicle(config)
        reprice()
    }

    private fun reprice() {
        priceJob?.cancel()
        priceJob = viewModelScope.launch {
            do { // la ruta sin peajes puede llegar mientras se recalcula
                val shown = _map.value.options
                val options = priced(shown.map { it.route to it.avoidsTolls })
                val done = _map.value.options === shown
                if (done) _map.update { it.copy(options = options) }
            } while (!done)
        }
    }
}
