package cl.porticoschile.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import cl.porticoschile.data.Place
import cl.porticoschile.location.hasLocationPermission
import cl.porticoschile.overlay.TollOverlayService

/**
 * Inicia la burbuja pidiendo en orden los permisos que falten. Recibe los pórticos esperados de la ruta y los
 * enlaces de la app de mapas, que se abre recién al terminar: antes, taparía los diálogos de permisos.
 * Si la persona no da un permiso, la navegación se abre igual, sin burbuja.
 */
@Composable
fun rememberTripStarter(): (LongArray?, List<String>) -> Unit {
    val context = LocalContext.current
    // Android puede recrear la actividad mientras se está en Ajustes
    var pending by rememberSaveable { mutableStateOf<LongArray?>(null) }
    var waiting by rememberSaveable { mutableStateOf(false) }
    var links by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var explain by rememberSaveable { mutableStateOf(false) }

    fun finish(start: Boolean) {
        if (start && waiting && !TollOverlayService.start(context, pending)) {
            Toast.makeText(context, "La burbuja necesita tu ubicación precisa.", Toast.LENGTH_LONG).show()
        }
        pending = null
        waiting = false
        if (links.isNotEmpty()) context.open(links)
        links = arrayListOf()
    }

    fun proceed() {
        if (context.hasLocationPermission() && !Settings.canDrawOverlays(context)) explain = true else finish(start = true)
    }

    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { proceed() }
    val overlay = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        finish(start = Settings.canDrawOverlays(context))
    }

    if (explain) AlertDialog(
        onDismissRequest = { explain = false; finish(start = false) },
        title = { Text("Mostrar sobre otras apps") },
        text = { Text("La burbuja aparece encima de Google Maps. Activa el permiso para Pórticos Chile en la pantalla siguiente.") },
        confirmButton = {
            TextButton({
                explain = false
                overlay.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
            }) { Text("Abrir ajustes") }
        },
        dismissButton = { TextButton({ explain = false; finish(start = false) }) { Text("Ahora no") } },
    )

    return { expected, open ->
        pending = expected
        waiting = true
        links = ArrayList(open)
        val needed = buildList {
            if (!context.hasLocationPermission()) {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
            }
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isEmpty()) proceed() else permissions.launch(needed.toTypedArray())
    }
}

fun googleMapsLinks(to: Place, avoidTolls: Boolean = false, stops: List<Place> = emptyList()) = listOfNotNull(
    // Este enlace parte navegando, pero no admite paradas
    if (stops.isEmpty()) "google.navigation:q=${to.lat},${to.lon}" + (if (avoidTolls) "&avoid=t" else "") else null,
    "https://www.google.com/maps/dir/?api=1&travelmode=driving&destination=${to.lat},${to.lon}" + (if (avoidTolls) "&avoid=tolls" else "") +
        if (stops.isEmpty()) "" else "&waypoints=" + stops.joinToString("%7C") { "${it.lat},${it.lon}" },
)

private fun Context.open(uris: List<String>) {
    for (uri in uris) try {
        return startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: android.content.ActivityNotFoundException) {
        // Sin esa app: se intenta con el enlace web
    }
    Toast.makeText(this, "No hay una app que pueda abrir la ruta.", Toast.LENGTH_LONG).show()
}
