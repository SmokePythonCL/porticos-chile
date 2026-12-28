package cl.porticoschile.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDateTime
import java.util.Random
import kotlin.math.cos
import kotlin.math.sin

class TollCoreTest {
    @Serializable
    private data class Recorded(
        val path: List<List<Double>>, val nodes: List<Double>, val seconds: List<Double>, val meters: List<Double>, val totalSeconds: Double,
    )

    private val catalog = Catalog.parse(File("../app/src/main/assets/catalog.json").readText())
    private val calculator = RouteTollCalculator(catalog)
    private val tariffs = TariffResolver(catalog)
    private val car = Payer()

    private val quietTuesday = LocalDateTime.parse("2026-12-15T03:00:00")

    private fun route(name: String): RouteTrack {
        val r = Json.decodeFromString<Recorded>(javaClass.getResource("/routes/$name.json")!!.readText())
        return RouteTrack(r.path.map { LatLon(it[0], it[1]) }, r.nodes.map { it.toLong() }, r.seconds, r.meters, r.totalSeconds)
    }

    private fun codes(name: String) = calculator.calculate(route(name), quietTuesday, car).charges.map { it.code }

    // --- Pórticos por sentido, en rutas reales ---

    @Test fun `costanera norte en ambos sentidos`() {
        assertEquals(listOf("P0", "P1", "P2.1", "P2.2", "P3", "P5", "P6.1", "P6.2", "P9"), codes("costanera_poniente"))
        assertEquals(listOf("", "P9", "P6.2", "P6.1", "P5", "P4", "P3", "P2.2", "P2.1", "P1", "P0"), codes("costanera_oriente"))
    }

    @Test fun `autopista central en ambos sentidos`() {
        assertEquals(listOf("PA5", "PA19", "PA21", "PA23", "PA25", "PA28", "PA17", "P10"), codes("central_norte"))
        assertEquals(listOf("PA18", "PA29", "PA26", "PA24", "PA22", "PA20", "PA32", "PA6", "PA37"), codes("central_sur"))
    }

    @Test fun `vespucio norte en ambos sentidos`() {
        assertEquals(listOf("P11", "P8", "P6", "P4"), codes("vespucio_norte_poniente"))
        assertEquals(listOf("P3", "P5", "P7", "P9", "P10"), codes("vespucio_norte_oriente"))
    }

    @Test fun `santiago a valparaiso son dos troncales`() {
        val cost = calculator.calculate(route("valparaiso"), quietTuesday, car)
        assertEquals(5400.0, cost.total, 0.01)
        assertEquals(2, cost.charges.size)
        assertTrue(cost.notes.isEmpty())
    }

    @Test fun `santiago a talca son ocho porticos y tres troncales`() {
        val cost = calculator.calculate(route("talca"), quietTuesday, car)
        assertEquals(11, cost.charges.size)
        assertEquals(3 * 3800.0, cost.charges.filter { it.concession!!.startsWith("Ruta 5") }.sumOf { it.quote.amount!! }, 0.01)
        assertEquals(0, cost.unpriced)
    }

    @Test fun `sin nodos la geometria encuentra lo mismo y lo marca estimado`() {
        for (name in listOf("costanera_poniente", "costanera_oriente", "central_sur", "vespucio_norte_oriente", "valparaiso")) {
            val r = route(name)
            val exact = calculator.calculate(r, quietTuesday, car)
            val geometric = calculator.calculate(r.copy(nodes = emptyList()), quietTuesday, car)
            assertEquals(name, exact.charges.map { it.code }, geometric.charges.map { it.code })
            assertTrue(Note.ESTIMATED in geometric.notes)
        }
    }

    @Test fun `reconoce porticos nuevos cuyo id llega redondeado`() {
        val g = catalog.gantryByNode.getValue(12511401245) // Talagante, hacia Santiago
        val here = LatLon(g.lat, g.lon)
        val track = RouteTrack(listOf(LatLon(g.lat - 0.01, g.lon), here), listOf(1, 12511401240), listOf(40.0), listOf(1100.0), 40.0)
        assertEquals(listOf(g.id), calculator.calculate(track, quietTuesday, car).charges.map { it.passes.single().gantry.id })
    }

    // --- Tarifas publicadas ---

    private fun amount(concession: String, tariff: String, at: String, payer: Payer = car) =
        tariffs.quote(concession, tariff, LocalDateTime.parse(at), payer).amount!!

    @Test fun `la tarifa cambia sola el primero de enero`() {
        assertEquals(382.86, amount("vespucio-sur", "P5.4", "2026-12-31T23:59"), 0.001)
        assertEquals(401.40, amount("vespucio-sur", "P5.4", "2027-01-01T00:00"), 0.001)
    }

    @Test fun `el mismo portico cobra distinto segun el sentido`() {
        assertEquals(752.64, amount("costanera-norte", "P3|O-P", "2027-01-05T03:00"), 0.001)
        assertEquals(320.32, amount("costanera-norte", "P3|P-O", "2027-01-05T03:00"), 0.001)
    }

    @Test fun `los limites de tramo incluyen el inicio y excluyen el fin`() {
        fun tier(at: String) = tariffs.quote("vespucio-sur", "P1.3", LocalDateTime.parse(at), car).tier
        assertEquals(Tier.BASE, tier("2027-01-05T07:29"))
        assertEquals(Tier.SATURATION, tier("2027-01-05T07:30"))
        assertEquals(Tier.PEAK, tier("2027-01-05T08:30"))
        assertEquals(Tier.BASE, tier("2027-01-05T09:30"))
    }

    @Test fun `un feriado no se cobra como dia laboral`() {
        assertEquals(Tier.SATURATION, tariffs.quote("costanera-norte", "P0|O-P", LocalDateTime.parse("2026-12-24T07:45"), car).tier)
        assertEquals(Tier.BASE, tariffs.quote("costanera-norte", "P0|O-P", LocalDateTime.parse("2026-12-25T07:45"), car).tier)
        // Autopista Central cobra los feriados como sábado
        assertEquals(Tier.PEAK, tariffs.quote("autopista-central", "PA9", LocalDateTime.parse("2026-12-25T12:00"), car).tier)
    }

    @Test fun `moto paga igual que auto en ciudad y menos en carretera`() {
        val moto = Payer(VehicleClass.MOTO)
        assertEquals(452.06, amount("autopista-central", "PA7", "2026-12-15T03:00", moto), 0.001)
        assertEquals(800.0, amount("ruta-68", "troncal", "2026-12-15T03:00", moto), 0.001)
    }

    @Test fun `sin tag se aplica la regla de cada concesion`() {
        val noTag = Payer(hasTag = false)
        assertEquals(2 * 401.40, amount("vespucio-sur", "P5.4", "2027-01-05T03:00", noTag), 0.001)
        val unknown = tariffs.quote("autopista-central", "PA7", quietTuesday, noTag)
        assertTrue(Note.NO_TAG_SURCHARGE_UNKNOWN in unknown.notes)
    }

    @Test fun `una tarifa vencida se usa pero avisa`() {
        val q = tariffs.quote("vespucio-norte", "P8", LocalDateTime.parse("2027-01-05T03:00"), car)
        assertEquals(653.18, q.amount!!, 0.001)
        assertTrue(Note.OUTDATED in q.notes)
    }

    @Test fun `ruta 78 tiene punta de temporada solo en su sentido`() {
        fun tier(t: String, at: String) = tariffs.quote("ruta-78", t, LocalDateTime.parse(at), car).tier
        assertEquals(Tier.PEAK, tier("T1|W", "2027-01-08T19:00"))
        assertEquals(Tier.BASE, tier("T1|E", "2027-01-08T19:00"))
        assertEquals(Tier.BASE, tier("T1|W", "2027-04-09T19:00"))
    }

    @Test fun `cada portico se cobra a su hora de paso`() {
        // Sale 07:25: el primer pórtico cae en punta y los siguientes en saturación
        val cost = calculator.calculate(route("costanera_poniente"), LocalDateTime.parse("2027-01-05T07:25"), car)
        assertEquals(Tier.PEAK, cost.charges.first { it.code == "P0" }.quote.tier)
        assertEquals(Tier.SATURATION, cost.charges.first { it.code == "P3" }.quote.tier)
    }

    // --- AVO ---

    private fun gantry(code: String) = catalog.gantries.first { it.concession == "avo" && it.code == code }

    @Test fun `avo cobra el par entrada salida una sola vez`() {
        val passes = listOf(Pass(gantry("P101"), quietTuesday, 0.0), Pass(gantry("P103"), quietTuesday.plusMinutes(2), 2.35))
        val cost = TripPricer(catalog).price(passes, car)
        assertEquals(545.0, cost.total, 0.01)
        assertEquals(1, cost.charges.size)
    }

    @Test fun `avo sin par publicado se estima por kilometro`() {
        val passes = listOf(Pass(gantry("P211"), quietTuesday, 1.0), Pass(gantry("P201"), quietTuesday.plusMinutes(5), 6.0))
        val cost = TripPricer(catalog).price(passes, car)
        assertEquals(5 * 232.0, cost.total, 0.01)
        assertTrue(Note.ESTIMATED in cost.notes)
    }

    @Test fun `un peaje sin tarifa no se suma como cero en silencio`() {
        val g = catalog.gantries.first { it.concession == null }
        val cost = TripPricer(catalog).price(listOf(Pass(g, quietTuesday)), car)
        assertNull(cost.charges.single().quote.amount)
        assertEquals(1, cost.unpriced)
    }

    // --- Burbuja ---

    /** Recorre la ruta con lecturas cada [everyS] segundos, error gaussiano y desvío lateral opcional. */
    private fun drive(name: String, noise: Double, everyS: Int = 1, seed: Long = 7, shiftRight: Double = 0.0, expected: Set<Long> = emptySet()): List<Long> {
        val r = route(name)
        val rnd = Random(seed)
        val detector = LiveTollDetector(catalog, expected)
        val found = mutableListOf<Long>()
        var next = 0.0
        var t = 0.0
        r.path.zipWithNext().forEach { (a, b) ->
            val dt = distanceMeters(a, b) / 22.0 // 80 km/h
            val side = Math.toRadians(headingDegrees(a, b) + 90)
            while (next < t + dt) {
                val f = (next - t) / dt
                val k = 111_195.0
                val lat = a.lat + (b.lat - a.lat) * f + (rnd.nextGaussian() * noise + shiftRight * cos(side)) / k
                val lon = a.lon + (b.lon - a.lon) * f + (rnd.nextGaussian() * noise + shiftRight * sin(side)) / (k * cos(Math.toRadians(lat)))
                found += detector.onFix(Fix(lat, lon, (next * 1000).toLong(), 8f)).map { it.id }
                next += everyS
            }
            t += dt
        }
        return found
    }

    private fun truth(name: String) =
        calculator.calculate(route(name), quietTuesday, car).charges.flatMap { c -> c.passes.map { it.gantry.id } }

    private val allRoutes = listOf(
        "costanera_poniente", "costanera_oriente", "central_norte", "central_sur", "vespucio_norte_poniente",
        "vespucio_norte_oriente", "vespucio_sur_oriente", "valparaiso", "talca",
    )

    @Test fun `la burbuja detecta los mismos porticos que la ruta`() {
        for (name in allRoutes) for (everyS in listOf(1, 3)) assertEquals("$name cada $everyS s", truth(name), drive(name, noise = 0.0, everyS = everyS))
    }

    /** Detectados, reales e inventados al repetir todas las rutas con error de 5 m por lectura. */
    private fun score(withRoute: Boolean): Triple<Int, Int, Int> {
        var real = 0; var hit = 0; var extra = 0
        for (name in allRoutes) for (seed in 1L..5L) {
            val truth = truth(name)
            val got = drive(name, noise = 5.0, seed = seed, expected = if (withRoute) truth.toSet() else emptySet())
            real += truth.size; hit += truth.count { it in got }; extra += got.count { it !in truth }
        }
        println("Burbuja, ruido 5 m, ruta conocida=$withRoute: $hit/$real detectados, $extra inventados")
        return Triple(hit, real, extra)
    }

    @Test fun `con ruido de gps y sin ruta conocida`() {
        val (hit, real, extra) = score(withRoute = false)
        assertTrue(hit >= real * 0.95 && extra <= real * 0.03)
    }

    @Test fun `con ruido de gps y ruta precalculada`() {
        val (hit, real, extra) = score(withRoute = true)
        assertTrue(hit >= real * 0.99 && extra <= real * 0.02)
    }

    @Test fun `mide la confusion con una caletera paralela`() {
        for (shift in listOf(15.0, 25.0, 35.0)) {
            val got = drive("central_norte", noise = 3.0, shiftRight = shift).size
            println("Caletera a $shift m: $got de ${truth("central_norte").size} pórticos contados por error")
            if (shift >= 35.0) assertEquals(0, got)
        }
    }

    @Test fun `tolera lecturas agrupadas a alta velocidad`() {
        val g = catalog.gantryByNode.getValue(6116371334) // PA30, hacia el norte
        val d = LiveTollDetector(catalog)
        val north = Math.toRadians(g.headings.first())
        fun at(m: Double, t: Long) = d.onFix(Fix(g.lat + m * cos(north) / 111_195, g.lon + m * sin(north) / (111_195 * cos(Math.toRadians(g.lat))), t, 5f))
        at(-50.0, 0)
        assertEquals(listOf(g.id), at(40.0, 1000).map { it.id }) // 90 m en 1 s: dos lecturas juntas a 160 km/h
    }

    @Test fun `cuenta el portico al avanzar despues de un taco`() {
        val g = catalog.gantryByNode.getValue(6116371334) // PA30, hacia el norte
        val north = Math.toRadians(g.headings.first())
        val missed = (1L..60L).filter { stopped ->
            val d = LiveTollDetector(catalog)
            fun at(m: Double, t: Long) = d.onFix(Fix(g.lat + m * cos(north) / 111_195, g.lon + m * sin(north) / (111_195 * cos(Math.toRadians(g.lat))), t, 5f))
            at(-10.0, 0)
            for (s in 1..stopped) at(-3.0, s * 1000)
            at(5.0, (stopped + 1) * 1000).map { it.id } != listOf(g.id)
        }
        assertEquals("segundos detenido que pierden el cobro", emptyList<Long>(), missed)
    }

    @Test fun `ignora lecturas imprecisas y saltos`() {
        val g = catalog.gantryByNode.getValue(6116371334) // PA30, hacia el norte
        val d = LiveTollDetector(catalog)
        d.onFix(Fix(g.lat - 0.02, g.lon, 0, 5f))
        assertTrue(d.onFix(Fix(g.lat + 0.02, g.lon, 1000, 5f)).isEmpty()) // 4 km en 1 s
        d.reset()
        d.onFix(Fix(g.lat - 0.0002, g.lon, 0, 200f))
        assertTrue(d.onFix(Fix(g.lat + 0.0002, g.lon, 2000, 200f)).isEmpty())
    }

    @Test fun `una lectura disparada no hace perder el portico`() {
        val g = catalog.gantryByNode.getValue(6116371334) // PA30, hacia el norte
        val d = LiveTollDetector(catalog)
        val h = Math.toRadians(g.headings.first())
        fun at(m: Double, t: Long, side: Double = 0.0) = d.onFix(
            Fix(g.lat + (m * cos(h) - side * sin(h)) / 111_195, g.lon + (m * sin(h) + side * cos(h)) / (111_195 * cos(Math.toRadians(g.lat))), t, 5f),
        )
        at(-40.0, 0)
        assertTrue(at(-15.0, 1000, side = 400.0).isEmpty())
        assertEquals(listOf(g.id), at(10.0, 2000).map { it.id })
    }

    @Test fun `salir de avo por otra autopista cierra el tramo`() {
        val t = quietTuesday
        val other = catalog.gantries.first { it.concession == "costanera-norte" }
        val passes = listOf(
            Pass(gantry("P101"), t, 0.0), Pass(gantry("P103"), t.plusMinutes(3), 3.0), Pass(other, t.plusMinutes(8), 9.0),
            Pass(gantry("P101"), t.plusMinutes(20), 20.0), Pass(gantry("P103"), t.plusMinutes(23), 23.0),
        )
        assertEquals(listOf("P101–P103", other.code, "P101–P103"), TripPricer(catalog).price(passes, car).charges.map { it.code })
    }

    @Test fun `volver por la misma plaza se cobra de nuevo`() {
        val g = catalog.gantries.first { it.tariff == "troncal" }
        fun charges(minutes: Long) = TripPricer(catalog).price(listOf(Pass(g, quietTuesday), Pass(g, quietTuesday.plusMinutes(minutes))), car).charges.size
        assertEquals(1, charges(2))
        assertEquals(2, charges(12))
    }

    // --- Punta de carretera (cada caso sale del tarifario de la concesionaria) ---

    private fun tier(concession: String, tariff: String, at: String) = tariffs.quote(concession, tariff, LocalDateTime.parse(at), car).tier

    @Test fun `ruta 68 es punta desde el viernes a las 17 hasta el lunes`() {
        fun t(at: String) = tier("ruta-68", "troncal", at)
        assertEquals(Tier.BASE, t("2026-11-13T16:59"))
        assertEquals(Tier.PEAK, t("2026-11-13T17:00"))
        assertEquals(Tier.PEAK, t("2026-11-15T23:59"))
        assertEquals(Tier.BASE, t("2026-11-16T00:00"))
        assertEquals(4000.0, amount("ruta-68", "troncal", "2026-11-14T12:00"), 0.001)
    }

    @Test fun `ruta 68 extiende la punta en fin de semana largo`() {
        fun t(at: String) = tier("ruta-68", "troncal", at)
        // Martes 8 de diciembre feriado: desde el viernes 4 hasta el miércoles 9, con el lunes sándwich
        assertEquals(Tier.PEAK, t("2026-12-07T12:00"))
        assertEquals(Tier.PEAK, t("2026-12-08T23:59"))
        assertEquals(Tier.BASE, t("2026-12-09T00:00"))
        // Viernes 25 feriado: la víspera es jueves
        assertEquals(Tier.BASE, t("2026-12-24T16:59"))
        assertEquals(Tier.PEAK, t("2026-12-24T17:00"))
    }

    @Test fun `ruta 78 cobra punta en fines de semana largos fuera de temporada`() {
        // Lunes 12 de octubre de 2026 feriado
        assertEquals(Tier.PEAK, tier("ruta-78", "T1|W", "2026-10-09T19:00"))
        assertEquals(Tier.PEAK, tier("ruta-78", "T1|W", "2026-10-10T11:00"))
        assertEquals(Tier.PEAK, tier("ruta-78", "T1|E", "2026-10-12T19:00"))
        assertEquals(Tier.BASE, tier("ruta-78", "T1|E", "2026-10-11T19:00"))
        assertEquals(760.0, amount("ruta-78", "T1|E", "2027-01-05T12:00"), 0.001)
    }

    @Test fun `ruta 60 excluye la temporada en fin de semana largo y tiene punta baja al oriente`() {
        assertEquals(Tier.PEAK, tier("ruta-60", "quillota|E", "2026-11-15T18:59"))
        assertEquals(Tier.BASE, tier("ruta-60", "quillota|E", "2026-11-15T19:00"))
        assertEquals(Tier.BASE, tier("ruta-60", "quillota|W", "2026-11-15T18:00"))
        assertEquals(Tier.PEAK, tier("ruta-60", "quillota|W", "2026-12-25T12:00")) // primer día del largo
        assertEquals(Tier.BASE, tier("ruta-60", "quillota|W", "2026-12-26T12:00")) // sábado dentro del largo
    }

    @Test fun `ruta 5 norte tiene horario propio por dia`() {
        assertEquals(Tier.PEAK, tier("santiago-los-vilos", "lo-pinto", "2026-12-14T09:30")) // lunes
        assertEquals(Tier.BASE, tier("santiago-los-vilos", "lo-pinto", "2026-12-15T09:30")) // martes
        assertEquals(Tier.PEAK, tier("santiago-los-vilos", "lo-pinto", "2026-12-08T09:30")) // martes feriado
    }

    @Test fun `un peaje de doble sentido cobra segun hacia donde se va`() {
        val g = catalog.gantryByNode.getValue(2451587257) // F-90
        assertEquals("f-90|E", g.facing(49.0).tariff)
        assertEquals("f-90|W", g.facing(229.0).tariff)
    }

    // --- Sin TAG ---

    @Test fun `el recargo sin tag calza con las tablas publicadas`() {
        fun noTag(c: String, t: String, v: VehicleClass = VehicleClass.CAR) = amount(c, t, "2026-12-15T03:00", Payer(v, hasTag = false))
        assertEquals(3164.0, noTag("san-cristobal", "PC101"), 0.001)
        assertEquals(7599.0, noTag("san-cristobal", "PC102", VehicleClass.HEAVY), 1.0)
        assertEquals(4750.0, noTag("santiago-talca", "troncal"), 0.001)
        assertEquals(233.0, noTag("santiago-talca", "rio-maipo", VehicleClass.MOTO), 0.001)
        assertEquals(4100.0, noTag("talca-chillan", "troncal"), 0.001)
        assertEquals(1300.0, noTag("talca-chillan", "troncal", VehicleClass.MOTO), 0.001)
        assertEquals(2550.0, noTag("ruta-66", "las-aranas"), 0.001)
        assertEquals(2800.0, noTag("los-libertadores", "las-canteras"), 0.001)
        assertEquals(3300.0, noTag("los-libertadores", "chacabuco"), 0.001)
    }

    @Test fun `vespucio norte sin tag cobra un valor unico por dia`() {
        val r = route("vespucio_norte_poniente")
        val cost = calculator.calculate(r, quietTuesday, Payer(hasTag = false))
        assertEquals(5527.0, cost.total, 0.001)
        assertEquals(4, cost.charges.size)
        assertTrue(Note.NO_TAG_FLAT in cost.notes)
    }

    // --- Costo por hora ---

    @Test fun `calcular varias horas juntas da lo mismo que una por una`() {
        for (name in listOf("costanera_poniente", "avo_sur", "talca")) {
            val hours = (0L..23L).map { LocalDateTime.parse("2027-01-05T00:20:00").plusHours(it) }
            assertEquals(hours.map { calculator.calculate(route(name), it, car) }, calculator.calculate(route(name), hours, car))
        }
    }

    // --- Túneles ---

    private class Drive(val inferred: List<Long>, val seen: List<Long>, val mayMiss: Boolean)

    /** Recorre [name] a la velocidad de la ruta sin señal entre las fracciones [from] y [to]. [offset] desplaza el regreso. */
    private fun tunnel(name: String, from: Double, to: Double, withPlan: Boolean = true, slower: Double = 1.0, offset: Double = 0.0, frozen: Boolean = false): Drive {
        val r = route(name)
        val passes = calculator.calculate(r, quietTuesday, car).charges.flatMap { it.passes }
        val gaps = GapRecovery(catalog, if (withPlan) RoutePlan(r.path, r.totalSeconds, passes) else null)
        val detector = LiveTollDetector(catalog, passes.mapTo(HashSet()) { it.gantry.id })
        val total = r.path.zipWithNext(::distanceMeters).sum()
        val speed = total / r.totalSeconds
        val inferred = mutableListOf<Long>()
        val seen = mutableListOf<Long>()
        var last: Fix? = null
        var done = 0.0; var next = 0.0; var clock = 0.0
        r.path.zipWithNext().forEach { (a, b) ->
            val d = distanceMeters(a, b)
            while (next < done + d) {
                val x = next / total
                val f = (next - done) / d
                if (x < from || x > to) {
                    val shift = if (x > to) offset / 111_195 else 0.0
                    val fix = Fix(a.lat + (b.lat - a.lat) * f + shift, a.lon + (b.lon - a.lon) * f, (clock * 1000).toLong(), 8f)
                    val found = detector.onFix(fix)
                    inferred += gaps.onFix(fix, found).map { it.gantry.id }
                    seen += found.map { it.id }
                    last = fix
                } else if (frozen) {
                    val fix = last!!.copy(timeMs = (clock * 1000).toLong())
                    val found = detector.onFix(fix)
                    inferred += gaps.onFix(fix, found).map { it.gantry.id }
                    seen += found.map { it.id }
                }
                next += speed
                clock += if (x in from..to) slower else 1.0
            }
            done += d
        }
        return Drive(inferred, seen, gaps.mayMiss)
    }

    @Test fun `recupera los porticos del tunel en ambos sentidos y sin repetir`() {
        for (name in listOf("avo_norte", "avo_sur", "costanera_oriente", "costanera_poniente")) {
            for ((from, to) in listOf(0.1 to 0.9, 0.3 to 0.6, 0.5 to 0.8)) {
                val truth = truth(name)
                for (frozen in listOf(false, true)) { // hay teléfonos que repiten la última posición sin señal
                    val d = tunnel(name, from, to, frozen = frozen)
                    val all = d.inferred + d.seen
                    assertEquals("$name $from-$to congelado=$frozen", truth.sorted(), all.sorted())
                    assertTrue(!d.mayMiss)
                }
            }
        }
        assertTrue(tunnel("costanera_oriente", 0.1, 0.9).inferred.size >= 5)
        assertTrue(tunnel("avo_sur", 0.1, 0.9).inferred.isNotEmpty())
    }

    @Test fun `salir de la ruta durante el corte no agrega cobros`() {
        for (d in listOf(
            tunnel("costanera_oriente", 0.2, 0.8, offset = 400.0), // vuelve la señal fuera de la ruta
            tunnel("costanera_oriente", 0.2, 0.8, slower = 6.0), // demasiado lento para haber seguido la autopista
            tunnel("costanera_oriente", 0.2, 0.8, withPlan = false),
        )) {
            assertEquals(emptyList<Long>(), d.inferred)
            assertTrue(d.mayMiss)
        }
    }

    @Test fun `un cobro deducido se marca como estimado`() {
        val g = catalog.gantries.first { it.tariff == "troncal" }
        val cost = TripPricer(catalog).price(listOf(Pass(g, quietTuesday, inferred = true)), car)
        assertTrue(Note.ESTIMATED in cost.notes)
    }

    // --- Lateral gratis ---

    private fun at(concession: String, tariff: String) = catalog.gantries.first { it.concession == concession && it.tariff == tariff }

    private fun amounts(payer: Payer, vararg stops: Triple<String, String, Long>) = TripPricer(catalog)
        .price(stops.map { (c, t, minutes) -> Pass(at(c, t), quietTuesday.plusMinutes(minutes)) }, payer).charges.map { it.quote.amount }

    @Test fun `el lateral es gratis despues del troncal y no antes`() {
        assertEquals(listOf(2700.0, 0.0), amounts(car, Triple("ruta-68", "troncal", 0), Triple("ruta-68", "lateral", 40)))
        assertEquals(listOf(1100.0, 2700.0), amounts(car, Triple("ruta-68", "lateral", 0), Triple("ruta-68", "troncal", 40)))
    }

    @Test fun `cada troncal da un solo lateral`() {
        val pricer = TripPricer(catalog)
        val laterals = catalog.gantries.filter { it.concession == "santiago-talca" && it.tariff == "lateral" }.distinctBy { it.plaza }.take(2)
        val passes = listOf(Pass(at("santiago-talca", "troncal"), quietTuesday)) + laterals.mapIndexed { i, g -> Pass(g, quietTuesday.plusMinutes(20L * (i + 1))) }
        assertEquals(listOf(3800.0, 0.0, 900.0), pricer.price(passes, car).charges.map { it.quote.amount })
    }

    @Test fun `el plazo depende de la concesion`() {
        assertEquals(listOf(3800.0, 0.0), amounts(car, Triple("santiago-talca", "troncal", 0), Triple("santiago-talca", "lateral", 6 * 60)))
        assertEquals(listOf(3800.0, 900.0), amounts(car, Triple("santiago-talca", "troncal", 0), Triple("santiago-talca", "lateral", 6 * 60 + 1)))
        assertEquals(listOf(3300.0, 0.0), amounts(car, Triple("talca-chillan", "troncal", 0), Triple("talca-chillan", "lateral", 11 * 60)))
    }

    @Test fun `no pasa de una concesion a otra ni donde no esta publicado`() {
        assertEquals(listOf(3800.0, 800.0), amounts(car, Triple("santiago-talca", "troncal", 0), Triple("talca-chillan", "lateral", 30)))
        assertEquals(listOf(3400.0, 800.0), amounts(car, Triple("chillan-collipulli", "troncal", 0), Triple("chillan-collipulli", "lateral", 30)))
    }

    @Test fun `sin tag se pierde salvo donde se paga en efectivo`() {
        val noTag = Payer(hasTag = false)
        assertEquals(listOf(3375.0, 1375.0), amounts(noTag, Triple("ruta-68", "troncal", 0), Triple("ruta-68", "lateral", 40)))
        assertEquals(0.0, amounts(noTag, Triple("collipulli-temuco", "troncal", 0), Triple("collipulli-temuco", "lateral", 40))[1]!!, 0.0)
    }

    @Test fun `el troncal sur se paga y tambien da un lateral`() =
        assertEquals(listOf(2700.0, 1100.0, 0.0), amounts(car, Triple("ruta-68", "troncal", 0), Triple("ruta-68", "troncal-sur", 40), Triple("ruta-68", "lateral", 50)))

    @Test
    fun `no cobra el portico que queda despues del destino`() {
        val g = catalog.gantries.first { it.id < 10_000_000_000L && it.concession != null && !it.twoWay }
        fun charges(metersBefore: Double): Int {
            val end = LatLon(g.lat - metersBefore / 111_320, g.lon)
            return calculator.calculate(RouteTrack(listOf(LatLon(g.lat - 0.02, g.lon), end), listOf(1, g.id), listOf(60.0), listOf(2000.0), 60.0), quietTuesday, car).charges.size
        }
        assertEquals(1, charges(0.0))
        assertEquals(0, charges(300.0))
    }
}
