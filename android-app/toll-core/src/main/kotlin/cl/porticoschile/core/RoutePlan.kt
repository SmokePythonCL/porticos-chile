package cl.porticoschile.core

/** Ruta precalculada que se está siguiendo. Permite saber qué pórticos quedaron en un trecho sin señal. */
class RoutePlan(private val path: List<LatLon>, private val totalSeconds: Double, passes: List<Pass>) {
    val gantries: Set<Long> = passes.mapTo(LinkedHashSet()) { it.gantry.id }

    private val along = (1 until path.size).runningFold(0.0) { sum, i -> sum + distanceMeters(path[i - 1], path[i]) }

    private val stops: List<Pair<Double, Gantry>> = passes.mapNotNull { p ->
        val near = positions(p.gantry, GANTRY_METERS)
        // Una ruta puede pasar dos veces cerca del mismo punto: decide el kilómetro calculado
        (p.km?.let { km -> near.minByOrNull { kotlin.math.abs(it - km * 1000) } } ?: near.firstOrNull())?.let { it to p.gantry }
    }

    /** [metersAgo]: cuánto se avanzó por la ruta desde este pórtico hasta recuperar la señal. */
    class Skipped(val gantry: Gantry, val timeMs: Long, val metersAgo: Double)

    /**
     * Pórticos de la ruta entre dos lecturas, con hora interpolada. Null si las lecturas no calzan con haber seguido
     * la ruta: alguna está fuera de ella, o el tiempo es muy corto o muy largo para ese trecho.
     */
    fun between(from: Fix, to: Fix): List<Skipped>? {
        val seconds = (to.timeMs - from.timeMs) / 1000.0
        val starts = positions(from, ON_ROUTE_METERS)
        val ends = positions(to, ON_ROUTE_METERS)
        val (a, b) = starts.flatMap { s -> ends.filter { it > s }.map { s to it } }.minByOrNull { it.second - it.first } ?: return null
        val planned = (b - a) / along.last() * totalSeconds
        if (b - a > MAX_SPEED_MPS * seconds + ON_ROUTE_METERS || seconds > planned * MAX_DELAY + SLACK_SECONDS) return null
        return stops.filter { it.first > a && it.first < b }
            .map { (m, g) -> Skipped(g, from.timeMs + ((m - a) / (b - a) * seconds * 1000).toLong(), b - m) }
    }

    /** Metros desde el inicio en cada acercamiento de la ruta a [p]. */
    private fun positions(p: GeoPoint, within: Double): List<Double> {
        val found = mutableListOf<Double>()
        var best = Double.MAX_VALUE
        var at = 0.0
        for (i in 0 until path.size - 1) {
            val a = path[i]
            val b = path[i + 1]
            val length = along[i + 1] - along[i]
            if (length == 0.0) continue
            val (ahead, _) = relative(a, headingDegrees(a, b), p)
            val step = ahead.coerceIn(0.0, length)
            val f = step / length
            val d = distanceMeters(p, LatLon(a.lat + (b.lat - a.lat) * f, a.lon + (b.lon - a.lon) * f))
            if (d <= within) {
                if (d < best) { best = d; at = along[i] + step }
            } else if (best != Double.MAX_VALUE) {
                found += at
                best = Double.MAX_VALUE
            }
        }
        if (best != Double.MAX_VALUE) found += at
        return found
    }

    private companion object {
        const val GANTRY_METERS = 30.0
        const val ON_ROUTE_METERS = 50.0
        const val MAX_SPEED_MPS = 45.0
        const val MAX_DELAY = 3.0
        const val SLACK_SECONDS = 60.0
    }
}

/**
 * Vigila los cortes de GPS. Con [plan] deduce los pórticos del trecho sin señal; sin él, avisa que pudo faltar alguno.
 */
class GapRecovery(private val catalog: Catalog, var plan: RoutePlan? = null) {
    /** Última lectura buena, y desde cuándo se está en ese punto: puede ser una posición congelada, no un auto detenido. */
    private var lastGood: Fix? = null
    private var stillSince = 0L
    private val jumps = JumpGuard()
    private var gapFrom: Fix? = null
    private var backAt = 0L

    /** Hubo un corte sin resolver con pórticos cerca: el total puede estar incompleto. */
    var mayMiss = false
        private set

    /** [detected]: pórticos que el detector ya encontró con esta misma lectura. */
    fun onFix(fix: Fix, detected: List<Gantry>): List<RoutePlan.Skipped> {
        if (LiveTollDetector.isImprecise(fix)) return emptyList()
        val last = lastGood
        if (last != null && fix.timeMs <= last.timeMs) return emptyList()
        val verdict = last?.let { jumps.check(it, fix) }
        if (verdict == JumpGuard.Verdict.REJECTED) return emptyList()
        val since = stillSince
        if (last == null || distanceMeters(last, fix) > STILL_METERS) stillSince = fix.timeMs
        lastGood = if (stillSince == fix.timeMs) fix else last!!.copy(timeMs = fix.timeMs)
        val lost = last != null && fix.timeMs - last.timeMs > GAP_MS && distanceMeters(last, fix) > GAP_METERS
        if (last != null && (lost || verdict == JumpGuard.Verdict.RELOCATED)) {
            gapFrom?.let { giveUp(it, last) }
            gapFrom = last.copy(timeMs = since)
            backAt = fix.timeMs
        }
        val from = gapFrom ?: return emptyList()
        val skipped = plan?.between(from, fix)
        if (skipped != null) {
            gapFrom = null
            return skipped.filter { s -> detected.none { it.plaza == s.gantry.plaza } }
        }
        // Al volver la señal las primeras lecturas pueden caer fuera de la vía
        if (plan == null || fix.timeMs - backAt > RETRY_MS || detected.isNotEmpty()) {
            giveUp(from, fix)
            gapFrom = null
        }
        return emptyList()
    }

    fun reset() {
        lastGood = null
        jumps.reset()
        gapFrom = null
        mayMiss = false
    }

    private fun giveUp(from: Fix, to: Fix) {
        // Hasta ese límite el detector ya revisó la recta entre ambas lecturas
        if (to.timeMs - from.timeMs <= LiveTollDetector.MAX_GAP_MS) return
        val direct = distanceMeters(from, to)
        if (catalog.gantries.any { distanceMeters(from, it) + distanceMeters(it, to) < direct * 1.2 + 200 }) mayMiss = true
    }

    private companion object {
        const val GAP_MS = 5_000L
        const val GAP_METERS = 100.0
        const val STILL_METERS = 10.0
        const val RETRY_MS = 15_000L
    }
}
