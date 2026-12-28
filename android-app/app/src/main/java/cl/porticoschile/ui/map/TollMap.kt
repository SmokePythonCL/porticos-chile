package cl.porticoschile.ui.map

import android.content.Context
import android.graphics.RectF
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import cl.porticoschile.core.Gantry
import cl.porticoschile.location.hasLocationPermission
import cl.porticoschile.ui.RouteOption
import cl.porticoschile.ui.theme.porticosColors
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

private const val ROUTE = "route"
private const val OTHERS = "other-routes"
private const val GANTRIES = "gantries"
private const val ON_ROUTE = "route-gantries"
private val SANTIAGO = LatLng(-33.4429, -70.6539)

/** Última cámara: sobrevive al cambiar de pestaña, cuando el MapView se destruye. */
private var lastCamera: CameraPosition? = null

@Composable
fun TollMap(
    gantries: List<Gantry>,
    dark: Boolean,
    option: RouteOption?,
    others: List<RouteOption>,
    locationGranted: Boolean,
    recenter: Int,
    bottomInset: Dp,
    onLongPress: (Double, Double) -> Unit,
    onGantry: (Long) -> Unit,
    onRoute: (RouteOption) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val colors = porticosColors(dark) // según el mapa, no según la app: deben contrastar con él
    val primary = colors.primary.toArgb()
    val casing = colors.surface.toArgb()
    val marker = colors.tertiary.toArgb()
    val faded = colors.outline.toArgb()
    val longPress by rememberUpdatedState(onLongPress)
    val tapGantry by rememberUpdatedState(onGantry)
    val otherRoutes by rememberUpdatedState(others)
    val tapRoute by rememberUpdatedState(onRoute)
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var disposed by remember { mutableStateOf(false) }
    val view = remember {
        // TextureView: el SurfaceView de MapLibre puede bloquear el hilo principal al cambiar de tamaño en Compose
        MapView(context, MapLibreMapOptions.createFromAttributes(context).textureMode(true)).apply { onCreate(null) }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, view) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            disposed = true
            lifecycle.removeObserver(observer)
            lastCamera = map?.cameraPosition
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onPause()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) view.onStop()
            view.onDestroy()
        }
    }

    AndroidView(
        factory = {
            view.also { v ->
                v.getMapAsync { m ->
                    if (disposed) return@getMapAsync // se cambió de pestaña antes de que cargara
                    m.cameraPosition = lastCamera ?: CameraPosition.Builder().target(SANTIAGO).zoom(10.5).build()
                    m.uiSettings.isCompassEnabled = false
                    m.addOnMapLongClickListener { p -> longPress(p.latitude, p.longitude); true }
                    m.addOnMapClickListener { p ->
                        val c = m.projection.toScreenLocation(p)
                        val r = 24 * v.resources.displayMetrics.density
                        val area = RectF(c.x - r, c.y - r, c.x + r, c.y + r)
                        val gantry = m.queryRenderedFeatures(area, ON_ROUTE, GANTRIES).firstOrNull()?.getStringProperty("id")?.toLongOrNull()
                        val route = m.queryRenderedFeatures(area, OTHERS).firstOrNull()?.getNumberProperty("index")?.toInt()?.let(otherRoutes::getOrNull)
                        // Con varias rutas, los pórticos que no son de la elegida estorban para tocar una línea
                        if (route != null && m.queryRenderedFeatures(area, ON_ROUTE, ROUTE).isEmpty()) tapRoute(route) else gantry?.let(tapGantry)
                        route != null || gantry != null
                    }
                    map = m
                }
            }
        },
        modifier = modifier.semantics { contentDescription = "Mapa. Mantén presionado un punto para calcular los peajes hasta ahí." },
    )

    LaunchedEffect(map, dark) {
        val url = "https://tiles.openfreemap.org/styles/" + if (dark) "dark" else "liberty"
        map?.setStyle(Style.Builder().fromUri(url)) { if (!disposed) style = it }
    }

    LaunchedEffect(style, gantries, option, others, primary) {
        val s = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        draw(s, gantries, option, others, primary, casing, marker, faded)
    }

    LaunchedEffect(map, option?.route) { // no al cambiar la hoja de alto: movería el mapa que se está mirando
        val path = option?.route?.track?.path ?: return@LaunchedEffect
        if (path.distinct().size < 2) return@LaunchedEffect // origen y destino iguales: no hay área que encuadrar
        val bounds = LatLngBounds.Builder().apply { path.forEach { include(LatLng(it.lat, it.lon)) } }.build()
        val (side, top, bottom) = with(density) { Triple(40.dp.roundToPx(), 120.dp.roundToPx(), (bottomInset + 32.dp).roundToPx()) }
        map?.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, side, top, side, bottom), 600)
    }

    LaunchedEffect(style, locationGranted) {
        val m = map ?: return@LaunchedEffect
        val s = style?.takeIf { it.isFullyLoaded } ?: return@LaunchedEffect
        if (locationGranted) showLocation(context, m, s, center = option == null) // con ruta, manda su encuadre
    }

    LaunchedEffect(map, recenter) {
        val m = map ?: return@LaunchedEffect
        if (recenter == 0 || !m.locationComponent.isLocationComponentActivated) return@LaunchedEffect
        m.locationComponent.lastKnownLocation?.let {
            m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(it.latitude, it.longitude), 14.5), 600)
        }
    }
}

private fun draw(style: Style, gantries: List<Gantry>, option: RouteOption?, others: List<RouteOption>, primary: Int, casing: Int, marker: Int, faded: Int) {
    listOf(ON_ROUTE, GANTRIES, ROUTE, "$ROUTE-casing", OTHERS).forEach(style::removeLayer)
    listOf(ON_ROUTE, GANTRIES, ROUTE, OTHERS).forEach(style::removeSource)

    fun points(list: List<Gantry>) = FeatureCollection.fromFeatures(
        list.map { g -> Feature.fromGeometry(Point.fromLngLat(g.lon, g.lat)).apply { addStringProperty("id", g.id.toString()) } },
    )
    fun line(o: RouteOption) = LineString.fromLngLats(o.route.track.path.map { Point.fromLngLat(it.lon, it.lat) })
    if (option != null) {
        style.addSource(GeoJsonSource(OTHERS, FeatureCollection.fromFeatures(others.mapIndexed { i, o -> Feature.fromGeometry(line(o)).apply { addNumberProperty("index", i) } })))
        style.addLayer(
            LineLayer(OTHERS, OTHERS).withProperties(
                PropertyFactory.lineColor(faded), PropertyFactory.lineWidth(5f), PropertyFactory.lineOpacity(0.7f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )
        style.addSource(GeoJsonSource(ROUTE, line(option)))
        for ((id, color, width) in listOf(Triple("$ROUTE-casing", casing, 9f), Triple(ROUTE, primary, 6f))) {
            style.addLayer(
                LineLayer(id, ROUTE).withProperties(
                    PropertyFactory.lineColor(color), PropertyFactory.lineWidth(width),
                    PropertyFactory.lineCap(Property.LINE_CAP_ROUND), PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
                ),
            )
        }
    }
    style.addSource(GeoJsonSource(GANTRIES, points(gantries)))
    style.addLayer(
        CircleLayer(GANTRIES, GANTRIES).withProperties(
            PropertyFactory.circleRadius(5f), PropertyFactory.circleColor(marker),
            PropertyFactory.circleOpacity(if (option == null) 0.9f else 0.35f),
            PropertyFactory.circleStrokeWidth(1.5f), PropertyFactory.circleStrokeColor(casing),
        ).apply { minZoom = 9f },
    )
    if (option != null) {
        style.addSource(GeoJsonSource(ON_ROUTE, points(option.cost.charges.flatMap { c -> c.passes.map { it.gantry } })))
        style.addLayer(
            CircleLayer(ON_ROUTE, ON_ROUTE).withProperties(
                PropertyFactory.circleRadius(7f), PropertyFactory.circleColor(casing),
                PropertyFactory.circleStrokeWidth(3.5f), PropertyFactory.circleStrokeColor(primary),
            ),
        )
    }
}

@Suppress("MissingPermission")
private fun showLocation(context: Context, map: MapLibreMap, style: Style, center: Boolean) {
    if (!context.hasLocationPermission()) return
    val c = map.locationComponent
    val first = center && !c.isLocationComponentActivated && lastCamera == null
    c.activateLocationComponent(LocationComponentActivationOptions.builder(context, style).useDefaultLocationEngine(true).build())
    c.isLocationComponentEnabled = true
    c.renderMode = RenderMode.COMPASS
    if (first) c.lastKnownLocation?.let { map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(it.latitude, it.longitude), 12.5)) }
}
