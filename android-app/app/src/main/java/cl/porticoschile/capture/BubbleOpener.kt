package cl.porticoschile.capture

import android.content.Context
import android.provider.Settings
import android.util.Log
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cl.porticoschile.location.hasLocationPermission
import cl.porticoschile.overlay.BubbleSurface
import cl.porticoschile.overlay.OverlayWindow
import cl.porticoschile.overlay.TollOverlayService
import cl.porticoschile.trip.TripMonitor
import cl.porticoschile.ui.theme.PorticosTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

const val GOOGLE_MAPS = "com.google.android.apps.maps"

/**
 * Abre la burbuja desde segundo plano. Android solo deja usar el GPS a una app que tiene una ventana a la vista, por eso
 * primero se muestra un aviso y recién entonces se inicia el servicio. Con el teléfono bloqueado el aviso no se vería y se usa
 * [LockedStartActivity]. Devuelve si quedó abierta por esta llamada.
 */
suspend fun openBubble(context: Context, message: String): Boolean {
    if (TripMonitor.current.value.running || !context.hasLocationPermission() || !Settings.canDrawOverlays(context)) return false
    if (LockedStartActivity.isNeeded(context)) {
        LockedStartActivity.open(context)
        return awaitTrip()
    }
    val notice = OverlayWindow(context)
    notice.show { PorticosTheme { BubbleSurface { Text(message, Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) } } }
    return try {
        delay(400) // que alcance a dibujarse
        TollOverlayService.start(context) && awaitTrip()
    } finally {
        notice.close()
    }
}

private suspend fun awaitTrip(): Boolean {
    val running = withTimeoutOrNull(5_000) { TripMonitor.current.first { it.running } } != null
    if (!running) Log.w("BubbleOpener", "Android no permitió iniciar la burbuja")
    return running
}
