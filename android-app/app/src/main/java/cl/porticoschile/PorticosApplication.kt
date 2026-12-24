package cl.porticoschile

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import cl.porticoschile.overlay.TollOverlayService
import org.maplibre.android.MapLibre

class PorticosApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this) // debe ir antes de crear cualquier MapView
        getSystemService(NotificationManager::class.java).createNotificationChannels(
            listOf(
                NotificationChannel(TollOverlayService.CHANNEL_TRIP, "Viaje en curso", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Total acumulado mientras la burbuja está activa"
                },
                NotificationChannel(TollOverlayService.CHANNEL_CROSSING, "Pórtico cruzado", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Aviso con el monto de cada pórtico, también en Android Auto"
                },
            ),
        )
    }
}
