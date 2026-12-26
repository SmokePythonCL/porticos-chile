package cl.porticoschile.capture

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import cl.porticoschile.overlay.TollOverlayService
import cl.porticoschile.trip.TripMonitor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Inicia el viaje con el teléfono bloqueado, como suele ir con Android Auto. Las ventanas flotantes no se ven sobre el bloqueo
 * y sin nada a la vista Android niega el GPS: esta pantalla transparente se muestra un instante y se cierra. No desbloquea el teléfono.
 */
class LockedStartActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            if (TollOverlayService.start(this@LockedStartActivity)) withTimeoutOrNull(3_000) { TripMonitor.current.first { it.running } }
            finish()
        }
    }

    companion object {
        fun isNeeded(context: Context) =
            context.getSystemService(KeyguardManager::class.java).isKeyguardLocked ||
                !context.getSystemService(PowerManager::class.java).isInteractive

        fun open(context: Context) = context.startActivity(
            Intent(context, LockedStartActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
        )
    }
}
