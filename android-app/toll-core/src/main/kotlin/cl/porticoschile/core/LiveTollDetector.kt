package cl.porticoschile.core

import kotlin.math.abs

/** Lectura de GPS. [timeMs] es la hora de la lectura, no la de llegada. */
data class Fix(
    override val lat: Double,
    override val lon: Double,
    val timeMs: Long,
    val accuracyM: Float,
) : GeoPoint

/**
 * Distingue una lectura disparada de un cambio de posición real. Hay teléfonos que repiten la última posición dentro
 * de un túnel y al salir saltan varios kilómetros: si [CONFIRM] lecturas seguidas coinciden entre sí, el salto es real.
 */
class JumpGuard {
    enum class Verdict { NORMAL, REJECTED, RELOCATED }

    private var candidate: Fix? = null
    private var agreeing = 0

    fun check(from: Fix, fix: Fix): Verdict {
        if (!LiveTollDetector.isJump(from, fix)) {
            reset()
            return Verdict.NORMAL
        }
        agreeing = if (candidate?.let { !LiveTollDetector.isJump(it, fix) } == true) agreeing + 1 else 1
        candidate = fix
        if (agreeing < CONFIRM) return Verdict.REJECTED
        reset()
        return Verdict.RELOCATED
    }

    fun reset() {
        candidate = null
        agreeing = 0
    }

    private companion object {
        const val CONFIRM = 3
    }
}

/**
 * Detecta pórticos cruzados mientras se conduce.
 *
 * Cuenta un cruce cuando el trayecto entre dos lecturas atraviesa la línea del pórtico en su sentido real.
 * El ancho aceptado llega hasta la mitad de la distancia a la vía paralela más cercana ([Gantry.clearance]).
 * Con vías muy pegadas el error del GPS puede superar ese margen. Los pórticos de una ruta precalculada
 * ([expected]) toleran más desvío.
 */
class LiveTollDetector(private val catalog: Catalog, var expected: Set<Long> = emptySet()) {
    private var previous: Fix? = null
    private val jumps = JumpGuard()
    private val crossedAt = HashMap<String, Long>()

    fun onFix(fix: Fix): List<Gantry> {
        if (isImprecise(fix)) return emptyList()
        val from = previous
        if (from == null || fix.timeMs - from.timeMs !in 1..MAX_GAP_MS) {
            if (from == null || fix.timeMs > from.timeMs) previous = fix
            return emptyList()
        }
        val moved = distanceMeters(from, fix)
        if (moved < MIN_MOVE_M) {
            // Detenido: conserva el punto, pero no su hora, o al avanzar parecería una pérdida de señal
            previous = from.copy(timeMs = fix.timeMs)
            return emptyList()
        }
        // Una lectura disparada no reemplaza al punto bueno anterior, o se perdería también el tramo de vuelta
        when (jumps.check(from, fix)) {
            JumpGuard.Verdict.REJECTED -> return emptyList()
            JumpGuard.Verdict.RELOCATED -> { // la recta entre ambos puntos no es el camino recorrido
                previous = fix
                return emptyList()
            }
            JumpGuard.Verdict.NORMAL -> previous = fix
        }

        val heading = headingDegrees(from, fix)
        val accepted = mutableListOf<Gantry>()
        catalog.gantries.asSequence()
            .filter { distanceMeters(it, fix) < moved + EXPECTED_OFFSET_M }
            .mapNotNull { g -> offset(g, heading, from, fix)?.let { g to it } }
            .filter { (g, off) -> abs(off) <= allowed(g, off) }
            .sortedWith(compareByDescending<Pair<Gantry, Double>> { it.first.id in expected }.thenBy { abs(it.second) })
            .forEach { (g, _) ->
                val recently = crossedAt[g.plaza]?.let { fix.timeMs - it < SAME_PLAZA_MS } ?: false
                // Dos pórticos pegados son calzadas o enlaces alternativos: solo se pasó por el más cercano
                if (!recently && accepted.none { distanceMeters(it, g) < PARALLEL_M }) {
                    crossedAt[g.plaza] = fix.timeMs
                    accepted += g.facing(heading)
                }
            }
        return accepted.sortedBy { distanceMeters(from, it) }
    }

    /** Próximo pórtico o radar hacia adelante, dentro de [within] metros. */
    fun ahead(within: Double = 500.0, heading: Double, at: GeoPoint): Ahead? {
        fun inFront(p: GeoPoint, headings: List<Double>, twoWay: Boolean): Double? {
            val (along, side) = relative(at, heading, p)
            val sameWay = headings.isEmpty() || headings.any { headingDifference(it, heading) < 45 || twoWay && headingDifference(it + 180, heading) < 45 }
            return along.takeIf { sameWay && it in 0.0..within && abs(side) < 25 + it * 0.15 }
        }
        val cameras = catalog.cameras.mapNotNull { c -> inFront(c, c.headings, false)?.let { Ahead(it, camera = c) } }
        val tolls = catalog.gantries.mapNotNull { g -> inFront(g, g.headings, g.twoWay)?.let { Ahead(it, gantry = g) } }
        return (cameras + tolls).minByOrNull { it.meters }
    }

    fun reset() {
        previous = null
        jumps.reset()
        crossedAt.clear()
    }

    private fun allowed(g: Gantry, offset: Double): Double = when {
        g.id in expected -> EXPECTED_OFFSET_M
        g.twoWay -> g.clearance.min()
        else -> g.clearance[if (offset < 0) 0 else 1]
    }

    private fun offset(g: Gantry, heading: Double, a: GeoPoint, b: GeoPoint): Double? {
        val gate = g.headings.flatMap { if (g.twoWay) listOf(it, it + 180) else listOf(it) }
            .filter { headingDifference(it, heading) < MAX_TURN_DEG }
            .minByOrNull { headingDifference(it, heading) } ?: return null
        return crossingOffset(g, gate, a, b)
    }

    data class Ahead(val meters: Double, val gantry: Gantry? = null, val camera: SpeedCamera? = null)

    companion object {
        /** Lectura imprecisa: no sirve para detectar cruces ni para medir distancia. */
        fun isImprecise(fix: Fix) = fix.accuracyM > MAX_ACCURACY_M

        /** Salto imposible a velocidad de auto. La holgura admite lecturas agrupadas o con la hora corrida. */
        fun isJump(from: Fix, to: Fix) =
            distanceMeters(from, to) > MAX_SPEED_MPS * (to.timeMs - from.timeMs).coerceAtLeast(0) / 1000.0 + JUMP_SLACK_M

        private const val MAX_ACCURACY_M = 35f
        internal const val MAX_GAP_MS = 20_000L
        private const val MIN_MOVE_M = 4.0
        private const val MAX_SPEED_MPS = 60.0
        private const val JUMP_SLACK_M = 70.0
        private const val EXPECTED_OFFSET_M = 45.0
        private const val MAX_TURN_DEG = 45.0
        private const val PARALLEL_M = 60.0
        private const val SAME_PLAZA_MS = 5 * 60_000L
    }
}
