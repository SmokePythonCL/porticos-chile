package cl.porticoschile.core

import java.time.Duration
import java.time.LocalDateTime

/** Paso por un pórtico. [km] es la distancia recorrida desde el inicio del viaje, si se conoce. */
data class Pass(
    val gantry: Gantry,
    val at: LocalDateTime,
    val km: Double? = null,
    /** No se vio el cruce: se dedujo de la ruta al recuperar la señal. */
    val inferred: Boolean = false,
)

data class Charge(
    val passes: List<Pass>,
    val concession: String?,
    val title: String,
    val quote: Quote,
) {
    val at: LocalDateTime get() = passes.first().at
    /** No se paga: lo cubre un cobro anterior. */
    val covered: Boolean get() = Note.FREE_LATERAL in quote.notes || Note.NO_TAG_FLAT in quote.notes && quote.amount == 0.0
    val code: String get() = passes.map { it.gantry.code }.filter { it.isNotEmpty() }.distinct().joinToString("–")
}

data class TripCost(val charges: List<Charge>, val dailyFees: Double) {
    val total: Double = charges.sumOf { it.quote.amount ?: 0.0 } + dailyFees
    val notes: Set<Note> = charges.flatMapTo(mutableSetOf()) { it.quote.notes }
    val unpriced: Int = charges.count { it.quote.amount == null }
}

/** Convierte una secuencia de pasos en cobros. La usan tanto el precálculo como la burbuja. */
class TripPricer(private val catalog: Catalog) {
    private val tariffs = TariffResolver(catalog)

    fun price(passes: List<Pass>, payer: Payer, geometric: Boolean = false): TripCost {
        val charges = mutableListOf<Charge>()
        val lastAtPlaza = HashMap<String, LocalDateTime>()
        val freeLaterals = HashMap<String, ArrayDeque<LocalDateTime>>() // un paso gratis por cada troncal pagado
        var avo = mutableListOf<Pass>()

        fun closeAvo() {
            if (avo.isNotEmpty()) charges += avoCharge(avo, payer)
            avo = mutableListOf()
        }

        for (p in passes) {
            val g = p.gantry
            if (g.concession == AVO && g.tariff != PIRAMIDE) {
                if (avo.isNotEmpty() && Duration.between(avo.last().at, p.at) > AVO_TRIP) closeAvo()
                avo += p
                continue
            }
            // Pasar por otra concesión implica haber salido de AVO. Pirámide es de la misma autopista
            if (g.concession != null && g.concession != AVO) closeAvo()
            val charged = lastAtPlaza[g.plaza]
            if (charged != null && Duration.between(charged, p.at) < SAME_PLAZA) continue
            lastAtPlaza[g.plaza] = p.at
            var quote = tariffs.quote(g.concession, g.tariff, p.at, payer)
            val rule = tariffs.periodAt(g.concession, p.at.toLocalDate())?.freeLateral?.takeIf { payer.hasTag || it.withoutTag }
            if (rule != null) {
                val pending = freeLaterals.getOrPut(g.concession!!) { ArrayDeque() }
                pending.removeAll { Duration.between(it, p.at) > Duration.ofHours(rule.hours) }
                if (g.tariff in rule.after) pending.addLast(p.at)
                else if (g.tariff in rule.on && pending.removeFirstOrNull() != null) {
                    quote = Quote(0.0, Tier.BASE, quote.notes - Note.NO_TAG_SURCHARGE_UNKNOWN + Note.FREE_LATERAL)
                }
            }
            val name = catalog.concessionById[g.concession]?.name
            charges += Charge(listOf(p), name, g.name.ifEmpty { fallbackName(g) }, quote)
        }
        closeAvo()

        val fees = if (payer.hasTag) 0.0 else passes
            .map { it.gantry.concession to it.at.toLocalDate() }.distinct()
            .sumOf { (c, d) -> tariffs.noTagDailyFee(c, d) ?: 0.0 }
        val marked = charges.map { c ->
            if (geometric || c.passes.any { it.inferred }) c.copy(quote = c.quote.copy(notes = c.quote.notes + Note.ESTIMATED)) else c
        }.sortedBy { it.at }
        return TripCost(if (payer.hasTag) marked else flatNoTag(marked, payer.vehicle), fees)
    }

    /** Donde sin TAG se paga un valor único por día o por pasada, lo lleva el primer cobro y los demás quedan en cero. */
    private fun flatNoTag(charges: List<Charge>, vehicle: VehicleClass): List<Charge> {
        val last = HashMap<String?, LocalDateTime>()
        return charges.map { c ->
            val id = c.passes.first().gantry.concession
            val period = tariffs.periodAt(id, c.at.toLocalDate()) ?: return@map c
            val flat = period.noTagDay ?: period.noTagPass ?: return@map c
            val covered = last[id]?.let {
                if (period.noTagDay != null) it.toLocalDate() == c.at.toLocalDate() else Duration.between(it, c.at) <= AVO_TRIP
            } ?: false
            last[id] = c.at
            c.copy(quote = Quote(if (covered) 0.0 else flat.of(vehicle), Tier.BASE, c.quote.notes - Note.NO_TARIFF + Note.NO_TAG_FLAT))
        }
    }

    /** AVO cobra por par entrada–salida, a la hora de entrada. */
    private fun avoCharge(passes: List<Pass>, payer: Payer): Charge {
        val at = passes.first().at
        val name = catalog.concessionById[AVO]?.name
        val entry = passes.first().gantry.code
        val exit = passes.last().gantry.code
        val exact = tariffs.quote(AVO, "$entry>$exit", at, payer)
        if (exact.amount != null) return Charge(passes, name, "Tramo $entry a $exit", exact)

        // Hay pórticos AVO sin código en OSM: se cobra por kilómetro, como define su tarifario
        val km = passes.last().km?.let { end -> passes.first().km?.let { end - it } }?.takeIf { it > 0.2 }
        val perKm = tariffs.quote(AVO, "per-km", at, payer)
        val quote = if (km == null || perKm.amount == null) Quote(null, perKm.tier, setOf(Note.NO_TARIFF))
        else perKm.copy(amount = perKm.amount * km, notes = perKm.notes + Note.ESTIMATED)
        return Charge(passes, name, "Vespucio Oriente", quote)
    }

    private fun fallbackName(g: Gantry) = when {
        g.tariff == "lateral" -> "Peaje lateral"
        g.tariff == "troncal" -> "Peaje troncal"
        g.concession == null -> "Peaje sin tarifa confirmada"
        else -> g.tariff.orEmpty().replace('-', ' ').replaceFirstChar { it.uppercase() }
    }

    private companion object {
        const val AVO = "avo"
        const val PIRAMIDE = "P110"
        val SAME_PLAZA: Duration = Duration.ofMinutes(5)
        val AVO_TRIP: Duration = Duration.ofMinutes(40)
    }
}
