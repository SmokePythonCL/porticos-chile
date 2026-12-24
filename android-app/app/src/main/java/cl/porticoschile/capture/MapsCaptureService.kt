package cl.porticoschile.capture

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cl.porticoschile.core.LatLon
import cl.porticoschile.core.distanceMeters
import cl.porticoschile.data.UserPreferences
import cl.porticoschile.location.currentLocation
import cl.porticoschile.location.hasLocationPermission
import cl.porticoschile.network.Route
import cl.porticoschile.network.RoutingException
import cl.porticoschile.network.RoutingService
import cl.porticoschile.overlay.BubbleSurface
import cl.porticoschile.overlay.OverlayWindow
import cl.porticoschile.overlay.TollOverlayService
import cl.porticoschile.trip.TripMonitor
import cl.porticoschile.ui.TripCalculator
import cl.porticoschile.ui.theme.PorticosTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Cuando pides indicaciones en Google Maps, abre la burbuja con los peajes de esa ruta. Solo recibe eventos de Google Maps
 * (ver res/xml/maps_capture.xml), no guarda lo que lee y se activa a mano en los ajustes de accesibilidad.
 */
class MapsCaptureService : AccessibilityService() {
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var readJob: Job? = null
    private var changed = false
    private var priceJob: Job? = null
    private var closeJob: Job? = null
    private var closeAt = 0L
    private var shown: Directions? = null
    private var routes: Found? = null

    /** Destino cuya burbuja cerró la persona: no se vuelve a abrir mientras siga en esas indicaciones. */
    private var dismissed: String? = null
    private var opened = false
    private var started = false

    private class Found(val destination: String, val routes: List<Route>)

    override fun onServiceConnected() {
        scope.launch {
            var wasRunning = false
            TripMonitor.current.collect {
                if (wasRunning && !it.running) {
                    if (opened) dismissed = shown?.destination
                    opened = false
                    closeJob?.cancel()
                }
                wasRunning = it.running
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED && event.source?.isStart() == true) started = true
        changed = true
        if (readJob?.isActive == true) return // Maps avisa decenas de cambios por segundo: se agrupan
        readJob = scope.launch {
            // Se repite si Maps siguió cambiando durante la lectura, o se perdería justo la pantalla final
            while (changed) {
                delay(400)
                changed = false
                readScreen()
            }
        }
    }

    private suspend fun readScreen() {
        val root = rootInActiveWindow?.takeIf { it.packageName == MAPS } ?: return
        val node = Node(root)
        // Recorrer la pantalla consulta a la otra app elemento por elemento: fuera del hilo principal
        val (screen, directions) = withContext(Dispatchers.Default) { DirectionsReader.screen(node) to DirectionsReader.read(node) }
        onScreen(screen, directions)
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun onScreen(screen: MapsScreen, directions: Directions?) {
        if (screen != MapsScreen.DIRECTIONS) {
            if (shown != null) {
                shown = null
                dismissed = null
            }
            closeIfIdle(if (screen == MapsScreen.HOME) IDLE_HOME_MS else IDLE_OTHER_MS)
            return
        }
        if (directions == null || directions == shown) return
        shown = directions
        started = false
        closeJob?.cancel()
        if (directions.destination == dismissed) return
        // Con cobros ya contados hay un viaje en curso: cambiar el plan lo confundiría
        val trip = TripMonitor.current.value
        if (trip.running && trip.cost.charges.isNotEmpty()) return
        priceJob?.cancel()
        priceJob = scope.launch { price(directions) }
    }

    private suspend fun price(d: Directions) {
        if (!ensureBubble()) return
        if (shown == null) closeIfIdle(IDLE_HOME_MS) // se cerraron las indicaciones mientras se abría
        TripMonitor.state.update { it.copy(planned = null, notice = null, calculating = true) }
        val notice = try {
            follow(d)
        } catch (e: RoutingException) {
            e.message
        } finally {
            TripMonitor.state.update { it.copy(calculating = false) }
        }
        if (notice != null) TripMonitor.state.update { it.copy(notice = "$notice Cuento los pórticos en vivo.") }
    }

    /** Deja la burbuja siguiendo la ruta de Maps. Devuelve por qué no pudo, o null si pudo. */
    private suspend fun follow(d: Directions): String? {
        if (d.stops > 0) return "No calculo el total de rutas con paradas."
        val found = routes?.takeIf { it.destination == d.destination && closestRoute(it.routes.map(Route::meters), d.meters) != null }
            ?: search(d)?.also { routes = it } ?: return "No pude ubicar ${d.destination} con seguridad."
        val route = found.routes[closestRoute(found.routes.map(Route::meters), d.meters)!!]
        val option = withContext(Dispatchers.Default) { TripCalculator.price(this@MapsCaptureService, route, UserPreferences.get(this@MapsCaptureService).vehicle.value) }
        option.follow(d.destination, approximate = !isSameRoute(route.meters, d.meters))
        TollOverlayService.start(this, option.gantryIds)
        return null
    }

    private suspend fun search(d: Directions): Found? {
        val from = currentLocation() ?: return null
        val origin = LatLon(from.latitude, from.longitude)
        return RoutingService.searchAddress(d.destination, from.latitude, from.longitude)
            // En línea recta no puede estar más lejos que por el camino, ni ridículamente cerca
            .filter { distanceMeters(origin, LatLon(it.latitude, it.longitude)) in d.meters * 0.25..d.meters * 1.02 + 300 }
            .take(3)
            .firstNotNullOfOrNull { place ->
                val routes = RoutingService.fetchRoutes(from.latitude, from.longitude, place.latitude, place.longitude)
                Found(d.destination, routes).takeIf { closestRoute(routes.map(Route::meters), d.meters) != null }
            }
    }

    /**
     * Android solo deja usar el GPS a una app en segundo plano si tiene una ventana a la vista. Por eso primero se muestra
     * un aviso y recién entonces se inicia el servicio de la burbuja.
     */
    private suspend fun ensureBubble(): Boolean {
        if (TripMonitor.current.value.running) return true
        if (!hasLocationPermission() || !Settings.canDrawOverlays(this)) return false
        val notice = OverlayWindow(this)
        notice.show { PorticosTheme { BubbleSurface { Text("Calculando peajes", Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) } } }
        return try {
            delay(400) // que alcance a dibujarse
            opened = TollOverlayService.start(this) && withTimeoutOrNull(3_000) { TripMonitor.current.first { it.running } } != null
            if (!opened) Log.w(TAG, "Android no permitió iniciar la burbuja")
            opened
        } finally {
            notice.close()
        }
    }

    /** Se abrió sola y no hubo viaje: se cierra sola. */
    private fun closeIfIdle(after: Long) {
        if (!opened || started) return
        // Al salir de las indicaciones Maps pasa por pantallas intermedias: vale el plazo que venza primero
        val at = SystemClock.elapsedRealtime() + after
        if (closeJob?.isActive == true && closeAt <= at) return
        closeJob?.cancel()
        closeAt = at
        closeJob = scope.launch {
            delay(after)
            val trip = TripMonitor.current.value
            if (opened && !started && shown == null && trip.cost.charges.isEmpty() && trip.metersFromStart < 300) {
                opened = false
                TollOverlayService.stop(this@MapsCaptureService)
            }
        }
    }

    private fun AccessibilityNodeInfo.isStart(): Boolean {
        val bar = generateSequence(this) { it.parent }.take(8).firstOrNull { it.shortId() == DirectionsReader.FOOTER } ?: return false
        val buttons = generateSequence(this) { it.parent }.take(8).takeWhile { it != bar }.lastOrNull() ?: return false
        return bar.getChild(0) == buttons || contentDescription?.toString().orEmpty().let { it == "Start" || it == "Iniciar" }
    }

    private class Node(private val info: AccessibilityNodeInfo) : ScreenNode {
        override val id = info.shortId()
        override val text = info.text?.toString().orEmpty()
        override val description = info.contentDescription?.toString().orEmpty()
        override val selected = info.isSelected
        override val children get() = (0 until info.childCount).asSequence().mapNotNull { info.getChild(it) }.map(::Node)
    }

    companion object {
        private const val TAG = "MapsCapture"
        private const val IDLE_HOME_MS = 20_000L
        private const val IDLE_OTHER_MS = 180_000L
        private const val MAPS = "com.google.android.apps.maps"

        fun isEnabled(context: Context): Boolean {
            val me = ComponentName(context, MapsCaptureService::class.java)
            return Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
                .split(':').any { ComponentName.unflattenFromString(it) == me }
        }
    }
}

private fun AccessibilityNodeInfo.shortId() = viewIdResourceName?.substringAfterLast('/').orEmpty()
