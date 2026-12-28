package cl.porticoschile.ui.map

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cl.porticoschile.data.Place
import cl.porticoschile.location.hasLocationPermission
import cl.porticoschile.overlay.TollOverlayService
import cl.porticoschile.trip.TripMonitor
import cl.porticoschile.ui.MainViewModel
import cl.porticoschile.ui.theme.isDark
import cl.porticoschile.ui.gantries.GantryDetail
import cl.porticoschile.ui.rememberTripStarter
import cl.porticoschile.ui.route.RouteSheet

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapScreen(vm: MainViewModel, onSettings: () -> Unit) {
    val context = LocalContext.current
    val state by vm.map.collectAsStateWithLifecycle()
    val catalog by vm.catalog.collectAsStateWithLifecycle()
    val trip by TripMonitor.current.collectAsStateWithLifecycle()
    var granted by remember { mutableStateOf(context.hasLocationPermission()) }
    var recenter by remember { mutableIntStateOf(0) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted = context.hasLocationPermission() }
    fun askLocation() = ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    LaunchedEffect(Unit) { if (!granted) askLocation() }
    LifecycleResumeEffect(Unit) { // también se concede desde la burbuja o desde Ajustes
        granted = context.hasLocationPermission()
        onPauseOrDispose {}
    }
    val startTrip = rememberTripStarter()

    // Los íconos de la barra de estado van sobre el mapa, que puede ser claro con la app en oscuro
    val mapDark = vm.prefs.mapTheme.collectAsStateWithLifecycle().value.isDark()
    val appDark = isSystemInDarkTheme()
    val searching = vm.search.collectAsStateWithLifecycle().value.open
    val view = LocalView.current
    DisposableEffect(mapDark, appDark, searching) {
        val bars = (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view) }
        bars?.isAppearanceLightStatusBars = !(if (searching) appDark else mapDark)
        onDispose { bars?.isAppearanceLightStatusBars = !appDark }
    }

    val hasSheet = state.destination != null
    BackHandler(hasSheet) { vm.clearRoute() }
    val peek = when {
        !hasSheet -> 0.dp
        state.options.size > 1 -> 324.dp // con las rutas para elegir a la vista
        else -> 272.dp
    }

    BottomSheetScaffold(
        sheetPeekHeight = peek,
        sheetContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        sheetDragHandle = { if (hasSheet) BottomSheetDefaults.DragHandle() },
        sheetContent = { if (hasSheet) RouteSheet(vm, state, onStart = { links -> state.option?.follow(state.destination?.name ?: "tu destino"); startTrip(state.option?.gantryIds, links) }) },
    ) {
        Box(Modifier.fillMaxSize()) {
            TollMap(
                gantries = catalog?.gantries.orEmpty(),
                dark = mapDark,
                option = state.option,
                others = remember(state.options, state.selected) { state.options - setOfNotNull(state.option) },
                locationGranted = granted,
                recenter = recenter,
                bottomInset = peek,
                onLongPress = { lat, lon -> vm.goTo(Place("Punto en el mapa", "%.4f, %.4f".format(java.util.Locale.US, lat, lon), lat, lon)) },
                onGantry = vm::showGantry,
                onRoute = { vm.select(state.options.indexOf(it)) },
                modifier = Modifier.fillMaxSize(),
            )
            PlaceSearch(vm, onSettings, Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding())
            Column(
                Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = peek + 16.dp),
                horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FloatingActionButton(
                    onClick = { if (granted) recenter++ else askLocation() },
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.primary,
                ) { Icon(Icons.Default.MyLocation, "Centrar en mi ubicación") }
                if (trip.running) ExtendedFloatingActionButton(
                    text = { Text("Detener burbuja") }, icon = { Icon(Icons.Default.Stop, null) }, onClick = { TollOverlayService.stop(context) },
                ) else if (!hasSheet) ExtendedFloatingActionButton(
                    text = { Text("Iniciar burbuja") }, icon = { Icon(Icons.Default.PlayArrow, null) }, onClick = { startTrip(null, emptyList()) },
                )
            }
        }
    }

    val c = catalog
    state.gantry?.let { g ->
        if (c != null) ModalBottomSheet(onDismissRequest = { vm.showGantry(null) }) { GantryDetail(c, g, vm.prefs.vehicle.collectAsStateWithLifecycle().value) }
    }
}
