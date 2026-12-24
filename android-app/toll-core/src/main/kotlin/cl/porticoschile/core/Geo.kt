package cl.porticoschile.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

interface GeoPoint {
    val lat: Double
    val lon: Double
}

data class LatLon(override val lat: Double, override val lon: Double) : GeoPoint

private const val METERS_PER_DEGREE = 111_195.0

internal fun eastMeters(from: GeoPoint, to: GeoPoint) =
    (to.lon - from.lon) * METERS_PER_DEGREE * cos(Math.toRadians(from.lat))

internal fun northMeters(from: GeoPoint, to: GeoPoint) = (to.lat - from.lat) * METERS_PER_DEGREE

/** Distancia plana: error despreciable a la escala de un pórtico. */
fun distanceMeters(a: GeoPoint, b: GeoPoint): Double = hypot(eastMeters(a, b), northMeters(a, b))

fun headingDegrees(from: GeoPoint, to: GeoPoint): Double =
    (Math.toDegrees(atan2(eastMeters(from, to), northMeters(from, to))) + 360) % 360

fun headingDifference(a: Double, b: Double): Double = abs((a - b + 540) % 360 - 180)

/** Posición de [p] respecto de [origin] mirando hacia [heading]: metros adelante y metros al costado. */
internal fun relative(origin: GeoPoint, heading: Double, p: GeoPoint): Pair<Double, Double> {
    val e = eastMeters(origin, p)
    val n = northMeters(origin, p)
    val h = Math.toRadians(heading)
    return Pair(e * sin(h) + n * cos(h), e * cos(h) - n * sin(h))
}

/** Desvío lateral (derecha positivo) con que el tramo [a]→[b] cruza la línea del pórtico en ese sentido, o null si no la cruza. */
internal fun crossingOffset(gate: GeoPoint, heading: Double, a: GeoPoint, b: GeoPoint): Double? {
    val (a1, l1) = relative(gate, heading, a)
    val (a2, l2) = relative(gate, heading, b)
    if (a1 >= 0 || a2 < 0) return null
    return l1 + (l2 - l1) * (-a1 / (a2 - a1))
}
