package cl.porticoschile.ui.settings

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import cl.porticoschile.location.hasLocationPermission

/** Interruptor de la captura desde Google Maps. Android obliga a activarla en sus propios ajustes. */
@Composable
fun CaptureSetting() {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(MapsCaptureService.isEnabled(context)) }
    var location by remember { mutableStateOf(context.hasLocationPermission()) }
    var overlay by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var explain by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) { // se vuelve desde los ajustes de Android
        enabled = MapsCaptureService.isEnabled(context)
        location = context.hasLocationPermission()
        overlay = Settings.canDrawOverlays(context)
        onPauseOrDispose {}
    }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { location = context.hasLocationPermission() }

    ListItem(
        headlineContent = { Text("Mostrar peajes al pedir indicaciones") },
        supportingContent = { Text("La burbuja se abre sola con el precio cuando buscas una ruta en auto") },
        trailingContent = { Switch(enabled, null) },
        modifier = Modifier.toggleable(enabled, role = Role.Switch) {
            if (enabled) context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) else explain = true
        },
    )
    if (enabled && !location) Missing("Falta el permiso de ubicación precisa") {
        askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }
    if (enabled && !overlay) Missing("Falta el permiso para mostrarse sobre otras apps") {
        context.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
    }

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

@Composable
private fun Missing(text: String, onFix: () -> Unit) =
    ListItem(headlineContent = { Text(text) }, trailingContent = { TextButton(onFix) { Text("Permitir") } })
