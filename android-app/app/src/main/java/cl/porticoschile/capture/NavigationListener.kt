package cl.porticoschile.capture

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import cl.porticoschile.overlay.TollOverlayService
import cl.porticoschile.trip.TripMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Abre la burbuja cuando Google Maps empieza a navegar. El manifiesto bloquea conversaciones y silenciosas; del resto
 * se mira qué app la envía y, si no es Google Maps, se descarta sin leer su contenido. Sirve también con la Protección avanzada, que impide usar accesibilidad.
 */
class NavigationListener : NotificationListenerService() {
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var closeJob: Job? = null

    /** Notificación del viaje ya atendido. Maps la actualiza a cada momento: si se cierra la burbuja, no debe reaparecer. */
    private var trip: String? = null
    private var opened = false

    /** Falló con el teléfono bloqueado: se intenta otra vez con la primera actualización de Maps que llegue desbloqueado. */
    private var retry = false

    override fun onListenerConnected() {
        activeNotifications?.firstOrNull { it.isNavigation() }?.let(::onNotificationPosted)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!sbn.isNavigation()) return
        if (sbn.key == trip && !(retry && !LockedStartActivity.isNeeded(this))) return
        trip = sbn.key
        closeJob?.cancel()
        open()
    }

    private fun open() {
        val locked = LockedStartActivity.isNeeded(this)
        retry = false
        scope.launch {
            opened = openBubble(this@NavigationListener, "Contando peajes") || opened
            retry = locked && !TripMonitor.current.value.running
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.key != trip) return
        trip = null
        // Terminó el viaje. Con cobros se deja a la vista el resumen; sin ellos no queda nada que mostrar
        closeJob = scope.launch {
            delay(20_000)
            if (opened && TripMonitor.current.value.cost.charges.isEmpty()) TollOverlayService.stop(this@NavigationListener)
            opened = false
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun StatusBarNotification.isNavigation() =
        packageName == GOOGLE_MAPS && isOngoing && notification.category == Notification.CATEGORY_NAVIGATION

    companion object {
        fun component(context: Context) = ComponentName(context, NavigationListener::class.java)
        fun isEnabled(context: Context) = context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)
    }
}
