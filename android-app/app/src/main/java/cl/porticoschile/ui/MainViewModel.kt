package cl.porticoschile.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cl.porticoschile.core.Catalog
import cl.porticoschile.core.Gantry
import cl.porticoschile.data.Favorite
import cl.porticoschile.data.Place
import cl.porticoschile.data.TollCatalog
import cl.porticoschile.data.UserPreferences
import cl.porticoschile.data.VehicleConfig
import cl.porticoschile.location.currentLocation
import cl.porticoschile.location.lastLocation
import cl.porticoschile.network.RoutingException
import cl.porticoschile.network.RoutingService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
        if (target == SearchTarget.ORIGIN) _map.update { it.copy(origin = place) } else _map.update { it.copy(destination = place) }
        calculate()
    }

    fun goTo(place: Place) {
        _map.update { it.copy(destination = place, gantry = null) }
        calculate()
    }

    fun calculate() {
        val app = getApplication<Application>()
        val state = _map.value
        val to = state.destination ?: return
        routeJob?.cancel()
        _map.update { it.copy(loading = true, error = null, options = emptyList(), selected = 0) }
        routeJob = viewModelScope.launch {
            val from = state.origin ?: app.currentLocation()?.let { Place("Mi ubicación", "", it.latitude, it.longitude) }
            if (from == null) {
                _map.update { it.copy(loading = false, error = "No tengo tu ubicación. Activa el GPS o elige un punto de partida.") }
                return@launch
            }
            val used = prefs.vehicle.value
            try {
                val options = TripCalculator.routes(app, from.lat, from.lon, to.lat, to.lon, used)
                // El vehículo pudo cambiar mientras respondía el servidor
                val vehicle = prefs.vehicle.value
                val current = if (vehicle == used) options else withContext(Dispatchers.Default) { options.map { TripCalculator.price(app, it.route, vehicle) } }
                _map.update { it.copy(loading = false, options = current) }
                if (current.any { it.cost.charges.isNotEmpty() }) addTollFree(app, from, to)
            } catch (e: RoutingException) {
                _map.update { it.copy(loading = false, error = e.message) }
            }
        }
    }

    /** Se agrega al final para no mover la opción que la persona ya está mirando. */
    private suspend fun addTollFree(app: Application, from: Place, to: Place) {
        val used = prefs.vehicle.value
        var free = TripCalculator.tollFree(app, from.lat, from.lon, to.lat, to.lon, used) ?: return
        val vehicle = prefs.vehicle.value
        if (vehicle != used) free = withContext(Dispatchers.Default) { TripCalculator.price(app, free.route, vehicle, avoidsTolls = true) }
        _map.update { s -> if (free.cost.total < s.options.minOf { it.cost.total }) s.copy(options = s.options + free) else s }
    }

    fun select(index: Int) = _map.update { it.copy(selected = index) }

    fun clearRoute() {
        routeJob?.cancel()
        _map.update { MapState(origin = it.origin) }
    }

    fun showGantry(id: Long?) = _map.update { it.copy(gantry = id?.let { i -> _catalog.value?.gantryByNode?.get(i) }) }

    fun saveFavorite(kind: Favorite) {
        _map.value.destination?.let { prefs.saveFavorite(kind, it) }
    }

    fun saveVehicle(config: VehicleConfig) {
        prefs.saveVehicle(config)
        val app = getApplication<Application>()
        priceJob?.cancel()
        priceJob = viewModelScope.launch {
            do { // la ruta sin peajes puede llegar mientras se recalcula
                val shown = _map.value.options
                val priced = withContext(Dispatchers.Default) { shown.map { TripCalculator.price(app, it.route, config, it.avoidsTolls) } }
                val done = _map.value.options === shown
                if (done) _map.update { it.copy(options = priced) }
            } while (!done)
        }
    }
}
