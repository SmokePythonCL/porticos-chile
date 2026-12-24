package cl.porticoschile.ui.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.security.advancedprotection.AdvancedProtectionManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import cl.porticoschile.capture.MapsCaptureService
import cl.porticoschile.capture.NavigationListener
import cl.porticoschile.location.hasLocationPermission

/** Con la Protección avanzada, Android 17 reserva la accesibilidad para herramientas verificadas. */
private fun accessibilityBlocked(context: Context): Boolean =
    Build.VERSION.SDK_INT >= 37 && context.getSystemService(AdvancedProtectionManager::class.java)?.isAdvancedProtectionEnabled == true

/** Las dos formas de abrir la burbuja desde Google Maps. Android obliga a activarlas en sus propios ajustes. */
@Composable
fun CaptureSetting() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(MapsCaptureService.isEnabled(context)) }
    var location by remember { mutableStateOf(context.hasLocationPermission()) }
    var overlay by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var trips by remember { mutableStateOf(NavigationListener.isEnabled(context)) }
    var blocked by remember { mutableStateOf(accessibilityBlocked(context)) }
    var explainTrips by rememberSaveable { mutableStateOf(false) }
    var explain by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) { // se vuelve desde los ajustes de Android
        enabled = MapsCaptureService.isEnabled(context)
        trips = NavigationListener.isEnabled(context)
        blocked = accessibilityBlocked(context)
        location = context.hasLocationPermission()
        overlay = Settings.canDrawOverlays(context)
        onPauseOrDispose {}
    }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { location = context.hasLocationPermission() }

    ListItem(
        headlineContent = { Text("Abrir la burbuja al iniciar un viaje") },
        supportingContent = { Text("Cuenta los pórticos desde que tocas Iniciar en Google Maps") },
        trailingContent = { Switch(trips, null) },
        modifier = Modifier.toggleable(trips, role = Role.Switch) { if (trips) context.openTripAccess() else explainTrips = true },
    )
    ListItem(
        headlineContent = { Text("Mostrar el precio al pedir indicaciones") },
        supportingContent = {
            Text(
                if (blocked) "No disponible: la Protección avanzada de tu teléfono no permite este acceso. Para ver el precio antes de salir, comparte el lugar desde Google Maps"
                else "La burbuja se abre sola con el total cuando buscas una ruta en auto",
            )
        },
        trailingContent = { Switch(enabled, null, enabled = !blocked) },
        modifier = Modifier.toggleable(enabled, enabled = !blocked, role = Role.Switch) {
            if (enabled) context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) else explain = true
        },
    )
    if ((enabled || trips) && !location) Missing("Falta el permiso de ubicación precisa") {
        askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }
    if ((enabled || trips) && !overlay) Missing("Falta el permiso para mostrarse sobre otras apps") {
        context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
    }

    if (explainTrips) AlertDialog(
        onDismissRequest = { explainTrips = false },
        title = { Text("Saber cuándo inicias un viaje") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                Text("Google Maps muestra una notificación mientras navega. Con acceso a notificaciones, la app la detecta y abre la burbuja.")
                Text("Android también le entrega avisos de otras apps, como correo o bancos. La app los descarta sin leer su contenido, y no guarda ni envía ninguno. Las conversaciones y las notificaciones silenciosas quedan bloqueadas.")
                Text("En la pantalla siguiente activa el acceso y revisa que Notificaciones esté marcado.")
                Text("Si Android dice que el ajuste está restringido, abre la información de la app, toca el menú de tres puntos y elige Permitir ajustes restringidos.")
            }
        },
        confirmButton = { TextButton({ explainTrips = false; context.openTripAccess() }) { Text("Continuar") } },
        dismissButton = { TextButton({ explainTrips = false }) { Text("Ahora no") } },
    )

    if (explain) AlertDialog(
        onDismissRequest = { explain = false },
        title = { Text("Leer la ruta de Google Maps") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                Text("Usa un permiso de accesibilidad para leer el destino y la distancia en la pantalla de indicaciones.")
                Text("Solo ve Google Maps, no otras apps, y no guarda lo que lee. El destino se envía al buscador de OpenStreetMap para ubicarlo.")
                Text("En la pantalla siguiente elige Peajes en Google Maps y actívalo.")
                Text("Si Android dice que el ajuste está restringido, abre la información de la app, toca el menú de tres puntos y elige Permitir ajustes restringidos.")
            }
        },
        confirmButton = {
            TextButton({ explain = false; context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) { Text("Continuar") }
        },
        dismissButton = { TextButton({ explain = false }) { Text("Ahora no") } },
    )
}

private fun Context.openTripAccess() = startActivity(
    if (Build.VERSION.SDK_INT >= 30) {
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, NavigationListener.component(this).flattenToString())
    } else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
)

@Composable
private fun Missing(text: String, onFix: () -> Unit) =
    ListItem(headlineContent = { Text(text) }, trailingContent = { TextButton(onFix) { Text("Permitir") } })
