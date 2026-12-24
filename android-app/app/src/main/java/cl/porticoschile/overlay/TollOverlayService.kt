package cl.porticoschile.overlay

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import cl.porticoschile.MainActivity
import cl.porticoschile.R
import cl.porticoschile.core.Charge
import cl.porticoschile.core.Fix
import cl.porticoschile.data.CHILE
import cl.porticoschile.data.Expense
import cl.porticoschile.data.TollCatalog
import cl.porticoschile.data.UserPreferences
import cl.porticoschile.data.charges
import cl.porticoschile.data.clp
import cl.porticoschile.data.label
import cl.porticoschile.location.GpsTracker
import cl.porticoschile.location.hasLocationPermission
import cl.porticoschile.trip.PlannedTrip
import cl.porticoschile.trip.TripMonitor
import cl.porticoschile.trip.TripState
import cl.porticoschile.trip.TripTracker
import cl.porticoschile.trip.shownSpeedKmh
import cl.porticoschile.ui.theme.PorticosTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

/** Sigue el GPS en primer plano, detecta pórticos y mantiene la burbuja sobre la app de mapas. */
class TollOverlayService : Service() {
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val prefs by lazy { UserPreferences.get(this) }
    private val tracker by lazy { TripTracker(TollCatalog.get(this)) }
    private val gps by lazy { GpsTracker(this, ::onLocation) }
    private val window by lazy { OverlayWindow(this) }
    private var tts: TextToSpeech? = null
    private var tone: ToneGenerator? = null
    private var clearJob: Job? = null
    private var lastAnnounced: Long? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || !hasLocationPermission()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!TripMonitor.state.value.running && !start()) {
            stopSelf()
            return START_NOT_STICKY
        }
        intent?.getLongArrayExtra(EXTRA_EXPECTED)?.let { ids ->
            tracker.expect(ids.toSet())
            // Una ruta sin peajes también es un plan; sin ruta, el arreglo no viene
            TripMonitor.state.update { it.copy(planned = PlannedTrip.matching(ids.toSet())?.cost) }
        }
        if (intent?.action == ACTION_RESET) reset()
        return START_NOT_STICKY
    }

    private fun start(): Boolean {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_TRIP, tripNotification(), type)
        } catch (e: RuntimeException) {
            // Android puede negarlo si la app no está a la vista (SecurityException o ForegroundServiceStartNotAllowedException)
            Log.w("TollOverlay", "No se pudo iniciar en primer plano", e)
            return false
        }
        TripMonitor.state.value = TripState(running = true)
        // El audio es un extra: si el equipo no lo tiene, la detección sigue igual
        tone = runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85) }.getOrNull()
        tts = TextToSpeech(this) { if (it == TextToSpeech.SUCCESS) tts?.language = Locale.forLanguageTag("es-CL") }
        gps.start()
        if (Settings.canDrawOverlays(this)) window.show {
            PorticosTheme { TripBubble(onReset = ::reset, onClose = ::stopSelf) }
        }
        return true
    }

    override fun onDestroy() {
        if (TripMonitor.state.value.running) {
            gps.stop()
            window.close()
        }
        TripMonitor.state.value = TripState()
        tone?.release()
        tts?.shutdown()
        scope.cancel()
        super.onDestroy()
    }

    private fun reset() {
        tracker.reset()
        TripMonitor.state.update { TripState(running = true, speedKmh = it.speedKmh, hasFix = it.hasFix, planned = it.planned) }
        notifyTrip()
    }

    private fun onLocation(location: Location) {
        val error = if (location.hasSpeedAccuracy()) location.speedAccuracyMetersPerSecond else null
        val speed = if (location.hasSpeed()) shownSpeedKmh(location.speed, error) else 0
        val fix = Fix(location.latitude, location.longitude, location.time, if (location.hasAccuracy()) location.accuracy else 20f)
        val update = tracker.onFix(fix, speed, prefs.vehicle.value.payer)
        TripMonitor.state.update { it.copy(cost = update.cost, speedKmh = speed, hasFix = true, ahead = update.ahead, mayMiss = update.mayMiss, metersFromStart = update.metersFromStart) }
        if (update.crossed) onCrossed(update.cost.charges)
        update.ahead?.camera?.let { cam ->
            if (cam.id != lastAnnounced) {
                lastAnnounced = cam.id
                say("Radar" + (cam.maxSpeed?.let { ", máximo $it" } ?: ""))
            }
        }
    }

    private fun onCrossed(charges: List<Charge>) {
        // El tramo AVO puede actualizar un cobro anterior, por eso se guarda con id estable
        charges.forEach { c ->
            c.quote.amount?.let {
                val time = c.at.atZone(CHILE).toInstant().toEpochMilli()
                prefs.saveExpense(Expense("$time-${c.passes.first().gantry.id}", time, c.concession ?: "Peaje", c.title, it.roundToInt()))
            }
        }
        val last = charges.last()
        TripMonitor.state.update { it.copy(justCharged = last) }
        clearJob?.cancel()
        clearJob = scope.launch {
            delay(5_000)
            TripMonitor.state.update { it.copy(justCharged = null) }
        }
        tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 180)
        ContextCompat.getSystemService(this, Vibrator::class.java)
            ?.vibrate(VibrationEffect.createOneShot(160, VibrationEffect.DEFAULT_AMPLITUDE))
        say(if (last.covered) "Peaje ${last.label().lowercase()}" else last.quote.amount?.let { "${it.roundToInt()} pesos" } ?: "Peaje sin tarifa confirmada")
        notifyTrip()
        notifyCar(last)
    }

    private fun say(text: String) {
        tts?.speak(text, TextToSpeech.QUEUE_ADD, null, "trip")
    }

    private fun notifyTrip() = getSystemService(NotificationManager::class.java).notify(NOTIFICATION_TRIP, tripNotification())

    private fun tripNotification(): Notification {
        val cost = TripMonitor.state.value.cost
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        fun action(name: String, code: Int) = PendingIntent.getService(
            this, code, Intent(this, TollOverlayService::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_TRIP)
            .setSmallIcon(R.drawable.ic_gantry)
            .setContentTitle("${clp(cost.total)} en este viaje")
            .setContentText(if (cost.charges.isEmpty()) "Esperando el primer pórtico" else charges(cost.charges.size))
            .setContentIntent(open)
            .addAction(0, "Reiniciar", action(ACTION_RESET, 1))
            .addAction(0, "Detener", action(ACTION_STOP, 2))
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    /** Aviso emergente: también se muestra en Android Auto sobre Google Maps. */
    private fun notifyCar(charge: Charge) {
        val amount = if (charge.covered || charge.quote.amount == null) charge.label() else "+${charge.label()}"
        getSystemService(NotificationManager::class.java).notify(
            NOTIFICATION_CROSSING,
            NotificationCompat.Builder(this, CHANNEL_CROSSING)
                .setSmallIcon(R.drawable.ic_gantry)
                .setContentTitle("$amount · ${charge.concession ?: "Peaje"}")
                .setContentText("Llevas ${clp(TripMonitor.state.value.cost.total)}")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setTimeoutAfter(7_000)
                .extend(NotificationCompat.CarExtender())
                .build(),
        )
    }

    companion object {
        const val CHANNEL_TRIP = "trip"
        const val CHANNEL_CROSSING = "crossing"
        private const val NOTIFICATION_TRIP = 9001
        private const val NOTIFICATION_CROSSING = 9002
        private const val ACTION_START = "cl.porticoschile.overlay.START"
        private const val ACTION_STOP = "cl.porticoschile.overlay.STOP"
        private const val ACTION_RESET = "cl.porticoschile.overlay.RESET"
        private const val EXTRA_EXPECTED = "expected"

        /** [expected]: pórticos de la ruta precalculada, para detectarlos con más tolerancia. Devuelve si pudo iniciar. */
        fun start(context: Context, expected: LongArray? = null): Boolean {
            // Sin permiso el servicio no puede pasar a primer plano y Android cerraría la app
            if (!context.hasLocationPermission()) return false
            return try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, TollOverlayService::class.java).setAction(ACTION_START).putExtra(EXTRA_EXPECTED, expected),
                )
                true
            } catch (e: IllegalStateException) { // Android 12+: inicio desde segundo plano no permitido
                Log.w("TollOverlay", "Inicio no permitido", e)
                false
            }
        }

        fun stop(context: Context) = context.stopService(Intent(context, TollOverlayService::class.java))
    }
}
