package cl.porticoschile.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

fun Context.hasLocationPermission() =
    ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

/** Última posición conocida de cualquier proveedor, si tiene menos de 10 minutos. Solo sirve como origen de una ruta. */
@SuppressLint("MissingPermission")
fun Context.lastLocation(): Location? {
    if (!hasLocationPermission()) return null
    val manager = getSystemService(LocationManager::class.java)
    return manager.getProviders(true).mapNotNull { manager.getLastKnownLocation(it) }
        .filter { SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < 600_000_000_000 }
        .minByOrNull { it.accuracy + (SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos) / 1e9f * 5 }
}

/** Última posición reciente o, si no hay, una lectura nueva. null si en 12 segundos no llega ninguna. */
@SuppressLint("MissingPermission")
suspend fun Context.currentLocation(): Location? {
    lastLocation()?.let { return it }
    if (!hasLocationPermission()) return null
    val manager = getSystemService(LocationManager::class.java)
    val providers = manager.getProviders(true).filter { it != LocationManager.PASSIVE_PROVIDER }
    if (providers.isEmpty()) return null
    return withTimeoutOrNull(12_000) {
        suspendCancellableCoroutine { done ->
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    manager.removeUpdates(this)
                    if (done.isActive) done.resume(location)
                }
                override fun onProviderEnabled(provider: String) = Unit
                override fun onProviderDisabled(provider: String) = Unit

                @Deprecated("Requerido por Android 9 y anteriores")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
            }
            done.invokeOnCancellation { manager.removeUpdates(listener) }
            providers.forEach { manager.requestLocationUpdates(it, 0L, 0f, listener, Looper.getMainLooper()) }
        }
    }
}

/**
 * Lecturas de satélite, una por segundo. No usa el proveedor de red: sus saltos de cientos de metros
 * hacen cruzar pórticos que no se cruzaron.
 */
class GpsTracker(context: Context, private val onLocation: (Location) -> Unit) : LocationListener {
    private val manager = context.getSystemService(LocationManager::class.java)

    @SuppressLint("MissingPermission")
    fun start() {
        if (LocationManager.GPS_PROVIDER !in manager.allProviders) return // equipo sin GPS: la burbuja queda buscando señal
        manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper())
    }

    fun stop() = manager.removeUpdates(this)

    override fun onLocationChanged(location: Location) = onLocation(location)
    override fun onProviderEnabled(provider: String) = Unit
    override fun onProviderDisabled(provider: String) = Unit

    @Deprecated("Requerido por Android 9 y anteriores")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
}
