package cl.porticoschile.car

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Pane
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.lifecycleScope
import cl.porticoschile.core.LatLon
import cl.porticoschile.data.CHILE
import cl.porticoschile.data.Favorite
import cl.porticoschile.data.Place
import cl.porticoschile.data.UserPreferences
import cl.porticoschile.data.charges
import cl.porticoschile.data.clp
import cl.porticoschile.location.currentLocation
import cl.porticoschile.network.RoutingException
import cl.porticoschile.overlay.TollOverlayService
import cl.porticoschile.trip.TripMonitor
import cl.porticoschile.ui.RouteOption
import cl.porticoschile.ui.TripCalculator
import cl.porticoschile.ui.route.duration
import cl.porticoschile.ui.warnings
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.YearMonth

class PorticosCarAppService : CarAppService() {
    override fun createHostValidator(): HostValidator =
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        else HostValidator.Builder(applicationContext).addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample).build()

    override fun onCreateSession() = object : Session() {
        override fun onCreateScreen(intent: Intent): Screen = TripScreen(carContext)
    }
}

private fun CarContext.startTrip(expected: LongArray? = null) {
    if (!TollOverlayService.start(this, expected)) {
        CarToast.makeText(this, "Abre Pórticos Chile en el teléfono para iniciar la detección", CarToast.LENGTH_LONG).show()
    }
}

/** Usa ListTemplate: un Pane no admite filas con acción y lanzaba una excepción con favoritos guardados. */
private class TripScreen(carContext: CarContext) : Screen(carContext) {
    private val prefs = UserPreferences.get(carContext)

    init {
        lifecycleScope.launch {
            TripMonitor.current.map { it.running to it.cost.total }.distinctUntilChanged().collect { invalidate() }
        }
    }

    override fun onGetTemplate(): Template {
        val trip = TripMonitor.current.value
        val month = YearMonth.now(CHILE)
        val list = ItemList.Builder()
            .addItem(
                Row.Builder().setTitle("${clp(trip.cost.total)} en este viaje")
                    .addText(if (trip.running) charges(trip.cost.charges.size) else "Detección detenida").build(),
            )
            .addItem(Row.Builder().setTitle("${clp(prefs.expenses.value.filter { it.month == month }.sumOf { it.amount })} este mes").build())
        Favorite.entries.forEach { f ->
            prefs.favorites.value[f]?.let { place ->
                list.addItem(
                    Row.Builder().setTitle("Peajes a ${f.label.lowercase()}").addText(place.name).setBrowsable(true)
                        .setOnClickListener { screenManager.push(RouteScreen(carContext, place)) }.build(),
                )
            }
        }
        val toggle = Action.Builder().setTitle(if (trip.running) "Detener" else "Iniciar").setOnClickListener {
            if (trip.running) TollOverlayService.stop(carContext) else carContext.startTrip()
        }.build()
        return ListTemplate.Builder().setTitle("Pórticos Chile").setHeaderAction(Action.APP_ICON)
            .setSingleList(list.build()).setActionStrip(ActionStrip.Builder().addAction(toggle).build()).build()
    }
}

private class RouteScreen(carContext: CarContext, private val to: Place) : Screen(carContext) {
    private var option: RouteOption? = null
    private var error: String? = null

    init {
        lifecycleScope.launch {
            val from = carContext.currentLocation()
            if (from == null) error = "No tengo tu ubicación"
            else try {
                option = TripCalculator.routes(carContext, listOf(LatLon(from.latitude, from.longitude), to.point), UserPreferences.get(carContext).vehicle.value).first()
            } catch (e: RoutingException) {
                error = e.message
            }
            invalidate()
        }
    }

    override fun onGetTemplate(): Template {
        val pane = Pane.Builder()
        val o = option
        when {
            o != null -> {
                pane.addRow(Row.Builder().setTitle("${clp(o.cost.total)} en peajes").addText(charges(o.cost.charges.size)).build())
                pane.addRow(Row.Builder().setTitle("${duration(o.minutes)}, ${o.km.toInt()} km").addText("${clp(o.fuel)} en combustible").build())
                o.cost.warnings().firstOrNull()?.let { pane.addRow(Row.Builder().setTitle(it).build()) }
                pane.addAction(
                    Action.Builder().setTitle("Navegar").setOnClickListener {
                        o.follow(to.name)
                        carContext.startTrip(o.gantryIds)
                        carContext.startCarApp(Intent(CarContext.ACTION_NAVIGATE, Uri.parse("geo:${to.lat},${to.lon}")))
                    }.build(),
                )
            }
            error != null -> pane.addRow(Row.Builder().setTitle(error!!).build())
            else -> pane.setLoading(true)
        }
        return PaneTemplate.Builder(pane.build()).setTitle(to.name).setHeaderAction(Action.BACK).build()
    }
}
