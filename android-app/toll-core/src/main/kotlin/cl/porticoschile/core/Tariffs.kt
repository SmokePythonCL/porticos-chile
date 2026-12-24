package cl.porticoschile.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.MonthDay
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.math.floor

/** Lo que el usuario debe saber sobre qué tan confiable es un monto. */
enum class Note {
    /** No hay tarifa oficial asociada a este peaje. */
    NO_TARIFF,
    /** La tarifa usada ya venció o aún no comenzaba a regir. */
    OUTDATED,
    /** Existe tarifa punta, pero su horario no está publicado: se muestra la normal. */
    PEAK_HOURS_UNKNOWN,
    /** Calculado por distancia o geometría, no por el valor exacto publicado. */
    ESTIMATED,
    /** Sin TAG: la concesión no publica el recargo, así que se muestra el valor con TAG. */
    NO_TAG_SURCHARGE_UNKNOWN,
    /** Sin TAG: la concesión cobra un valor único por día o por pasada, no por pórtico. */
    NO_TAG_FLAT,
    /** Lateral sin costo por haber pagado antes un troncal de la misma concesión. */
    FREE_LATERAL,
}

data class Quote(val amount: Double?, val tier: Tier, val notes: Set<Note>)

data class Payer(val vehicle: VehicleClass = VehicleClass.CAR, val hasTag: Boolean = true)

class TariffResolver(private val catalog: Catalog) {
    private val holidays = catalog.holidays.mapTo(HashSet()) { LocalDate.parse(it) }

    fun quote(concession: String?, tariff: String?, at: LocalDateTime, payer: Payer): Quote {
        val date = at.toLocalDate()
        val period = periodAt(concession, date) ?: return NONE
        val t = period.tariffs[tariff] ?: return NONE
        val notes = mutableSetOf<Note>()
        if (date > LocalDate.parse(period.to) || date < LocalDate.parse(period.from)) notes += Note.OUTDATED
        if (t.peakHoursUnknown) notes += Note.PEAK_HOURS_UNKNOWN

        val rates = t.rates(payer.vehicle)
        val tier = Tier.entries[tierAt(t, at).ordinal.coerceAtMost(rates.lastIndex)]
        var amount = rates[tier.ordinal]
        if (!payer.hasTag) {
            val factor = t.noTagFactor ?: period.noTagFactor
            if (factor != null) amount = roundTo(amount * factor, period.noTagRound)
            else if (period.noTagDailyFee == null && period.noTagDay == null && period.noTagPass == null) notes += Note.NO_TAG_SURCHARGE_UNKNOWN
        }
        return Quote(amount, tier, notes)
    }

    /** Cargo diario por circular sin TAG, que se paga una vez por concesión y día. */
    fun noTagDailyFee(concession: String?, date: LocalDate): Double? =
        catalog.concessionById[concession]?.periods?.lastOrNull { LocalDate.parse(it.from) <= date }?.noTagDailyFee

    internal fun periodAt(concession: String?, date: LocalDate): Period? =
        catalog.concessionById[concession]?.periods?.run { lastOrNull { LocalDate.parse(it.from) <= date } ?: first() }

    private fun roundTo(amount: Double, step: Int?) = if (step == null) amount else floor(amount / step + 0.5) * step

    private fun tierAt(t: Tariff, at: LocalDateTime): Tier {
        val time = at.toLocalTime()
        // Si la fuente publica dos tramos a la vez, rige el mayor
        val regular = slotsOn(t, at.toLocalDate())
            .filter { time >= LocalTime.parse(it[0]) && time < LocalTime.parse(it[1]) }
            .maxOfOrNull { if (it[2] == "TS") Tier.SATURATION else Tier.PEAK } ?: Tier.BASE
        return if (t.peaks.any { inWindow(it, at) }) maxOf(Tier.PEAK, regular) else regular
    }

    private fun slotsOn(t: Tariff, date: LocalDate): List<List<String>> {
        val type = dayType(date)
        return (if (type == "weekday") t.slots[date.dayOfWeek.name.lowercase()] else null) ?: t.slots[type].orEmpty()
    }

    private fun inWindow(w: PeakWindow, at: LocalDateTime): Boolean {
        val date = at.toLocalDate()
        val time = at.format(HOUR)
        if (time < w.from || time >= w.to || w.season?.let { inSeason(it, date) } == false) return false
        return when (w.on) {
            "eve" -> longWeekend(date.plusDays(1))?.start == date.plusDays(1)
            "first" -> longWeekend(date)?.start == date
            "last" -> longWeekend(date)?.endInclusive == date
            "long" -> longWeekend(date) != null
            else -> w.on == date.dayOfWeek.name.lowercase() && !(w.skipLong && longWeekend(date) != null)
        }
    }

    /**
     * El fin de semana largo que contiene a [date]: del jueves o viernes feriado al domingo, o del sábado al lunes o
     * martes feriado. Incluye el día sándwich, como definen los tarifarios.
     */
    internal fun longWeekend(date: LocalDate): ClosedRange<LocalDate>? = (-3L..3L).map { date.plusDays(it) }
        .filter { it.dayOfWeek == DayOfWeek.SATURDAY }
        .map { saturday ->
            val start = listOf(2L, 1L).map { saturday.minusDays(it) }.firstOrNull { it in holidays } ?: saturday
            val end = listOf(3L, 2L).map { saturday.plusDays(it) }.firstOrNull { it in holidays } ?: saturday.plusDays(1)
            start..end
        }
        .firstOrNull { date in it && ChronoUnit.DAYS.between(it.start, it.endInclusive) > 1 }

    private fun inSeason(season: List<String>, date: LocalDate): Boolean {
        val f = DateTimeFormatter.ofPattern("MM-dd")
        val from = MonthDay.parse(season[0], f)
        val to = MonthDay.parse(season[1], f)
        val d = MonthDay.from(date)
        return if (from <= to) d in from..to else d >= from || d <= to
    }

    private fun dayType(date: LocalDate) = when {
        date in holidays -> "holiday"
        date.dayOfWeek == DayOfWeek.SUNDAY -> "sunday"
        date.dayOfWeek == DayOfWeek.SATURDAY -> "saturday"
        else -> "weekday"
    }

    private companion object {
        val HOUR: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
        val NONE = Quote(null, Tier.BASE, setOf(Note.NO_TARIFF))
    }
}
